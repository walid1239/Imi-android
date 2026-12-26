'use client';
import {useEffect,useMemo,useState} from 'react';
import type {User} from 'firebase/auth';
import {collection,getDocs,query,where} from 'firebase/firestore';
import {db} from '@/lib/firebase/client';
import {postAuthenticated} from '@/lib/api';
type Node={id:string;parentId:string|null;type:string;nameAr:string};
export default function TeacherContentPanel({user}:{user:User}){
 const [nodes,setNodes]=useState<Node[]>([]),[levelId,setLevelId]=useState(''),[trackId,setTrackId]=useState(''),[subjectId,setSubjectId]=useState(''),[unitId,setUnitId]=useState('');
 const [title,setTitle]=useState(''),[kind,setKind]=useState<'recorded_url'|'text'|'video'|'image'|'pdf'|'embed'>('recorded_url'),[description,setDescription]=useState('');
 const [sourceUrl,setSourceUrl]=useState('');
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 useEffect(()=>{getDocs(query(collection(db,'curriculumNodes'),where('status','==','published'),where('needsReview','==',false),where('type','in',['level','track','subject','unit']))).then(s=>setNodes(s.docs.map(d=>({id:d.id,parentId:d.get('parentId')??null,type:String(d.get('type')),nameAr:String(d.get('nameAr')||'')})))).catch(()=>setError('تعذر تحميل فهرس المواد.'));},[]);
 const levels=useMemo(()=>nodes.filter(n=>n.type==='level'&&n.parentId===null),[nodes]),tracks=useMemo(()=>nodes.filter(n=>n.type==='track'&&n.parentId===levelId),[nodes,levelId]),subjects=useMemo(()=>nodes.filter(n=>n.type==='subject'&&n.parentId===trackId),[nodes,trackId]),units=useMemo(()=>nodes.filter(n=>n.type==='unit'&&n.parentId===subjectId),[nodes,subjectId]);
 const canPublishRecordedUrl = kind === 'recorded_url';
 async function submit(e:React.FormEvent){
  e.preventDefault();
  setError('');setNotice('');
  if(!canPublishRecordedUrl){
   setError('نشر هذا النوع من الملفات غير متاح على خطة Spark المجانية دون مزود تخزين خارجي أو مسار مراجعة مخصص؛ يمكنك حالياً نشر رابط فيديو تعليمي HTTPS مباشر عبر واجهة الأكاديمية.');
   return;
  }
  if(!levelId||!subjectId){
   setError('اختر المستوى والشعبة والمادة المنشورة أولاً.');
   return;
  }
  setBusy(true);
  try{
   await postAuthenticated<{id:string}>(user,'/api/v1/academy/videos',{
    title:title.trim(),
    description:description.trim(),
    sourceUrl:sourceUrl.trim(),
    levelId,
    subjectId,
   });
   setTitle('');setDescription('');setSourceUrl('');
   setNotice('تم نشر الدرس التعليمي بنجاح في صفحتك بالأكاديمية.');
  }catch(reason){
   setError(reason instanceof Error?reason.message:'تعذر نشر الدرس التعليمي.');
  }finally{setBusy(false);}
 }
 return <form onSubmit={submit} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/50 p-5">
  <div><h2 className="font-bold">إضافة محتوى أكاديمي</h2><p className="mt-1 text-xs leading-6 text-slate-500">يمكن نشر رابط فيديو تعليمي HTTPS مباشر (مثل Cloudinary أو استضافة ملفات MP4 مرخّصة) مباشرة عبر IMI API دون أي رسوم إضافية.</p></div>
  <label className="block space-y-2 text-sm">عنوان المحتوى<input required minLength={3} maxLength={140} value={title} onChange={e=>setTitle(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label>
  <label className="block space-y-2 text-sm">نوع المحتوى<select value={kind} onChange={e=>setKind(e.target.value as typeof kind)} className="w-full rounded-xl bg-slate-900 p-3"><option value="recorded_url">رابط فيديو تعليمي HTTPS (مفعّل)</option><option value="text">درس نصي (يتطلب واجهة مراجعة)</option><option value="video">رفع فيديو مباشر (غير متاح على Spark)</option><option value="image">رفع صورة (غير متاح على Spark)</option><option value="pdf">رفع ملف PDF (غير متاح على Spark)</option><option value="embed">تضمين يوتيوب (يتطلب واجهة مراجعة)</option></select></label>
  {canPublishRecordedUrl?<>
   <label className="block space-y-2 text-sm">وصف مختصر للدرس<textarea maxLength={1000} value={description} onChange={e=>setDescription(e.target.value)} placeholder="ملخص النقاط التي يشرحها الدرس…" className="min-h-24 w-full rounded-xl bg-slate-900 p-3"/></label>
   <label className="block space-y-2 text-sm">رابط الفيديو المباشر HTTPS (غير يوتيوب)<input required type="url" maxLength={500} value={sourceUrl} onChange={e=>setSourceUrl(e.target.value)} placeholder="https://res.cloudinary.com/..." className="w-full rounded-xl bg-slate-900 p-3"/></label>
  </>:<p className="rounded-xl border border-amber-400/20 bg-amber-400/5 p-3 text-xs leading-6 text-amber-200">هذا النوع غير مفعّل ضمن خطة Spark المجانية حالياً. استخدم خيار «رابط فيديو تعليمي HTTPS» لنشر الدرس فعلياً عبر الخادم.</p>}
  <div className="grid gap-3 sm:grid-cols-2">
   <label className="space-y-2 text-sm">المستوى<select required value={levelId} onChange={e=>{setLevelId(e.target.value);setTrackId('');setSubjectId('');setUnitId('');}} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر المستوى</option>{levels.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
   <label className="space-y-2 text-sm">الشعبة<select required value={trackId} onChange={e=>{setTrackId(e.target.value);setSubjectId('');setUnitId('');}} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر الشعبة</option>{tracks.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
   <label className="space-y-2 text-sm">المادة<select required value={subjectId} onChange={e=>{setSubjectId(e.target.value);setUnitId('');}} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر المادة</option>{subjects.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
   <label className="space-y-2 text-sm">الوحدة / المحور (اختياري)<select value={unitId} onChange={e=>setUnitId(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"><option value="">لا توجد وحدة منشورة</option>{units.map(n=><option key={n.id} value={n.id}>{n.nameAr}</option>)}</select></label>
  </div>
  <button disabled={!canPublishRecordedUrl||busy} className="w-full rounded-xl bg-violet-600 px-4 py-3 font-bold disabled:opacity-50">{!canPublishRecordedUrl?'غير متاح على خطة Spark':busy?'جارٍ النشر…':'نشر الدرس التعليمي'}</button>
  {error&&<p role="alert" className="text-sm text-red-300">{error}</p>}{notice&&<p role="status" className="text-sm text-emerald-300">{notice}</p>}
 </form>;
}

