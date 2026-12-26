'use client';

import { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { getIdTokenResult, User } from 'firebase/auth';
import {
  collection,
  doc,
  getDoc,
  getDocs,
  limit,
  onSnapshot,
  orderBy,
  query,
  QueryDocumentSnapshot,
  startAfter,
  Timestamp,
  where,
} from 'firebase/firestore';
import { db } from '@/lib/firebase/client';
import { postAuthenticated } from '@/lib/api';

type ReelDoc = {
  id: string;
  ownerUid: string;
  caption: string;
  videoUrl: string;
  thumbnailUrl?: string;
  status: string;
  publicationState?: string;
  likesCount: number;
  commentsCount: number;
  viewsCount: number;
  createdAtMs: number;
};

const HIDDEN_PUBLICATION_STATES = new Set([
  'DRAFT',
  'UPLOADING',
  'UPLOADED',
  'PROCESSING',
  'VERIFYING',
  'READY_TO_PUBLISH',
  'PUBLISH_FAILED',
  'CANCELLED',
  'DELETING',
  'DELETE_FAILED',
  'DELETED',
]);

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
  signatureExpiresAt?: number;
  uploadParams?: {
    apiKey?: string;
    timestamp?: string | number;
    signatureExpiresAt?: number;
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
  durationSec?: number;
};

const ALLOWED_VIDEO_TYPES = new Set(['video/mp4', 'video/webm']);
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

function getWebPreloadPolicy(nearViewport: boolean): 'none' | 'metadata' {
  if (!nearViewport) return 'none';
  if (typeof navigator !== 'undefined' && 'connection' in navigator) {
    const conn = (navigator as unknown as { connection?: { saveData?: boolean; effectiveType?: string } }).connection;
    if (conn?.saveData || conn?.effectiveType === 'slow-2g' || conn?.effectiveType === '2g') {
      return 'none';
    }
  }
  return 'metadata';
}

function ReelVideoPlayer({
  reelId,
  src,
  poster,
  activePlayingId,
  onRequestPlay,
  onFirstPlay,
}: {
  reelId: string;
  src: string;
  poster?: string;
  activePlayingId: string;
  onRequestPlay: (reelId: string) => void;
  onFirstPlay: () => void;
}) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [nearViewport, setNearViewport] = useState(false);
  const [playbackError, setPlaybackError] = useState(false);
  const [retryKey, setRetryKey] = useState(0);

  const isHlsUrl = src.toLowerCase().includes('.m3u8');

  useEffect(() => {
    const el = videoRef.current;
    if (!el) return;
    if (activePlayingId && activePlayingId !== reelId && !el.paused) {
      el.pause();
    }
  }, [activePlayingId, reelId]);

  useEffect(() => {
    const el = videoRef.current;
    if (!el || typeof IntersectionObserver === 'undefined') {
      setNearViewport(true);
      return;
    }
    const observer = new IntersectionObserver(
      entries => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            setNearViewport(true);
          } else if (!el.paused) {
            el.pause();
          }
        }
      },
      { rootMargin: '120px 0px', threshold: 0.25 }
    );
    observer.observe(el);

    const handleVisibilityOrHide = () => {
      if (document.hidden && !el.paused) {
        el.pause();
      }
    };
    document.addEventListener('visibilitychange', handleVisibilityOrHide);
    window.addEventListener('pagehide', handleVisibilityOrHide);

    return () => {
      observer.disconnect();
      document.removeEventListener('visibilitychange', handleVisibilityOrHide);
      window.removeEventListener('pagehide', handleVisibilityOrHide);
      if (!el.paused) el.pause();
      el.removeAttribute('src');
      el.load();
    };
  }, [retryKey]);

  const canPlaySource = !isHlsUrl || (typeof document !== 'undefined' &&
    Boolean(document.createElement('video').canPlayType('application/vnd.apple.mpegurl')));

  if (!canPlaySource || playbackError) {
    return (
      <div className="grid h-48 place-items-center rounded-xl border border-white/10 bg-slate-900 p-4 text-center text-xs text-slate-300">
        <div className="space-y-2">
          <p>{!canPlaySource ? 'تنسيق البث غير مدعوم على هذا المتصفح.' : 'تعذّر تشغيل الفيديو حالياً.'}</p>
          {playbackError && (
            <button
              type="button"
              onClick={() => {
                setPlaybackError(false);
                setRetryKey(k => k + 1);
              }}
              className="rounded-lg bg-blue-600 px-3 py-1.5 text-xs font-bold text-white"
            >
              إعادة المحاولة
            </button>
          )}
        </div>
      </div>
    );
  }

  return (
    <video
      key={retryKey}
      ref={videoRef}
      src={src}
      poster={poster && isSafeHttpsUrl(poster) ? poster : undefined}
      controls
      playsInline
      preload={getWebPreloadPolicy(nearViewport)}
      onPlay={() => {
        onRequestPlay(reelId);
        onFirstPlay();
      }}
      onError={() => setPlaybackError(true)}
      className="aspect-[9/16] max-h-[82dvh] w-full rounded-xl bg-black object-contain"
    />
  );
}

