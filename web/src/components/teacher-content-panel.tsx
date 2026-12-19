'use client';
import {useEffect,useMemo,useState,useRef} from 'react';
import {User} from 'firebase/auth';
import {collection,doc,getDocs,query,where,onSnapshot,orderBy,limit} from 'firebase/firestore';
import {postAuthenticated} from '@/lib/api';
import {db} from '@/lib/firebase/client';
type Node={id:string;parentId:string|null;type:string;nameAr:string};
export default function TeacherContentPanel({user}:{user:User}){
 const [nodes,setNodes]=useState<Node[]>([]),[levelId,setLevelId]=useState(''),[trackId,setTrackId]=useState(''),[subjectId,setSubjectId]=useState(''),[unitId,setUnitId]=useState('');
 const [title,setTitle]=useState(''),[kind,setKind]=useState<'text'|'video'|'image'|'pdf'|'embed'>('text'),[body,setBody]=useState(''),[mediaUrl,setMediaUrl]=useState('');
 const [sourceType,setSourceType]=useState('original'),[sourceName,setSourceName]=useState('محتوى أصلي من الأستاذ'),[sourceUrl,setSourceUrl]=useState(''),[license,setLicense]=useState('محتوى أصلي من الأستاذ'),[permissionNote,setPermissionNote]=useState('أؤكد امتلاك حقوق هذا المحتوى وأطلب مراجعته قبل النشر.');
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 useEffect(()=>{getDocs(query(collection(db,'curriculumNodes'),where('status','==','published'),where('needsReview','==',false),where('type','in',['level','track','subject','unit']))).then(s=>setNodes(s.docs.map(d=>({id:d.id,parentId:d.get('parentId')??null,type:String(d.get('type')),nameAr:String(d.get('nameAr')||'')})))).catch(()=>setError('تعذر تحميل فهرس المواد.'));},[]);
 const levels=useMemo(()=>nodes.filter(n=>n.type==='level'&&n.parentId===null),[nodes]),tracks=useMemo(()=>nodes.filter(n=>n.type==='track'&&n.parentId===levelId),[nodes,levelId]),subjects=useMemo(()=>nodes.filter(n=>n.type==='subject'&&n.parentId===trackId),[nodes,trackId]),units=useMemo(()=>nodes.filter(n=>n.type==='unit'&&n.parentId===subjectId),[nodes,subjectId]);
 const draft=useRef<{key:string;id:string}|null>(null);
 const [history,setHistory]=useState<{id:string;title:string;state:string;note:string}[]>([]);
 useEffect(()=>onSnapshot(query(collection(db,'teacherContent'),where('ownerUid','==',user.uid),orderBy('createdAt','desc'),limit(30)),
  snap=>setHistory(snap.docs.map(d=>({id:d.id,title:d.get('title'),state:d.get('status'),note:d.get('reviewNote')||''}))),
  ()=>setError('تعذّر تحميل سجل الدروس.')),[user.uid]);
 async function submit(e:React.FormEvent){
  e.preventDefault();
  if(busy)return;
  const data={title,kind,body,levelId,trackId,subjectId,unitId,mediaUrl,sourceType,sourceName,sourceUrl,license,permissionNote};
  const key=JSON.stringify(data);
  if(draft.current?.key!==key)draft.current={key,id:doc(collection(db,'teacherContent')).id};
  setBusy(true);setError('');setNotice('');
  try{
   await postAuthenticated(user,'/api/v1/academy/lessons',{...data,contentId:draft.current.id});
   setTitle('');setBody('');setMediaUrl('');setSourceUrl('');draft.current=null;
   setNotice('حُفظ الدرس. تابع قرار المشرف في سجل دروسك.');
  }catch(e){setError(e instanceof Error?e.message:'تعذّر حفظ الدرس.');}
  finally{setBusy(false);}
 }
 return <><form data-testid="lesson-form" onSubmit={submit} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/50 p-5">
  <fieldset disabled={busy} className="space-y-4"><div><h2 className="font-bold">إضافة محتوى أكاديمي</h2><p className="mt-1 text-xs leading-6 text-slate-500">كل إضافة تبدأ مسودة وتخضع لمراجعة بشرية قبل النشر. لا تنشر محتوى لا تملك حقوقه.</p></div>
  <label className="block space-y-2 text-sm">عنوان المحتوى<input required minLength={4} maxLength={140} value={title} onChange={e=>setTitle(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label>
  <label className="block space-y-2 text-sm">نوع المحتوى<select value={kind} onChange={e=>{setKind(e.target.value as typeof kind);setMediaUrl('');setSourceUrl('');setSourceType(e.target.value==='embed'?'embed':'original');}} className="w-full rounded-xl bg-slate-900 p-3"><option value="text">درس نصي</option><option value="video">فيديو</option><option value="image">صورة تعليمية</option><option value="pdf">ملف PDF</option><option value="embed">تضمين يوتيوب</option></select></label>
  {kind==='text'?<label className="block space-y-2 text-sm">شرح الدرس<textarea required minLength={50} maxLength={20000} value={body} onChange={e=>setBody(e.target.value)} className="min-h-40 w-full rounded-xl bg-slate-900 p-3"/></label>:kind==='embed'?<p className="rounded-xl border border-blue-400/20 p-3 text-xs text-slate-400">أدخل رابط يوتيوب في حقل المصدر أدناه. يقبل الخادم نطاقات يوتيوب المعروفة فقط.</p>:<label className="block space-y-2 text-sm">رابط الملف المباشر HTTPS<input type="url" required dir="ltr" value={mediaUrl} onChange={e=>setMediaUrl(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/><span className="block text-xs text-slate-400">استخدم رابطًا عامًا ثابتًا لملف تملك حق نشره. لا تُرفع الملفات إلى الخادم.</span></label>}
  <div className="grid gap-3 sm:grid-cols-2">
   <label className="space-y-2 text-sm">المستوى<select required value={levelId} onChange={e=>{setLevelId(e.target.value);setTrackId('');setSubjectId('');setUnitId('');}} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر المستوى</option>{levels.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
   <label className="space-y-2 text-sm">الشعبة<select required value={trackId} onChange={e=>{setTrackId(e.target.value);setSubjectId('');setUnitId('');}} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر الشعبة</option>{tracks.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
   <label className="space-y-2 text-sm">المادة<select required value={subjectId} onChange={e=>{setSubjectId(e.target.value);setUnitId('');}} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر المادة</option>{subjects.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
   <label className="space-y-2 text-sm">الوحدة / المحور (اختياري حالياً)<select value={unitId} onChange={e=>setUnitId(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"><option value="">لا توجد وحدة منشورة</option>{units.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
  </div>
  <div className="space-y-3 rounded-xl border border-white/10 p-3"><h3 className="text-sm font-bold">المصدر والحقوق</h3>
   <label className="block space-y-2 text-sm">نوع المصدر<select value={sourceType} onChange={e=>setSourceType(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"><option value="original">إنتاج أصلي</option><option value="teacher-agreement">اتفاق مع صاحب المحتوى</option><option value="official">مصدر رسمي</option><option value="open-license">رخصة مفتوحة</option><option value="embed">تضمين مرخّص</option></select></label>
   <label className="block space-y-2 text-sm">اسم المصدر<input required value={sourceName} onChange={e=>setSourceName(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label>
   {(kind==='embed'||sourceType!=='original')&&<label className="block space-y-2 text-sm">رابط المصدر HTTPS<input required type="url" value={sourceUrl} onChange={e=>setSourceUrl(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label>}
   <label className="block space-y-2 text-sm">الرخصة<input required value={license} onChange={e=>setLicense(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label>
   <label className="block space-y-2 text-sm">ملاحظة الإذن والحقوق<textarea required minLength={5} maxLength={600} value={permissionNote} onChange={e=>setPermissionNote(e.target.value)} className="min-h-20 w-full rounded-xl bg-slate-900 p-3"/></label>
  </div>
  <button disabled={busy} className="w-full rounded-xl bg-violet-600 px-4 py-3 font-bold disabled:opacity-50">{busy?'جارٍ حفظ المسودة…':'حفظ للمراجعة'}</button>
  </fieldset>
  {error&&<p role="alert" className="text-sm text-red-300">{error}</p>}{notice&&<p role="status" className="text-sm text-emerald-300">{notice}</p>}
 </form>
 <section className="space-y-3 rounded-2xl border border-white/10 p-5">
  <h2 className="font-bold">سجل دروسك</h2>
  {history.map(row=><article key={row.id} className="rounded-xl bg-slate-900 p-3">
   <strong>{row.title}</strong>
   <p className="text-sm text-slate-300">{row.state==='published'?'منشور':row.state==='draft'?'بانتظار المراجعة':row.state==='rejected'?'مرفوض':'محفوظ'}</p>
   {row.note&&<p className="text-sm text-amber-200">{row.note}</p>}
  </article>)}
 </section></>;
}
