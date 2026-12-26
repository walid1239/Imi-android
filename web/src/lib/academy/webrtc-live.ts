'use client';

/**
 * Standalone WebRTC 1-to-N P2P broadcast & automatic private local recording engine
 * for IMI Academy Live ($0 Firebase Spark budget).
 *
 * Completely isolated from the Calls subsystem.
 * Honest free-tier P2P limits:
 *   - Maximum 6 concurrent viewers per teacher device uplink (no paid SFU).
 *   - Uses public STUN servers by default; restrictive NATs may fail without TURN.
 *   - Local recording uses browser MediaRecorder + IndexedDB chunks (teacher A/V only;
 *     stays completely private on the teacher's device until Save & Publish or Delete).
 */

import {
  addDoc,
  collection,
  doc,
  Firestore,
  onSnapshot,
  serverTimestamp,
  setDoc,
  updateDoc,
  Unsubscribe,
} from 'firebase/firestore';

export const MAX_P2P_VIEWERS = 6;
export const MAX_LOCAL_RECORDING_BYTES = 95 * 1024 * 1024;
export const TEMP_REPLAYS_DB_NAME = 'imi_academy_temp_replays';
export const TEMP_REPLAYS_STORE = 'chunks';

export type RecordingDurationTarget = 'auto' | 15 | 30 | 45 | 60;

export function planAdaptiveBitrate(durationTarget: RecordingDurationTarget): {
  videoBitsPerSecond: number;
  audioBitsPerSecond: number;
} {
  // Keep projected total output safely under 90 MB (within 95 MB Cloudinary ceiling)
  switch (durationTarget) {
    case 15:
      return { videoBitsPerSecond: 720_000, audioBitsPerSecond: 64_000 };
    case 30:
      return { videoBitsPerSecond: 340_000, audioBitsPerSecond: 48_000 };
    case 45:
      return { videoBitsPerSecond: 215_000, audioBitsPerSecond: 40_000 };
    case 60:
      return { videoBitsPerSecond: 160_000, audioBitsPerSecond: 32_000 };
    case 'auto':
    default:
      return { videoBitsPerSecond: 500_000, audioBitsPerSecond: 64_000 };
  }
}

export interface LocalRecordingSupport {
  supported: boolean;
  mimeType: string;
  reason?: string;
}

export function detectLocalRecordingSupport(): LocalRecordingSupport {
  if (typeof window === 'undefined' || typeof MediaRecorder === 'undefined') {
    return {
      supported: false,
      mimeType: '',
      reason: 'MediaRecorder is not supported on this browser.',
    };
  }
  const preferredTypes = [
    'video/webm;codecs=vp9,opus',
    'video/webm;codecs=vp8,opus',
    'video/webm',
    'video/mp4',
  ];
  for (const mime of preferredTypes) {
    if (typeof MediaRecorder.isTypeSupported === 'function' && MediaRecorder.isTypeSupported(mime)) {
      return { supported: true, mimeType: mime };
    }
  }
  return { supported: true, mimeType: '' };
}

