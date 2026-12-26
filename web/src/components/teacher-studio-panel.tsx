'use client';
import {useEffect,useState} from 'react';
import {getIdTokenResult,onAuthStateChanged,User} from 'firebase/auth';
import {collection,doc,getDoc,getDocs,query,where} from 'firebase/firestore';
import {auth,db,firebaseConfigured} from '@/lib/firebase/client';
import {postAuthenticated} from '@/lib/api';
import TeacherContentPanel from '@/components/teacher-content-panel';
type N={id:string;nameAr:string};
export default function TeacherStudioPanel(){
 const [user,setUser]=useState<User|null>(null),[verified,setVerified]=useState(false),[levels,setLevels]=useState<N[]>([]),[subjects,setSubjects]=useState<N[]>([]);
 const [levelIds,setLevelIds]=useState<string[]>([]),[subjectIds,setSubjectIds]=useState<string[]>([]),[bio,setBio]=useState('');
 const [contentAgreement,setContentAgreement]=useState(false),[childSafetyAgreement,setChildSafetyAgreement]=useState(false),[profileComplete,setProfileComplete]=useState(false);
 const [title,setTitle]=useState(''),[liveLevelId,setLiveLevelId]=useState(''),[subjectId,setSubjectId]=useState(''),[streamUrl,setStreamUrl]=useState(''),[startsAt,setStartsAt]=useState('');
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 useEffect(()=>onAuthStateChanged(auth,async u=>{setUser(u);if(!u){setVerified(false);return;}try{const token=await getIdTokenResult(u,true);setVerified(token.claims.teacherVerified===true);}catch{setVerified(false);}}),[]);
 useEffect(()=>{if(!user||!verified||!firebaseConfigured)return;getDoc(doc(db,'teacherProfiles',user.uid)).then(s=>{if(!s.exists()){setProfileComplete(false);return;}const complete=s.get('profileComplete')===true&&s.get('published')===true;setProfileComplete(complete);const existingBio=s.get('bio');if(typeof existingBio==='string')setBio(existingBio);const existingLevels=s.get('levelIds');if(Array.isArray(existingLevels))setLevelIds(existingLevels.filter((x):x is string=>typeof x==='string'));const existingSubjects=s.get('subjectIds');if(Array.isArray(existingSubjects))setSubjectIds(existingSubjects.filter((x):x is string=>typeof x==='string'));}).catch(()=>setProfileComplete(false));},[user,verified]);
 useEffect(()=>{if(!firebaseConfigured)return;getDocs(query(collection(db,'curriculumNodes'),where('status','==','published'),where('needsReview','==',false),where('type','in',['level','track','subject','unit']))).then(s=>{const rows=s.docs.map(d=>({id:d.id,type:d.get('type'),nameAr:String(d.get('nameAr')||'')}));setLevels(rows.filter(x=>x.type==='level'));setSubjects(rows.filter(x=>x.type==='subject'));}).catch(()=>setError('تعذر تحميل فهرس الأكاديمية.'));},[]);
 async function saveProfile(e:React.FormEvent){
  e.preventDefault();
  if(!user)return;
  if(!contentAgreement||!childSafetyAgreement){setError('يجب الموافقة على اتفاقية حقوق المحتوى وحماية القاصرين أولاً.');return;}
  if(bio.trim().length<30||bio.trim().length>1200){
   setError('يجب أن تتراوح النبذة بين 30 و1200 حرف.');return;
  }
  if(levelIds.length===0||subjectIds.length===0){setError('اختر مستوىً واحداً ومادةً واحدةً على الأقل.');return;}
  setBusy(true);setError('');setNotice('');
  try{
   const result=await postAuthenticated<{profileComplete:boolean}>(user,'/api/v1/teachers/profile',{
    bio:bio.trim(),
    levelIds,
    subjectIds,
    contentAgreement,
    childSafetyAgreement,
   });
   if(result.profileComplete!==true)throw new Error('لم يؤكد الخادم اكتمال ملف الأستاذ.');
   setProfileComplete(true);
   setNotice('تم حفظ ونشر صفحة الأستاذ بنجاح.');
  }catch(reason){
   setError(reason instanceof Error?reason.message:'تعذر حفظ صفحة الأستاذ.');
  }finally{setBusy(false);}
 }
 async function schedule(e:React.FormEvent){
  e.preventDefault();
  if(!user)return;
  const parsedTime = startsAt ? Date.parse(startsAt) : NaN;
  if(!Number.isFinite(parsedTime)){setError('اختر موعداً صالحاً للحصة المباشرة.');return;}
  setBusy(true);setError('');setNotice('');
  try{
   await postAuthenticated<{id:string}>(user,'/api/v1/academy/live-sessions',{
    title:title.trim(),
    levelId:liveLevelId,
    subjectId,
    streamUrl:streamUrl.trim(),
    startsAtMillis:parsedTime,
   });
   setTitle('');setStreamUrl('');setStartsAt('');
   setNotice('تمت جدولة الحصة المباشرة بنجاح باستخدام الرابط الخارجي المجاني.');
  }catch(reason){
   setError(reason instanceof Error?reason.message:'تعذر جدولة الحصة المباشرة.');
  }finally{setBusy(false);}
 }
 if(!firebaseConfigured)return <main dir="rtl" className="mx-auto max-w-3xl p-6 text-amber-200">إعداد Firebase غير مكتمل.</main>;
 if(!user)return <main dir="rtl" className="mx-auto max-w-3xl p-6 text-slate-300">سجّل الدخول للوصول إلى استوديو الأستاذ.</main>;
 if(!verified)return <main dir="rtl" className="mx-auto max-w-3xl p-6"><h1 className="text-2xl font-black">استوديو الأستاذ</h1><p className="mt-3 text-slate-400">حسابك غير موثّق كأستاذ. قدّم طلب التوثيق أولاً.</p><a href="/teacher/apply" className="mt-4 inline-block rounded-xl bg-violet-600 px-4 py-2 font-bold">طلب توثيق</a></main>;
 return <main dir="rtl" className="mx-auto min-h-screen max-w-3xl space-y-5 p-5 text-slate-100">
 <header className="rounded-3xl border border-violet-400/20 bg-gradient-to-br from-violet-500/10 to-slate-950 p-6"><p className="text-xs font-bold text-violet-300">IMI ACADEMY · TEACHER STUDIO</p><h1 className="mt-2 text-2xl font-black">استوديو الأستاذ</h1><p className="mt-2 text-sm text-slate-400">أكمل صفحتك العامة والاتفاقيات لنشر ملف الأستاذ، ثم أنشئ الدروس وجدول الحصص المباشرة عبر روابط مجانية خارجية (مثل Jitsi Meet) دون أي رسوم.</p></header>
 <form onSubmit={saveProfile} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/50 p-5"><h2 className="font-bold">صفحتك العامة</h2><p className="rounded-xl border border-white/10 bg-white/[.02] p-3 text-xs leading-6 text-slate-400">رفع صورة الأستاذ المباشر غير متاح على خطة Spark المجانية دون مزود تخزين خارجي.</p><label className="block space-y-2 text-sm">نبذة عنك<textarea required minLength={30} maxLength={1200} value={bio} onChange={e=>setBio(e.target.value)} className="min-h-28 w-full rounded-xl bg-slate-900 p-3"/></label><label className="block space-y-2 text-sm">المستويات<select multiple value={levelIds} onChange={e=>setLevelIds(Array.from(e.target.selectedOptions,o=>o.value))} className="min-h-28 w-full rounded-xl bg-slate-900 p-3">{levels.map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select></label><label className="block space-y-2 text-sm">المواد<select multiple value={subjectIds} onChange={e=>setSubjectIds(Array.from(e.target.selectedOptions,o=>o.value))} className="min-h-28 w-full rounded-xl bg-slate-900 p-3">{subjects.map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select></label><label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={contentAgreement} onChange={e=>setContentAgreement(e.target.checked)}/><span>أؤكد أن المحتوى الذي أنشره أملك حقوقه أو أملك إذناً صالحاً لاستخدامه. <small className="block text-xs text-slate-500">الإصدار: content-rights-2026-11-19-v1</small></span></label><label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={childSafetyAgreement} onChange={e=>setChildSafetyAgreement(e.target.checked)}/><span>أوافق على قواعد حماية القاصرين وعدم طلب بيانات اتصال خاصة أو مراسلتهم خارج قنوات الأكاديمية. <small className="block text-xs text-slate-500">الإصدار: child-safety-2026-11-19-v1</small></span></label><button disabled={busy} className="rounded-xl bg-violet-600 px-4 py-3 font-bold disabled:opacity-50">{busy?'جارٍ الحفظ…':'حفظ ونشر صفحة الأستاذ'}</button></form>
 {profileComplete&&<TeacherContentPanel user={user} />}
 {profileComplete&&<form onSubmit={schedule} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/50 p-5"><div className="flex items-center gap-2"><h2 className="font-bold">جدولة حصة مباشرة (مجانية برابط خارجي)</h2><span className="rounded-full border border-emerald-400/40 bg-emerald-400/10 px-2 py-1 text-xs font-bold text-emerald-200">متاح عبر HTTPS</span></div><label className="block space-y-2 text-sm">عنوان اللقاء<input required minLength={3} maxLength={120} value={title} onChange={e=>setTitle(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label><label className="block space-y-2 text-sm">المستوى<select required value={liveLevelId} onChange={e=>setLiveLevelId(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر المستوى</option>{levels.filter(x=>levelIds.includes(x.id)).map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select></label><label className="block space-y-2 text-sm">المادة<select required value={subjectId} onChange={e=>setSubjectId(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر المادة</option>{subjects.filter(x=>subjectIds.includes(x.id)).map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select></label><label className="block space-y-2 text-sm">رابط البث/اللقاء الخارجي HTTPS (مثال: Jitsi Meet)<input required type="url" maxLength={500} value={streamUrl} onChange={e=>setStreamUrl(e.target.value)} placeholder="https://meet.jit.si/..." className="w-full rounded-xl bg-slate-900 p-3"/></label><label className="block space-y-2 text-sm">الموعد<input required type="datetime-local" value={startsAt} onChange={e=>setStartsAt(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label><button disabled={busy} className="rounded-xl bg-violet-600 px-4 py-3 font-bold text-white disabled:opacity-50">{busy?'جارٍ الجدولة…':'جدولة الحصة المباشرة'}</button><p className="text-xs text-slate-400">يتحقق الخادم من صحة الرابط (HTTPS فقط وغير YouTube) ويسجّل الحصة فعلياً في Firestore دون إنشاء غرف مدفوعة أو وهمية.</p></form>}
 {error&&<p role="alert" className="text-sm text-red-300">{error}</p>}{notice&&<p role="status" className="text-sm text-emerald-300">{notice}</p>}
 </main>;
}
