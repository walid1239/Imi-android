'use client';
import {useEffect,useState} from 'react';
import type {User} from 'firebase/auth';
import {getCountries,getCountryCallingCode,type CountryCode} from 'libphonenumber-js/max';
import {postAuthenticated} from '@/lib/api';
import {internationalNumber} from '@/lib/phone';

const names=new Intl.DisplayNames(['ar'],{type:'region'});
const countries=getCountries().map(id=>({id,label:names.of(id)||id,dial:getCountryCallingCode(id)}))
  .sort((a,b)=>a.label.localeCompare(b.label,'ar'));
const path='/api/v1/contacts/phone';
type Info={locked:boolean;visible:boolean;verified:boolean;enabled:boolean;last:string;country:string;reference?:string};
type Profile={uid:string;displayName:string};
const field='block rounded-xl bg-slate-900 border border-white/10 px-3 py-3 w-full min-w-0';
const button='rounded-xl bg-blue-600 px-4 py-3 font-bold disabled:opacity-50';

export default function PhoneDirectory({user,friendIds,add,busy,isAdmin}:{
  isAdmin:boolean;user:User;friendIds:Set<string>;add:(id:string)=>void;busy:boolean
}){
  const [repeat,setRepeat]=useState('');
  const [manage,setManage]=useState(false);
  const [country,setCountry]=useState<CountryCode>('MA');
  const [phone,setPhone]=useState('');
  const [info,setInfo]=useState<Info>();
  const [consent,setConsent]=useState(false);
  const [review,setReview]=useState(false);
  const [code,setCode]=useState('');
  const [pending,setPending]=useState(false);
  const [result,setResult]=useState<Profile>();
  const [message,setMessage]=useState('');
  const number=internationalNumber(phone,country);

  useEffect(()=>{
    if(!manage)return;
    let active=true;
    postAuthenticated<Info>(user,path,{action:'status'}).then(data=>{if(active)setInfo(data)})
      .catch(()=>{if(active)setMessage('تعذّر تحميل حالة الرقم.')});
    return ()=>{active=false};
  },[manage,user]);

  function clear(){
    setMessage('');setResult(undefined);setCode('');setConsent(false);setRepeat('');
  }
  async function run(action:'search'|'request'|'approve'|'visibility'){
    if(pending)return;
    if(action!=='visibility'&&!number){setMessage('تحقق من رقم الهاتف والدولة المختارة.');return;}
    if(action==='request'&&internationalNumber(repeat,country)!==number){
      setMessage('الرقمان غير متطابقين. أعد كتابة الرقم للتأكيد.');return;
    }
    setPending(true);setMessage('');setResult(undefined);
    try{
      const data=await postAuthenticated<{matches?:Profile[];verified?:boolean;reference?:string;visible?:boolean}>(
        user,path,action==='visibility'?{action,visible:!info?.visible}:{action,phone:number,country,consent,reference:code,checked:consent});
      if(action==='search'){
        setResult(data.matches?.[0]);
        if(!data.matches?.length)setMessage('لا يوجد حساب متاح للبحث بهذا الرقم.');
      }else if(data.reference){
        setInfo(prev=>prev&&{...prev,locked:true,last:number.slice(-2),country,reference:data.reference});
        clear();setPhone('');
        setMessage('تم تثبيت الرقم لحسابك. لن يظهر في البحث حتى اعتماده.');
      }else if(typeof data.visible==='boolean'){
        const visible=data.visible;
        setInfo(prev=>prev&&{...prev,visible});
        setMessage(visible?'يمكن العثور عليك برقمك.':'تم إخفاؤك من البحث. يبقى الرقم مرتبطاً بحسابك.');
      }else if(data.verified){
        clear();setPhone('');
        setMessage('اعتُمد الرقم بعد المراجعة اليدوية.');
      }
    }catch(e){setMessage(e instanceof Error?e.message:'تعذّر تنفيذ الطلب.');}
    finally{setPending(false);}
  }
  return <section className="space-y-3 rounded-2xl border border-white/10 bg-slate-950/60 p-4 text-sm">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h3 className="font-bold">{review?'مراجعة طلب ربط':manage?'تأكيد رقمي':'البحث برقم الهاتف'}</h3>
      <button disabled={pending} className="text-blue-300" onClick={()=>{clear();setPhone('');setInfo(undefined);setReview(false);setManage(!manage)}}>
        {manage?'رجوع للبحث':'تأكيد رقمي وإدارة الظهور'}
      </button>
    </div>
    {manage&&isAdmin&&<button className="text-blue-300" disabled={pending} onClick={()=>{clear();setPhone('');setReview(!review)}}>{review?'إدارة رقمي':'مراجعة طلب مستخدم'}</button>}
    {manage&&!review&&<p className="break-words">البريد المسجّل <bdi>{user.email}</bdi></p>}
    {manage&&!review&&info?.locked&&!info.verified&&<p>تم تثبيت الرقم {info.last&&<>المنتهي بـ {info.last}</>} لهذا الحساب. {info.reference?'':'جدّد طلب المراجعة بإدخال الرقم نفسه.'}</p>}
    {manage&&!review&&info?.reference&&<div className="space-y-2">
      <p>بانتظار مراجعة المشرف. اعرض المرجع عليه خلال 24 ساعة مع إثبات تحكمك بالرقم، مثل صفحة الخط في تطبيق شركة الاتصالات. المرجع وحده لا يثبت الملكية.</p>
      <code dir="ltr" className="block break-all text-blue-200">{info.reference}</code>
    </div>}
    {manage&&!review&&info?.verified&&<div className="flex flex-wrap justify-between gap-2">
      <span>رقم مؤكد في {names.of(info.country)} ينتهي بـ {info.last}</span>
      <button disabled={pending} className="text-blue-300" onClick={()=>run('visibility')}>{info.visible?'إخفائي من البحث بالرقم':'إظهاري في البحث بالرقم'}</button>
    </div>}
    {manage&&info&&!info.enabled&&<p>يلزم إعداد مفتاح دليل الهاتف على الخادم.</p>}
    {(!manage||review||(info&&!info.verified&&!info.reference))&&<form className="space-y-3" onSubmit={e=>{e.preventDefault();void run(!manage?'search':review?'approve':'request')}}>
      <div className="grid gap-2 sm:grid-cols-2">
        <label>الدولة<select className={field} value={country} disabled={pending} onChange={e=>{clear();setCountry(e.target.value as CountryCode)}}>
          {countries.map(c=><option key={c.id} value={c.id}>{c.label} (‎+{c.dial}‎)</option>)}
        </select></label>
        <label>رقم الهاتف<input className={field} dir="ltr" type="tel" autoComplete={manage?'tel':'off'} maxLength={36} required
          placeholder="رقم محلي أو دولي" disabled={pending} value={phone} onChange={e=>{clear();setPhone(e.target.value)}}/></label>
      </div>
      {number&&<p className="text-slate-300">الرقم الدولي <bdi dir="ltr">{number}</bdi></p>}
      {review&&<label>مرجع المستخدم<input className={field} dir="ltr" required minLength={20} maxLength={20} value={code} onChange={e=>{setConsent(false);setCode(e.target.value.trim().toUpperCase())}}/></label>}
      {manage&&!review&&<label className="block">أعد إدخال رقم الهاتف للتأكيد<input className={field} dir="ltr" type="tel" required autoComplete="off" maxLength={36} value={repeat} disabled={pending} onChange={e=>{setRepeat(e.target.value);setConsent(false)}}/></label>}
      {manage&&<label className="block leading-7"><input type="checkbox" required checked={consent} disabled={pending}
        onChange={e=>setConsent(e.target.checked)}/> {review?'تحققت بشكل مستقل من تحكم صاحب الطلب بالرقم المعروض. لم أعتمد على المرجع وحده.':'راجعت الرقم والبريد. أفهم أنني لن أتمكن من تغيير الرقم بعد إرسال الطلب. أوافق على الظهور في البحث بعد اعتماد المشرف ويمكنني إخفاء ظهوري لاحقاً.'}</label>}
      <button className={button} disabled={pending||(manage&&!info?.enabled)}>{pending?'يرجى الانتظار…':!manage?'بحث بالرقم':review?'اعتماد بعد التحقق':info?.locked?'تجديد المراجعة للرقم نفسه':'تثبيت الرقم وطلب المراجعة'}</button>
    </form>}
    {message&&<p aria-live="polite">{message}</p>}
    {result&&<div className="flex items-center justify-between gap-2"><b>{result.displayName}</b>
      {friendIds.has(result.uid)?<span>صديق</span>:<button disabled={busy} className={button} onClick={()=>add(result.uid)}>إرسال طلب صداقة</button>}
    </div>}
  </section>;
}
