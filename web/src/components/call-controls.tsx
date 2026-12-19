'use client';

import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import type { User } from 'firebase/auth';
import {
  addDoc, collection, doc, getDoc, limit, onSnapshot, orderBy, query, updateDoc, where,
  type DocumentData,
} from 'firebase/firestore';
import { db } from '@/lib/firebase/client';
import { postAuthenticated } from '@/lib/api';

type Kind = 'audio' | 'video';
type Stage = 'incoming' | 'permission' | 'ringing' | 'connecting' | 'connected';
type Call = { id:string; uid:string; name:string; kind:Kind; incoming:boolean; stage:Stage;
  stream?:MediaStream; remote?:MediaStream; peer?:RTCPeerConnection; timer?:ReturnType<typeof setTimeout>;
  stops:Array<() => void>; muted?:boolean; hidden?:boolean; expires:number };
type Decision = 'accepted' | 'declined' | 'ended';
const Dial = createContext<(uid:string,kind:Kind)=>void>(()=>{});
const labels:Record<Stage,string> = {
  incoming:'مكالمة واردة', permission:'بانتظار إذن الجهاز…', ringing:'جارٍ الاتصال…',
  connecting:'جارٍ الربط…', connected:'المكالمة متصلة',
};

function response(user:User, callId:string, decision:Decision) {
  return postAuthenticated(user,'/api/v1/calls/respond',{callId,decision});
}
function dispose(c:Call) {
  clearTimeout(c.timer);
  c.stops.splice(0).forEach(stop=>stop());
  c.peer?.close();
  c.stream?.getTracks().forEach(t=>t.stop());
  c.remote?.getTracks().forEach(t=>t.stop());
}

function Stream({stream,local=false}:{stream?:MediaStream;local?:boolean}) {
  const element=useRef<HTMLVideoElement>(null);
  const [blocked,setBlocked]=useState(false);
  useEffect(()=>{
    const el=element.current;
    if (!el || !stream) return;
    el.srcObject=stream;
    void el.play().catch(()=>setBlocked(true));
    return ()=>{el.srcObject=null};
  },[stream]);
  return <>
    <video ref={element} playsInline autoPlay muted={local} onPlaying={()=>setBlocked(false)}
      className={local?'absolute bottom-3 left-3 w-1/4 rounded-xl':'max-h-[50dvh] w-full rounded-xl'}
      aria-label={local?'الفيديو المحلي':'الطرف الآخر'}/>
    {!local && blocked && <button onClick={()=>void element.current?.play().catch(()=>setBlocked(true))}>تشغيل صوت المكالمة</button>}
  </>;
}

