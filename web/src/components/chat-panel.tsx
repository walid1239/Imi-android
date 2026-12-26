'use client';

import { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import Image from 'next/image';
import { User } from 'firebase/auth';
import {
  collection, doc, documentId, endAt, getDoc, getDocs, limit, onSnapshot, orderBy, query, serverTimestamp,
  setDoc, startAfter, startAt, where, writeBatch, Timestamp
} from 'firebase/firestore';
import { db } from '@/lib/firebase/client';
import { postAuthenticated } from '@/lib/api';
import {
  buildKeyAnnouncement,
  computeSafetyNumber,
  decryptGroupMessage,
  decryptMessage,
  encodeBase64Url,
  encryptGroupMessage,
  encryptPairwise,
  generateGroupKey,
  loadOrCreateWebIdentityKeyPair,
  loadWebGroupKey,
  isEncryptedMessage,
  isGroupEncryptedMessage,
  isGroupKeyEnvelope,
  isKeyAnnouncement,
  parseGroupMessageEpoch,
  parseKeyAnnouncement,
  saveWebGroupKey,
  unwrapGroupKeyFromMember,
  wrapGroupKeyForMember,
  decodeBase64Url,
  type E2eeKeyPair,
  type WebKeyStorageMode,
} from '@/lib/e2ee';
import {
  buildKeyAnnouncementMessageId,
  classifyMessagingError,
  computeMessageDeliveryState,
  createClientMessageId,
  createDoubleTapGuard,
  extractTimestampMillis,
  isPresenceActive,
  mergeAndOrderMessages,
  normalizeMessageRecord,
  sanitizeReplyPayload,
  shouldAdvanceCursor,
  shouldEmitTyping,
  validateOutboundText,
  type NormalizedChatMessage,
} from '@/lib/messaging/chat-engine-core.mjs';
import {
  applyDeltaSyncBatch,
  summarizeOfflineSyncState,
  type SyncCapableMessage,
} from '@/lib/messaging/sync-engine-core.mjs';
import {
  addWebTombstone,
  enqueueWebOutbox,
  listWebOutbox,
  listWebTombstoneIds,
  loadWebSyncCursor,
  markWebOutboxSending,
  removeWebOutbox,
  saveWebSyncCursor,
  subscribeSyncBroadcast,
  updateWebOutboxFailure,
  type WebOutboxEntry,
} from '@/lib/messaging/web-offline-store';
import CallControls from '@/components/call-controls';

type Conversation = {
  id: string;
  participants: string[];
  lastMessage: string;
  lastMessageAt: Timestamp | null;
  type?: string;
  name?: string;
  status?: string;
  keyEpoch?: number;
};
type PublicProfile = { uid: string; displayName: string; city?: string; photoPath?: string };
type Message = SyncCapableMessage & {
  createdAt: Timestamp | null;
  editedAt?: Timestamp | null;
};

function timeLabel(value: unknown) {
  const ms = extractTimestampMillis(value);
  if (!ms) return '';
  return new Intl.DateTimeFormat('ar', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: 'short' }).format(new Date(ms));
}

function outboxToDisplayMessage(entry: WebOutboxEntry): Message {
  const status: NormalizedChatMessage['status'] =
    entry.state === 'PERMANENT_FAILURE' || entry.state === 'RETRYABLE_FAILURE'
      ? 'failed'
      : 'sending';
  return {
    id: entry.clientMessageId,
    senderUid: entry.ownerUid,
    type: 'text',
    text: entry.text,
    createdAt: Timestamp.fromMillis(entry.createdAtMillis),
    clientCreatedAtMillis: entry.createdAtMillis,
    clientMessageId: entry.clientMessageId,
    replyToId: entry.replyToId,
    replyToText: entry.replyToText,
    replyToSender: entry.replyToSender,
    editedAt: null,
    status,
    hasPendingWrites: true,
    isFromCache: true,
    errorCode: entry.lastErrorCode,
    errorMessage: entry.lastErrorMessage,
    retryable: entry.state !== 'PERMANENT_FAILURE',
  };
}

