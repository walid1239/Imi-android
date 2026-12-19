// Rank only the loaded, approved window. Recompute on explicit refresh,
// never while a user is watching a video.
export function rankReels(rows, following={}, liked={}, seen={}, now=Date.now()) {
  const approved=rows.filter(r=>r.status==='approved');
  const preferred=new Set(approved.filter(r=>liked[r.id]===true).map(r=>r.ownerUid));
  const pool=approved.map(r=>{
    const age=Math.max(0,now-r.createdAtMs)/86400000;
    const engagement=Math.min(1,(r.likesCount+2*r.commentsCount)/(r.viewsCount+20));
    const score=3/(1+age/3)+2*engagement+(following[r.ownerUid]===true?3:0)+
      (preferred.has(r.ownerUid)?2:0)-(seen[r.id]===true?12:0);
    return {...r,score};
  }).sort((a,b)=>b.score-a.score||b.createdAtMs-a.createdAtMs||a.id.localeCompare(b.id));
  const ids=[];
  let last=null;
  while(pool.length){
    const next=pool.findIndex(r=>r.ownerUid!==last && Boolean(seen[r.id])===Boolean(seen[pool[0].id]));
    const [row]=pool.splice(Math.max(0,next),1);
    ids.push(row.id);
    last=row.ownerUid;
  }
  return ids;
}