// Keep the media connection alive while changing tabs. No microphone or camera
// capture takes place before dialing or explicitly accepting an invitation.
export function CallProvider({user,children}:{user:User;children:ReactNode}) {
  const current=useRef<Call|null>(null);
  const [view,setView]=useState<Call|null>(null);
  const [notice,setNotice]=useState('');
  function refresh(c:Call) { if (current.current===c) setView({...c}); }
  function finish(c:Call, message='',decision?:Decision) {
    if(current.current!==c) return;
    current.current=null; dispose(c); setView(null); setNotice(message);
    if(decision && c.id) void response(user,c.id,decision).catch(()=>setNotice('انتهت المكالمة محلياً. تعذر تحديث الحالة على الخادم.'));
  }

  useEffect(()=>{
    const q=query(collection(db,'calls'),where('calleeUid','==',user.uid),
      where('status','==','ringing'),orderBy('createdAt','desc'),limit(3));
    const stop=onSnapshot(q,snapshot=>{
      const active=current.current;
      if(active){
        if(active.stage==='incoming'&&!snapshot.docs.some(d=>d.id===active.id)){
          current.current=null; dispose(active); setView(null);
        }
        return;
      }
      const d=snapshot.docs.find(item=>item.get('expiresAt')?.toMillis()>Date.now() && item.get('offer')?.sdp);
      if(!d) return;
      const c:Call={id:d.id,uid:d.get('callerUid'),name:'صديق في IMI',
        kind:d.get('kind')==='video'?'video':'audio',stage:'incoming',incoming:true,
        expires:d.get('expiresAt').toMillis(),stops:[]};
      current.current=c; setView({...c}); setNotice('');
      c.timer=setTimeout(()=>{
        if(current.current===c) { current.current=null;dispose(c);setView(null);setNotice('مكالمة فائتة'); }
      },Math.max(0,c.expires-Date.now()));
      void getDoc(doc(db,'publicProfiles',c.uid)).then(profile=>{
        if(current.current===c) { c.name=String(profile.get('displayName')||c.name);setView({...c}); }
      }).catch(()=>{});
    },()=>setNotice('تعذر استقبال المكالمات. تحقق من الاتصال وإعدادات الخدمة.'));
    function leave() {
      const c=current.current;
      if(c) {
        current.current=null;dispose(c);
        if(c.id && c.stage!=='incoming') void response(user,c.id,'ended').catch(()=>{});
      }
    }
    window.addEventListener('pagehide',leave);
    return ()=>{stop();window.removeEventListener('pagehide',leave);leave();};
  },[user]);

  async function connect(c:Call) {
    if (!navigator.mediaDevices?.getUserMedia || typeof RTCPeerConnection==='undefined') {
      finish(c,'يتطلب الاتصال متصفحاً يدعم WebRTC واتصال HTTPS أو localhost.',c.incoming?'declined':undefined);
      return;
    }
    c.stage='permission';refresh(c);
    const alive=()=>current.current===c;
    try {
      const stream=await navigator.mediaDevices.getUserMedia({audio:true,video:c.kind==='video'?{facingMode:'user'}:false});
      if(!alive()){stream.getTracks().forEach(t=>t.stop());return;}
      c.stream=stream;refresh(c);
      const config=await postAuthenticated<{iceServers:RTCIceServer[];turnAvailable:boolean}>(user,'/api/v1/calls/turn-credentials',{});
      if(!alive())return;
      const relay=process.env.NEXT_PUBLIC_ICE_TRANSPORT_POLICY==='relay';
      if(relay && !config.turnAvailable) throw new Error('يلزم ضبط خادم TURN لهذه الشبكة.');
      const pc=new RTCPeerConnection({iceServers:config.iceServers,iceTransportPolicy:relay?'relay':'all'});
      c.peer=pc;
      stream.getTracks().forEach(track=>pc.addTrack(track,stream));
      pc.ontrack=e=>{
        if(!alive()) return;
        c.remote=e.streams[0]||c.remote||new MediaStream();
        if(!c.remote.getTrackById(e.track.id))c.remote.addTrack(e.track);
        refresh(c);
      };
      pc.onconnectionstatechange=()=>{
        if(!alive()) return;
        if(pc.connectionState==='connected'){clearTimeout(c.timer);c.stage='connected';refresh(c);}
        if(pc.connectionState==='failed')finish(c,'تعذر ربط الطرفين. تحقق من الشبكة وخادم TURN.','ended');
      };
      if(c.incoming) {
        await response(user,c.id,'accepted');
        if(!alive())return;
        c.stage='connecting';
      } else {
        const created=await postAuthenticated<{callId:string;expiresAtMillis:number}>(user,'/api/v1/calls/create',{calleeUid:c.uid,kind:c.kind});
        if(!alive()){await response(user,created.callId,'ended');return;}
        c.id=created.callId;c.expires=created.expiresAtMillis;c.stage='ringing';
      }
      refresh(c);
      clearTimeout(c.timer);
      c.timer=setTimeout(()=>finish(c,'تعذر إكمال الاتصال في الوقت المحدد.','ended'), c.incoming?35000:Math.max(0,c.expires-Date.now()));
      const ref=doc(db,'calls',c.id);
      const mine=collection(ref,c.incoming?'calleeCandidates':'callerCandidates');
      const theirs=collection(ref,c.incoming?'callerCandidates':'calleeCandidates');
      const buffer:RTCIceCandidateInit[]=[];
      const failed=()=>finish(c,'انقطع الاتصال أو لم تعد المكالمة متاحة.','ended');
      pc.onicecandidate=({candidate})=>{
        if(!candidate?.candidate||!alive())return;
        const {candidate:line,sdpMid,sdpMLineIndex}=candidate;
        void addDoc(mine,{candidate:line,sdpMid:sdpMid??'',sdpMLineIndex:sdpMLineIndex??0}).catch(failed);
      };
      c.stops.push(onSnapshot(theirs,s=>{
        for (const change of s.docChanges()) {
          if(change.type!=='added'||!alive())continue;
          const candidate=change.doc.data() as RTCIceCandidateInit;
          if(pc.remoteDescription)void pc.addIceCandidate(candidate).catch(()=>{});
          else buffer.push(candidate);
        }
      },failed));
      if(!c.incoming) {
        const offer=await pc.createOffer();
        if(!alive())return;
        await pc.setLocalDescription(offer);
        await updateDoc(ref,{offer:{type:'offer',sdp:offer.sdp}});
      }
      if(!alive())return;
      let revision=-1;
      // Serialize Firebase updates so metadata changes cannot negotiate twice.
      let work=Promise.resolve();
      const negotiate=async (data:DocumentData)=>{
        if(!alive())return;
        if(!['accepted','ringing'].includes(data.status)){
          finish(c,data.status==='declined'?'رُفضت المكالمة':'انتهت المكالمة');return;
        }
        if(data.status!=='accepted')return;
        if(c.stage==='ringing'){
          c.stage='connecting';clearTimeout(c.timer);
          c.timer=setTimeout(()=>finish(c,'تعذر إنشاء الاتصال.','ended'),35000);refresh(c);
        }
        const desc=c.incoming?data.offer:data.answer;
        const next=c.incoming?data.offerRevision:data.answerRevision;
        if(!desc || next<=revision)return;
        revision=next;
        await pc.setRemoteDescription(desc);
        for(const candidate of buffer.splice(0)) await pc.addIceCandidate(candidate).catch(()=>{});
        if(c.incoming&&alive()){
          const answer=await pc.createAnswer();
          await pc.setLocalDescription(answer);
          if(alive())await updateDoc(ref,{answer:{type:'answer',sdp:answer.sdp},answerRevision:next});
        }
      };
      c.stops.push(onSnapshot(ref,s=>{
        work=work.then(()=>negotiate(s.data()??{})).catch(failed);
      },failed));
    } catch(error) {
      if(!alive())return;
      const message=error instanceof DOMException?'تحقّق من الكاميرا والميكروفون ومنح الإذن للمتصفح.'
        :error instanceof Error && /[\u0600-\u06ff]/.test(error.message)?error.message:'تعذّر بدء المكالمة. حاول مجدداً.';
      finish(c,message,c.stage==='permission'&&c.incoming?'declined':'ended');
    }
  }
  function dial(uid:string,kind:Kind) {
    if(!uid||current.current) return;
    const c:Call={uid,kind,id:'',name:'مكالمة صادرة',stage:'permission',incoming:false,stops:[],expires:0};
    current.current=c;setNotice('');void connect(c);
  }
  function toggle(video=false){
    const c=current.current;if(!c?.stream)return;
    const tracks=video?c.stream.getVideoTracks():c.stream.getAudioTracks();
    tracks.forEach(t=>{t.enabled=!t.enabled;});
    if(video)c.hidden=!tracks[0]?.enabled;else c.muted=!tracks[0]?.enabled;
    refresh(c);
  }
  return <Dial.Provider value={dial}>{children}
    {notice && <div role="status" className="fixed inset-x-4 bottom-24 z-50 mx-auto flex max-w-sm items-center justify-between gap-4 rounded-xl border border-blue-400 bg-slate-900 p-4 text-sm shadow-lg">
      {notice}<button onClick={()=>setNotice('')} aria-label="إغلاق">×</button></div>}
    {view && <div className="fixed inset-0 z-50 grid place-items-center bg-black/70 p-4">
      <section role="dialog" aria-modal="true" aria-label="مكالمة IMI" className="w-full max-w-md space-y-4 rounded-3xl bg-slate-900 p-5 text-center shadow-xl">
        <h2 className="text-xl font-bold">{view.name} · {view.kind==='video'?'فيديو':'صوت'}</h2>
        <p aria-live="polite">{labels[view.stage]}</p>
        <div className="relative">
          {view.remote && <Stream stream={view.remote}/>}
          {view.stream && view.kind==='video' && <Stream stream={view.stream} local/>}
        </div>
        <div className="flex flex-wrap justify-center gap-2">
          {view.stage==='incoming' && <button className="rounded-xl bg-emerald-600 px-5 py-3 text-white" onClick={()=>{const c=current.current;if(c?.stage==='incoming')void connect(c)}}>قبول المكالمة</button>}
          {view.stream && <button className="rounded-xl border p-3" onClick={()=>toggle()}>{view.muted?'تشغيل الميكروفون':'كتم الميكروفون'}</button>}
          {view.stream && view.kind==='video' && <button className="rounded-xl border p-3" onClick={()=>toggle(true)}>{view.hidden?'تشغيل الكاميرا':'إيقاف الكاميرا'}</button>}
          <button className="rounded-xl bg-red-600 px-5 py-3 text-white" onClick={()=>{const c=current.current;if(c)finish(c,'',c.stage==='incoming'?'declined':'ended')}}>{view.stage==='incoming'?'رفض المكالمة':'إنهاء المكالمة'}</button>
        </div>
      </section>
    </div>}
  </Dial.Provider>;
}

export default function CallControls({calleeUid}:{calleeUid?:string}) {
  const dial=useContext(Dial);
  if(!calleeUid)return null;
  return <section className="flex flex-wrap gap-2 border-b border-white/10 px-4 py-3" aria-label="المكالمات">
    <button className="rounded-xl bg-blue-600 px-4 py-2 text-sm font-bold text-white" onClick={()=>dial(calleeUid,'audio')}>مكالمة صوتية</button>
    <button className="rounded-xl border border-blue-400/50 px-4 py-2 text-sm font-bold text-blue-300" onClick={()=>dial(calleeUid,'video')}>مكالمة فيديو</button>
  </section>;
}