function openTempReplaysDb(): Promise<IDBDatabase | null> {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null);
  return new Promise(resolve => {
    try {
      const req = indexedDB.open(TEMP_REPLAYS_DB_NAME, 1);
      req.onupgradeneeded = () => {
        const database = req.result;
        if (!database.objectStoreNames.contains(TEMP_REPLAYS_STORE)) {
          const store = database.createObjectStore(TEMP_REPLAYS_STORE, {
            keyPath: 'id',
            autoIncrement: true,
          });
          store.createIndex('sessionId', 'sessionId', { unique: false });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

async function appendIdbChunk(sessionId: string, seq: number, blob: Blob): Promise<void> {
  if (!sessionId || blob.size <= 0) return;
  const database = await openTempReplaysDb();
  if (!database) return;
  await new Promise<void>(resolve => {
    try {
      const tx = database.transaction(TEMP_REPLAYS_STORE, 'readwrite');
      tx.objectStore(TEMP_REPLAYS_STORE).add({
        sessionId,
        seq,
        blob,
        createdAt: Date.now(),
      });
      tx.oncomplete = () => {
        database.close();
        resolve();
      };
      tx.onerror = () => {
        database.close();
        resolve();
      };
      tx.onabort = () => {
        database.close();
        resolve();
      };
    } catch {
      database.close();
      resolve();
    }
  });
}

export async function clearSessionTempRecording(sessionId: string): Promise<void> {
  if (!sessionId) return;
  const database = await openTempReplaysDb();
  if (!database) return;
  await new Promise<void>(resolve => {
    try {
      const tx = database.transaction(TEMP_REPLAYS_STORE, 'readwrite');
      const store = tx.objectStore(TEMP_REPLAYS_STORE);
      const idx = store.index('sessionId');
      const cursorReq = idx.openKeyCursor(IDBKeyRange.only(sessionId));
      cursorReq.onsuccess = () => {
        const cursor = cursorReq.result;
        if (cursor) {
          store.delete(cursor.primaryKey);
          cursor.continue();
        }
      };
      tx.oncomplete = () => {
        database.close();
        resolve();
      };
      tx.onerror = () => {
        database.close();
        resolve();
      };
      tx.onabort = () => {
        database.close();
        resolve();
      };
    } catch {
      database.close();
      resolve();
    }
  });
}

async function readIdbChunks(sessionId: string): Promise<Blob[]> {
  if (!sessionId) return [];
  const database = await openTempReplaysDb();
  if (!database) return [];
  return new Promise<Blob[]>(resolve => {
    try {
      const tx = database.transaction(TEMP_REPLAYS_STORE, 'readonly');
      const idx = tx.objectStore(TEMP_REPLAYS_STORE).index('sessionId');
      const req = idx.getAll(IDBKeyRange.only(sessionId));
      req.onsuccess = () => {
        const rows = (req.result as Array<{ seq?: number; blob?: Blob }> | undefined) ?? [];
        rows.sort((a, b) => (a.seq ?? 0) - (b.seq ?? 0));
        database.close();
        resolve(rows.map(r => r.blob).filter((b): b is Blob => Boolean(b && b.size > 0)));
      };
      req.onerror = () => {
        database.close();
        resolve([]);
      };
    } catch {
      database.close();
      resolve([]);
    }
  });
}

export const DEFAULT_ICE_SERVERS: RTCIceServer[] = [
  { urls: ['stun:stun.l.google.com:19302', 'stun:stun1.l.google.com:19302'] },
];

export async function fetchAcademyIceServers(
  idToken: string,
): Promise<{ iceServers: RTCIceServer[]; turnAvailable: boolean }> {
  try {
    const res = await fetch('/api/v1/calls/turn-credentials', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${idToken}`,
      },
      body: '{}',
    });
    if (!res.ok) {
      return { iceServers: DEFAULT_ICE_SERVERS, turnAvailable: false };
    }
    const json = (await res.json().catch(() => null)) as {
      ok?: boolean;
      data?: { iceServers?: RTCIceServer[]; turnAvailable?: boolean; relayConfigured?: boolean };
    } | null;
    const servers = json?.ok && Array.isArray(json.data?.iceServers)
      ? json.data!.iceServers.filter(s => Boolean(s?.urls))
      : [];
    if (servers.length === 0) {
      return { iceServers: DEFAULT_ICE_SERVERS, turnAvailable: false };
    }
    const turnAvailable = json?.data?.turnAvailable === true || json?.data?.relayConfigured === true;
    return { iceServers: servers, turnAvailable };
  } catch {
    return { iceServers: DEFAULT_ICE_SERVERS, turnAvailable: false };
  }
}

export interface RecordingMeterStats {
  bytes: number;
  elapsedSec: number;
  overBudget: boolean;
}

export class LocalTemporaryRecorder {
  private recorder: MediaRecorder | null = null;
  private chunks: Blob[] = [];
  private startedAt = 0;
  private mimeType = 'video/webm';
  private sessionId = '';
  private seq = 0;
  private totalBytes = 0;
  private writeChain: Promise<void> = Promise.resolve();

  get isRecording(): boolean {
    return this.recorder?.state === 'recording';
  }

  start(
    stream: MediaStream,
    options?: {
      sessionId?: string;
      durationTarget?: RecordingDurationTarget;
      onChunkStats?: (stats: RecordingMeterStats) => void;
    },
  ): LocalRecordingSupport {
    const support = detectLocalRecordingSupport();
    if (!support.supported) return support;
    this.chunks = [];
    this.seq = 0;
    this.totalBytes = 0;
    this.sessionId = options?.sessionId ?? '';
    this.mimeType = support.mimeType || 'video/webm';
    this.writeChain = Promise.resolve();

    const bitrate = planAdaptiveBitrate(options?.durationTarget ?? 'auto');
    try {
      this.recorder = this.createRecorderWithFallback(stream, support.mimeType, bitrate);
      this.recorder.ondataavailable = (ev: BlobEvent) => {
        if (ev.data && ev.data.size > 0) {
          this.chunks.push(ev.data);
          this.totalBytes += ev.data.size;
          const sid = this.sessionId;
          const currentSeq = this.seq++;
          const piece = ev.data;
          if (sid) {
            this.writeChain = this.writeChain.then(() => appendIdbChunk(sid, currentSeq, piece));
          }
          options?.onChunkStats?.({
            bytes: this.totalBytes,
            elapsedSec: Math.max(0, Math.round((Date.now() - this.startedAt) / 1000)),
            overBudget: this.totalBytes > MAX_LOCAL_RECORDING_BYTES,
          });
        }
      };
      this.startedAt = Date.now();
      this.recorder.start(1000);
      return support;
    } catch (err) {
      this.recorder = null;
      return {
        supported: false,
        mimeType: '',
        reason: err instanceof Error ? err.message : 'Unable to start local recording.',
      };
    }
  }

  private createRecorderWithFallback(
    stream: MediaStream,
    mimeType: string,
    bitrate: { videoBitsPerSecond: number; audioBitsPerSecond: number },
  ): MediaRecorder {
    const attempts: MediaRecorderOptions[] = [];
    if (mimeType) {
      attempts.push({ mimeType, ...bitrate });
      attempts.push({ mimeType });
    }
    attempts.push({ ...bitrate });
    for (const opts of attempts) {
      try {
        return new MediaRecorder(stream, opts);
      } catch {
        // try simpler options
      }
    }
    return new MediaRecorder(stream);
  }

  stop(): Promise<{ blob: Blob; durationSec: number; mimeType: string } | null> {
    const rec = this.recorder;
    if (!rec || rec.state === 'inactive') {
      return Promise.resolve(null);
    }
    const sid = this.sessionId;
    return new Promise(resolve => {
      rec.onstop = () => {
        const finalize = async () => {
          await this.writeChain.catch(() => undefined);
          const durationSec = Math.max(1, Math.round((Date.now() - this.startedAt) / 1000));
          let parts = this.chunks;
          if (parts.length === 0 && sid) {
            parts = await readIdbChunks(sid);
          }
          const resolvedMime = rec.mimeType || this.mimeType || 'video/webm';
          const blob = new Blob(parts, { type: resolvedMime });
          this.chunks = [];
          this.recorder = null;
          if (blob.size <= 0) {
            resolve(null);
            return;
          }
          resolve({ blob, durationSec, mimeType: blob.type || 'video/webm' });
        };
        void finalize();
      };
      try {
        rec.stop();
      } catch {
        this.recorder = null;
        resolve(null);
      }
    });
  }

  discard() {
    const sid = this.sessionId;
    if (this.recorder && this.recorder.state !== 'inactive') {
      try {
        this.recorder.onstop = null;
        this.recorder.stop();
      } catch {
        // ignore stop errors on discard
      }
    }
    this.recorder = null;
    this.chunks = [];
    this.totalBytes = 0;
    if (sid) {
      void this.writeChain.then(() => clearSessionTempRecording(sid)).catch(() => undefined);
    }
  }
}

export interface SignedUploadParams {
  uploadUrl: string;
  apiKey: string;
  timestamp: number;
  folder: string;
  publicId: string;
  signature: string;
}

export function uploadBlobWithProgress(
  blob: Blob,
  params: SignedUploadParams,
  onProgress: (percent: number) => void,
): Promise<{ secureUrl: string; durationSec?: number }> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', params.uploadUrl, true);
    xhr.upload.onprogress = ev => {
      if (ev.lengthComputable && ev.total > 0) {
        onProgress(Math.min(100, Math.round((ev.loaded / ev.total) * 100)));
      }
    };
    xhr.onload = () => {
      if (xhr.status < 200 || xhr.status >= 300) {
        reject(new Error(`Cloudinary upload failed (HTTP ${xhr.status}).`));
        return;
      }
      try {
        const parsed = JSON.parse(xhr.responseText) as { secure_url?: string; duration?: number };
        if (!parsed.secure_url || !parsed.secure_url.startsWith('https://')) {
          reject(new Error('Upload succeeded without a valid HTTPS secure_url.'));
          return;
        }
        resolve({
          secureUrl: parsed.secure_url,
          durationSec: typeof parsed.duration === 'number' ? Math.round(parsed.duration) : undefined,
        });
      } catch {
        reject(new Error('Invalid JSON response from storage provider.'));
      }
    };
    xhr.onerror = () => reject(new Error('Network error while uploading recording.'));
    const form = new FormData();
    const ext = blob.type.includes('mp4') ? 'mp4' : 'webm';
    form.append('file', blob, `${params.publicId}.${ext}`);
    form.append('api_key', params.apiKey);
    form.append('timestamp', String(params.timestamp));
    form.append('folder', params.folder);
    form.append('public_id', params.publicId);
    form.append('signature', params.signature);
    xhr.send(form);
  });
}

export class AcademyWebRtcBroadcaster {
  private peers = new Map<string, RTCPeerConnection>();
  private peerUnsubs = new Map<string, Unsubscribe>();
  private lastOffers = new Map<string, string>();
  private disconnectTimeouts = new Map<string, ReturnType<typeof setTimeout>>();
  private unsubs: Unsubscribe[] = [];
  private disposed = false;

  constructor(
    private db: Firestore,
    private sessionId: string,
    private localStream: MediaStream,
    private onViewerCountChange: (count: number) => void,
    private iceServers: RTCIceServer[] = DEFAULT_ICE_SERVERS,
  ) {}

  start(): void {
    const viewersCol = collection(this.db, 'teacherLiveSessions', this.sessionId, 'viewers');
    const unsubViewers = onSnapshot(viewersCol, snap => {
      if (this.disposed) return;
      for (const change of snap.docChanges()) {
        const viewerUid = change.doc.id;
        if (change.type === 'added' || change.type === 'modified') {
          const data = change.doc.data() as {
            offer?: { type: RTCSdpType; sdp: string };
            answer?: { type: RTCSdpType; sdp: string };
          };
          if (!data.offer?.sdp || data.answer?.sdp) continue;
          const prevOffer = this.lastOffers.get(viewerUid);
          if (prevOffer === data.offer.sdp && this.peers.has(viewerUid)) continue;
          this.lastOffers.set(viewerUid, data.offer.sdp);
          if (this.peers.has(viewerUid)) {
            this.removePeer(viewerUid);
          }
          if (this.peers.size >= MAX_P2P_VIEWERS) continue;
          void this.handleViewerOffer(viewerUid, data.offer);
        }
        if (change.type === 'removed') {
          this.lastOffers.delete(viewerUid);
          this.removePeer(viewerUid);
        }
      }
    });
    this.unsubs.push(unsubViewers);
  }

  private removePeer(viewerUid: string): void {
    const t = this.disconnectTimeouts.get(viewerUid);
    if (t) {
      clearTimeout(t);
      this.disconnectTimeouts.delete(viewerUid);
    }
    const candUnsub = this.peerUnsubs.get(viewerUid);
    if (candUnsub) {
      try { candUnsub(); } catch {}
      this.peerUnsubs.delete(viewerUid);
    }
    const pc = this.peers.get(viewerUid);
    if (pc) {
      try { pc.close(); } catch {}
      this.peers.delete(viewerUid);
      this.onViewerCountChange(this.peers.size);
    }
  }

  private async handleViewerOffer(viewerUid: string, offer: { type: RTCSdpType; sdp: string }): Promise<void> {
    const pc = new RTCPeerConnection({ iceServers: this.iceServers });
    this.peers.set(viewerUid, pc);
    this.onViewerCountChange(this.peers.size);

    for (const track of this.localStream.getTracks()) {
      pc.addTrack(track, this.localStream);
    }

    const viewerRef = doc(this.db, 'teacherLiveSessions', this.sessionId, 'viewers', viewerUid);
    const teacherCandCol = collection(viewerRef, 'teacherCandidates');
    const viewerCandCol = collection(viewerRef, 'viewerCandidates');
    const pendingCandidates: RTCIceCandidateInit[] = [];
    let remoteApplied = false;

    pc.onicecandidate = ev => {
      if (ev.candidate && !this.disposed) {
        void addDoc(teacherCandCol, {
          candidate: ev.candidate.candidate,
          sdpMid: ev.candidate.sdpMid ?? '',
          sdpMLineIndex: ev.candidate.sdpMLineIndex ?? 0,
        }).catch(() => {});
      }
    };

    pc.onconnectionstatechange = () => {
      const state = pc.connectionState;
      if (state === 'failed' || state === 'closed') {
        this.removePeer(viewerUid);
      } else if (state === 'disconnected') {
        const existing = this.disconnectTimeouts.get(viewerUid);
        if (!existing) {
          const timer = setTimeout(() => {
            this.disconnectTimeouts.delete(viewerUid);
            if (pc.connectionState === 'disconnected' || pc.connectionState === 'failed' || pc.connectionState === 'closed') {
              this.removePeer(viewerUid);
            }
          }, 5500);
          this.disconnectTimeouts.set(viewerUid, timer);
        }
      } else if (state === 'connected') {
        const existing = this.disconnectTimeouts.get(viewerUid);
        if (existing) {
          clearTimeout(existing);
          this.disconnectTimeouts.delete(viewerUid);
        }
      }
    };

    const unsubCand = onSnapshot(viewerCandCol, candSnap => {
      if (this.disposed) return;
      for (const change of candSnap.docChanges()) {
        if (change.type === 'added') {
          const c = change.doc.data() as { candidate?: string; sdpMid?: string; sdpMLineIndex?: number };
          if (!c.candidate) continue;
          const init: RTCIceCandidateInit = {
            candidate: c.candidate,
            sdpMid: c.sdpMid ?? '',
            sdpMLineIndex: c.sdpMLineIndex ?? 0,
          };
          if (remoteApplied) {
            void pc.addIceCandidate(new RTCIceCandidate(init)).catch(() => {});
          } else {
            pendingCandidates.push(init);
          }
        }
      }
    });
    this.peerUnsubs.set(viewerUid, unsubCand);

    try {
      await pc.setRemoteDescription(new RTCSessionDescription(offer));
      remoteApplied = true;
      for (const queued of pendingCandidates.splice(0, pendingCandidates.length)) {
        await pc.addIceCandidate(new RTCIceCandidate(queued)).catch(() => {});
      }
      const answer = await pc.createAnswer();
      await pc.setLocalDescription(answer);
      await updateDoc(viewerRef, {
        answer: { type: answer.type, sdp: answer.sdp ?? '' },
        answeredAt: serverTimestamp(),
      });
    } catch {
      this.removePeer(viewerUid);
    }
  }

  stop(): void {
    this.disposed = true;
    for (const t of this.disconnectTimeouts.values()) {
      clearTimeout(t);
    }
    this.disconnectTimeouts.clear();
    this.lastOffers.clear();
    for (const u of this.unsubs) {
      try { u(); } catch {}
    }
    this.unsubs = [];
    for (const u of this.peerUnsubs.values()) {
      try { u(); } catch {}
    }
    this.peerUnsubs.clear();
    for (const pc of this.peers.values()) {
      try { pc.close(); } catch {}
    }
    this.peers.clear();
    this.onViewerCountChange(0);
  }
}

export class AcademyWebRtcViewer {
  private pc: RTCPeerConnection | null = null;
  private unsubs: Unsubscribe[] = [];
  private disposed = false;

  constructor(
    private db: Firestore,
    private sessionId: string,
    private viewerUid: string,
    private onRemoteStream: (stream: MediaStream) => void,
    private onStateChange: (state: string) => void,
    private iceServers: RTCIceServer[] = DEFAULT_ICE_SERVERS,
  ) {}

  async join(): Promise<void> {
    const pc = new RTCPeerConnection({ iceServers: this.iceServers });
    this.pc = pc;
    pc.addTransceiver('video', { direction: 'recvonly' });
    pc.addTransceiver('audio', { direction: 'recvonly' });

    const remoteStream = new MediaStream();
    pc.ontrack = ev => {
      const tracks = ev.streams[0]?.getTracks() ?? [ev.track];
      for (const track of tracks) {
        if (!remoteStream.getTracks().some(existing => existing.id === track.id)) {
          remoteStream.addTrack(track);
        }
      }
      this.onRemoteStream(new MediaStream(remoteStream.getTracks()));
    };
    pc.onconnectionstatechange = () => this.onStateChange(pc.connectionState);

    const viewerRef = doc(this.db, 'teacherLiveSessions', this.sessionId, 'viewers', this.viewerUid);
    const viewerCandCol = collection(viewerRef, 'viewerCandidates');
    const teacherCandCol = collection(viewerRef, 'teacherCandidates');

    const pendingCandidates: RTCIceCandidateInit[] = [];
    let remoteApplied = false;

    pc.onicecandidate = ev => {
      if (ev.candidate && !this.disposed) {
        void addDoc(viewerCandCol, {
          candidate: ev.candidate.candidate,
          sdpMid: ev.candidate.sdpMid ?? '',
          sdpMLineIndex: ev.candidate.sdpMLineIndex ?? 0,
        }).catch(() => {});
      }
    };

    const offer = await pc.createOffer();
    await pc.setLocalDescription(offer);
    await setDoc(viewerRef, {
      viewerUid: this.viewerUid,
      offer: { type: offer.type, sdp: offer.sdp ?? '' },
      createdAt: serverTimestamp(),
    });

    let answerApplied = false;
    const unsubDoc = onSnapshot(viewerRef, snap => {
      if (this.disposed) return;
      const data = snap.data() as { answer?: { type: RTCSdpType; sdp: string } } | undefined;
      if (data?.answer?.sdp && !answerApplied) {
        answerApplied = true;
        void pc
          .setRemoteDescription(new RTCSessionDescription(data.answer))
          .then(async () => {
            remoteApplied = true;
            for (const queued of pendingCandidates.splice(0, pendingCandidates.length)) {
              await pc.addIceCandidate(new RTCIceCandidate(queued)).catch(() => {});
            }
          })
          .catch(() => {});
      }
    });
    const unsubCand = onSnapshot(teacherCandCol, snap => {
      if (this.disposed) return;
      for (const change of snap.docChanges()) {
        if (change.type === 'added') {
          const c = change.doc.data() as { candidate?: string; sdpMid?: string; sdpMLineIndex?: number };
          if (!c.candidate) continue;
          const init: RTCIceCandidateInit = {
            candidate: c.candidate,
            sdpMid: c.sdpMid ?? '',
            sdpMLineIndex: c.sdpMLineIndex ?? 0,
          };
          if (remoteApplied) {
            void pc.addIceCandidate(new RTCIceCandidate(init)).catch(() => {});
          } else {
            pendingCandidates.push(init);
          }
        }
      }
    });
    this.unsubs.push(unsubDoc, unsubCand);
  }

  leave(): void {
    this.disposed = true;
    for (const u of this.unsubs) {
      try { u(); } catch {}
    }
    this.unsubs = [];
    if (this.pc) {
      try { this.pc.close(); } catch {}
      this.pc = null;
    }
  }
}
