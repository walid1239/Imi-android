'use client';
import {LocalMedia,uploadMedia} from './local-media';

import { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { getIdTokenResult, User } from 'firebase/auth';
import {
  collection,
  doc,
  getDoc,
  limit,
  onSnapshot,
  orderBy,
  query,
  Timestamp,
  where,
} from 'firebase/firestore';
import { db } from '@/lib/firebase/client';
import { rankReels } from '@/lib/reel-ranking.mjs';
import { postAuthenticated } from '@/lib/api';

type ReelDoc = {
  id: string;
  ownerUid: string;
  caption: string;
  videoUrl: string;
  status: string;
  likesCount: number;
  commentsCount: number;
  viewsCount: number;
  createdAtMs: number;
};

type CreatorInfo = {
  uid: string;
  displayName: string;
  username: string;
  followersCount: number;
};

type CommentDoc = {
  id: string;
  authorUid: string;
  authorHandle: string;
  text: string;
  createdAtMs: number;
};

type PreparedUploadResponse = {
  reelId: string;
  storagePath: string;
  uploadUrl?: string;
  uploadParams?: {
    apiKey?: string;
    timestamp?: string | number;
    folder?: string;
    publicId?: string;
    signature?: string;
  };
};

type SelectedVideoMeta = {
  file: File;
  previewUrl: string;
  mimeType: string;
  sizeLabel: string;
};

const ALLOWED_VIDEO_TYPES = new Set([
  'video/mp4',
  'video/webm',
  'video/quicktime',
  'video/3gpp',
]);
const MAX_VIDEO_BYTES = 100 * 1024 * 1024;

function isSafeHttpsUrl(value: string): boolean {
  if (!value.startsWith('https://')) return false;
  try {
    const parsed = new URL(value);
    return parsed.protocol === 'https:' && Boolean(parsed.hostname);
  } catch {
    return false;
  }
}

function formatBytes(bytes: number): string {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function formatCompact(value: number): string {
  if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(1)}M`;
  if (value >= 1_000) return `${(value / 1_000).toFixed(1)}K`;
  return String(Math.max(0, value));
}

function randomReelId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID().replace(/-/g, '');
  }
  return `reel_${Date.now()}_${Math.random().toString(36).slice(2, 10)}`;
}

function toTimestampMs(value: unknown): number {
  if (value instanceof Timestamp) return value.toMillis();
  if (value && typeof value === 'object' && 'toMillis' in value && typeof (value as { toMillis: unknown }).toMillis === 'function') {
    return Number((value as { toMillis: () => number }).toMillis()) || 0;
  }
  return 0;
}

export default function ReelsPanel({ user }: { user: User }) {
  const [feedTab, setFeedTab] = useState<'all' | 'mine' | 'pending' | 'personal' | 'following'>('all');
  const [local,setLocal]=useState(false);
  const [reelsUploadAvailable, setReelsUploadAvailable] = useState<boolean | null>(null);
  const [isAdmin, setIsAdmin] = useState(false);

  const [approvedReels, setApprovedReels] = useState<ReelDoc[]>([]);
  const [myReels, setMyReels] = useState<ReelDoc[]>([]);
  const [pendingReels, setPendingReels] = useState<ReelDoc[]>([]);
  const [creators, setCreators] = useState<Record<string, CreatorInfo>>({});
  const [likedIds, setLikedIds] = useState<Record<string, boolean>>({});
  const [followingMap, setFollowingMap] = useState<Record<string, boolean>>({});
  const [viewedIds, setViewedIds] = useState<Record<string, boolean>>({});

  const [activeCommentReelId, setActiveCommentReelId] = useState<string>('');
  const [comments, setComments] = useState<CommentDoc[]>([]);
  const [commentDraft, setCommentDraft] = useState('');
  const [commentBusy, setCommentBusy] = useState(false);

  const [reportingReelId, setReportingReelId] = useState('');
  const [reportReason, setReportReason] = useState('');
  const [actionBusyKey, setActionBusyKey] = useState('');

  const [selectedVideo, setSelectedVideo] = useState<SelectedVideoMeta | null>(null);
  const [captionDraft, setCaptionDraft] = useState('');
  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [uploadRetryAvailable, setUploadRetryAvailable] = useState(false);

  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const uploadXhrRef = useRef<XMLHttpRequest | null>(null);

  useEffect(() => {
    let active = true;
    fetch('/api/health', { cache: 'no-store' })
      .then(res => (res.ok ? res.json() : null))
      .then((payload: {localMedia?:boolean; reelsUploadAvailable?: boolean } | null) => {
        if(active)setLocal(payload?.localMedia===true);
        if (active) setReelsUploadAvailable(payload?.reelsUploadAvailable === true);
      })
      .catch(() => {
        if (active) setReelsUploadAvailable(false);
      });

    getIdTokenResult(user, false)
      .then(token => {
        if (active) setIsAdmin(token.claims.admin === true);
      })
      .catch(() => {
        if (active) setIsAdmin(false);
      });

    return () => {
      active = false;
    };
  }, [user]);

  useEffect(() => {
    const parseDocs = (docs: Array<{ id: string; get: (field: string) => unknown }>): ReelDoc[] =>
      docs.map(item => ({
        id: item.id,
        ownerUid: String(item.get('ownerUid') ?? ''),
        caption: String(item.get('caption') ?? ''),
        videoUrl: typeof item.get('videoUrl') === 'string' ? String(item.get('videoUrl')) : '',
        status: String(item.get('status') ?? 'pending'),
        likesCount: Math.max(0, Number(item.get('likesCount') ?? 0) || 0),
        commentsCount: Math.max(0, Number(item.get('commentsCount') ?? 0) || 0),
        viewsCount: Math.max(0, Number(item.get('viewsCount') ?? 0) || 0),
        createdAtMs: toTimestampMs(item.get('createdAt')),
      })).sort((a, b) => b.createdAtMs - a.createdAtMs);

    const stopApproved = onSnapshot(
      query(collection(db, 'reels'), where('status', '==', 'approved'), orderBy('createdAt', 'desc'), limit(30)),
      snapshot => setApprovedReels(parseDocs(snapshot.docs)),
      reason => setError(reason.message)
    );

    const stopMine = onSnapshot(
      query(collection(db, 'reels'), where('ownerUid', '==', user.uid), orderBy('createdAt', 'desc'), limit(30)),
      snapshot => setMyReels(parseDocs(snapshot.docs)),
      reason => setError(reason.message)
    );

    let stopPending: (() => void) | undefined;
    if (isAdmin) {
      stopPending = onSnapshot(
        query(collection(db, 'reels'), where('status', '==', 'pending'), orderBy('createdAt', 'desc'), limit(30)),
        snapshot => setPendingReels(parseDocs(snapshot.docs)),
        reason => setError(reason.message)
      );
    } else {
      setPendingReels([]);
    }

    return () => {
      stopApproved();
      stopMine();
      stopPending?.();
    };
  }, [user.uid, isAdmin]);

  const allLoadedReels = useMemo(() => {
    const map = new Map<string, ReelDoc>();
    for (const item of [...approvedReels, ...myReels, ...pendingReels]) {
      map.set(item.id, item);
    }
    return [...map.values()];
  }, [approvedReels, myReels, pendingReels]);

  const creatorsRef = useRef<Record<string, CreatorInfo>>({});
  creatorsRef.current = creators;

  useEffect(() => {
    const ownerUids = [...new Set(allLoadedReels.map(r => r.ownerUid).filter(Boolean))];
    if (ownerUids.length === 0) return;

    let active = true;
    Promise.all(
      ownerUids.map(async uid => {
        if (creatorsRef.current[uid]) return null;
        try {
          const snap = await getDoc(doc(db, 'publicProfiles', uid));
          const displayName = snap.exists() && typeof snap.get('displayName') === 'string'
            ? String(snap.get('displayName'))
            : 'عضو IMI';
          const username = snap.exists() && typeof snap.get('username') === 'string'
            ? String(snap.get('username'))
            : '';
          const followersCount = snap.exists() && typeof snap.get('followersCount') === 'number'
            ? Math.max(0, Number(snap.get('followersCount')))
            : 0;
          return { uid, displayName, username, followersCount } as CreatorInfo;
        } catch {
          return { uid, displayName: 'عضو IMI', username: '', followersCount: 0 } as CreatorInfo;
        }
      })
    ).then(loaded => {
      if (!active) return;
      const updates: Record<string, CreatorInfo> = {};
      for (const item of loaded) {
        if (item) updates[item.uid] = item;
      }
      if (Object.keys(updates).length > 0) {
        setCreators(prev => ({ ...prev, ...updates }));
      }
    });

    return () => {
      active = false;
    };
  }, [allLoadedReels]);

  useEffect(() => {
    return onSnapshot(
      collection(db, 'users', user.uid, 'following'),
      snapshot => {
        const next: Record<string, boolean> = {};
        for (const item of snapshot.docs) next[item.id] = true;
        setFollowingMap(next);
      },
      () => {}
    );
  }, [user.uid]);

  const loadedIds = JSON.stringify(allLoadedReels.map(reel=>reel.id).sort());
  useEffect(() => {
    const ids=JSON.parse(loadedIds) as string[];
    if (ids.length===0) return;
    let active = true;
    Promise.all(
      ids.map(async id => {
        try {
          const likeSnap = await getDoc(doc(db, 'reels', id, 'likes', user.uid));
          return [id, likeSnap.exists()] as const;
        } catch {
          return [id, false] as const;
        }
      })
    ).then(entries => {
      if (active) setLikedIds(Object.fromEntries(entries));
    });
    return () => {
      active = false;
    };
  }, [loadedIds, user.uid]);

  useEffect(() => {
    if (!activeCommentReelId) {
      setComments([]);
      return;
    }
    const commentsQuery = query(
      collection(db, 'reels', activeCommentReelId, 'comments'),
      orderBy('createdAt', 'desc'),
      limit(50)
    );
    return onSnapshot(
      commentsQuery,
      snapshot => {
        setComments(
          snapshot.docs.map(item => ({
            id: item.id,
            authorUid: String(item.get('authorUid') ?? ''),
            authorHandle: String(item.get('authorHandle') ?? '@imi_user'),
            text: String(item.get('text') ?? ''),
            createdAtMs: toTimestampMs(item.get('createdAt')),
          }))
        );
      },
      reason => setError(reason.message)
    );
  }, [activeCommentReelId]);

  useEffect(() => {
    return () => {
      if (selectedVideo?.previewUrl) {
        URL.revokeObjectURL(selectedVideo.previewUrl);
      }
      uploadXhrRef.current?.abort();
    };
  }, [selectedVideo]);

  const [ranked,setRanked]=useState<string[]>([]);
  const [saveData,setSaveData]=useState(false);
  const isPublicFeed=feedTab==='all'||feedTab==='following'||feedTab==='personal';
  function personalize(){
    setRanked(rankReels(approvedReels,followingMap,likedIds,viewedIds));
    setFeedTab('personal');
    feedRef.current?.scrollIntoView({block:'start'});
  }
  const displayedReels = useMemo(() => {
    if (feedTab === 'mine') return myReels;
    if (feedTab === 'pending') return pendingReels;
    if(feedTab==='following')return approvedReels.filter(row=>followingMap[row.ownerUid]);
    if(feedTab==='personal'){
      const order=new Map(ranked.map((id,i)=>[id,i]));
      return [...approvedReels].sort((a,b)=>(order.get(a.id)??ranked.length)-(order.get(b.id)??ranked.length));
    }
    return approvedReels;
  }, [feedTab, approvedReels, myReels, pendingReels, followingMap, ranked]);

  const feedRef = useRef<HTMLDivElement>(null);
  const videoKeys = displayedReels.map(reel => reel.id + reel.videoUrl).join('|');
  useEffect(() => {
    const feed = feedRef.current;
    if (!feed || !('IntersectionObserver' in window)) return;
    const videos = [...feed.querySelectorAll('video')];
    const ratios = new Map<HTMLVideoElement,number>();
    const reduce = saveData || window.matchMedia('(prefers-reduced-motion: reduce)').matches ||
      (navigator as Navigator & { connection?: { saveData?: boolean } }).connection?.saveData;
    let current: HTMLVideoElement | undefined;
    function update() {
      const best = videos.filter(v=>(ratios.get(v)??0)>=0.6)
        .sort((a,b)=>(ratios.get(b)??0)-(ratios.get(a)??0))[0];
      const visible = document.hidden?undefined:best;
      if (visible===current) return;
      current=visible;
      videos.forEach(video=>{ if(video!==current)video.pause(); });
      if (current && current.src && !reduce && isPublicFeed) {
        current.muted = true;
        void current.play().catch(()=>{ /* Keep native playback controls available. */ });
      }
    }
    const observer = new IntersectionObserver(entries=>{
      entries.forEach(e=>ratios.set(e.target as HTMLVideoElement,e.intersectionRatio));
      update();
    }, {threshold:[0,0.25,0.6,0.8,1]});
    // Local video URLs arrive asynchronously, after the first visibility event.
    const ready=(event:Event)=>{
      const video=event.currentTarget as HTMLVideoElement;
      if(video===current && !reduce && isPublicFeed && !document.hidden){
        video.muted=true;
        void video.play().catch(()=>{});
      }
    };
    videos.forEach(v=>{observer.observe(v);v.addEventListener('loadedmetadata',ready);});
    document.addEventListener('visibilitychange',update);
    return ()=>{
      observer.disconnect();
      document.removeEventListener('visibilitychange',update);
      videos.forEach(v=>{v.removeEventListener('loadedmetadata',ready);v.pause();});
    };
  },[videoKeys,feedTab,isPublicFeed,saveData]);

  const recordViewOnce = useCallback(async (reelId: string) => {
    if (viewedIds[reelId]) return;
    setViewedIds(prev => ({ ...prev, [reelId]: true }));
    try {
      await postAuthenticated(user, '/api/v1/reels/view', { reelId });
    } catch {
      // Non-fatal view telemetry
    }
  }, [user, viewedIds]);

  function handleVideoFilePicked(file: File | undefined) {
    setError('');
    setNotice('');
    setUploadRetryAvailable(false);
    if (!file) return;

    const normalizedType = file.type.toLowerCase().trim() || 'video/mp4';
    if (!ALLOWED_VIDEO_TYPES.has(normalizedType) || (local && !['video/mp4','video/webm'].includes(normalizedType))) {
      setError('صيغة الفيديو غير مدعومة. اختر MP4 أو WebM.');
      return;
    }
    if (file.size <= 0 || file.size > (local?25*1024*1024:MAX_VIDEO_BYTES)) {
      setError(local?'الحد الأقصى 25 ميغابايت.':'حجم الفيديو يتجاوز الحد الأقصى المسموح به (100 MB).');
      return;
    }

    if (selectedVideo?.previewUrl) {
      URL.revokeObjectURL(selectedVideo.previewUrl);
    }
    const previewUrl = URL.createObjectURL(file);
    setSelectedVideo({
      file,
      previewUrl,
      mimeType: normalizedType === 'video/webm' ? 'video/webm' : 'video/mp4',
      sizeLabel: formatBytes(file.size),
    });
  }

  function clearSelectedVideo() {
    uploadXhrRef.current?.abort();
    if (selectedVideo?.previewUrl) {
      URL.revokeObjectURL(selectedVideo.previewUrl);
    }
    setSelectedVideo(null);
    setUploadProgress(null);
    setUploadRetryAvailable(false);
    if (fileInputRef.current) fileInputRef.current.value = '';
  }

  async function submitReelUpload(event?: FormEvent) {
    event?.preventDefault();
    if (!selectedVideo) {
      setError('اختر فيديو من جهازك أولاً.');
      return;
    }
    if (reelsUploadAvailable !== true) {
      setError('التخزين غير مهيأ على الخادم.');
      return;
    }

    const cleanCaption = captionDraft.trim().slice(0, 300);
    setError('');
    setNotice('');
    setUploadRetryAvailable(false);
    setUploadProgress(5);

    try {
      if(local){
        await uploadMedia(user,selectedVideo.file,'',cleanCaption,setUploadProgress);
      }else{
      const reelId = randomReelId();
      const prepared = await postAuthenticated<PreparedUploadResponse>(user, '/api/v1/reels/prepare', {
        reelId,
        caption: cleanCaption,
        contentType: selectedVideo.mimeType,
      });

      const uploadUrl = prepared.uploadUrl?.trim() ?? '';
      const params = prepared.uploadParams;
      const timestampStr = params?.timestamp === undefined || params?.timestamp === null
        ? ''
        : String(params.timestamp).trim();
      if (!isSafeHttpsUrl(uploadUrl) || !params?.apiKey || !timestampStr || !params.folder || !params.publicId || !params.signature) {
        throw new Error('بيانات الرفع الموقّعة من الخادم غير مكتملة.');
      }

      const secureUrl = await new Promise<string>((resolve, reject) => {
        const formData = new FormData();
        formData.append('api_key', params.apiKey!);
        formData.append('timestamp', timestampStr);
        formData.append('folder', params.folder!);
        formData.append('public_id', params.publicId!);
        formData.append('signature', params.signature!);
        formData.append('file', selectedVideo.file);

        const xhr = new XMLHttpRequest();
        uploadXhrRef.current = xhr;
        xhr.open('POST', uploadUrl, true);
        xhr.upload.onprogress = progressEvent => {
          if (progressEvent.lengthComputable && progressEvent.total > 0) {
            const pct = Math.min(92, Math.max(10, Math.round((progressEvent.loaded / progressEvent.total) * 90)));
            setUploadProgress(pct);
          }
        };
        xhr.onload = () => {
          uploadXhrRef.current = null;
          if (xhr.status >= 200 && xhr.status < 300) {
            try {
              const parsed = JSON.parse(xhr.responseText) as { secure_url?: string };
              if (parsed.secure_url && isSafeHttpsUrl(parsed.secure_url)) {
                resolve(parsed.secure_url);
              } else {
                reject(new Error('لم يُرجع مزود الفيديو رابط تشغيل آمن.'));
              }
            } catch {
              reject(new Error('تعذّر تحليل استجابة الرفع السحابي.'));
            }
          } else {
            reject(new Error(`فشل رفع الفيديو إلى التخزين السحابي (${xhr.status}).`));
          }
        };
        xhr.onerror = () => {
          uploadXhrRef.current = null;
          reject(new Error('انقطع الاتصال أثناء رفع الفيديو.'));
        };
        xhr.onabort = () => {
          uploadXhrRef.current = null;
          reject(new Error('تم إلغاء رفع الفيديو.'));
        };
        xhr.send(formData);
      });

      setUploadProgress(96);
      await postAuthenticated(user, '/api/v1/reels/submit', {
        reelId: prepared.reelId,
        caption: cleanCaption,
        contentType: selectedVideo.mimeType,
        storagePath: prepared.storagePath,
        videoUrl: secureUrl,
      });

      }
      clearSelectedVideo();
      setCaptionDraft('');
      setNotice('تم رفع الفيديو وإرساله بنجاح للمراجعة.');
      setFeedTab('mine');
    } catch (reason) {
      setUploadProgress(null);
      setUploadRetryAvailable(true);
      setError(reason instanceof Error ? reason.message : 'تعذر رفع الفيديو.');
    }
  }

  async function toggleLike(reelId: string) {
    if (actionBusyKey) return;
    setActionBusyKey(`like:${reelId}`);
    setError('');
    try {
      const res = await postAuthenticated<{ liked: boolean }>(user, '/api/v1/reels/like', { reelId });
      setLikedIds(prev => ({ ...prev, [reelId]: res.liked }));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر تحديث الإعجاب.');
    } finally {
      setActionBusyKey('');
    }
  }

  async function toggleFollow(targetUid: string) {
    if (!targetUid || targetUid === user.uid || actionBusyKey) return;
    setActionBusyKey(`follow:${targetUid}`);
    setError('');
    try {
      const res = await postAuthenticated<{ following: boolean }>(user, '/api/v1/reels/follow', { targetUid });
      setFollowingMap(prev => ({ ...prev, [targetUid]: res.following }));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر تحديث المتابعة.');
    } finally {
      setActionBusyKey('');
    }
  }

  async function sendComment(event: FormEvent) {
    event.preventDefault();
    const clean = commentDraft.trim();
    if (!activeCommentReelId || !clean || commentBusy) return;
    setCommentBusy(true);
    setError('');
    try {
      await postAuthenticated(user, '/api/v1/reels/comment', {
        reelId: activeCommentReelId,
        text: clean,
      });
      setCommentDraft('');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر إرسال التعليق.');
    } finally {
      setCommentBusy(false);
    }
  }

  async function submitReport(event: FormEvent) {
    event.preventDefault();
    const clean = reportReason.trim();
    if (!reportingReelId || clean.length < 3 || actionBusyKey) return;
    setActionBusyKey(`report:${reportingReelId}`);
    setError('');
    try {
      await postAuthenticated(user, '/api/v1/reels/report', {
        reelId: reportingReelId,
        reason: clean,
      });
      setReportingReelId('');
      setReportReason('');
      setNotice('تم إرسال البلاغ للمراجعة.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر إرسال البلاغ.');
    } finally {
      setActionBusyKey('');
    }
  }

  async function deleteReel(reelId: string) {
    if (actionBusyKey) return;
    if (!window.confirm('هل تريد حذف هذا الفيديو نهائياً؟')) return;
    setActionBusyKey(`delete:${reelId}`);
    setError('');
    try {
      await postAuthenticated(user, '/api/v1/reels/delete', { reelId });
      if (activeCommentReelId === reelId) setActiveCommentReelId('');
      setNotice('تم حذف المقطع.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر حذف المقطع.');
    } finally {
      setActionBusyKey('');
    }
  }

  async function reviewReel(reelId: string, decision: 'approved' | 'rejected') {
    if (!isAdmin || actionBusyKey) return;
    setActionBusyKey(`review:${reelId}`);
    setError('');
    try {
      await postAuthenticated(user, '/api/v1/reels/review', { reelId, decision });
      setNotice(decision === 'approved' ? 'تم اعتماد الفيديو ونشره.' : 'تم رفض الفيديو.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر مراجعة الفيديو.');
    } finally {
      setActionBusyKey('');
    }
  }

  async function shareReel(reel: ReelDoc) {
    const text = `IMI Reels — ${reel.caption || 'مقطع فيديو على IMI'}`;
    try {
      if (navigator.share) {
        await navigator.share({ title: 'IMI Reels', text });
      } else if (navigator.clipboard) {
        await navigator.clipboard.writeText(text);
        setNotice('تم نسخ وصف المقطع للمشاركة.');
      }
    } catch {
      // User dismissed share sheet
    }
  }

  return (
    <section dir="rtl" className="space-y-5">
      <header className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <div>
          <h3 className="text-lg font-bold">Reels — الفيديوهات القصيرة</h3>
          <p className="mt-1 text-xs leading-6 text-slate-400">
            شاهد مقاطع IMI وتفاعل بالإعجابات والتعليقات والمتابعة، وأدر فيديوهات صفحتك الشخصية.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={personalize} aria-pressed={feedTab==='personal'}
            className={`rounded-xl px-4 py-2 text-xs font-bold ${feedTab==='personal'?'bg-blue-600 text-white':'bg-white/5 text-slate-300'}`}>
            {feedTab==='personal'?'تحديث اقتراحاتي':'لك'}
          </button>
          <button type="button" onClick={()=>setFeedTab('following')} aria-pressed={feedTab==='following'}
            className={`rounded-xl px-4 py-2 text-xs font-bold ${feedTab==='following'?'bg-blue-600 text-white':'bg-white/5 text-slate-300'}`}>أتابعهم</button>
          <button type="button" aria-pressed={saveData} onClick={()=>setSaveData(v=>!v)}
            className="rounded-xl bg-white/5 px-3 py-2 text-xs">{saveData?'توفير البيانات مفعّل':'توفير البيانات'}</button>
          <button type="button"
            onClick={() => setFeedTab('all')}
            aria-pressed={feedTab === 'all'}
            className={`rounded-xl px-4 py-2 text-xs font-bold ${feedTab === 'all' ? 'bg-blue-600 text-white' : 'bg-white/5 text-slate-300'}`}
          >
            الجميع ({approvedReels.length})
          </button>
          <button
            type="button"
            onClick={() => setFeedTab('mine')}
            aria-pressed={feedTab === 'mine'}
            className={`rounded-xl px-4 py-2 text-xs font-bold ${feedTab === 'mine' ? 'bg-blue-600 text-white' : 'bg-white/5 text-slate-300'}`}
          >
            فيديوهاتي ({myReels.length})
          </button>
          {isAdmin && (
            <button
              type="button"
              onClick={() => setFeedTab('pending')}
              aria-pressed={feedTab === 'pending'}
              className={`rounded-xl px-4 py-2 text-xs font-bold ${feedTab === 'pending' ? 'bg-amber-600 text-white' : 'bg-white/5 text-amber-200'}`}
            >
              تحت المراجعة ({pendingReels.length})
            </button>
          )}
        </div>
      </header>

      <form onSubmit={submitReelUpload} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h4 className="font-bold">نشر فيديو جديد</h4>
          <span className={`rounded-full px-3 py-1 text-[11px] font-semibold ${reelsUploadAvailable ? 'bg-emerald-500/15 text-emerald-300' : 'bg-amber-500/15 text-amber-200'}`}>
            {reelsUploadAvailable === null
              ? 'جارٍ فحص حالة التخزين…'
              : reelsUploadAvailable
                ? local?'تخزين الموقع · حتى 25 ميغابايت':'الرفع السحابي جاهز ومفعّل'
                : 'التخزين غير مهيأ'}
          </span>
        </div>

        <input
          ref={fileInputRef}
          type="file"
          accept="video/mp4,video/webm"
          className="hidden"
          onChange={event => handleVideoFilePicked(event.target.files?.[0])}
        />

        <div className="flex flex-wrap items-center gap-3">
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            disabled={uploadProgress !== null}
            className="rounded-xl border border-blue-400/40 bg-blue-600/15 px-4 py-3 text-xs font-bold text-blue-200 hover:bg-blue-600/25 disabled:opacity-50"
          >
            {selectedVideo ? 'تغيير الفيديو المختار' : 'اختيار فيديو من الجهاز'}
          </button>
          {selectedVideo && (
            <button
              type="button"
              disabled={uploadProgress!==null} onClick={clearSelectedVideo}
              className="rounded-xl border border-white/15 px-4 py-3 text-xs text-slate-300"
            >
              إزالة الاختيار
            </button>
          )}
        </div>

        {selectedVideo && (
          <div className="space-y-3 rounded-xl border border-white/10 bg-slate-900/70 p-3">
            <div className="flex items-center justify-between text-xs text-slate-300">
              <span className="truncate font-semibold">{selectedVideo.file.name}</span>
              <span className="shrink-0 text-slate-400">{selectedVideo.sizeLabel}</span>
            </div>
            <video
              src={selectedVideo.previewUrl}
              controls
              playsInline
              className="max-h-80 w-full rounded-xl bg-black"
            />
          </div>
        )}

        <label className="block text-xs text-slate-300">
          وصف الفيديو (اختياري، بحد أقصى 300 حرف)
          <input
            value={captionDraft}
            onChange={event => setCaptionDraft(event.target.value.slice(0, 300))}
            maxLength={300}
            disabled={uploadProgress !== null}
            placeholder="اكتب وصفاً مختصراً لمقطعك…"
            className="mt-2 w-full rounded-xl border border-white/10 bg-slate-900 px-4 py-3 text-sm outline-none focus:border-blue-500"
          />
        </label>

        {uploadProgress !== null && (
          <div className="space-y-1">
            <div className="flex justify-between text-xs text-blue-200">
              <span>جارٍ رفع الفيديو…</span>
              <span>{uploadProgress}%</span>
            </div>
            <div className="h-2 overflow-hidden rounded-full bg-white/10">
              <div className="h-full bg-blue-600 transition-all" style={{ width: `${uploadProgress}%` }} />
            </div>
          </div>
        )}

        {reelsUploadAvailable === false && (
          <p className="rounded-xl border border-white/10 bg-slate-900/60 p-3 text-xs leading-6 text-slate-400">
            المعاينة متاحة. لتفعيل الرفع، حدّد مجلد التخزين الخاص بالموقع في إعدادات الخادم.
          </p>
        )}

        <div className="flex flex-wrap gap-2">
          <button
            type="submit"
            disabled={!selectedVideo || reelsUploadAvailable !== true || uploadProgress !== null}
            className="rounded-xl bg-blue-600 px-5 py-3 text-xs font-bold text-white disabled:cursor-not-allowed disabled:opacity-40"
          >
            {uploadProgress !== null ? 'جارٍ الرفع والنشر…' : 'رفع ونشر الفيديو'}
          </button>
          {uploadRetryAvailable && reelsUploadAvailable && selectedVideo && (
            <button
              type="button"
              onClick={() => void submitReelUpload()}
              className="rounded-xl border border-amber-400/35 px-4 py-3 text-xs font-bold text-amber-200"
            >
              إعادة المحاولة
            </button>
          )}
        </div>
      </form>

      {error && (
        <p role="alert" className="rounded-xl border border-amber-500/20 bg-amber-500/10 p-3 text-xs leading-6 text-amber-200">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="rounded-xl border border-emerald-500/20 bg-emerald-500/10 p-3 text-xs leading-6 text-emerald-200">
          {notice}
        </p>
      )}

      {displayedReels.length === 0 ? (
        <div className="rounded-2xl border border-dashed border-white/15 bg-slate-950/40 p-8 text-center">
          <p className="font-bold text-slate-200">
            {feedTab === 'mine'
              ? 'لم تنشر أي مقاطع فيديو بعد.'
              : feedTab === 'following' ? 'لا توجد مقاطع حديثة ممن تتابعهم.' : feedTab === 'pending'
                ? 'لا توجد مقاطع بانتظار المراجعة.'
                : 'لا توجد مقاطع منشورة حالياً.'}
          </p>
          <p className="mt-2 text-xs text-slate-400">
            المقاطع المعتمدة تظهر هنا مباشرة مع المشاهدات والإعجابات والتعليقات الحقيقية.
          </p>
        </div>
      ) : (
        <div ref={feedRef} className={feedTab==='personal'?'mx-auto grid max-h-[88dvh] max-w-lg snap-y snap-mandatory gap-4 overflow-y-auto':'grid gap-4 lg:grid-cols-2'}>
          {displayedReels.map(reel => {
            const creator = creators[reel.ownerUid];
            const authorLabel = creator?.username
              ? `@${creator.username}`
              : (creator?.displayName || `عضو ${reel.ownerUid.slice(0, 6)}`);
            const isMine = reel.ownerUid === user.uid;
            const isLiked = likedIds[reel.id] === true;
            const isFollowing = followingMap[reel.ownerUid] === true;

            return (
              <article key={reel.id} className="flex snap-start snap-always flex-col justify-between space-y-3 rounded-2xl border border-white/10 bg-slate-950/70 p-4">
                <div className="space-y-3">
                  <div className="flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <p className="truncate text-sm font-bold text-white">{authorLabel}</p>
                      <p className="text-[11px] text-slate-400">
                        {creator ? `${formatCompact(creator.followersCount)} متابع` : ''}
                      </p>
                    </div>
                    <div className="flex items-center gap-2">
                      {!isMine && reel.ownerUid && (
                        <button
                          type="button"
                          onClick={() => void toggleFollow(reel.ownerUid)}
                          disabled={actionBusyKey === `follow:${reel.ownerUid}`}
                          className={`rounded-lg px-3 py-1.5 text-xs font-bold ${isFollowing ? 'border border-white/15 text-slate-200' : 'bg-blue-600 text-white'}`}
                        >
                          {isFollowing ? 'تتابعه' : 'متابعة'}
                        </button>
                      )}
                      <span className={`rounded-full px-2.5 py-1 text-[10px] font-bold ${
                        reel.status === 'approved'
                          ? 'bg-emerald-500/15 text-emerald-300'
                          : reel.status === 'rejected'
                            ? 'bg-rose-500/15 text-rose-300'
                            : 'bg-amber-500/15 text-amber-200'
                      }`}>
                        {reel.status === 'approved' ? 'معتمد' : reel.status === 'rejected' ? 'مرفوض' : reel.status === 'uploading' ? 'قيد الرفع' : 'قيد المراجعة'}
                      </span>
                    </div>
                  </div>

                  {reel.videoUrl==='local/'+reel.id ? (
                    <LocalMedia user={user} id={reel.id} manual={saveData}
                      controls
                      playsInline
                      preload="none"
                      loop={isPublicFeed}
                      onTimeUpdate={event=>{
                        const video=event.currentTarget;
                        if (!isPublicFeed || video.paused || document.hidden || viewedIds[reel.id]) return;
                        let played=0;
                        for(let i=0;i<video.played.length;i++)played+=video.played.end(i)-video.played.start(i);
                        if (played>=Math.min(3,video.duration*0.75)) void recordViewOnce(reel.id);
                      }}
                      onPlay={event => {
                        const playing=event.currentTarget;
                        feedRef.current?.querySelectorAll('video').forEach(v=>{if(v!==playing)v.pause()});

                      }}
                      className="aspect-[9/16] max-h-[68dvh] w-full rounded-xl bg-black object-contain"
                    />
                  ) : isSafeHttpsUrl(reel.videoUrl) ? (
                    <video
                      src={reel.videoUrl}
                      controls
                      playsInline
                      preload="none"
                      loop={isPublicFeed}
                      onTimeUpdate={event=>{
                        const video=event.currentTarget;
                        if (!isPublicFeed || video.paused || document.hidden || viewedIds[reel.id]) return;
                        let played=0;
                        for(let i=0;i<video.played.length;i++)played+=video.played.end(i)-video.played.start(i);
                        if (played>=Math.min(3,video.duration*0.75)) void recordViewOnce(reel.id);
                      }}
                      onPlay={event => {
                        const playing=event.currentTarget;
                        feedRef.current?.querySelectorAll('video').forEach(v=>{if(v!==playing)v.pause()});

                      }}
                      className="aspect-[9/16] max-h-[68dvh] w-full rounded-xl bg-black object-contain"
                    />
                  ) : (
                    <div className="grid h-48 place-items-center rounded-xl border border-white/10 bg-slate-900 p-4 text-center text-xs text-slate-400">
                      رابط الفيديو غير متاح أو قيد المعالجة.
                    </div>
                  )}

                  {reel.caption && (
                    <p className="whitespace-pre-wrap break-words text-sm leading-6 text-slate-200">{reel.caption}</p>
                  )}
                </div>

                <div className="space-y-2 border-t border-white/10 pt-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      onClick={() => void toggleLike(reel.id)}
                      disabled={Boolean(actionBusyKey)}
                      className={`rounded-lg px-3 py-2 text-xs font-semibold ${isLiked ? 'bg-rose-600/20 text-rose-300 ring-1 ring-rose-500/40' : 'bg-white/5 text-slate-200'}`}
                    >
                      {isLiked ? '♥' : '♡'} إعجاب ({formatCompact(reel.likesCount)})
                    </button>
                    <button
                      type="button"
                      onClick={() => setActiveCommentReelId(current => (current === reel.id ? '' : reel.id))}
                      className="rounded-lg bg-white/5 px-3 py-2 text-xs font-semibold text-slate-200"
                    >
                      💬 تعليقات ({formatCompact(reel.commentsCount)})
                    </button>
                    <span className="rounded-lg bg-white/5 px-3 py-2 text-xs text-slate-400">
                      👁 {formatCompact(reel.viewsCount)} مشاهدة
                    </span>
                    <button
                      type="button"
                      onClick={() => void shareReel(reel)}
                      className="rounded-lg bg-white/5 px-3 py-2 text-xs text-slate-200"
                    >
                      مشاركة
                    </button>
                    {!isMine && (
                      <button
                        type="button"
                        onClick={() => {
                          setReportingReelId(reel.id);
                          setReportReason('');
                        }}
                        className="rounded-lg bg-white/5 px-3 py-2 text-xs text-amber-200"
                      >
                        إبلاغ
                      </button>
                    )}
                    {(isMine || isAdmin) && (
                      <button
                        type="button"
                        onClick={() => void deleteReel(reel.id)}
                        disabled={Boolean(actionBusyKey)}
                        className="rounded-lg border border-rose-500/30 px-3 py-2 text-xs text-rose-300"
                      >
                        حذف
                      </button>
                    )}
                  </div>

                  {isAdmin && reel.status === 'pending' && (
                    <div className="flex gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => void reviewReel(reel.id, 'approved')}
                        disabled={Boolean(actionBusyKey)}
                        className="rounded-lg bg-emerald-700 px-3 py-2 text-xs font-bold text-white"
                      >
                        اعتماد ونشر
                      </button>
                      <button
                        type="button"
                        onClick={() => void reviewReel(reel.id, 'rejected')}
                        disabled={Boolean(actionBusyKey)}
                        className="rounded-lg bg-rose-700 px-3 py-2 text-xs font-bold text-white"
                      >
                        رفض
                      </button>
                    </div>
                  )}
                </div>
              </article>
            );
          })}
        </div>
      )}

      {activeCommentReelId && (
        <section className="space-y-3 rounded-2xl border border-blue-400/25 bg-slate-950/90 p-5">
          <div className="flex items-center justify-between">
            <h4 className="font-bold">التعليقات ({comments.length})</h4>
            <button type="button" onClick={() => setActiveCommentReelId('')} className="text-xs text-slate-400">
              إغلاق
            </button>
          </div>
          {comments.length === 0 ? (
            <p className="text-xs text-slate-400">لا توجد تعليقات بعد. كن أول من يعلّق.</p>
          ) : (
            <div className="max-h-60 space-y-2 overflow-y-auto">
              {comments.map(comment => (
                <div key={comment.id} className="rounded-xl border border-white/10 bg-white/[.03] p-3">
                  <p className="text-xs font-bold text-blue-300">{comment.authorHandle}</p>
                  <p className="mt-1 text-sm text-slate-100">{comment.text}</p>
                </div>
              ))}
            </div>
          )}
          <form onSubmit={sendComment} className="flex gap-2">
            <input
              value={commentDraft}
              onChange={event => setCommentDraft(event.target.value.slice(0, 400))}
              placeholder="أضف تعليقاً…"
              disabled={commentBusy}
              className="min-w-0 flex-1 rounded-xl border border-white/10 bg-slate-900 px-4 py-2 text-sm outline-none focus:border-blue-500"
            />
            <button
              type="submit"
              disabled={commentBusy || commentDraft.trim().length === 0}
              className="rounded-xl bg-blue-600 px-4 py-2 text-xs font-bold text-white disabled:opacity-40"
            >
              إرسال
            </button>
          </form>
        </section>
      )}

      {reportingReelId && (
        <form onSubmit={submitReport} className="space-y-3 rounded-2xl border border-amber-400/30 bg-slate-950/90 p-5">
          <div className="flex items-center justify-between">
            <h4 className="font-bold text-amber-200">الإبلاغ عن مقطع</h4>
            <button type="button" onClick={() => setReportingReelId('')} className="text-xs text-slate-400">
              إلغاء
            </button>
          </div>
          <input
            value={reportReason}
            onChange={event => setReportReason(event.target.value.slice(0, 400))}
            placeholder="اذكر سبب البلاغ (3 أحرف على الأقل)…"
            className="w-full rounded-xl border border-white/10 bg-slate-900 px-4 py-3 text-sm outline-none focus:border-amber-400"
          />
          <button
            type="submit"
            disabled={reportReason.trim().length < 3 || Boolean(actionBusyKey)}
            className="rounded-xl bg-amber-600 px-4 py-2 text-xs font-bold text-white disabled:opacity-40"
          >
            إرسال البلاغ
          </button>
        </form>
      )}
    </section>
  );
}
