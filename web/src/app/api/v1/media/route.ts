import {mkdir,writeFile,readFile,statfs,rm} from 'node:fs/promises';
import {join} from 'node:path';
import {randomUUID,createHash} from 'node:crypto';
import {FieldValue} from 'firebase-admin/firestore';
import {mediaActor} from '@/lib/server/imi-api';
import {mediaRoot,validMediaId} from '@/lib/server/media-files';

export const runtime='nodejs';
const problem=(error:string,status=400)=>Response.json({error},{status});
const denied=()=>problem('الوسائط غير متاحة لهذا الحساب.',403);
const member=(doc:FirebaseFirestore.DocumentSnapshot,uid:string)=>
  doc.exists && doc.get('status')!=='blocked' && Array.isArray(doc.get('participants')) && doc.get('participants').includes(uid);
const filename=(chat:string,id:string)=>chat?createHash('sha256').update(chat).digest('hex')+'-'+id:id;
const chatId=(id:string)=>/^[A-Za-z0-9_-]{1,256}$/.test(id);
function mime(b:Buffer){
  if(b.length<32)return '';
  if(b.readUIntBE(0,3)===0xffd8ff)return 'image/jpeg';
  if(b.subarray(0,8).toString('hex')==='89504e470d0a1a0a')return 'image/png';
  const at=(i:number)=>b.toString('latin1',i,i+4);
  if(at(0)==='RIFF' && at(8)==='WEBP')return 'image/webp';
  if(at(4)==='ftyp' && b.includes('vide') && b.includes('moov'))return 'video/mp4';
  if(b.readUInt32BE(0)===0x1a45dfa3 && b.subarray(0,128).includes('webm') && b.includes('V_'))return 'video/webm';
  return '';
}
export async function POST(request:Request){
  const root=mediaRoot();
  if(!root)return problem('التخزين المحلي غير مهيّأ.',503);
  const actor=await mediaActor(request).catch(()=>null);
  if(!actor)return denied();
  const {uid,db}=actor;
  const q=new URL(request.url).searchParams;
  const chat=q.get('chat')||'';
  const reel=q.get('kind')==='reel';
  let caption='';
  try{caption=decodeURIComponent(request.headers.get('x-imi-caption')||'').trim();}catch{return problem('الوصف غير صالح.');}
  if((reel ? !!chat : !chatId(chat)) || caption.length>300)return problem('بيانات غير صالحة.');
  const size=Number(request.headers.get('content-length'));
  if(!request.body || !Number.isInteger(size)||size<=0||size>25*1024*1024)return problem('حجم الملف المطلوب بين بايت واحد و25 ميغابايت.',413);
  try{await actor.limit();}catch{return problem('تعذر قبول المزيد من الملفات الآن.',429);}
  const conversation=chat?db.collection('conversations').doc(chat):null;
  if(conversation && !member(await conversation.get(),uid))return denied();
  const reader=request.body.getReader();
  const parts:Buffer[]=[];
  let total=0;
  while(true){
    const {done,value}=await reader.read();
    if(done)break;
    total+=value.length;
    if(total>size){await reader.cancel();return problem('حجم غير صالح.',413);}
    parts.push(Buffer.from(value));
  }
  const bytes=Buffer.concat(parts);
  const contentType=mime(bytes);
  const video=contentType.startsWith('video/');
  if(!contentType||total!==size||contentType!==request.headers.get('content-type')||(reel&&!video))
    return problem('اختر ملف فيديو MP4 أو WebM صالحًا، أو صورة JPEG أو PNG أو WebP للمحادثة.',415);
  const id=randomUUID();
  const file=join(root,filename(chat,id));
  const createdAt=FieldValue.serverTimestamp();
  try{
    await mkdir(root,{recursive:true,mode:0o700});
    const space=await statfs(root);
    if(space.bavail*space.bsize<size+256*1024*1024)return problem('المساحة المتبقية غير كافية.',507);
    await writeFile(file,bytes,{flag:'wx',mode:0o600});
    await db.runTransaction(async tx=>{
      if(conversation){
        if(!member(await tx.get(conversation),uid))throw new Error('membership');
        const type=video?'video':'image';
        const mediaPath='local/'+id;
        tx.create(conversation.collection('messages').doc(id),{senderUid:uid,type,mediaPath,contentType,
          fileName:type+'.'+contentType.split('/')[1],text:'',createdAt});
        tx.update(conversation,{lastMessage:video?'🎬 فيديو':'📷 صورة',lastMessageAt:createdAt,lastMessageId:id,lastSenderUid:uid});
      }else{
        tx.create(db.collection('reels').doc(id),{ownerUid:uid,caption,contentType,storagePath:'local/'+id,
          uploadProvider:'local',videoUrl:'local/'+id,status:'pending',createdAt,reviewedAt:null,reviewedBy:null,
          likesCount:0,viewsCount:0,commentsCount:0});
      }
    });
    return Response.json({id});
  }catch{
    const ref=conversation?conversation.collection('messages').doc(id):db.collection('reels').doc(id);
    const check=await ref.get().catch(()=>null);
    if(check?.exists)return Response.json({id});
    if(check)await rm(file,{force:true}).catch(()=>{});
    return problem('تعذر حفظ الملف.',503);
  }
}
export async function GET(request:Request){
  const root=mediaRoot();
  const actor=await mediaActor(request).catch(()=>null);
  if(!root||!actor)return denied();
  const {uid,db,auth}=actor;
  const q=new URL(request.url).searchParams;
  const id=q.get('id')||'',chat=q.get('chat')||'';
  if(!validMediaId(id)||(chat&&!chatId(chat)))return denied();
  let contentType:string;
  if(chat){
    const c=db.collection('conversations').doc(chat);
    if(!member(await c.get(),uid))return denied();
    const msg=await c.collection('messages').doc(id).get();
    if(!msg.exists||msg.get('mediaPath')!=='local/'+id)return denied();
    contentType=msg.get('contentType');
  }else{
    const reel=await db.collection('reels').doc(id).get();
    if(!reel.exists||reel.get('uploadProvider')!=='local')return denied();
    if(reel.get('status')!=='approved'&&reel.get('ownerUid')!==uid&&(await auth.getUser(uid)).customClaims?.admin!==true)return denied();
    contentType=reel.get('contentType');
  }
  const data=await readFile(join(root,filename(chat,id))).catch(()=>null);
  if(!data||!contentType||mime(data)!==contentType)return problem('الملف غير متاح.',404);
  return new Response(new Uint8Array(data),{headers:{'Content-Type':contentType,'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff'}});
}
