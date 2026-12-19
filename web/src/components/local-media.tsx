'use client';
import {useEffect,useRef,useState,type VideoHTMLAttributes} from 'react';
import type {User} from 'firebase/auth';

export async function uploadMedia(user:User,file:File,chat='',caption='',progress?:(n:number)=>void){
  if(!file.size||file.size>25*1024*1024)throw Error('الحد الأقصى للملف 25 ميغابايت.');
  const token=await user.getIdToken();
  const query=new URLSearchParams(chat?{chat}:{kind:'reel'});
  return new Promise<string>((resolve,reject)=>{
    const request=new XMLHttpRequest();
    request.open('POST','/api/v1/media?'+query);
    request.setRequestHeader('Authorization','Bearer '+token);
    request.setRequestHeader('Content-Type',file.type);
    request.setRequestHeader('X-IMI-Caption',encodeURIComponent(caption));
    request.responseType='json';
    request.upload.onprogress=e=>{if(e.lengthComputable)progress?.(Math.min(99,Math.round(100*e.loaded/e.total)));};
    request.onload=()=>request.status===200&&request.response?.id?resolve(request.response.id):
      reject(Error(request.response?.error||'تعذر رفع الملف.'));
    request.timeout=180000;
    request.onerror=request.ontimeout=request.onabort=()=>reject(Error('تعذر تأكيد الرفع. تحقق من الاتصال وآخر المنشورات.'));
    request.send(file);
  });
}

export function LocalMedia({user,id,chat='',photo=false,manual=false,...props}:VideoHTMLAttributes<HTMLVideoElement>&{user:User;id:string;chat?:string;photo?:boolean;manual?:boolean}){
  const box=useRef<HTMLDivElement>(null);
  const [requested,setRequested]=useState(false);
  const [url,setUrl]=useState('');
  const [error,setError]=useState(false);
  const [attempt,retry]=useState(0);
  useEffect(()=>{
    if(manual&&!requested)return;
    const controller=new AbortController();
    let objectUrl='';
    let started=false;
    setUrl('');setError(false);
    const observer=new IntersectionObserver(async ([entry])=>{
      if(!entry.isIntersecting && started && !photo){
        observer.disconnect();
        controller.abort();
        setRequested(false);
        setUrl('');
        retry(n=>n+1);
        return;
      }
      if(!entry.isIntersecting||started)return;
      started=true;
      try{
        const token=await user.getIdToken();
        const response=await fetch('/api/v1/media?'+new URLSearchParams({id,chat}),{
          headers:{Authorization:'Bearer '+token},signal:controller.signal,cache:'no-store'
        });
        if(!response.ok)throw Error();
        const blob=await response.blob();
        if(controller.signal.aborted)return;
        objectUrl=URL.createObjectURL(blob);
        setUrl(objectUrl);
      }catch{if(!controller.signal.aborted)setError(true);}
    },{rootMargin:'100px'});
    if(box.current)observer.observe(box.current);
    return ()=>{controller.abort();observer.disconnect();if(objectUrl)URL.revokeObjectURL(objectUrl);};
  },[user,id,chat,attempt,manual,requested,photo]);
  return <div ref={box} className="min-h-16 min-w-32">
    {manual&&!requested?<button type="button" className="w-full rounded-xl bg-slate-900 p-8 text-white" onClick={()=>setRequested(true)}>تحميل الفيديو للمشاهدة</button>:error?<button type="button" onClick={()=>retry(n=>n+1)}>تعذّر العرض. إعادة المحاولة</button>:
      photo?(url?<img src={url} alt="صورة مرفقة" className="max-h-72 rounded-xl object-contain" onError={()=>setError(true)}/>:<span>تحميل الصورة…</span>):
      <video {...props} src={url||undefined} onError={()=>{if(url)setError(true);}}/>}
  </div>;
}
