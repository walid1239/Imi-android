import {createHash,createHmac,randomBytes} from 'node:crypto';
import {getAuth} from 'firebase-admin/auth';
import type {App} from 'firebase-admin/app';
import {CoreError} from '../../../../functions/src/shared/serverCore';
import {serverFirestore} from './firebase-project';
import {internationalNumber} from '../phone';
import {handleMatchContacts} from './imi-social-handlers';

export async function phoneAction(app:App,uid:string,body:Record<string,unknown>) {
  const db=serverFirestore(app);
  const entry=db.doc('contactDirectory/'+uid);
  const request=db.doc('phoneChallenges/'+uid);
  const secret=process.env.CONTACTS_HMAC_SECRET?.trim() || '';
  const locked=()=>new CoreError('failed-precondition','رقم الهاتف مرتبط بهذا الحساب ولا يمكن تغييره.');
  const emailKey=(email?:string)=>{
    if(!email)throw new CoreError('failed-precondition','يلزم بريد مسجل للحساب.');
    return createHmac('sha256',secret).update('email:'+email.trim().toLowerCase()).digest('hex');
  };
  if(body.action==='status'){
    const [doc,pending]=await db.getAll(entry,request);
    const verified=doc.get('verified')===true;
    const binding=verified?doc:pending;
    return {enabled:secret.length>=32,verified,locked:verified||pending.exists,
      visible:verified&&doc.get('visible')!==false,
      country:binding.get('country')||'',last:binding.get('last')||'',
      reference:!verified&&pending.get('expiresAt')?.toMillis()>Date.now()?pending.get('reference'):null};
  }
  if(body.action==='remove')throw locked();
  if(body.action==='visibility'){
    const visible=body.visible;
    if(typeof visible!=='boolean')throw new CoreError('invalid-argument','حدّد حالة الظهور.');
    await db.runTransaction(async tx=>{
      const doc=await tx.get(entry);
      if(doc.get('verified')!==true)throw new CoreError('failed-precondition','لم يعتمد الرقم بعد.');
      tx.update(entry,{visible});
      tx.set(db.doc('users/'+uid),{phoneDiscoverable:visible},{merge:true});
    });
    return {visible};
  }
  const phone=internationalNumber(body.phone,body.country);
  if(!phone)throw new CoreError('invalid-argument','رقم الهاتف لا يطابق الدولة المختارة.');
  if(secret.length<32)throw new CoreError('failed-precondition','لم تُضبط خدمة البحث بالهاتف بعد.');
  const hash=createHash('sha256').update(phone).digest('hex');
  const phoneHmac=createHmac('sha256',secret).update(hash).digest('hex');
  if(body.action==='search')return handleMatchContacts(app,uid,{phoneHashes:[hash]});
  if(body.action==='request'){
    if(body.consent!==true)throw new CoreError('invalid-argument','يلزم قبول الظهور في البحث بالرقم.');
    const account=await getAuth(app).getUser(uid);
    const emailHmac=emailKey(account.email);
    const reference=await db.runTransaction(async tx=>{
      const [existing,pending]=await tx.getAll(entry,request);
      if(existing.get('verified')===true ||
         (pending.exists&&pending.get('phoneHmac')!==phoneHmac))throw locked();
      const owners=await tx.get(db.collection('contactDirectory').where('phoneHmac','==',phoneHmac));
      if(owners.docs.some(d=>d.get('verified')===true))
        throw new CoreError('already-exists','تعذر ربط هذا الرقم بحساب آخر.');
      if(pending.get('expiresAt')?.toMillis()>Date.now()&&pending.get('emailHmac')===emailHmac)
        return String(pending.get('reference'));
      const id=randomBytes(10).toString('hex').toUpperCase();
      tx.set(request,{phoneHmac,emailHmac,country:body.country,last:phone.slice(-2),
        reference:id,expiresAt:new Date(Date.now()+86400000)});
      return id;
    });
    return {reference};
  }
  if(body.action!=='approve'||body.checked!==true||typeof body.reference!=='string'||
     !/^[0-9A-F]{20}$/.test(body.reference))throw new CoreError('invalid-argument','تحقق من مرجع الطلب وإقرار المراجعة.');
  const reviewer=await getAuth(app).getUser(uid);
  if(reviewer.disabled||reviewer.customClaims?.admin!==true)
    throw new CoreError('permission-denied','تحتاج إلى صلاحية المشرف.');
  const invalid=()=>new CoreError('failed-precondition','الطلب غير متاح أو لا يطابق الرقم أو انتهت صلاحيته.');
  const lookup=await db.collection('phoneChallenges').where('reference','==',body.reference).limit(2).get();
  if(lookup.size!==1||lookup.docs[0].id===uid)throw invalid();
  const owner=lookup.docs[0].id;
  const account=await getAuth(app).getUser(owner);
  if(account.disabled)throw invalid();
  await db.runTransaction(async tx=>{
    const [pending,directory]=await tx.getAll(lookup.docs[0].ref,db.doc('contactDirectory/'+owner));
    if(directory.get('verified')===true)throw locked();
    const emailHmac=emailKey(account.email);
    if(pending.get('emailHmac') && pending.get('emailHmac')!==emailHmac)throw invalid();
    if(pending.get('reference')!==body.reference||pending.get('phoneHmac')!==phoneHmac||
       !(pending.get('expiresAt')?.toMillis()>Date.now()))throw invalid();
    const existing=await tx.get(db.collection('contactDirectory').where('phoneHmac','==',phoneHmac));
    if(existing.docs.some(d=>d.id!==owner && d.get('verified')===true))
      throw new CoreError('already-exists','الرقم مرتبط بحساب آخر.');
    tx.set(db.doc('contactDirectory/'+owner),{uid:owner,phoneHmac,emailHmac,visible:true,verified:true,country:body.country,
      last:phone.slice(-2),verifiedAt:new Date(),method:'manual',reviewerUid:uid});
    tx.set(db.doc('users/'+owner),{phoneDiscoverable:true},{merge:true});
    tx.delete(pending.ref);
  });
  return {verified:true};
}
