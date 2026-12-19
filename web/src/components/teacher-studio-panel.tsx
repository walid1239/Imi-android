'use client';
import {useEffect,useState} from 'react';
import {type User} from 'firebase/auth';
import {collection,doc,getDoc,getDocs,query,where} from 'firebase/firestore';
import {observePasswordSession} from '@/lib/firebase/password-session';
import {postAuthenticated} from '@/lib/api';
import {db,firebaseConfigured} from '@/lib/firebase/client';
import LiveSessions from './live-sessions';
import TeacherContentPanel from '@/components/teacher-content-panel';
type N={id:string;nameAr:string;levelId:string};
export default function TeacherStudioPanel(){
 const [user,setUser]=useState<User|null>(null),[verified,setVerified]=useState(false),[levels,setLevels]=useState<N[]>([]),[subjects,setSubjects]=useState<N[]>([]);
 const [levelIds,setLevelIds]=useState<string[]>([]),[subjectIds,setSubjectIds]=useState<string[]>([]),[streamUrl,setStreamUrl]=useState(''),[bio,setBio]=useState('');
 const [contentAgreement,setContentAgreement]=useState(false),[childSafetyAgreement,setChildSafetyAgreement]=useState(false),[profileComplete,setProfileComplete]=useState(false);
 const [title,setTitle]=useState(''),[subjectId,setSubjectId]=useState(''),[startsAt,setStartsAt]=useState('');
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 useEffect(()=>observePasswordSession(session=>{
  setUser(session?.user??null);setVerified(session?.teacher??false);setProfileComplete(false);
  setBio('');setLevelIds([]);setSubjectIds([]);setSubjectId('');setTitle('');setStreamUrl('');setStartsAt('');setContentAgreement(false);setChildSafetyAgreement(false);
 },()=>{setUser(null);setVerified(false);setError('تعذر التحقق من الجلسة.');}),[]);
 useEffect(()=>{
  if(!user||!verified||!firebaseConfigured)return;
  let active=true;
  getDoc(doc(db,'teacherProfiles',user.uid)).then(s=>{
   if(!active||!s.exists())return;
   setProfileComplete(s.get('profileComplete')===true&&s.get('published')===true);
   setBio(s.get('bio')||'');setLevelIds(s.get('levelIds')||[]);setSubjectIds(s.get('subjectIds')||[]);
  }).catch(()=>{if(active)setError('تعذّر تحميل ملف الأستاذ.');});
  return ()=>{active=false};
 },[user,verified]);
 useEffect(()=>{if(!firebaseConfigured)return;getDocs(query(collection(db,'curriculumNodes'),where('status','==','published'),where('needsReview','==',false),where('type','in',['level','track','subject','unit']))).then(s=>{const parents=new Map(s.docs.map(d=>[d.id,d.get('parentId')]));
 const rows=s.docs.map(d=>({id:d.id,levelId:parents.get(d.get('parentId'))||d.get('parentId')||'',type:d.get('type'),nameAr:String(d.get('nameAr')||'')}));setLevels(rows.filter(x=>x.type==='level'));setSubjects(rows.filter(x=>x.type==='subject'));}).catch(()=>setError('تعذر تحميل فهرس الأكاديمية.'));},[]);
 async function saveProfile(e:React.FormEvent){
  e.preventDefault();
  if(!user||!verified||busy)return;

  setBusy(true);setNotice('');setError('');
  try{
    await postAuthenticated(user,'/api/v1/teachers/profile',{bio,levelIds,subjectIds,contentAgreement,childSafetyAgreement});
    setProfileComplete(true);setNotice('تم حفظ صفحة الأستاذ ونشرها.');
  }catch(reason){setError(reason instanceof Error?reason.message:'تعذّر حفظ الملف.');}
  finally{setBusy(false);}
 }
 async function schedule(e:React.FormEvent){
  e.preventDefault();
  if(!user||!verified||!profileComplete||busy)return;
  const levelId=subjects.find(x=>x.id===subjectId)?.levelId;
  const startsAtMillis=new Date(startsAt).getTime();
  setError('');setNotice('');
  if(!levelId||!levelIds.includes(levelId)||!subjectIds.includes(subjectId)){
    setError('اختر مادة ضمن مستوياتك المحفوظة.');return;
  }
  if(!Number.isFinite(startsAtMillis)||startsAtMillis<=Date.now()){
    setError('حدد موعداً في المستقبل.');return;
  }
  setBusy(true);
  try{
    await postAuthenticated(user,'/api/v1/academy/live-sessions',{title,levelId,subjectId,streamUrl,startsAtMillis});
    setNotice('حُفظ الموعد وظهر في صفحة المادة.');setTitle('');setStreamUrl('');setStartsAt('');
  }catch(reason){setError(reason instanceof Error?reason.message:'تعذّرت جدولة الحصة.');}
  finally{setBusy(false);}
 }
 if(!firebaseConfigured)return <main dir="rtl" className="mx-auto max-w-3xl p-6 text-amber-200">إعداد Firebase غير مكتمل.</main>;
 if(!user)return <main dir="rtl" className="mx-auto max-w-3xl p-6 text-slate-300">سجّل الدخول للوصول إلى استوديو الأستاذ.</main>;
 if(!verified)return <main dir="rtl" className="mx-auto max-w-3xl p-6"><h1 className="text-2xl font-black">استوديو الأستاذ</h1><p className="mt-3 text-slate-400">حسابك غير موثّق كأستاذ. قدّم طلب التوثيق أولاً.</p><a href="/teacher/apply" className="mt-4 inline-block rounded-xl bg-violet-600 px-4 py-2 font-bold">طلب توثيق</a></main>;
 return <main dir="rtl" className="mx-auto min-h-screen max-w-3xl space-y-5 p-5 text-slate-100">
 <header className="rounded-3xl border border-violet-400/20 bg-gradient-to-br from-violet-500/10 to-slate-950 p-6"><p className="text-xs font-bold text-violet-300">IMI ACADEMY · TEACHER STUDIO</p><h1 className="mt-2 text-2xl font-black">استوديو الأستاذ</h1><p className="mt-2 text-sm text-slate-400">أكمل صفحة الأستاذ أولاً، ثم أضف موعد الحصة ورابط البث الخارجي.</p></header>
 <form onSubmit={saveProfile} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/50 p-5"><h2 className="font-bold">صفحتك العامة</h2><label className="block space-y-2 text-sm">نبذة عنك<textarea required minLength={30} maxLength={1200} value={bio} onChange={e=>setBio(e.target.value)} className="min-h-28 w-full rounded-xl bg-slate-900 p-3"/></label><label className="block space-y-2 text-sm">المستويات<select multiple value={levelIds} onChange={e=>setLevelIds(Array.from(e.target.selectedOptions,o=>o.value))} className="min-h-28 w-full rounded-xl bg-slate-900 p-3">{levels.map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select></label><label className="block space-y-2 text-sm">المواد<select multiple value={subjectIds} onChange={e=>setSubjectIds(Array.from(e.target.selectedOptions,o=>o.value))} className="min-h-28 w-full rounded-xl bg-slate-900 p-3">{subjects.map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select></label><label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={contentAgreement} onChange={e=>setContentAgreement(e.target.checked)}/><span>أؤكد أن المحتوى الذي أنشره أملك حقوقه أو أملك إذناً صالحاً لاستخدامه. <small className="block text-xs text-slate-500">الإصدار: content-rights-2026-11-19-v1</small></span></label><label className="flex items-start gap-2 text-sm"><input type="checkbox" checked={childSafetyAgreement} onChange={e=>setChildSafetyAgreement(e.target.checked)}/><span>أوافق على قواعد حماية القاصرين وعدم طلب بيانات اتصال خاصة أو مراسلتهم خارج قنوات الأكاديمية. <small className="block text-xs text-slate-500">الإصدار: child-safety-2026-11-19-v1</small></span></label><button disabled={busy} className="rounded-xl bg-violet-600 px-4 py-3 font-bold disabled:opacity-50">{busy?'جارٍ الحفظ…':'حفظ ونشر صفحة الأستاذ'}</button></form>
 <LiveSessions key={user.uid} user={user}/>
 {profileComplete&&<TeacherContentPanel user={user}/>}
 <form onSubmit={schedule} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/50 p-5"><div className="flex items-center gap-2"><h2 className="font-bold">جدولة جلسة مباشرة</h2></div><label className="block space-y-2 text-sm">عنوان اللقاء<input required minLength={4} maxLength={120} value={title} onChange={e=>setTitle(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label><label className="block space-y-2 text-sm">المادة<select required value={subjectId} onChange={e=>setSubjectId(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"><option value="">اختر المادة</option>{subjects.filter(x=>subjectIds.includes(x.id)&&levelIds.includes(x.levelId)).map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select></label><label className="block space-y-2 text-sm">رابط البث الخارجي<input required type="url" dir="ltr" placeholder="https://" maxLength={500} value={streamUrl} onChange={e=>setStreamUrl(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label><label className="block space-y-2 text-sm">الموعد بتوقيت جهازك<input required type="datetime-local" value={startsAt} onChange={e=>setStartsAt(e.target.value)} className="w-full rounded-xl bg-slate-900 p-3"/></label><button disabled={busy||!profileComplete} className="rounded-xl border border-blue-400/30 px-4 py-3 font-bold text-blue-200 disabled:opacity-40">حفظ موعد الحصة</button><p className="text-xs text-amber-200">استخدم رابط HTTPS مخصصاً للمشاهدة على منصة خارجية غير يوتيوب. يستطيع المسجلون قراءة الرابط. ابدأ البث على منصتك ثم أعلن بدايته هنا.</p></form>
 {error&&<p role="alert" className="text-sm text-red-300">{error}</p>}{notice&&<p role="status" className="text-sm text-emerald-300">{notice}</p>}
 </main>;
}
