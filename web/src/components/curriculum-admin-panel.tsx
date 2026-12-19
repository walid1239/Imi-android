'use client';
import {useEffect,useMemo,useRef,useState} from 'react';
import {collection,onSnapshot,query,serverTimestamp,updateDoc,writeBatch,doc,setDoc} from 'firebase/firestore';
import {postAuthenticated} from '@/lib/api';
import {auth,db} from '@/lib/firebase/client';
type N={id:string;parentId:string|null;type:'level'|'track'|'subject'|'unit';nameAr:string;nameFr:string;language:string;order:number;semester:string|null;officialSource:string|null;needsReview:boolean;status:'hidden'|'published';mergedInto?:string};
export default function CurriculumAdminPanel(){
 const [nodes,setNodes]=useState<N[]>([]),[id,setId]=useState(''),[parentId,setParentId]=useState(''),[type,setType]=useState<N['type']>('level'),[nameAr,setNameAr]=useState(''),[nameFr,setNameFr]=useState(''),[language,setLanguage]=useState('ar'),[order,setOrder]=useState('1'),[mergeTarget,setMergeTarget]=useState(''),[filter,setFilter]=useState(''),[limit,setLimit]=useState(120),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const input=useRef<HTMLInputElement>(null);
 useEffect(()=>{let unsub:(()=>void)|undefined;const timer=setTimeout(()=>{unsub=onSnapshot(query(collection(db,'curriculumNodes')),s=>setNodes(s.docs.map(d=>({id:d.id,parentId:d.get('parentId')??null,type:d.get('type'),nameAr:d.get('nameAr')||'',nameFr:d.get('nameFr')||'',language:d.get('language')||'unknown',order:d.get('order')||0,semester:d.get('semester')??null,officialSource:d.get('officialSource')??null,needsReview:d.get('needsReview')===true,status:d.get('status')||'hidden',mergedInto:d.get('mergedInto')})).sort((a,b)=>a.order-b.order)),e=>setError(e.message));},150);return ()=>{clearTimeout(timer);unsub?.();};},[]);
 const active=useMemo(()=>nodes.filter(n=>n.status==='published'),[nodes]);
 const filteredNodes=useMemo(()=>{const q=filter.trim().toLowerCase();const base=q?nodes.filter(n=>n.id.toLowerCase().includes(q)||n.nameAr.toLowerCase().includes(q)||n.nameFr.toLowerCase().includes(q)):nodes;const top=base.filter(n=>n.type!=='unit');const units=base.filter(n=>n.type==='unit');return [...top,...units];},[nodes,filter]);
 const visibleNodes=useMemo(()=>filteredNodes.slice(0,limit),[filteredNodes,limit]);
 async function add(e:React.FormEvent){e.preventDefault();setBusy(true);setError('');setNotice('');try{if(!/^[a-z0-9][a-z0-9_-]{1,100}$/.test(id)||nodes.some(n=>n.id===id))throw new Error('المعرّف غير صالح أو مستخدم.');if(parentId&&!nodes.some(n=>n.id===parentId))throw new Error('العقدة الأب غير موجودة.');await setDoc(doc(db,'curriculumNodes',id),{id,parentId:parentId||null,type,nameAr:nameAr.trim(),nameFr:nameFr.trim(),language,order:Number(order),semester:null,officialSource:null,needsReview:true,status:'hidden',createdAt:serverTimestamp(),updatedAt:serverTimestamp()});setNotice('أُضيفت العقدة مخفية وتنتظر اعتماد المشرف.');setId('');setNameAr('');setNameFr('');}catch(e){setError(e instanceof Error?e.message:'تعذر إضافة العقدة.');}finally{setBusy(false);}}
 async function publishScope(scopeId:string,dryRun:boolean){
  const token=await auth.currentUser?.getIdToken(true);
  if(!token)throw new Error('سجّل الدخول أولاً.');
  const res=await fetch('/api/v1/admin/curriculum/publish',{
   method:'POST',
   headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},
   body:JSON.stringify({scopeId,dryRun,confirmation:dryRun?undefined:'PUBLISH'}),
  });
  const json=await res.json() as {ok?:boolean;data?:{count:number;byType:Record<string,number>};error?:string};
  if(!res.ok||!json.ok||!json.data)throw new Error(json.error||'تعذر النشر.');
  return json.data;
 }
 async function previewPublish(node:N){
  setBusy(true);setError('');setNotice('');
  try{const result=await publishScope(node.id,true);const detail=Object.entries(result.byType).map(([key,value])=>key+': '+value).join('، ');setNotice('معاينة '+node.nameAr+': '+result.count+' عقدة ('+(detail||'لا توجد عقد جديدة')+'). لم يتم تعديل البيانات.');}
  catch(e){setError(e instanceof Error?e.message:'تعذرت معاينة النشر.');}
  finally{setBusy(false);}
 }
 async function publishLevel(node:N){
  if(!window.confirm('سيتم نشر الهيكل المخفي التابع للمستوى «'+node.nameAr+'». هل تريد المتابعة؟'))return;
  setBusy(true);setError('');setNotice('');
  try{const result=await publishScope(node.id,false);setNotice('نُشر هيكل '+node.nameAr+': '+result.count+' عقدة.');}
  catch(e){setError(e instanceof Error?e.message:'تعذر نشر الهيكل.');}
  finally{setBusy(false);}
 }
 async function review(node:N,approved:boolean){
  if(!auth.currentUser||busy)return;
  setBusy(true);setError('');setNotice('');
  try{
   await postAuthenticated(auth.currentUser,'/api/v1/admin/curriculum/review',{nodeId:node.id,approved});
   setNotice(approved?'اعتُمد العنصر ونُشر.':'العنصر مخفي عن المتعلمين.');
  }catch(e){setError(e instanceof Error?e.message:'تعذرت المراجعة.');}
  finally{setBusy(false);}
 }
 async function reorder(node:N,delta:number){try{await updateDoc(doc(db,'curriculumNodes',node.id),{order:Math.max(1,node.order+delta),updatedAt:serverTimestamp()});setNotice('تم تحديث الترتيب.');}catch(e){setError(e instanceof Error?e.message:'تعذر تغيير الترتيب.');}}
 async function hide(node:N){await review(node,false);}
 async function merge(node:N){setError('');setNotice('');const target=nodes.find(n=>n.id===mergeTarget);if(!target||target.id===node.id||target.type!==node.type){setError('اختر عقدة هدفاً مختلفة ومن النوع نفسه.');return;}const children=nodes.filter(n=>n.parentId===node.id);if(children.some(n=>nodes.some(other=>other.id===target.id&&other.parentId===n.id))){setError('تعذر الدمج بسبب احتمال إنشاء دورة في الشجرة.');return;}setBusy(true);try{const batch=writeBatch(db);children.forEach(child=>batch.update(doc(db,'curriculumNodes',child.id),{parentId:target.id,updatedAt:serverTimestamp()}));batch.update(doc(db,'curriculumNodes',node.id),{status:'hidden',mergedInto:target.id,updatedAt:serverTimestamp()});await batch.commit();setNotice('تم نقل الأبناء وإخفاء العقدة المدمجة.');}catch(e){setError(e instanceof Error?e.message:'تعذر دمج العقدتين.');}finally{setBusy(false);}}
 function exportJson(){const blob=new Blob([JSON.stringify({schemaVersion:1,nodes},null,2)],{type:'application/json'});const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download='imi-curriculum-export.json';a.click();URL.revokeObjectURL(url);}
 async function importJson(file:File){setBusy(true);setError('');setNotice('');try{const parsed=JSON.parse(await file.text()) as {nodes?:N[]};if(!Array.isArray(parsed.nodes)||parsed.nodes.length>1000)throw new Error('ملف JSON غير صالح أو كبير.');if(parsed.nodes.some(n=>nodes.some(existing=>existing.id===n.id)))throw new Error('الاستيراد يقبل عناصر جديدة فقط؛ لا يمكنه استبدال عنصر منشور أو معتمد.');const ids=new Set<string>();for(const n of parsed.nodes){if(!n||!/^[a-z0-9][a-z0-9_-]{1,100}$/.test(n.id)||ids.has(n.id)||!['level','track','subject','unit'].includes(n.type)||typeof n.nameAr!=='string'||!n.nameAr.trim()||!Number.isInteger(n.order)||typeof n.needsReview!=='boolean'||!['hidden','published'].includes(n.status))throw new Error('يوجد عنصر غير صالح أو معرّف مكرر.');ids.add(n.id);}for(const n of parsed.nodes)if(n.parentId&&!ids.has(n.parentId)&&!nodes.some(x=>x.id===n.parentId))throw new Error('يوجد parentId غير موجود.');for(let i=0;i<parsed.nodes.length;i+=200){const batch=writeBatch(db);for(const n of parsed.nodes.slice(i,i+200)){const ref=doc(db,'curriculumNodes',n.id);const payload={id:n.id,parentId:n.parentId??null,type:n.type,nameAr:n.nameAr,nameFr:n.nameFr||'',language:n.language||'unknown',order:n.order,semester:n.semester??null,officialSource:n.officialSource??null,needsReview:true,status:'hidden',createdAt:serverTimestamp(),updatedAt:serverTimestamp()};batch.set(ref,payload);}await batch.commit();}setNotice('تم استيراد '+parsed.nodes.length+' عقدة. راجع البيانات قبل إظهارها للمتعلمين.');}catch(e){setError(e instanceof Error?e.message:'تعذر استيراد الملف.');}finally{setBusy(false);if(input.current)input.current.value='';}}
 return <section dir="rtl" className="space-y-4 rounded-2xl border border-violet-400/20 bg-slate-950/50 p-4">
 <div className="flex flex-wrap items-center justify-between gap-2"><div><h3 className="font-bold">إدارة شجرة المنهاج</h3><p className="mt-1 text-xs text-slate-500">{nodes.length} عقدة · {active.length} منشورة</p></div><div className="flex gap-2"><button type="button" onClick={exportJson} className="rounded-lg border border-white/15 px-3 py-2 text-xs">تصدير JSON</button><button type="button" onClick={()=>input.current?.click()} className="rounded-lg border border-white/15 px-3 py-2 text-xs">استيراد JSON</button><input ref={input} hidden type="file" accept="application/json,.json" onChange={e=>{const file=e.target.files?.[0];if(file)void importJson(file);}}/></div></div>
 <form onSubmit={add} className="grid gap-3 sm:grid-cols-2">
 <input required placeholder="معرّف فريد مثل grade-1" value={id} onChange={e=>setId(e.target.value)} className="rounded-xl bg-slate-900 p-3 text-sm"/>
 <select value={type} onChange={e=>setType(e.target.value as N['type'])} className="rounded-xl bg-slate-900 p-3 text-sm"><option value="level">مستوى</option><option value="track">شعبة / مسلك</option><option value="subject">مادة</option><option value="unit">وحدة / محور</option></select>
 <input placeholder="المعرّف الأب (اتركه فارغاً للجذر)" value={parentId} onChange={e=>setParentId(e.target.value)} className="rounded-xl bg-slate-900 p-3 text-sm"/>
 <input required placeholder="الاسم بالعربية" value={nameAr} onChange={e=>setNameAr(e.target.value)} className="rounded-xl bg-slate-900 p-3 text-sm"/>
 <input placeholder="الاسم بالفرنسية" value={nameFr} onChange={e=>setNameFr(e.target.value)} className="rounded-xl bg-slate-900 p-3 text-sm"/>
 <select value={language} onChange={e=>setLanguage(e.target.value)} className="rounded-xl bg-slate-900 p-3 text-sm"><option value="ar">العربية</option><option value="fr">الفرنسية</option><option value="mixed">مختلط</option><option value="unknown">قيد التحديد</option></select>
 <input type="number" min="1" value={order} onChange={e=>setOrder(e.target.value)} className="rounded-xl bg-slate-900 p-3 text-sm" aria-label="الترتيب"/>
 <p className="text-xs text-amber-200">كل عنصر جديد يُحفظ مخفياً، ولا يظهر للمتعلمين حتى يعتمد المشرف نشره يدوياً.</p>
 <button disabled={busy} className="rounded-xl bg-violet-600 p-3 text-sm font-bold disabled:opacity-50">إضافة عقدة مخفية للمراجعة</button>
 </form>
 <input type="search" placeholder="تصفية العقد بالاسم أو المعرّف…" value={filter} onChange={e=>{setFilter(e.target.value);setLimit(120);}} className="w-full rounded-xl bg-slate-900 p-2.5 text-xs"/>
 <div className="max-h-96 space-y-2 overflow-y-auto">{visibleNodes.map(n=><article key={n.id} className="rounded-xl border border-white/10 p-3"><div className="flex flex-wrap items-center justify-between gap-2"><div><strong className="text-sm">{n.nameAr}</strong><p className="text-[10px] text-slate-500">{n.id} · {n.type} · {n.status} {n.needsReview?'· needsReview':''}</p></div><div className="flex gap-1"><button type="button" onClick={()=>void reorder(n,-1)} className="rounded border border-white/10 px-2 py-1 text-xs">↑</button><button type="button" onClick={()=>void reorder(n,1)} className="rounded border border-white/10 px-2 py-1 text-xs">↓</button><button type="button" onClick={()=>void hide(n)} disabled={n.status==='hidden'} className="rounded border border-amber-400/20 px-2 py-1 text-xs text-amber-200">إخفاء</button></div></div>{n.type==='level'&&<div className="mt-2 flex flex-wrap gap-2"><button type="button" disabled={busy} onClick={()=>void previewPublish(n)} className="rounded border border-sky-400/30 px-3 py-2 text-xs text-sky-200">معاينة النشر</button><button type="button" disabled={busy} onClick={()=>void publishLevel(n)} className="rounded border border-emerald-400/30 px-3 py-2 text-xs text-emerald-200">نشر الهيكل</button></div>}{n.needsReview&&<div className="mt-2 flex gap-2"><button type="button" disabled={busy} onClick={()=>void review(n,true)} className="rounded border border-emerald-400/30 px-3 py-2 text-xs text-emerald-200">اعتماد ونشر</button><button type="button" disabled={busy} onClick={()=>void review(n,false)} className="rounded border border-amber-400/30 px-3 py-2 text-xs text-amber-200">رفض وإخفاء</button></div>}{n.status==='published'&&<div className="mt-2 flex gap-2"><select value={mergeTarget} onChange={e=>setMergeTarget(e.target.value)} className="min-w-0 flex-1 rounded bg-slate-900 p-2 text-xs"><option value="">دمج مع…</option>{nodes.filter(x=>x.type===n.type&&x.id!==n.id&&x.status==='published').map(x=><option key={x.id} value={x.id}>{x.nameAr}</option>)}</select><button type="button" disabled={busy||!mergeTarget} onClick={()=>void merge(n)} className="rounded border border-red-400/20 px-3 py-2 text-xs text-red-200">دمج</button></div>}</article>)}{filteredNodes.length>visibleNodes.length&&<button type="button" onClick={()=>setLimit(l=>l+120)} className="w-full rounded-xl border border-white/15 py-2 text-xs text-slate-300">عرض المزيد ({filteredNodes.length-visibleNodes.length})</button>}</div>
 {error&&<p role="alert" className="text-sm text-red-300">{error}</p>}{notice&&<p role="status" className="text-sm text-emerald-300">{notice}</p>}
 </section>;
}