export default function ReelsPanel({ user }: { user: User }) {
  const [feedTab, setFeedTab] = useState<'all' | 'mine' | 'pending'>('all');
  const feedPageSize = 12;
  const [hasMoreApproved, setHasMoreApproved] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [activePlayingId, setActivePlayingId] = useState('');
  const lastApprovedDocRef = useRef<QueryDocumentSnapshot | null>(null);
  const hasPaginatedRef = useRef(false);
  const [reelsUploadAvailable, setReelsUploadAvailable] = useState<boolean | null>(null);
  const [isAdmin, setIsAdmin] = useState(false);

  const [approvedReels, setApprovedReels] = useState<ReelDoc[]>([]);
  const [extraApprovedReels, setExtraApprovedReels] = useState<ReelDoc[]>([]);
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
  const pendingUploadRef = useRef<{
    file: File; owner: string; reelId: string; uploadId: string;
    storagePath: string; videoUrl: string; submitted: boolean;
  } | null>(null);
  const attemptRef = useRef<AbortController | null>(null);
  const previewRef = useRef<HTMLVideoElement | null>(null);
  const [showUpload, setShowUpload] = useState(false);
  const [feedRevision, setFeedRevision] = useState(0);
  const [feedStatus, setFeedStatus] = useState<'loading'|'ready'|'error'>('loading');

  useEffect(() => {
    let active = true;
    fetch('/api/health', { cache: 'no-store' })
      .then(res => (res.ok ? res.json() : null))
      .then((payload: { reelsUploadAvailable?: boolean; reelsUploadMode?: string } | null) => {
        if (active) setReelsUploadAvailable(
          payload?.reelsUploadAvailable === true && payload.reelsUploadMode === 'cloudinary_signed'
        );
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
        thumbnailUrl: typeof item.get('thumbnailUrl') === 'string' ? String(item.get('thumbnailUrl')) : undefined,
        status: String(item.get('status') ?? 'pending'),
        publicationState: typeof item.get('publicationState') === 'string' ? String(item.get('publicationState')).toUpperCase() : undefined,
        likesCount: Math.max(0, Number(item.get('likesCount') ?? 0) || 0),
        commentsCount: Math.max(0, Number(item.get('commentsCount') ?? 0) || 0),
        viewsCount: Math.max(0, Number(item.get('viewsCount') ?? 0) || 0),
        createdAtMs: toTimestampMs(item.get('createdAt')),
      })).sort((a, b) => b.createdAtMs - a.createdAtMs);

    const stopApproved = onSnapshot(
      query(collection(db, 'reels'), where('status', '==', 'approved'), orderBy('createdAt', 'desc'), limit(feedPageSize)),
      snapshot => {
        const docs = parseDocs(snapshot.docs).filter(r => !r.publicationState || !HIDDEN_PUBLICATION_STATES.has(r.publicationState));
        setApprovedReels(docs);
        setFeedStatus('ready');
        if (!hasPaginatedRef.current) {
          lastApprovedDocRef.current = snapshot.docs[snapshot.docs.length - 1] ?? null;
          setHasMoreApproved(snapshot.docs.length >= feedPageSize);
        }
      },
      reason => { setFeedStatus('error'); setError(reason.message); }
    );

    const stopMine = onSnapshot(
      query(collection(db, 'reels'), where('ownerUid', '==', user.uid), limit(feedPageSize)),
      snapshot => setMyReels(
        parseDocs(snapshot.docs).filter(r => !['DELETING', 'DELETE_FAILED', 'DELETED', 'CANCELLED'].includes(r.publicationState ?? '') && r.status !== 'deleted' && r.status !== 'cancelled')
      ),
      reason => setError(reason.message)
    );

    let stopPending: (() => void) | undefined;
    if (isAdmin) {
      stopPending = onSnapshot(
        query(collection(db, 'reels'), where('status', '==', 'pending'), limit(feedPageSize)),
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
  }, [user.uid, isAdmin, feedPageSize, feedRevision]);

  const loadMoreApproved = useCallback(async () => {
    const cursor = lastApprovedDocRef.current;
    if (!cursor || loadingMore || !hasMoreApproved) return;
    hasPaginatedRef.current = true;
    setLoadingMore(true);
    try {
      const snap = await getDocs(
        query(
          collection(db, 'reels'),
          where('status', '==', 'approved'),
          orderBy('createdAt', 'desc'),
          startAfter(cursor),
          limit(feedPageSize)
        )
      );
      const nextDocs = snap.docs
        .map(item => ({
          id: item.id,
          ownerUid: String(item.get('ownerUid') ?? ''),
          caption: String(item.get('caption') ?? ''),
          videoUrl: typeof item.get('videoUrl') === 'string' ? String(item.get('videoUrl')) : '',
          thumbnailUrl: typeof item.get('thumbnailUrl') === 'string' ? String(item.get('thumbnailUrl')) : undefined,
          status: String(item.get('status') ?? 'pending'),
          publicationState: typeof item.get('publicationState') === 'string' ? String(item.get('publicationState')).toUpperCase() : undefined,
          likesCount: Math.max(0, Number(item.get('likesCount') ?? 0) || 0),
          commentsCount: Math.max(0, Number(item.get('commentsCount') ?? 0) || 0),
          viewsCount: Math.max(0, Number(item.get('viewsCount') ?? 0) || 0),
          createdAtMs: toTimestampMs(item.get('createdAt')),
        }))
        .filter(r => !r.publicationState || !HIDDEN_PUBLICATION_STATES.has(r.publicationState));
      setExtraApprovedReels(prev => {
        const seen = new Set(prev.map(p => p.id));
        return [...prev, ...nextDocs.filter(d => !seen.has(d.id))];
      });
      lastApprovedDocRef.current = snap.docs[snap.docs.length - 1] ?? null;
      setHasMoreApproved(snap.docs.length >= feedPageSize);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذّر تحميل المزيد من المقاطع.');
    } finally {
      setLoadingMore(false);
    }
  }, [feedPageSize, hasMoreApproved, loadingMore]);

  const allLoadedReels = useMemo(() => {
    const map = new Map<string, ReelDoc>();
    for (const item of [...approvedReels, ...extraApprovedReels, ...myReels, ...pendingReels]) {
      map.set(item.id, item);
    }
    return [...map.values()];
  }, [approvedReels, extraApprovedReels, myReels, pendingReels]);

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

  useEffect(() => {
    if (allLoadedReels.length === 0) return;
    let active = true;
    Promise.all(
      allLoadedReels.map(async reel => {
        try {
          const likeSnap = await getDoc(doc(db, 'reels', reel.id, 'likes', user.uid));
          return [reel.id, likeSnap.exists()] as const;
        } catch {
          return [reel.id, false] as const;
        }
      })
    ).then(entries => {
      if (active) setLikedIds(Object.fromEntries(entries));
    });
    return () => {
      active = false;
    };
  }, [allLoadedReels, user.uid]);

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

  const previewUrl = selectedVideo?.previewUrl;
  useEffect(() => () => {
    if (previewUrl) URL.revokeObjectURL(previewUrl);
  }, [previewUrl]);
  useEffect(() => () => {
    attemptRef.current?.abort();
    uploadXhrRef.current?.abort();
    pendingUploadRef.current = null;
  }, [user.uid]);

  const community = useMemo(() => {
    const byId = new Map<string, ReelDoc>();
    for (const item of [...approvedReels, ...extraApprovedReels]) {
      if (item.status !== 'approved' ||
          HIDDEN_PUBLICATION_STATES.has(item.publicationState ?? '')) continue;
      if (!byId.has(item.id)) byId.set(item.id, item);
    }
    return [...byId.values()];
  }, [approvedReels, extraApprovedReels]);
  const displayedReels = feedTab === 'mine' ? myReels :
    feedTab === 'pending' ? pendingReels : community;

  function refreshCommunity() {
    if (loadingMore) return;
    setFeedTab('all');
    setError('');
    setFeedStatus('loading');
    setExtraApprovedReels([]);
    hasPaginatedRef.current = false;
    lastApprovedDocRef.current = null;
    setHasMoreApproved(false);
    setFeedRevision(n => n + 1);
  }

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

    clearSelectedVideo();
    const normalizedType = file.type.toLowerCase().trim();
    if (!ALLOWED_VIDEO_TYPES.has(normalizedType)) {
      setError('اختر فيديو بصيغة MP4 أو WebM.');
      return;
    }
    if (file.size <= 0 || file.size > MAX_VIDEO_BYTES) {
      setError(file.size === 0 ? 'الملف فارغ.' : 'حجم الفيديو يتجاوز 100 ميغابايت.');
      return;
    }
    const previewUrl = URL.createObjectURL(file);
    setSelectedVideo({
      file,
      previewUrl,
      mimeType: normalizedType,
      sizeLabel: formatBytes(file.size),
    });
  }

  function clearSelectedVideo() {
    const pending = pendingUploadRef.current;
    pendingUploadRef.current = null;
    attemptRef.current?.abort();
    attemptRef.current = null;
    uploadXhrRef.current?.abort();
    uploadXhrRef.current = null;
    if (pending && pending.owner === user.uid && !pending.submitted) {
      void postAuthenticated(user, '/api/v1/reels/cancel', { reelId: pending.reelId }).catch(() => {});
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
      setError('رفع الريلز غير متاح حالياً. أعد المحاولة لاحقاً.');
      return;
    }

    if (attemptRef.current) return;
    const video = previewRef.current;
    if (!video || video.src !== selectedVideo.previewUrl || video.error ||
        !Number.isFinite(video.duration) || video.duration <= 0 || video.duration > 180) {
      setError('انتظر المعاينة واختر فيديو صالحاً لا يتجاوز 180 ثانية.');
      return;
    }
    const duration = Math.max(1, Math.round(video.duration * 1000));
    const pending = pendingUploadRef.current;
    if (pending && (pending.owner !== user.uid || pending.file !== selectedVideo.file)) {
      pendingUploadRef.current = null;
    }
    const attempt = new AbortController();
    attemptRef.current = attempt;
    const { signal } = attempt;
    const cleanCaption = captionDraft.trim().slice(0, 300);
    setError('');
    setNotice('');
    setUploadRetryAvailable(false);
    setUploadProgress(2);

    let preparedReelId = pendingUploadRef.current?.reelId ?? '';
    let uploadId = pendingUploadRef.current?.uploadId ?? '';
    let storagePath = pendingUploadRef.current?.storagePath ?? '';
    let uploadStage: 'prepare' | 'upload' | 'submit' = 'prepare';
    try {
      const reelId = preparedReelId || randomReelId();
      uploadId = uploadId || `up_${randomReelId().slice(0, 24)}`;
      let secureUrl = pendingUploadRef.current?.videoUrl ?? '';

      if (!secureUrl) {
        const prepared = await postAuthenticated<PreparedUploadResponse>(user, '/api/v1/reels/prepare', {
          reelId,
          uploadId,
          caption: cleanCaption,
          contentType: selectedVideo.mimeType,
        }, signal);
        if (signal.aborted) return;
        preparedReelId = prepared.reelId;
        storagePath = prepared.storagePath;
        pendingUploadRef.current = { file: selectedVideo.file, owner: user.uid, submitted: false,
          reelId: preparedReelId, uploadId, storagePath, videoUrl: '' };

        const uploadUrl = prepared.uploadUrl?.trim() ?? '';
        const params = prepared.uploadParams;
        const timestampStr = params?.timestamp === undefined || params?.timestamp === null
          ? ''
          : String(params.timestamp).trim();
      if (!isSafeHttpsUrl(uploadUrl) || !params?.apiKey || !timestampStr || !params.folder || !params.publicId || !params.signature) {
        throw new Error('بيانات الرفع الموقّعة من الخادم غير مكتملة.');
      }
      const expiresAtSec = Number(prepared.signatureExpiresAt ?? params.signatureExpiresAt ?? 0);
      if (Number.isFinite(expiresAtSec) && expiresAtSec > 0 && Math.floor(Date.now() / 1000) > expiresAtSec) {
        throw new Error('انتهت صلاحية توقيع الرفع؛ أعد المحاولة لتوليد توقيع جديد.');
      }

      uploadStage = 'upload';
      const maxAttempts = 3;
      let lastUploadError: Error | null = null;

      for (let count = 1; count <= maxAttempts; count++) {
        if (signal.aborted) return;
        try {
          secureUrl = await new Promise<string>((resolve, reject) => {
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
            xhr.timeout = 300_000;
            xhr.ontimeout = () => {
              if (uploadXhrRef.current === xhr) uploadXhrRef.current = null;
              reject(Object.assign(new Error('انتهت مهلة نقل الفيديو.'), { retryable: true }));
            };
            xhr.upload.onprogress = progressEvent => {
              if (signal.aborted) return;
              if (progressEvent.lengthComputable && progressEvent.total > 0) {
                const pct = Math.min(94, Math.max(5, Math.round((progressEvent.loaded / progressEvent.total) * 90)));
                setUploadProgress(pct);
              }
            };
            xhr.onload = () => {
              if (uploadXhrRef.current === xhr) uploadXhrRef.current = null;
              if (xhr.status >= 200 && xhr.status < 300) {
                try {
                  const parsed = JSON.parse(xhr.responseText) as { secure_url?: string };
                  if (parsed.secure_url && isSafeHttpsUrl(parsed.secure_url)) {
                    resolve(parsed.secure_url);
                  } else {
                    reject(Object.assign(new Error('لم يُرجع مزود الفيديو رابط تشغيل آمن.'), { retryable: false }));
                  }
                } catch {
                  reject(Object.assign(new Error('تعذّر تحليل استجابة الرفع السحابي.'), { retryable: false }));
                }
              } else {
                const st = xhr.status;
                const retryable = st === 408 || st === 500 || st === 502 || st === 503 || st === 504;
                if (st === 402 || st === 420 || st === 429) {
                  reject(Object.assign(new Error(`تم بلوغ الحد المجاني أو حد الطلبات لدى مزود التخزين Cloudinary (${st}). حاول لاحقاً أو راجع استهلاك الخطة المجانية.`), { retryable: false }));
                } else if (st === 413) {
                  reject(Object.assign(new Error(`حجم الفيديو يتجاوز الحد المسموح به (${st}). قلّل المدة أو الدقة وحاول مجدداً.`), { retryable: false }));
                } else if (st === 401 || st === 403) {
                  reject(Object.assign(new Error(`تعذر التحقق من صلاحيات أو توقيع الرفع لدى مزود التخزين (${st}). تحقق من إعدادات الخادم.`), { retryable: false }));
                } else {
                  reject(Object.assign(new Error(`فشل رفع الفيديو إلى التخزين السحابي (${st}).`), { retryable }));
                }
              }
            };
            xhr.onerror = () => {
              if (uploadXhrRef.current === xhr) uploadXhrRef.current = null;
              reject(Object.assign(new Error('انقطع الاتصال أثناء رفع الفيديو.'), { retryable: true }));
            };
            xhr.onabort = () => {
              if (uploadXhrRef.current === xhr) uploadXhrRef.current = null;
              reject(Object.assign(new Error('تم إلغاء رفع الفيديو.'), { retryable: false, aborted: true }));
            };
            xhr.send(formData);
          });
          if (signal.aborted) return;
          break;
        } catch (err) {
          const uploadErr = err instanceof Error ? err : new Error('تعذر رفع الفيديو.');
          lastUploadError = uploadErr;
          const retryable = Boolean((err as { retryable?: boolean })?.retryable);
          if (signal.aborted || !retryable || count >= maxAttempts) {
            throw uploadErr;
          }
          const baseDelay = Math.min(10_000, 800 * Math.pow(2, count - 1));
          const delayMs = Math.round(baseDelay + Math.random() * baseDelay * 0.25);
          await new Promise(r => setTimeout(r, delayMs));
        }
      }

        if (!secureUrl) {
          throw lastUploadError ?? new Error('تعذر رفع الفيديو.');
        }
        pendingUploadRef.current = { file: selectedVideo.file, owner: user.uid, submitted: false,
          reelId: preparedReelId, uploadId, storagePath, videoUrl: secureUrl };
      }

      if (signal.aborted) return;
      if (pendingUploadRef.current) pendingUploadRef.current.submitted = true;
      uploadStage = 'submit';
      void uploadStage;
      setUploadProgress(96);
      try {
        await postAuthenticated(user, '/api/v1/reels/submit', {
          reelId: preparedReelId,
          uploadId,
          caption: cleanCaption,
          contentType: selectedVideo.mimeType,
          storagePath,
          videoUrl: secureUrl,
          duration,
        }, signal);
      } catch (submitErr) {
        if (signal.aborted) return;
        // Recover cleanly if server committed right before a timeout / dropped response (PUB-09).
        const statusCheck = await postAuthenticated<{ exists?: boolean; status?: string; publicationState?: string }>(
          user,
          '/api/v1/reels/status',
          { reelId: preparedReelId }, signal
        ).catch(() => null);
        if (signal.aborted) return;
        if (
          !statusCheck
          || !['pending', 'approved'].includes(String(statusCheck.status ?? ''))
        ) {
          throw submitErr;
        }
      }

      if (signal.aborted) return;
      pendingUploadRef.current = null;
      clearSelectedVideo();
      setShowUpload(false);
      setCaptionDraft('');
      setNotice('تم رفع الفيديو وإرساله بنجاح للمراجعة.');
      setFeedTab('mine');
    } catch (reason) {
      if (signal.aborted) return;
      const wasAborted = Boolean((reason as { aborted?: boolean })?.aborted);
      if (wasAborted && preparedReelId) {
        pendingUploadRef.current = null;
        void postAuthenticated(user, '/api/v1/reels/cancel', { reelId: preparedReelId }).catch(() => {});
      }
      setUploadProgress(null);
      setUploadRetryAvailable(true);
      setError(reason instanceof Error ? reason.message : 'تعذر رفع الفيديو.');
    } finally {
      if (attemptRef.current === attempt) attemptRef.current = null;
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
            onClick={() => setFeedTab('all')}
            aria-pressed={feedTab === 'all'}
            className={`rounded-xl px-4 py-2 text-xs font-bold ${feedTab === 'all' ? 'bg-blue-600 text-white' : 'bg-white/5 text-slate-300'}`}
          >
            لك · ريلز ({community.length})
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

      <div className="flex items-center justify-center gap-3">
        <button type="button" className="rounded-full bg-teal-300 px-5 py-3 font-bold text-slate-950"
          aria-expanded={showUpload} disabled={uploadProgress !== null}
          onClick={() => setShowUpload(v => !v)}>
          {showUpload ? 'إخفاء نموذج الرفع' : '+ نشر ريل جديد'}
        </button>
        <button type="button" className="p-3" disabled={loadingMore}
          onClick={refreshCommunity}>تحديث المجتمع</button>
      </div>
      <form hidden={!showUpload} onSubmit={submitReelUpload} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h4 className="font-bold">نشر ريل جديد · MP4 أو WebM · 180 ثانية · 100 ميغابايت</h4>
          <span className={`rounded-full px-3 py-1 text-[11px] font-semibold ${reelsUploadAvailable ? 'bg-emerald-500/15 text-emerald-300' : 'bg-amber-500/15 text-amber-200'}`}>
            {reelsUploadAvailable === null
              ? 'جارٍ فحص حالة التخزين…'
              : reelsUploadAvailable
                ? 'يمكنك اختيار فيديو للرفع'
                : 'رفع الفيديو غير متاح حالياً'}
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
              disabled={uploadProgress === 96}
              onClick={clearSelectedVideo}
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
              ref={previewRef}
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
            يمكنك اختيار فيديو ومعاينته محلياً هنا. لرفع الفيديو وحفظه سحابياً دون ترقية Firebase إلى Blaze، يتطلب تفعيل مزود Cloudinary المجاني (بدون بطاقة بنكية) بموافقتك وضبط متغيراته على الخادم.
          </p>
        )}

        <div className="flex flex-wrap gap-2">
          <button
            type="submit"
            disabled={!selectedVideo || reelsUploadAvailable !== true || uploadProgress !== null}
            className="rounded-xl bg-blue-600 px-5 py-3 text-xs font-bold text-white disabled:cursor-not-allowed disabled:opacity-40"
          >
            {uploadProgress !== null ? 'جارٍ رفع الفيديو وإرساله للمراجعة…' : 'إرسال للمراجعة'}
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

      {feedTab === 'all' && feedStatus !== 'ready' ? (
        <p role="status">{feedStatus === 'loading' ? 'جارٍ تحميل الريلز…' : 'تعذّر تحميل الريلز.'}</p>
      ) : displayedReels.length === 0 ? (
        <div className="rounded-2xl border border-dashed border-white/15 bg-slate-950/40 p-8 text-center">
          <p className="font-bold text-slate-200">
            {feedTab === 'mine'
              ? 'لم تنشر أي مقاطع فيديو بعد.'
              : feedTab === 'pending'
                ? 'لا توجد مقاطع بانتظار المراجعة.'
                : 'لا توجد ريلز بعد'}
          </p>
          <p className="mt-2 text-xs text-slate-400">
            اختر فيديو من معرضك لمعاينته أو تصفّح ريلز مجتمع IMI.
          </p>
          <p className="mt-2">
            <button type="button" onClick={refreshCommunity} disabled={loadingMore}
              className="px-4 py-3 text-teal-300">تصفّح المجتمع</button>
          </p>
        </div>
      ) : (
        <div className="mx-auto grid max-w-lg grid-cols-1 gap-4">
          {displayedReels.map(reel => {
            const creator = creators[reel.ownerUid];
            const authorLabel = creator?.username
              ? `@${creator.username}`
              : (creator?.displayName || `عضو ${reel.ownerUid.slice(0, 6)}`);
            const isMine = reel.ownerUid === user.uid;
            const isLiked = likedIds[reel.id] === true;
            const isFollowing = followingMap[reel.ownerUid] === true;

            return (
              <article key={reel.id} className="flex flex-col justify-between space-y-3 rounded-2xl border border-white/10 bg-slate-950/70 p-4">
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

                  {isSafeHttpsUrl(reel.videoUrl) ? (
                    <ReelVideoPlayer
                      reelId={reel.id}
                      src={reel.videoUrl}
                      poster={reel.thumbnailUrl}
                      activePlayingId={activePlayingId}
                      onRequestPlay={setActivePlayingId}
                      onFirstPlay={() => void recordViewOnce(reel.id)}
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

      {feedTab === 'all' && hasMoreApproved && (
        <div className="flex justify-center">
          <button
            type="button"
            disabled={loadingMore}
            onClick={() => void loadMoreApproved()}
            className="rounded-xl border border-white/15 bg-white/5 px-5 py-2.5 text-xs font-semibold text-slate-200 hover:bg-white/10 disabled:opacity-50"
          >
            {loadingMore ? 'جارٍ التحميل…' : 'عرض مقاطع أكثر'}
          </button>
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