type ChatTarget = { id: string; peer: string };
function conversationRow(item: {id: string; get: (key:string) => unknown}): Conversation {
  return {
    id: item.id,
    participants: (item.get('participants') as string[]) ?? [],
    lastMessage: (item.get('lastMessage') as string) ?? '',
    lastMessageAt: (item.get('lastMessageAt') as Timestamp) ?? null,
    type: String(item.get('type') ?? 'direct'),
    name: String(item.get('name') ?? ''),
    status: String(item.get('status') ?? 'active'),
    keyEpoch: Number(item.get('keyEpoch') || 1),
  };
}
function matchesTarget(row: Conversation, uid: string, target: ChatTarget) {
  return row.id === target.id && row.type === 'direct' &&
    row.status === 'active' && row.participants.length === 2 &&
    row.participants.includes(uid) && row.participants.includes(target.peer);
}
export default function ChatPanel({ user, target }: { user: User; target?: ChatTarget }) {
  const [recent, setRecent] = useState<Conversation[]>([]);
  const [linkedChat, setLinkedChat] = useState<Conversation>();
  const [selectedId, setSelectedId] = useState('');
  const [privacy, setPrivacy] = useState({ presence: false, read: false });
  useEffect(() => {
    const disable = () => setPrivacy({ presence: false, read: false });
    disable();
    return onSnapshot(doc(db, 'users', user.uid), { includeMetadataChanges: true },
      snap => {
        if (!snap.exists() || snap.metadata.fromCache) return disable();
        setPrivacy({
          presence: snap.get('showOnlineStatus') !== false && snap.get('showLastSeen') !== false,
          read: snap.get('showReadReceipts') !== false,
        });
      }, disable);
  }, [user.uid]);
  const chats = useMemo(() => {
    if (!target) return recent;
    const others = recent.filter(row => row.id !== target.id);
    return linkedChat ? [linkedChat, ...others] : others;
  }, [recent, linkedChat, target]);
  const [serverMessages, setServerMessages] = useState<Message[]>([]);
  const [outboxEntries, setOutboxEntries] = useState<WebOutboxEntry[]>([]);
  const [tombstoneIds, setTombstoneIds] = useState<Set<string>>(new Set());
  const syncCursorMs = useRef(0);
  const activeCacheKey = useRef('');
  const [gapDetected, setGapDetected] = useState(false);
  const [snapshotFromCache, setSnapshotFromCache] = useState(false);
  const [snapshotPendingWrites, setSnapshotPendingWrites] = useState(false);
  const [isOnline, setIsOnline] = useState(typeof navigator === 'undefined' ? true : navigator.onLine);
  const [flushingOutbox, setFlushingOutbox] = useState(false);

  const [draft, setDraft] = useState('');
  const [replyingTo, setReplyingTo] = useState<Message | null>(null);
  const [editingMsg, setEditingMsg] = useState<Message | null>(null);
  const [mediaUrls, setMediaUrls] = useState<Record<string, string | null>>({});
  const [otherReadAt, setOtherReadAt] = useState<Timestamp | null>(null);
  const [otherDeliveredAt, setOtherDeliveredAt] = useState<Timestamp | null>(null);
  const [otherTyping, setOtherTyping] = useState(false);
  const [otherPresenceAt, setOtherPresenceAt] = useState<Timestamp | null>(null);
  const [otherOnlineFlag, setOtherOnlineFlag] = useState(false);
  const [presenceNow, setPresenceNow] = useState(Date.now());
  const [pageVisible, setPageVisible] = useState(false);
  const lastReadMessageRef = useRef('');
  const lastDeliveredMessageRef = useRef('');
  const lastTypingSentAtRef = useRef(0);
  const otherTypingTimeoutRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const doubleTapGuardRef = useRef(createDoubleTapGuard(350));
  const flushingRef = useRef(false);

  const [loadingChats, setLoadingChats] = useState(true);
  const [loadingMessages, setLoadingMessages] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [hasMoreMessages, setHasMoreMessages] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [searchTerm, setSearchTerm] = useState('');
  const [searchResults, setSearchResults] = useState<PublicProfile[]>([]);
  const [searching, setSearching] = useState(false);
  const [groupMembers, setGroupMembers] = useState<string[]>([]);
  const [groupName, setGroupName] = useState('');
  const [blockBusy, setBlockBusy] = useState(false);
  const [blockedUsers, setBlockedUsers] = useState<string[]>([]);
  const [profileName, setProfileName] = useState(user.displayName || user.email?.split('@')[0] || 'مستخدم IMI');
  const [profileCity, setProfileCity] = useState('المغرب');
  const [profileReady, setProfileReady] = useState(false);
  const [profileSaving, setProfileSaving] = useState(false);
  const [decryptedMap, setDecryptedMap] = useState<Record<string, string>>({});
  const [safetyCode, setSafetyCode] = useState('');
  const [showSafety, setShowSafety] = useState(false);
  const [identityPair, setIdentityPair] = useState<E2eeKeyPair | null>(null);
  const [keyStorageMode, setKeyStorageMode] = useState<WebKeyStorageMode>('session-only');
  const [allowUnencryptedFallback, setAllowUnencryptedFallback] = useState(false);
  const [groupKeysByEpoch, setGroupKeysByEpoch] = useState<Record<number, Uint8Array>>({});
  const [groupEnvelopeReady, setGroupEnvelopeReady] = useState(false);
  const ensuredGroupEpochRef = useRef('');
  const publishedPubKeyRef = useRef('');
  const myPubB64 = useMemo(() => (identityPair ? encodeBase64Url(identityPair.publicKey) : ''), [identityPair]);

  useEffect(() => {
    const goOnline = () => setIsOnline(true);
    const goOffline = () => setIsOnline(false);
    window.addEventListener('online', goOnline);
    window.addEventListener('offline', goOffline);
    return () => {
      window.removeEventListener('online', goOnline);
      window.removeEventListener('offline', goOffline);
    };
  }, []);

  useEffect(() => {
    let active = true;
    loadOrCreateWebIdentityKeyPair(user.uid)
      .then(loaded => {
        if (!active || !loaded) return;
        setIdentityPair(loaded.pair);
        setKeyStorageMode(loaded.storageMode);
      })
      .catch(() => {
        if (active) setIdentityPair(null);
      });
    return () => { active = false; };
  }, [user.uid]);

  const reloadOfflineCaches = useCallback(async (convId: string) => {
    const key = JSON.stringify([user.uid, convId]);
    if (activeCacheKey.current !== key) return;
    if (!convId) {
      setOutboxEntries([]);
      setTombstoneIds(new Set());
      syncCursorMs.current = 0;
      return;
    }
    const [pending, hidden, cursor] = await Promise.all([
      listWebOutbox(user.uid, convId),
      listWebTombstoneIds(user.uid, convId),
      loadWebSyncCursor(user.uid, convId),
    ]);
    if (activeCacheKey.current !== key) return;
    setOutboxEntries(pending);
    setTombstoneIds(old => old.size === hidden.size && [...hidden].every(id => old.has(id)) ? old : hidden);
    syncCursorMs.current = Math.max(syncCursorMs.current, cursor?.lastSyncedAtMillis ?? 0);
    setGapDetected(cursor?.gapDetected ?? false);
  }, [user.uid]);

  useEffect(() => {
    activeCacheKey.current = JSON.stringify([user.uid, selectedId]);
    syncCursorMs.current = 0;
    setAllowUnencryptedFallback(false);
    setReplyingTo(null);
    setEditingMsg(null);
    setDraft('');
    setGroupKeysByEpoch({});
    setGroupEnvelopeReady(false);
    ensuredGroupEpochRef.current = '';
    lastDeliveredMessageRef.current = '';
    lastReadMessageRef.current = '';
    void reloadOfflineCaches(selectedId);
  }, [selectedId, reloadOfflineCaches, user.uid]);

  useEffect(() => {
    return subscribeSyncBroadcast(event => {
      if (event.ownerUid !== user.uid) return;
      if (event.type === 'session_cleared') {
        setServerMessages([]);
        setOutboxEntries([]);
        setTombstoneIds(new Set());
        return;
      }
      if (!event.conversationId || event.conversationId === selectedId) {
        void reloadOfflineCaches(selectedId);
      }
    });
  }, [user.uid, selectedId, reloadOfflineCaches]);

  useEffect(() => {
    let active = true;
    getDoc(doc(db, 'users', user.uid)).then(snapshot => {
      if (!active) return;
      if (snapshot.exists()) {
        setProfileName(snapshot.get('displayName') || user.displayName || user.email?.split('@')[0] || 'مستخدم IMI');
        setProfileCity(snapshot.get('city') || 'المغرب');
      }
      setProfileReady(true);
    }).catch(reason => {
      if (active) {
        setProfileReady(true);
        if (isOnline) {
          setError(reason instanceof Error ? reason.message : 'تعذر تحميل الملف الشخصي.');
        }
      }
    });
    return () => { active = false; };
  }, [user.uid, user.displayName, user.email, isOnline]);

  useEffect(() => onSnapshot(collection(db, 'users', user.uid, 'blockedUsers'), snapshot => {
    setBlockedUsers(snapshot.docs.map(item => item.id));
  }, reason => setError(reason.message)), [user.uid]);

  useEffect(() => {
    const q = query(
      collection(db, 'conversations'),
      where('participants', 'array-contains', user.uid),
      orderBy('lastMessageAt', 'desc'),
      limit(50)
    );
    return onSnapshot(q, { includeMetadataChanges: true }, snapshot => {
      const rows = snapshot.docs.map(conversationRow).filter(row => row.status !== 'blocked');
      setRecent(rows);
      if (!target) {
        setSelectedId(current => current && rows.some(row => row.id === current)
          ? current : (rows[0]?.id ?? ''));
      }
      setLoadingChats(false);
      if (!target) setError('');
    }, reason => {
      setLoadingChats(false);
      setError(reason.message);
    });
  }, [user.uid, target]);

  useEffect(() => {
    if (!target) return;
    let opened = false;
    const unavailable = () => {
      setLinkedChat(undefined);
      setSelectedId(id => id === target.id ? '' : id);
      setError('تعذّر فتح المحادثة المطلوبة. اختر محادثة من القائمة.');
    };
    return onSnapshot(doc(db, 'conversations', target.id),
      { includeMetadataChanges: true }, snap => {
        if (snap.metadata.fromCache && !opened) return;
        if (!snap.exists()) return unavailable();
        const row = conversationRow(snap);
        if (!matchesTarget(row, user.uid, target)) return unavailable();
        setLinkedChat(row);
        if (!opened) {
          setSelectedId(current => current || row.id);
          setError('');
          opened = true;
        }
      }, unavailable);
  }, [user.uid, target]);

  useEffect(() => {
    if (!selectedId) {
      setServerMessages([]);
      setHasMoreMessages(false);
      setSnapshotFromCache(false);
      setSnapshotPendingWrites(false);
      return;
    }
    setServerMessages([]);
    setHasMoreMessages(true);
    setLoadingMessages(true);
    const q = query(
      collection(db, 'conversations', selectedId, 'messages'),
      orderBy('createdAt', 'desc'),
      orderBy(documentId(), 'desc'),
      limit(50)
    );
    return onSnapshot(q, { includeMetadataChanges: true }, snapshot => {
      const incoming = snapshot.docs.map(item => {
        const normalized = normalizeMessageRecord(item.id, item.data()) as Message;
        const hasPendingWrites = item.metadata.hasPendingWrites === true;
        return {
          ...normalized,
          createdAt: (item.get('createdAt') as Timestamp | null) ?? null,
          editedAt: (item.get('editedAt') as Timestamp | null) ?? null,
          hasPendingWrites,
          isFromCache: snapshot.metadata.fromCache === true,
          status: hasPendingWrites ? 'sending' : 'sent',
        } as Message;
      }).reverse();

      setSnapshotFromCache(snapshot.metadata.fromCache === true);
      setSnapshotPendingWrites(snapshot.metadata.hasPendingWrites === true);

      setServerMessages(current => {
        const deltaResult = applyDeltaSyncBatch({
          existingMessages: current,
          incomingMessages: incoming,
          tombstoneIds,
          previousCursorMs: syncCursorMs.current,
          pageLimit: 50,
        });
        if (!snapshot.metadata.fromCache && deltaResult.nextCursorMs > syncCursorMs.current) {
          syncCursorMs.current = deltaResult.nextCursorMs;
          void saveWebSyncCursor(user.uid, selectedId, deltaResult.nextCursorMs, deltaResult.gapDetected);
        }
        if (deltaResult.gapDetected) {
          setGapDetected(true);
        }
        return deltaResult.messages;
      });

      // Clean up any outbox entry that is now server-committed
      const committedIds = incoming
        .filter(item => !item.hasPendingWrites)
        .map(item => item.clientMessageId || item.id);
      if (committedIds.length > 0) {
        for (const cid of committedIds) {
          void removeWebOutbox(user.uid, cid, selectedId);
        }
        setOutboxEntries(prev => prev.filter(entry => !committedIds.includes(entry.clientMessageId)));
      }

      if (snapshot.size < 50) setHasMoreMessages(false);
      setLoadingMessages(false);
      setError('');
    }, reason => {
      setLoadingMessages(false);
      setError(reason.message);
    });
  }, [selectedId, user.uid, tombstoneIds]);

  const messages = useMemo(() => {
    const outboxDisplay = outboxEntries
      .filter(entry => entry.conversationId === selectedId && !tombstoneIds.has(entry.clientMessageId))
      .map(outboxToDisplayMessage);
    return mergeAndOrderMessages(
      [],
      serverMessages.filter(m => !tombstoneIds.has(m.id) && !(m.clientMessageId && tombstoneIds.has(m.clientMessageId))),
      outboxDisplay
    );
  }, [serverMessages, outboxEntries, selectedId, tombstoneIds]);

  const selected = useMemo(() => chats.find(chat => chat.id === selectedId), [chats, selectedId]);
  const otherUid = selected?.type === 'group' ? '' : (selected?.participants.find(uid => uid !== user.uid) ?? '');
  const peerPubKeys = useMemo(() => {
    if (!selected || selected.type === 'group') return [] as string[];
    const found: string[] = [];
    for (let i = messages.length - 1; i >= 0; i -= 1) {
      const m = messages[i];
      if (m.senderUid === user.uid) continue;
      const parsed = parseKeyAnnouncement(m.text);
      if (parsed && !found.includes(parsed)) found.push(parsed);
    }
    return found;
  }, [messages, selected, user.uid]);
  const activePeerPub = peerPubKeys[0] ?? '';
  const isGroupChat = selected?.type === 'group';
  const activeGroupEpoch = Math.max(1, selected?.keyEpoch ?? 1);
  const activeGroupKey = isGroupChat ? groupKeysByEpoch[activeGroupEpoch] : undefined;

  useEffect(() => {
    if (!myPubB64 || !profileReady || !isOnline || publishedPubKeyRef.current === myPubB64) return;
    let active = true;
    const pubRef = doc(db, 'publicProfiles', user.uid);
    getDoc(pubRef)
      .then(async snap => {
        if (!active) return;
        const currentPub = snap.exists() ? String(snap.get('e2eePublicKey') ?? '').trim() : '';
        if (currentPub === myPubB64) {
          publishedPubKeyRef.current = myPubB64;
          return;
        }
        const safeName =
          (snap.exists() ? String(snap.get('displayName') ?? '').trim() : '') ||
          profileName.trim().slice(0, 60) ||
          'مستخدم IMI';
        await setDoc(
          pubRef,
          {
            uid: user.uid,
            displayName: safeName,
            e2eePublicKey: myPubB64,
            updatedAt: serverTimestamp(),
          },
          { merge: true }
        );
        if (active) publishedPubKeyRef.current = myPubB64;
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [myPubB64, profileReady, isOnline, user.uid, profileName]);

  const ensureGroupEpochKey = useCallback(
    async (conversationId: string, epoch: number, participantUids: string[]): Promise<Uint8Array | null> => {
      if (!conversationId || epoch < 1 || !identityPair || !myPubB64) return null;
      let rawKey: Uint8Array | null =
        (conversationId === selectedId ? groupKeysByEpoch[epoch] : undefined) ??
        (await loadWebGroupKey(user.uid, conversationId, epoch));
      if (!rawKey) {
        rawKey = generateGroupKey();
        await saveWebGroupKey(user.uid, conversationId, epoch, rawKey);
      }
      if (conversationId === selectedId) {
        const verifiedKey = rawKey;
        setGroupKeysByEpoch(prev => (prev[epoch] ? prev : { ...prev, [epoch]: verifiedKey }));
      }
      const uniqueParticipants = Array.from(
        new Set([user.uid, ...participantUids.map(id => id.trim()).filter(Boolean)])
      );
      await Promise.all(
        uniqueParticipants.map(async recipientUid => {
          const envelopeRef = doc(
            db,
            'conversations',
            conversationId,
            'groupKeyEnvelopes',
            `${epoch}_${recipientUid}`
          );
          const existingSnap = await getDoc(envelopeRef).catch(() => null);
          if (existingSnap?.exists()) return;
          let targetPub = recipientUid === user.uid ? myPubB64 : '';
          if (recipientUid !== user.uid) {
            const profSnap = await getDoc(doc(db, 'publicProfiles', recipientUid)).catch(() => null);
            targetPub = profSnap?.exists() ? String(profSnap.get('e2eePublicKey') ?? '').trim() : '';
          }
          if (!targetPub) return;
          const wrappedKey = await wrapGroupKeyForMember(
            identityPair.privateKey,
            targetPub,
            rawKey,
            conversationId,
            epoch
          );
          await setDoc(envelopeRef, {
            senderUid: user.uid,
            recipientUid,
            senderPubKey: myPubB64,
            epoch,
            wrappedKey,
            createdAt: serverTimestamp(),
          });
        })
      );
      return rawKey;
    },
    [identityPair, myPubB64, selectedId, groupKeysByEpoch, user.uid]
  );

  useEffect(() => {
    if (!selectedId || !isGroupChat || !identityPair) {
      setGroupEnvelopeReady(false);
      return;
    }
    let active = true;
    const candidateEpochs = new Set<number>([1, activeGroupEpoch]);
    for (const msg of messages) {
      const ep = parseGroupMessageEpoch(msg.text);
      if (ep) candidateEpochs.add(ep);
    }
    Promise.all(
      Array.from(candidateEpochs).map(async ep => {
        const key = await loadWebGroupKey(user.uid, selectedId, ep);
        return key ? ([ep, key] as const) : null;
      })
    ).then(loaded => {
      if (!active) return;
      const updates: Record<number, Uint8Array> = {};
      for (const item of loaded) {
        if (item) updates[item[0]] = item[1];
      }
      if (Object.keys(updates).length > 0) {
        setGroupKeysByEpoch(prev => ({ ...updates, ...prev }));
      }
    });

    const envelopesQuery = query(
      collection(db, 'conversations', selectedId, 'groupKeyEnvelopes'),
      where('recipientUid', '==', user.uid)
    );
    const stopEnvelopes = onSnapshot(
      envelopesQuery,
      snapshot => {
        void (async () => {
          const decodedUpdates: Record<number, Uint8Array> = {};
          for (const item of snapshot.docs) {
            const senderPub = String(item.get('senderPubKey') ?? '').trim();
            const wrappedKey = String(item.get('wrappedKey') ?? '').trim();
            if (!senderPub || !wrappedKey) continue;
            const unwrapped = await unwrapGroupKeyFromMember(
              identityPair.privateKey,
              senderPub,
              wrappedKey,
              selectedId
            ).catch(() => null);
            if (unwrapped) {
              decodedUpdates[unwrapped.epoch] = unwrapped.groupKey;
              await saveWebGroupKey(user.uid, selectedId, unwrapped.epoch, unwrapped.groupKey);
            }
          }
          if (!active) return;
          if (Object.keys(decodedUpdates).length > 0) {
            setGroupKeysByEpoch(prev => ({ ...prev, ...decodedUpdates }));
          }
          setGroupEnvelopeReady(true);
        })();
      },
      () => {
        if (active) setGroupEnvelopeReady(true);
      }
    );
    return () => {
      active = false;
      stopEnvelopes();
    };
  }, [selectedId, isGroupChat, activeGroupEpoch, identityPair, user.uid, messages]);

  useEffect(() => {
    if (!selectedId || !isGroupChat || !groupEnvelopeReady || !identityPair || !isOnline || !selected) {
      return;
    }
    if (groupKeysByEpoch[activeGroupEpoch]) return;
    const ensureTag = `${selectedId}:${activeGroupEpoch}:${selected.participants.join(',')}`;
    if (ensuredGroupEpochRef.current === ensureTag) return;
    ensuredGroupEpochRef.current = ensureTag;
    void ensureGroupEpochKey(selectedId, activeGroupEpoch, selected.participants).catch(() => {
      ensuredGroupEpochRef.current = '';
    });
  }, [
    selectedId,
    isGroupChat,
    groupEnvelopeReady,
    identityPair,
    isOnline,
    selected,
    groupKeysByEpoch,
    activeGroupEpoch,
    ensureGroupEpochKey,
  ]);

  const commitOutboxItemToCloud = useCallback(async (entry: WebOutboxEntry) => {
    const conversationRef = doc(db, 'conversations', entry.conversationId);
    const messageRef = doc(collection(conversationRef, 'messages'), entry.clientMessageId);
    const existingSnap = await getDoc(messageRef).catch(() => null);
    if (existingSnap?.exists() && existingSnap.get('senderUid') === user.uid) {
      await removeWebOutbox(user.uid, entry.clientMessageId, entry.conversationId);
      return true;
    }

    const batch = writeBatch(db);
    const payload: Record<string, unknown> = {
      senderUid: user.uid,
      type: 'text',
      text: entry.text,
      createdAt: serverTimestamp(),
      clientMessageId: entry.clientMessageId,
    };
    const replyClean = sanitizeReplyPayload({
      replyToId: entry.replyToId,
      replyToText: entry.replyToText,
      replyToSender: entry.replyToSender,
    });
    if (replyClean.replyToId) payload.replyToId = replyClean.replyToId;
    if (replyClean.replyToText) payload.replyToText = replyClean.replyToText;
    if (replyClean.replyToSender) payload.replyToSender = replyClean.replyToSender;

    batch.set(messageRef, payload);
    batch.update(conversationRef, {
      lastMessage: entry.text,
      lastMessageId: messageRef.id,
      lastMessageAt: serverTimestamp(),
      lastSenderUid: user.uid,
    });
    await batch.commit();
    await removeWebOutbox(user.uid, entry.clientMessageId, entry.conversationId);

    if (!isKeyAnnouncement(entry.text) && !isGroupKeyEnvelope(entry.text)) {
      void postAuthenticated(user, '/api/v1/conversations/notify', {
        conversationId: entry.conversationId,
        messageId: messageRef.id,
      }).catch(() => {});
    }
    return true;
  }, [user]);

  const flushOutboxQueue = useCallback(async (forceManual = false) => {
    if (flushingRef.current || !isOnline) return;
    flushingRef.current = true;
    setFlushingOutbox(true);
    try {
      const now = Date.now();
      const allPending = await listWebOutbox(user.uid);
      const candidates = allPending.filter(item =>
        item.state !== 'PERMANENT_FAILURE' &&
        (forceManual || item.state !== 'RETRYABLE_FAILURE' || now >= item.nextRetryAtMillis)
      );
      for (const entry of candidates) {
        await markWebOutboxSending(user.uid, entry.clientMessageId);
        try {
          await commitOutboxItemToCloud(entry);
        } catch (err) {
          const classified = classifyMessagingError(err);
          await updateWebOutboxFailure(
            user.uid,
            entry.clientMessageId,
            classified.code,
            classified.userHintAr,
            classified.retryable
          );
          if (!classified.retryable) {
            setError(classified.userHintAr);
          }
        }
      }
      await reloadOfflineCaches(selectedId);
    } finally {
      flushingRef.current = false;
      setFlushingOutbox(false);
    }
  }, [isOnline, user.uid, commitOutboxItemToCloud, reloadOfflineCaches, selectedId]);

  useEffect(() => {
    if (!isOnline) return;
    const hasFlushable = outboxEntries.some(e => e.state !== 'PERMANENT_FAILURE');
    if (hasFlushable) {
      void flushOutboxQueue(false);
    }
  }, [isOnline, outboxEntries, flushOutboxQueue]);

  useEffect(() => {
    let active = true;
    if (!identityPair || !selectedId) {
      setSafetyCode('');
      setDecryptedMap({});
      return;
    }

    if (isGroupChat) {
      setSafetyCode('');
      const encryptedEntries = messages.filter(m => isEncryptedMessage(m.text));
      if (!encryptedEntries.length) {
        setDecryptedMap({});
        return;
      }
      Promise.all(
        encryptedEntries.map(async m => {
          if (isGroupEncryptedMessage(m.text)) {
            const msgEpoch = parseGroupMessageEpoch(m.text);
            const epochKey = msgEpoch ? groupKeysByEpoch[msgEpoch] : undefined;
            if (!msgEpoch || !epochKey) {
              return [m.id, '🔒 رسالة مجموعة مشفّرة (بانتظار مفتاح الحقبة)'] as const;
            }
            const plain = await decryptGroupMessage(epochKey, selectedId, msgEpoch, m.text);
            return [m.id, plain ?? '🔒 رسالة مجموعة مشفّرة (تعذر فك التشفير بهذا المفتاح)'] as const;
          }
          return [m.id, '🔒 رسالة مشفّرة (تنسيق غير متوافق مع المجموعة)'] as const;
        })
      ).then(entries => {
        if (active) setDecryptedMap(Object.fromEntries(entries));
      });
      return () => { active = false; };
    }

    if (!activePeerPub) {
      setSafetyCode('');
      setDecryptedMap({});
      return;
    }
    computeSafetyNumber(identityPair.publicKey, decodeBase64Url(activePeerPub))
      .then(code => { if (active) setSafetyCode(code); })
      .catch(() => { if (active) setSafetyCode(''); });
    const encryptedEntries = messages.filter(m => isEncryptedMessage(m.text));
    if (!encryptedEntries.length) {
      setDecryptedMap({});
      return;
    }
    Promise.all(
      encryptedEntries.map(async m => {
        const plain = await decryptMessage(identityPair.privateKey, m.text, peerPubKeys, selectedId);
        return [m.id, plain ?? '🔒 رسالة مشفّرة (تعذر فك التشفير بهذا المفتاح)'] as const;
      })
    ).then(entries => {
      if (active) setDecryptedMap(Object.fromEntries(entries));
    });
    return () => { active = false; };
  }, [identityPair, activePeerPub, peerPubKeys, messages, selectedId, isGroupChat, groupKeysByEpoch]);

  useEffect(() => {
    const updateVisibility = () => setPageVisible(
      document.visibilityState === 'visible' && document.hasFocus()
    );
    updateVisibility();
    document.addEventListener('visibilitychange', updateVisibility);
    window.addEventListener('focus', updateVisibility);
    window.addEventListener('blur', updateVisibility);
    return () => {
      document.removeEventListener('visibilitychange', updateVisibility);
      window.removeEventListener('focus', updateVisibility);
      window.removeEventListener('blur', updateVisibility);
    };
  }, []);

  useEffect(() => {
    if (!selectedId || !otherUid) {
      setOtherReadAt(null);
      setOtherDeliveredAt(null);
      setOtherTyping(false);
      setOtherPresenceAt(null);
      setOtherOnlineFlag(false);
      return;
    }
    const receiptRef = doc(db, 'conversations', selectedId, 'readReceipts', otherUid);
    const deliveryRef = doc(db, 'conversations', selectedId, 'deliveryReceipts', otherUid);
    const typingRef = doc(db, 'conversations', selectedId, 'typing', otherUid);
    const presenceRef = doc(db, 'conversations', selectedId, 'presence', otherUid);
    const stopReceipt = onSnapshot(receiptRef, snapshot => {
      setOtherReadAt(snapshot.exists() ? snapshot.get('lastReadAt') ?? null : null);
    });
    const stopDelivery = onSnapshot(deliveryRef, snapshot => {
      setOtherDeliveredAt(snapshot.exists() ? snapshot.get('lastDeliveredAt') ?? null : null);
    });
    const stopPresence = onSnapshot(presenceRef, snapshot => {
      setOtherOnlineFlag(snapshot.exists() && snapshot.get('isOnline') === true);
      setOtherPresenceAt(snapshot.exists() ? (snapshot.get('lastSeenAt') ?? snapshot.get('updatedAt') ?? null) : null);
    });
    const stopTyping = onSnapshot(typingRef, snapshot => {
      const updatedMs = extractTimestampMillis(snapshot.exists() ? snapshot.get('updatedAt') : null);
      const active = snapshot.exists() && snapshot.get('isTyping') === true && (!updatedMs || Date.now() - updatedMs < 15_000);
      setOtherTyping(active);
      if (otherTypingTimeoutRef.current) clearTimeout(otherTypingTimeoutRef.current);
      if (active) {
        otherTypingTimeoutRef.current = setTimeout(() => setOtherTyping(false), 8500);
      }
    });
    return () => {
      stopReceipt();
      stopDelivery();
      stopPresence();
      stopTyping();
      if (otherTypingTimeoutRef.current) clearTimeout(otherTypingTimeoutRef.current);
    };
  }, [selectedId, otherUid]);

  useEffect(() => {
    const latestIncoming = [...messages].reverse().find(message => message.senderUid !== user.uid && !message.hasPendingWrites);
    const messageId = latestIncoming?.id;
    const receiptKey = messageId ? `${selectedId}:${messageId}` : '';
    if (!selectedId || !messageId || !isOnline || !shouldAdvanceCursor(lastDeliveredMessageRef.current, receiptKey)) return;
    lastDeliveredMessageRef.current = receiptKey;
    setDoc(doc(db, 'conversations', selectedId, 'deliveryReceipts', user.uid), {
      uid: user.uid,
      lastDeliveredAt: serverTimestamp(),
      lastDeliveredMessageId: messageId
    }, { merge: true }).catch(() => {
      lastDeliveredMessageRef.current = '';
    });
  }, [messages, selectedId, user.uid, isOnline]);

  useEffect(() => {
    if (!selectedId) return;
    const ownPresenceRef = doc(db, 'conversations', selectedId, 'presence', user.uid);
    const heartbeat = () => {
      if (!isOnline || !privacy.presence || !pageVisible) return;
      void setDoc(ownPresenceRef, {
        uid: user.uid,
        isOnline: true,
        lastSeenAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      }, { merge: true }).catch(() => {});
    };
    heartbeat();
    const heartbeatTimer = setInterval(heartbeat, 45_000);
    const displayTimer = setInterval(() => setPresenceNow(Date.now()), 15_000);
    return () => {
      clearInterval(heartbeatTimer);
      clearInterval(displayTimer);
    };
  }, [selectedId, user.uid, isOnline, privacy.presence, pageVisible]);

  useEffect(() => {
    const lastIncoming = [...messages].reverse().find(message => message.senderUid !== user.uid && !message.hasPendingWrites);
    const receiptKey = lastIncoming?.id ? `${selectedId}:${lastIncoming.id}` : '';
    if (!privacy.read || !selectedId || !pageVisible || !isOnline || !lastIncoming?.id || !shouldAdvanceCursor(lastReadMessageRef.current, receiptKey)) return;
    lastReadMessageRef.current = receiptKey;
    setDoc(doc(db, 'conversations', selectedId, 'readReceipts', user.uid), {
      uid: user.uid,
      lastReadAt: serverTimestamp(),
      lastReadMessageId: lastIncoming.id
    }, { merge: true }).catch(() => {
      lastReadMessageRef.current = '';
    });
  }, [messages, selectedId, user.uid, pageVisible, isOnline, privacy.read]);

  useEffect(() => {
    if (!selectedId || !isOnline) return;
    const typingRef = doc(db, 'conversations', selectedId, 'typing', user.uid);
    if (!draft.trim()) {
      if (lastTypingSentAtRef.current > 0) {
        lastTypingSentAtRef.current = 0;
        setDoc(typingRef, { uid: user.uid, isTyping: false, updatedAt: serverTimestamp() }, { merge: true }).catch(() => {});
      }
      return;
    }
    const now = Date.now();
    if (shouldEmitTyping(now, lastTypingSentAtRef.current, draft)) {
      lastTypingSentAtRef.current = now;
      setDoc(typingRef, { uid: user.uid, isTyping: true, updatedAt: serverTimestamp() }, { merge: true }).catch(() => {});
    }
    const stopTimer = setTimeout(() => {
      setDoc(typingRef, { uid: user.uid, isTyping: false, updatedAt: serverTimestamp() }, { merge: true }).catch(() => {});
      lastTypingSentAtRef.current = 0;
    }, 8000);
    return () => clearTimeout(stopTimer);
  }, [draft, selectedId, user.uid, isOnline]);

  async function loadOlderMessages() {
    const oldest = messages.find(m => !m.hasPendingWrites && extractTimestampMillis(m.createdAt) > 0);
    if (!selectedId || !oldest?.createdAt || loadingOlder || !hasMoreMessages) return;
    setLoadingOlder(true);
    try {
      const olderQuery = query(
        collection(db, 'conversations', selectedId, 'messages'),
        orderBy('createdAt', 'desc'),
        orderBy(documentId(), 'desc'),
        startAfter(oldest.createdAt, oldest.id),
        limit(50)
      );
      const snapshot = await getDocs(olderQuery);
      const older = snapshot.docs.map(item => {
        const normalized = normalizeMessageRecord(item.id, item.data()) as Message;
        return {
          ...normalized,
          createdAt: (item.get('createdAt') as Timestamp | null) ?? null,
          editedAt: (item.get('editedAt') as Timestamp | null) ?? null,
          hasPendingWrites: false,
          isFromCache: snapshot.metadata.fromCache === true,
          status: 'sent',
        } as Message;
      }).reverse();
      setServerMessages(current => applyDeltaSyncBatch({
        existingMessages: current,
        incomingMessages: older,
        tombstoneIds,
        previousCursorMs: syncCursorMs.current,
        pageLimit: 50,
      }).messages);
      setGapDetected(false);
      setHasMoreMessages(snapshot.size === 50);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر تحميل الرسائل الأقدم.');
    } finally {
      setLoadingOlder(false);
    }
  }

  useEffect(() => {
    const mediaMessages = messages.filter(message => message.mediaPath && mediaUrls[message.id] === undefined);
    if (!mediaMessages.length) return;
    const updates: Record<string, string | null> = {};
    for (const message of mediaMessages) {
      updates[message.id] = message.mediaPath?.startsWith('https://') ? message.mediaPath : null;
    }
    setMediaUrls(current => ({ ...current, ...updates }));
  }, [messages, mediaUrls]);

  async function publishProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const name = profileName.trim();
    const city = profileCity.trim();
    if (name.length < 2 || name.length > 60) { setError('الاسم يجب أن يكون بين حرفين و60 حرفاً.'); return; }
    if (city.length > 80) { setError('اسم المدينة طويل جداً.'); return; }
    setProfileSaving(true);
    setError('');
    try {
      const updatedAt = serverTimestamp();
      await setDoc(doc(db, 'users', user.uid), {
        displayName: name,
        city,
        updatedAt
      }, { merge: true });
      await setDoc(doc(db, 'publicProfiles', user.uid), {
        uid: user.uid,
        displayName: name,
        city,
        ...(myPubB64 ? { e2eePublicKey: myPubB64 } : {}),
        updatedAt: serverTimestamp()
      }, { merge: true });
      setNotice('تم تحديث الملف الشخصي.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر نشر الملف الشخصي.');
    } finally {
      setProfileSaving(false);
    }
  }

  async function searchUsers(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const term = searchTerm.trim();
    if (term.length < 2) { setError('اكتب حرفين على الأقل للبحث عن مستخدم.'); return; }
    setSearching(true);
    setError('');
    try {
      const q = query(
        collection(db, 'publicProfiles'),
        orderBy('displayName'),
        startAt(term),
        endAt(term + '\uf8ff'),
        limit(15)
      );
      const snapshot = await getDocs(q);
      setSearchResults(snapshot.docs
        .filter(item => item.id !== user.uid)
        .map(item => ({
          uid: item.id,
          displayName: item.get('displayName') ?? 'مستخدم IMI',
          city: item.get('city') ?? undefined,
          photoPath: item.get('photoPath') ?? undefined
        })));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر البحث عن المستخدمين.');
    } finally {
      setSearching(false);
    }
  }

  async function startConversation(otherUserUid: string) {
    if (!otherUserUid || otherUserUid === user.uid || busy) return;
    setBusy(true);
    setError('');
    try {
      const response = await postAuthenticated<{ conversationId: string }>(
        user, '/api/v1/conversations/direct', { otherUid: otherUserUid }
      );
      if (!response.conversationId) throw new Error('لم يرجع الخادم معرّف المحادثة.');
      setSelectedId(response.conversationId);
      setSearchResults([]);
      setSearchTerm('');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر إنشاء المحادثة.');
    } finally {
      setBusy(false);
    }
  }

  async function createGroup(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (groupName.trim().length < 2 || groupMembers.length < 2 || busy) return;
    setBusy(true); setError('');
    try {
      const membersSnapshot = [...groupMembers];
      const response = await postAuthenticated<{ conversationId: string; keyEpoch?: number }>(user, '/api/v1/conversations/groups', { name: groupName.trim(), participantUids: membersSnapshot });
      setSelectedId(response.conversationId);
      setGroupMembers([]); setGroupName(''); setSearchResults([]);
      await ensureGroupEpochKey(response.conversationId, response.keyEpoch ?? 1, [user.uid, ...membersSnapshot]).catch(() => {});
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر إنشاء المجموعة. تأكد من أن الأعضاء أصدقاؤك.');
    } finally { setBusy(false); }
  }

  function toggleGroupMember(uid: string) {
    setGroupMembers(current => current.includes(uid) ? current.filter(value => value !== uid) : [...current, uid]);
  }

  async function addSelectedGroupMembers() {
    if (!selectedId || selected?.type !== 'group' || groupMembers.length === 0 || busy) return;
    setBusy(true); setError('');
    try {
      const addedSnapshot = [...groupMembers];
      const response = await postAuthenticated<{ participantCount?: number; keyEpoch?: number }>(user, '/api/v1/conversations/groups/members', { conversationId: selectedId, participantUids: addedSnapshot });
      const nextEpoch = response.keyEpoch ?? activeGroupEpoch + 1;
      setGroupMembers([]);
      await ensureGroupEpochKey(selectedId, nextEpoch, [...(selected.participants ?? []), ...addedSnapshot]).catch(() => {});
      setNotice('تمت إضافة الأعضاء وتدوير مفتاح تشفير المجموعة للحقبة الجديدة.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذرت إضافة الأعضاء. يجب أن تكون صديقاً لكل عضو جديد ومشرفاً في المجموعة.');
    } finally { setBusy(false); }
  }

  async function unblock(uid: string) {
    try {
      await postAuthenticated(user, '/api/v1/users/unblock', { targetUid: uid });
      setError('');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر إلغاء الحظر.');
    }
  }

  async function blockSelectedUser() {
    if (!otherUid || blockBusy) return;
    if (!window.confirm('هل تريد حظر هذا المستخدم؟ سيُوقف التواصل المباشر وتُحذف الصداقة المتبادلة.')) return;
    setBlockBusy(true); setError('');
    try {
      await postAuthenticated(user, '/api/v1/users/block', { targetUid: otherUid });
      setSelectedId('');
      setServerMessages([]);
      setNotice('تم حظر المستخدم وإيقاف المحادثة المباشرة.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر حظر المستخدم.');
    } finally { setBlockBusy(false); }
  }

  async function announceMyKey() {
    if (!selectedId || !identityPair || selected?.type === 'group' || busy) return;
    setBusy(true);
    setError('');
    try {
      const announcement = buildKeyAnnouncement(identityPair.publicKey);
      const deterministicId = buildKeyAnnouncementMessageId(user.uid, selectedId);
      const conversationRef = doc(db, 'conversations', selectedId);
      const messageRef = doc(collection(conversationRef, 'messages'), deterministicId);
      await setDoc(messageRef, {
        senderUid: user.uid,
        type: 'text',
        text: announcement,
        clientMessageId: deterministicId,
        createdAt: serverTimestamp()
      });
      setNotice('تم إرسال مفتاح التشفير العام الخاص بهذا المتصفح لبدء المراسلة المشفّرة مع Android.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر إرسال مفتاح التشفير.');
    } finally {
      setBusy(false);
    }
  }

  async function hideMessageForMe(msg: Message) {
    if (!selectedId) return;
    await addWebTombstone(user.uid, selectedId, msg.id);
    if (msg.clientMessageId && msg.clientMessageId !== msg.id) {
      await addWebTombstone(user.uid, selectedId, msg.clientMessageId);
      await removeWebOutbox(user.uid, msg.clientMessageId, selectedId);
    }
    await reloadOfflineCaches(selectedId);
  }

  async function saveEditMessage(target: Message, newPlainText: string) {
    const clean = newPlainText.trim();
    if (!selectedId || !clean) return;
    const isDirect = !isGroupChat;
    const wasEncrypted = isEncryptedMessage(target.text);
    const shouldEncrypt = isGroupChat
      ? Boolean(activeGroupKey)
      : isDirect && Boolean(identityPair && activePeerPub);
    if (wasEncrypted && !shouldEncrypt) {
      setError('لا يمكن تعديل رسالة مشفّرة بدون توفر مفتاح التشفير النشط — تم منع التراجع للنص غير المشفّر.');
      return;
    }
    const wireText = isGroupChat && activeGroupKey
      ? await encryptGroupMessage(activeGroupKey, selectedId, activeGroupEpoch, clean)
      : shouldEncrypt && identityPair && activePeerPub
      ? await encryptPairwise(identityPair.privateKey, activePeerPub, clean, selectedId)
      : clean;
    if (wireText.length > 1000) {
      setError('الرسالة المشفّرة تتجاوز حد 1000 حرف بعد التشفير.');
      return;
    }
    const conversationRef = doc(db, 'conversations', selectedId);
    const messageRef = doc(conversationRef, 'messages', target.id);
    const batch = writeBatch(db);
    batch.update(messageRef, { text: wireText, editedAt: serverTimestamp() });
    await batch.commit();
    setEditingMsg(null);
    setDraft('');
  }

  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selectedId || !selected || busy) return;
    if (target && selectedId === target.id && !matchesTarget(selected, user.uid, target)) return;
    if (editingMsg) {
      setBusy(true);
      setError('');
      try {
        await saveEditMessage(editingMsg, draft);
      } catch (err) {
        setError(classifyMessagingError(err).userHintAr);
      } finally {
        setBusy(false);
      }
      return;
    }

    const isDirect = !isGroupChat;
    const shouldEncrypt = isGroupChat
      ? Boolean(activeGroupKey)
      : isDirect && Boolean(identityPair && activePeerPub);
    if (!shouldEncrypt && !allowUnencryptedFallback) {
      setError(
        isGroupChat
          ? 'تم إيقاف الإرسال الصامت بدون مفتاح تشفير المجموعة. زامن مفتاح المجموعة أو فعّل الإرسال غير المشفّر مؤقتاً.'
          : 'تم إيقاف الإرسال الصامت بدون تشفير. شارك مفتاحك وانتظر مفتاح الطرف الآخر أو فعّل خيار الإرسال غير المشفّر مؤقتاً.'
      );
      return;
    }
    const validation = validateOutboundText(draft, shouldEncrypt);
    if (!validation.ok) {
      setError(validation.message);
      return;
    }
    if (!doubleTapGuardRef.current.shouldAccept(selectedId, validation.text)) {
      return;
    }

    setBusy(true);
    setError('');
    try {
      const outboundText = isGroupChat && activeGroupKey
        ? await encryptGroupMessage(activeGroupKey, selectedId, activeGroupEpoch, validation.text)
        : shouldEncrypt && identityPair && activePeerPub
        ? await encryptPairwise(identityPair.privateKey, activePeerPub, validation.text, selectedId)
        : validation.text;
      if (outboundText.length > 1000) {
        setError('الرسالة المشفّرة تجاوزت حد 1000 حرف بعد التشفير؛ قسّمها إلى رسالتين.');
        return;
      }

      const clientMsgId = createClientMessageId('web');
      const replyClean = replyingTo
        ? sanitizeReplyPayload({
            replyToId: replyingTo.id,
            replyToText: (isEncryptedMessage(replyingTo.text) ? decryptedMap[replyingTo.id] : replyingTo.text) ?? '',
            replyToSender: replyingTo.senderUid === user.uid ? 'أنت' : 'الطرف الآخر',
          })
        : {};

      const entry: Omit<WebOutboxEntry, 'key' | 'updatedAtMillis'> = {
        ownerUid: user.uid,
        conversationId: selectedId,
        clientMessageId: clientMsgId,
        text: outboundText,
        replyToId: replyClean.replyToId,
        replyToText: replyClean.replyToText,
        replyToSender: replyClean.replyToSender,
        state: isOnline ? 'QUEUED' : 'WAITING_FOR_NETWORK',
        retryCount: 0,
        nextRetryAtMillis: 0,
        createdAtMillis: Date.now(),
      };
      const saved = await enqueueWebOutbox(entry);
      setDraft('');
      setReplyingTo(null);
      await reloadOfflineCaches(selectedId);

      if (!isOnline) {
        setNotice('تم حفظ الرسالة في طابور عدم الاتصال وستُرسل تلقائياً عند عودة الشبكة.');
        return;
      }

      await markWebOutboxSending(user.uid, clientMsgId);
      try {
        await commitOutboxItemToCloud(saved);
        await reloadOfflineCaches(selectedId);
        if (outboundText.startsWith('imi:e2ee:')) {
          setNotice('تم إرسال الرسالة مشفّرة (X25519 + AES-256-GCM متوافقة مع Android).');
        }
      } catch (err) {
        const classified = classifyMessagingError(err);
        await updateWebOutboxFailure(
          user.uid,
          clientMsgId,
          classified.code,
          classified.userHintAr,
          classified.retryable
        );
        await reloadOfflineCaches(selectedId);
        setError(classified.userHintAr);
      }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر إرسال الرسالة.');
    } finally {
      setBusy(false);
    }
  }

  const syncSummary = useMemo(() => summarizeOfflineSyncState({
    isOnline,
    isFromCache: snapshotFromCache,
    hasPendingWrites: snapshotPendingWrites,
    queuedOutboxCount: outboxEntries.filter(e => e.state !== 'PERMANENT_FAILURE').length,
    failedOutboxCount: outboxEntries.filter(e => e.state === 'PERMANENT_FAILURE' || e.state === 'RETRYABLE_FAILURE').length,
    hasGap: gapDetected,
  }), [isOnline, snapshotFromCache, snapshotPendingWrites, outboxEntries, gapDetected]);

  const otherPresenceActive = isPresenceActive(otherOnlineFlag, extractTimestampMillis(otherPresenceAt), presenceNow);

  return <section className="grid min-h-[520px] overflow-hidden rounded-2xl border border-white/10 bg-slate-950/60 md:grid-cols-[minmax(220px,0.8fr)_1.5fr]" dir="rtl">
    <aside className="border-b border-white/10 p-3 md:border-b-0 md:border-l">
      <div className="mb-3 flex items-center justify-between"><h3 className="font-bold">محادثاتي</h3><span className="text-xs text-slate-500">{chats.length}</span></div>
      <details className="mb-3 rounded-xl border border-white/10 bg-white/[.025] p-3">
        <summary className="cursor-pointer text-xs font-semibold text-slate-300">ملفي في دليل IMI</summary>
        <form onSubmit={publishProfile} className="mt-3 space-y-2">
          <input value={profileName} onChange={event => setProfileName(event.target.value)} maxLength={60} disabled={!profileReady} aria-label="الاسم الظاهر" placeholder="اسمك الظاهر" className="w-full rounded-lg border border-white/10 bg-slate-900 px-3 py-2 text-sm outline-none focus:border-blue-500" />
          <input value={profileCity} onChange={event => setProfileCity(event.target.value)} maxLength={80} disabled={!profileReady} aria-label="المدينة" placeholder="المدينة" className="w-full rounded-lg border border-white/10 bg-slate-900 px-3 py-2 text-sm outline-none focus:border-blue-500" />
          <button disabled={!profileReady || profileSaving} className="w-full rounded-lg bg-white/10 px-3 py-2 text-xs font-semibold disabled:opacity-40">{profileSaving ? 'جارٍ النشر…' : 'حفظ ونشر اسمي للبحث'}</button>
          <p className="text-[10px] leading-5 text-slate-500">سيظهر اسمك ومدينتك للمستخدمين المسجلين في دليل IMI.</p>
        </form>
      </details>
      <form onSubmit={searchUsers} className="mb-3 space-y-2">
        <input value={searchTerm} onChange={event => setSearchTerm(event.target.value)} placeholder="ابحث بالاسم…" className="w-full rounded-xl border border-white/10 bg-slate-900 px-3 py-2 text-sm outline-none focus:border-blue-500" />
        <button disabled={searching || searchTerm.trim().length < 2} className="w-full rounded-xl border border-blue-500/30 px-3 py-2 text-xs font-semibold text-blue-200 disabled:opacity-40">{searching ? 'جارٍ البحث…' : 'بحث عن مستخدمين'}</button>
      </form>
      {groupMembers.length > 0 && <div className="mb-3 space-y-2 rounded-xl border border-violet-400/20 bg-violet-500/5 p-3">
        <p className="text-xs text-violet-200">أعضاء مختارون: {groupMembers.length}</p>
        {selected?.type === 'group' ? <button type="button" onClick={addSelectedGroupMembers} disabled={busy} className="w-full rounded-lg bg-violet-600 px-3 py-2 text-xs font-bold disabled:opacity-40">إضافة إلى المجموعة الحالية</button> : <form onSubmit={createGroup} className="space-y-2">
          <input value={groupName} onChange={event => setGroupName(event.target.value)} placeholder="اسم المجموعة" minLength={2} maxLength={80} className="w-full rounded-lg bg-slate-900 px-3 py-2 text-sm" />
          <button disabled={busy || groupMembers.length < 2 || groupName.trim().length < 2} className="w-full rounded-lg bg-violet-600 px-3 py-2 text-xs font-bold disabled:opacity-40">إنشاء مجموعة (3 أعضاء على الأقل)</button>
        </form>}
      </div>}
      {blockedUsers.length > 0 && <div className="mb-3 rounded-xl border border-red-400/20 bg-red-500/5 p-3"><p className="mb-2 text-xs font-bold text-red-200">الحسابات المحظورة</p>{blockedUsers.map(uid=><div key={uid} className="flex items-center justify-between gap-2 py-1"><span className="text-xs text-slate-300">{uid.slice(0,12)}</span><button type="button" onClick={()=>unblock(uid)} className="rounded border border-white/10 px-2 py-1 text-[10px]">إلغاء الحظر</button></div>)}</div>}
      {searchResults.length > 0 && <div className="mb-3 space-y-2 rounded-xl border border-blue-500/20 bg-blue-500/5 p-2">
        <p className="px-2 text-xs text-slate-400">نتائج البحث</p>
        {searchResults.map(profile => <div key={profile.uid} className="flex items-center justify-between gap-2 rounded-lg bg-white/[.04] p-2">
          <div className="min-w-0"><p className="truncate text-sm font-semibold">{profile.displayName}</p><p className="truncate text-[10px] text-slate-500">{profile.city || profile.uid.slice(0, 8)}</p></div>
          <div className="flex shrink-0 gap-1"><button type="button" data-testid={`toggle-group-member-${profile.uid}`} aria-label={`${groupMembers.includes(profile.uid)?'إزالة من المجموعة':'إضافة للمجموعة'} ${profile.displayName}`} onClick={() => toggleGroupMember(profile.uid)} className={'rounded-lg border px-2 py-2 text-[10px] '+(groupMembers.includes(profile.uid)?'border-violet-400 bg-violet-500/20 text-violet-200':'border-white/10 text-slate-300')}>{groupMembers.includes(profile.uid)?'أُضيف':'للمجموعة'}</button><button type="button" data-testid={`start-chat-${profile.uid}`} aria-label={`مراسلة ${profile.displayName}`} onClick={() => startConversation(profile.uid)} disabled={busy} className="rounded-lg bg-blue-600 px-3 py-2 text-xs font-bold disabled:opacity-40">مراسلة</button></div>
        </div>)}
      </div>}
      {loadingChats ? <p className="p-4 text-sm text-slate-400">جارٍ تحميل المحادثات…</p> : chats.length === 0 ? <p className="rounded-xl bg-white/[.04] p-4 text-sm leading-7 text-slate-400">لا توجد محادثات مرتبطة بهذا الحساب بعد. عندما تبدأ محادثة من تطبيق IMI ستظهر هنا.</p> :
        <div className="space-y-2">{chats.map(chat => {
          const other = chat.participants.find(uid => uid !== user.uid);
          return <button key={chat.id} onClick={() => setSelectedId(chat.id)} className={`w-full rounded-xl p-3 text-right ${selectedId === chat.id ? 'bg-blue-600/20 ring-1 ring-blue-500/50' : 'bg-white/[.035] hover:bg-white/[.07]'}`}>
            <div className="flex items-center justify-between gap-2"><span className="truncate text-sm font-semibold">{chat.type === 'group' ? (chat.name || 'مجموعة IMI') : (other ? `مستخدم ${other.slice(0, 8)}` : 'محادثة')}</span><span className="shrink-0 text-[10px] text-slate-500">{timeLabel(chat.lastMessageAt)}</span></div>
            <p className="mt-2 truncate text-xs text-slate-400">{isKeyAnnouncement(chat.lastMessage) ? 'مفتاح تشفير' : isGroupKeyEnvelope(chat.lastMessage) ? '🔐 تم تدوير مفتاح المجموعة' : isEncryptedMessage(chat.lastMessage) ? '🔒 رسالة مشفّرة' : (chat.lastMessage || 'ابدأ المحادثة')}</p>
          </button>;
        })}</div>}
    </aside>
    <div className="flex min-h-[420px] flex-col">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-white/10 px-4 py-3">
        <div>
          <h3 className="font-bold">{selected?.type === 'group' ? (selected.name || 'مجموعة IMI') : (selected ? 'المحادثة' : 'الرسائل')}</h3>
          <p className="mt-1 text-xs text-slate-500">{selected ? selected.id : 'اختر محادثة من القائمة'}</p>
          {selected && selected.type !== 'group' && (
            <div className="mt-1 flex flex-wrap items-center gap-2 text-[11px]">
              {activePeerPub ? (
                <span className="rounded-full bg-emerald-500/15 px-2 py-0.5 text-emerald-300">🔒 تشفير X25519 مفعّل</span>
              ) : (
                <span className="rounded-full bg-amber-500/15 px-2 py-0.5 text-amber-200">بانتظار مفتاح الطرف الآخر</span>
              )}
              <span className="rounded-full bg-white/5 px-2 py-0.5 text-slate-300">
                {keyStorageMode === 'indexeddb-wrapped' ? 'مغلف IndexedDB' : keyStorageMode === 'legacy-raw' ? 'مفتاح قديم' : 'جلسة مؤقتة'}
              </span>
              {safetyCode && (
                <button type="button" onClick={() => setShowSafety(v => !v)} className="underline text-blue-300">
                  {showSafety ? 'إخفاء رمز الأمان' : 'رمز الأمان'}
                </button>
              )}
              {myPubB64 && (
                <button type="button" onClick={() => void announceMyKey()} disabled={busy} className="underline text-slate-300 disabled:opacity-40">
                  مشاركة مفتاحي
                </button>
              )}
            </div>
          )}
          {selected && isGroupChat && (
            <div className="mt-1 flex flex-wrap items-center gap-2 text-[11px]">
              {activeGroupKey ? (
                <span className="rounded-full bg-emerald-500/15 px-2 py-0.5 text-emerald-300">🔒 تشفير المجموعة مفعّل · حقبة {activeGroupEpoch}</span>
              ) : (
                <span className="rounded-full bg-amber-500/15 px-2 py-0.5 text-amber-200">بانتظار مفتاح المجموعة · حقبة {activeGroupEpoch}</span>
              )}
              {identityPair && (
                <button
                  type="button"
                  onClick={() => void ensureGroupEpochKey(selected.id, activeGroupEpoch, selected.participants).then(() => setNotice(`تمت مزامنة مفتاح تشفير المجموعة (الحقبة ${activeGroupEpoch}).`)).catch(() => {})}
                  disabled={busy}
                  className="underline text-blue-300 disabled:opacity-40"
                >
                  مزامنة مفتاح المجموعة
                </button>
              )}
            </div>
          )}
          {showSafety && safetyCode && (
            <pre dir="ltr" className="mt-2 rounded-lg border border-emerald-400/20 bg-emerald-950/30 p-2 text-[11px] leading-5 text-emerald-200">{safetyCode}</pre>
          )}
          {otherTyping && <p className="mt-1 text-xs text-emerald-300" aria-live="polite">يكتب الآن…</p>}
          {otherPresenceAt && <p className="mt-1 text-[11px] text-slate-400">{otherPresenceActive ? 'نشط الآن في هذه المحادثة' : `آخر نشاط في المحادثة: ${timeLabel(otherPresenceAt)}`}</p>}
        </div>
        {selected && selected.type !== 'group' && otherUid && <button type="button" onClick={blockSelectedUser} disabled={blockBusy} className="rounded-lg border border-red-400/25 px-3 py-2 text-xs text-red-200 disabled:opacity-40">{blockBusy?'جارٍ الحظر…':'حظر المستخدم'}</button>}
      </header>
      {syncSummary.labelAr && (
        <div className={`flex flex-wrap items-center justify-between gap-2 border-b border-white/10 px-4 py-2 text-xs ${syncSummary.bannerTone === 'offline' || syncSummary.bannerTone === 'warning' ? 'bg-amber-500/15 text-amber-100' : 'bg-blue-500/10 text-blue-200'}`}>
          <span>{syncSummary.labelAr}</span>
          {syncSummary.canFlushOutbox && isOnline && (
            <button type="button" onClick={() => void flushOutboxQueue(true)} disabled={flushingOutbox} className="rounded-lg bg-white/10 px-3 py-1 text-[11px] font-bold hover:bg-white/20 disabled:opacity-40">
              {flushingOutbox ? 'جارٍ الإرسال…' : 'مزامنة الطابور الآن'}
            </button>
          )}
        </div>
      )}
      {selected?.type !== 'group' && <CallControls user={user} conversationId={selectedId || undefined} calleeUid={otherUid || undefined} />}
      <div className="flex-1 space-y-3 overflow-y-auto p-4">
        {selectedId && (hasMoreMessages || gapDetected) && <button type="button" onClick={loadOlderMessages} disabled={loadingOlder || loadingMessages} className="mx-auto block rounded-lg border border-white/10 px-4 py-2 text-xs text-slate-300 disabled:opacity-50">{loadingOlder ? 'جارٍ تحميل الأقدم…' : gapDetected ? 'استكمال الرسائل الفائتة / الأقدم' : 'تحميل رسائل أقدم'}</button>}
        {!selectedId && <p className="py-16 text-center text-sm text-slate-500">لا توجد محادثة محددة.</p>}
        {selectedId && loadingMessages && messages.length === 0 && <p className="text-sm text-slate-400">جارٍ تحميل الرسائل…</p>}
        {selectedId && !loadingMessages && messages.length === 0 && <p className="py-16 text-center text-sm text-slate-500">لا توجد رسائل بعد. أرسل أول رسالة.</p>}
        {messages.filter(m => !isKeyAnnouncement(m.text) && !isGroupKeyEnvelope(m.text)).map(message => {
          const isMine = message.senderUid === user.uid;
          const displayText = isEncryptedMessage(message.text)
            ? (decryptedMap[message.id] ?? '🔒 جارٍ فك تشفير الرسالة…')
            : message.text;
          const deliveryState = computeMessageDeliveryState({
            isMine,
            status: message.status,
            createdAtMillis: message.hasPendingWrites ? 0 : extractTimestampMillis(message.createdAt),
            otherDeliveredAtMillis: extractTimestampMillis(otherDeliveredAt),
            otherReadAtMillis: extractTimestampMillis(otherReadAt),
          });
          const statusLabel = deliveryState === 'failed'
            ? (message.errorMessage || 'تعذر الإرسال')
            : deliveryState === 'sending'
            ? ' · قيد الإرسال (محفوظ محلياً)'
            : deliveryState === 'read'
            ? ' · تمت القراءة'
            : deliveryState === 'delivered'
            ? ' · تم التسليم'
            : isMine
            ? ' · تم الإرسال'
            : '';

          return <div key={message.clientMessageId || message.id} className={`flex ${isMine ? 'justify-start' : 'justify-end'}`}>
            <article className={`max-w-[85%] rounded-2xl px-4 py-3 ${isMine ? 'bg-blue-600 text-white' : 'bg-white/10 text-slate-100'}`}>
              {message.replyToText && (
                <div className="mb-2 rounded-lg border-r-2 border-white/40 bg-black/20 px-2.5 py-1.5 text-[11px] opacity-90">
                  {message.replyToSender && <p className="font-bold">{message.replyToSender}</p>}
                  <p className="truncate">{isEncryptedMessage(message.replyToText) ? '🔒 رسالة مشفّرة' : message.replyToText}</p>
                </div>
              )}
              {message.type === 'image' && mediaUrls[message.id] && <a href={mediaUrls[message.id] || undefined} target="_blank" rel="noreferrer"><Image unoptimized width={640} height={480} src={mediaUrls[message.id] || ''} alt={message.fileName || 'صورة مرفقة'} className="mb-2 max-h-72 w-auto max-w-full rounded-xl object-contain" /></a>}
              {message.type === 'video' && mediaUrls[message.id] && <video src={mediaUrls[message.id] || undefined} controls playsInline preload="none" className="mb-2 max-h-72 max-w-full rounded-xl" />}
              {message.type === 'audio' && mediaUrls[message.id] && <audio src={mediaUrls[message.id] || undefined} controls preload="none" className="mb-2 max-w-full" />}
              {message.mediaPath && mediaUrls[message.id] === undefined && <p className="mb-2 text-xs opacity-70">جارٍ التحقق من المرفق…</p>}
              {message.mediaPath && mediaUrls[message.id] === null && <p className="mb-2 text-xs opacity-70">المرفق غير متاح على خطة Spark المجانية بدون مزود تخزين خارجي.</p>}
              {displayText && <p className="whitespace-pre-wrap break-words text-sm">{displayText}</p>}
              <div className="mt-2 flex flex-wrap items-center justify-between gap-3 text-[10px] opacity-75">
                <time>{timeLabel(message.createdAt || message.clientCreatedAtMillis)}{message.editedAt ? ' · معدّلة' : ''}{statusLabel}</time>
                <div className="flex gap-2">
                  {deliveryState === 'failed' && message.retryable !== false && (
                    <button type="button" onClick={() => void flushOutboxQueue(true)} className="rounded bg-amber-500/30 px-2 py-0.5 text-[10px] font-bold hover:bg-amber-500/50">إعادة المحاولة</button>
                  )}
                  <button type="button" onClick={() => { setEditingMsg(null); setReplyingTo(message); }} className="underline">رد</button>
                  {isMine && message.type === 'text' && !message.hasPendingWrites && (
                    <button type="button" onClick={() => { setReplyingTo(null); setEditingMsg(message); setDraft(displayText); }} className="underline">تعديل</button>
                  )}
                  <button type="button" onClick={() => void hideMessageForMe(message)} className="underline">حذف لدي</button>
                </div>
              </div>
            </article>
          </div>;
        })}
      </div>
      <form onSubmit={send} className="border-t border-white/10 p-3">
        <p className="mb-2 text-[11px] leading-5 text-slate-400">
          الرسائل النصية متزامنة مع دعم الحفظ المحلي والطابور عند انقطاع الشبكة. التشفير المتوافق مع Android يعتمد على X25519 + HKDF-SHA256 + AES-256-GCM.
        </p>
        {(replyingTo || editingMsg) && (
          <div className="mb-2 flex items-center justify-between gap-2 rounded-lg border border-blue-400/25 bg-blue-500/10 px-3 py-2 text-xs text-blue-100">
            <span className="truncate">
              {editingMsg ? 'تعديل الرسالة' : `رد على: ${isEncryptedMessage(replyingTo?.text || '') ? (decryptedMap[replyingTo?.id || ''] || 'رسالة مشفّرة') : replyingTo?.text}`}
            </span>
            <button type="button" onClick={() => { setReplyingTo(null); setEditingMsg(null); if (editingMsg) setDraft(''); }} className="underline">إلغاء</button>
          </div>
        )}
        {selected && ((isGroupChat && !activeGroupKey) || (!isGroupChat && !activePeerPub)) && (
          <label className="mb-2 flex items-center gap-2 rounded-lg border border-amber-400/25 bg-amber-500/10 px-3 py-2 text-[11px] text-amber-100">
            <input
              type="checkbox"
              checked={allowUnencryptedFallback}
              onChange={event => setAllowUnencryptedFallback(event.target.checked)}
              className="h-4 w-4"
            />
            <span>
              {isGroupChat
                ? 'مفتاح تشفير المجموعة غير متوفر بعد: لا ترسل بدون تشفير إلا إذا فعّلت هذا الخيار مؤقتاً.'
                : 'مفتاح الطرف الآخر غير متوفر: لا ترسل بدون تشفير إلا إذا فعّلت هذا الخيار مؤقتاً.'}
            </span>
          </label>
        )}
        <div className="flex gap-2">
          <input value={draft} onChange={event => setDraft(event.target.value)} maxLength={1000} disabled={!selectedId || busy} placeholder={editingMsg ? 'عدّل نص الرسالة…' : 'اكتب رسالتك…'} className="min-w-0 flex-1 rounded-xl border border-white/10 bg-slate-900 px-4 py-3 text-sm outline-none focus:border-blue-500 disabled:opacity-50" />
          <button disabled={!selectedId || !draft.trim() || busy || (((isGroupChat && !activeGroupKey) || (!isGroupChat && !activePeerPub)) && !allowUnencryptedFallback)} className="rounded-xl bg-blue-600 px-5 text-sm font-bold disabled:opacity-40">{busy ? '…' : editingMsg ? 'حفظ' : 'إرسال'}</button>
        </div>
      </form>
    </div>
    {notice && <p role="status" className="col-span-full border-t border-emerald-500/20 bg-emerald-500/10 p-3 text-xs leading-6 text-emerald-200">{notice}</p>}
    {error && <p role="alert" className="col-span-full border-t border-amber-500/20 bg-amber-500/10 p-3 text-xs leading-6 text-amber-200">تعذر تحميل البيانات أو تنفيذ العملية: {error}.</p>}
  </section>;
}
