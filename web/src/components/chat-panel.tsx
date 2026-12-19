'use client';
import {LocalMedia,uploadMedia} from './local-media';

import { FormEvent, useEffect, useMemo, useRef, useState } from 'react';
import { User } from 'firebase/auth';
import {
  collection, doc, documentId, endAt, getDoc, getDocFromServer, getDocs, limit, onSnapshot, orderBy, query, serverTimestamp,
  setDoc, startAfter, startAt, where, writeBatch, Timestamp
} from 'firebase/firestore';
import { getDownloadURL, ref as storageRef } from 'firebase/storage';
import { db, storage } from '@/lib/firebase/client';
import { postAuthenticated } from '@/lib/api';
import CallControls from '@/components/call-controls';

type Conversation = {
  id: string;
  participants: string[];
  lastMessage: string;
  lastMessageAt: Timestamp | null;
  type?: string;
  name?: string;
  status?: string;
};
type PublicProfile = { uid: string; displayName: string; city?: string; photoPath?: string };
type Message = {
  id: string;
  senderUid: string;
  type: string;
  text: string;
  createdAt: Timestamp | null;
  pending?: boolean;
  mediaPath?: string;
  contentType?: string;
  fileName?: string;
};

function timeLabel(value: Timestamp | null) {
  if (!value) return '';
  return new Intl.DateTimeFormat('ar', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: 'short' }).format(value.toDate());
}

export default function ChatPanel({ user, initialId, onSelect }: { user: User; initialId:string; onSelect:(id:string)=>void }) {
  const listRef=useRef<HTMLDivElement>(null);
  const [chats, setChats] = useState<Conversation[]>([]);
  const selectedId = initialId;
  const selectedRef = useRef(selectedId);
  selectedRef.current = selectedId;
  const setSelectedId = onSelect;
  const [permissions, setPermissions] = useState({presence:false, read:false});
  const [people, setPeople] = useState<Record<string,string>>({});
  const requested = useRef(new Set<string>());
  useEffect(() => {
    for (const c of chats) {
      const uid=c.type==='group'?undefined:c.participants.find(id=>id!==user.uid);
      if(!uid||requested.current.has(uid))continue;
      requested.current.add(uid);
      void getDoc(doc(db,'publicProfiles',uid)).then(s=>{
        const name=s.get('displayName');
        if(typeof name==='string' && name)setPeople(p=>({...p,[uid]:name}));
      }).catch(()=>requested.current.delete(uid));
    }
  },[chats,user.uid]);
  const [canAttach,setCanAttach]=useState(false);
  const [attachment,setAttachment]=useState<{chat:string;file:File}|null>(null);
  const [uploading,setUploading]=useState<number|null>(null);
  const [attachmentError,setAttachmentError]=useState('');
  useEffect(()=>{fetch('/api/health').then(r=>r.json()).then(c=>setCanAttach(c.localMedia===true)).catch(()=>{});},[]);
  async function sendFile(){
    if(!attachment || attachment.chat!==selectedId || uploading!==null || !navigator.onLine)return;
    setUploading(0);setAttachmentError('');
    try{
      const messageId=await uploadMedia(user,attachment.file,selectedId,'',setUploading);
      setAttachment(null);
      void postAuthenticated(user,'/api/v1/conversations/notify',{conversationId:selectedId,messageId}).catch(()=>{});
    }catch(error){setAttachmentError(error instanceof Error?error.message:'تعذر إرسال الملف.');}
    finally{setUploading(null);}
  }
  const [messages, setMessages] = useState<Message[]>([]);
  const [messageQuery,setMessageQuery]=useState('');
  const [nearEnd,setNearEnd]=useState(true);
  const [newBelow,setNewBelow]=useState(false);
  const lastScrolled=useRef('');
  const lastId=messages.at(-1)?.id;
  const lastAuthor=messages.at(-1)?.senderUid;
  const normalize=(s:string)=>s.normalize('NFKD').replace(/[\p{M}ـ]/gu,'').toLocaleLowerCase().trim();
  const needle=normalize(messageQuery);
  const visibleMessages=needle?messages.filter(m=>normalize(m.text||'').includes(needle)):messages;
  function jumpToEnd(){
    const list=listRef.current;
    if(list)list.scrollTop=list.scrollHeight;
    setNearEnd(true);setNewBelow(false);
  }
  useEffect(()=>{
    if(!lastId||needle){lastScrolled.current='';return;}
    if(lastScrolled.current===lastId)return;
    lastScrolled.current=lastId;
    if(nearEnd||lastAuthor===user.uid)jumpToEnd();
    else setNewBelow(true);
  },[lastId,needle,lastAuthor,user.uid,nearEnd]);
  const [offline,setOffline] = useState(false);
  const [waiting,setWaiting] = useState<Set<string>>(() => new Set());
  const sending = waiting.has(selectedId);
  const retries = useRef(new Map<string, {text:string; id:string}>());
  const [failed,setFailed] = useState<Set<string>>(() => new Set());
  useEffect(() => {
    const sync = () => setOffline(!navigator.onLine);
    sync();
    window.addEventListener('online', sync);
    window.addEventListener('offline', sync);
    return () => {
      window.removeEventListener('online', sync);
      window.removeEventListener('offline', sync);
    };
  }, []);
  const [drafts,setDrafts] = useState<Record<string,string>>({});
  const draft = drafts[selectedId] || '';
  function setDraft(text:string) {setDrafts(prev=>({...prev,[selectedId]:text}));}
  const [loadedChat, setLoadedChat] = useState('');
  const [mediaUrls, setMediaUrls] = useState<Record<string, string | null>>({});
  const [otherReadAt, setOtherReadAt] = useState<Timestamp | null>(null);
  const [otherDeliveredAt, setOtherDeliveredAt] = useState<Timestamp | null>(null);
  const [otherTyping, setOtherTyping] = useState(false);
  const [otherPresenceAt, setOtherPresenceAt] = useState<Timestamp | null>(null);
  const [presenceNow, setPresenceNow] = useState(Date.now());
  const [pageVisible, setPageVisible] = useState(false);
  const lastReadMessageRef = useRef('');
  const lastDeliveredMessageRef = useRef('');
  const lastTypingSentAtRef = useRef(0);
  const otherTypingTimeoutRef = useRef<ReturnType<typeof setTimeout> | null>(null);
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
  const [profileCity, setProfileCity] = useState('');
  const [profileReady, setProfileReady] = useState(false);
  const [profileSaving, setProfileSaving] = useState(false);

  useEffect(() => {
    let loaded = false;
    setPermissions({presence:false,read:false});
    return onSnapshot(doc(db,'users',user.uid), {includeMetadataChanges:true}, snapshot=>{
      if(!snapshot.metadata.fromCache && !snapshot.metadata.hasPendingWrites){
        setPermissions({
          presence:snapshot.exists() && snapshot.get('showOnlineStatus')!==false && snapshot.get('showLastSeen')!==false,
          read:snapshot.exists() && snapshot.get('showReadReceipts')!==false
        });
      }
      if(loaded || snapshot.metadata.fromCache)return;
      loaded=true;
      if(snapshot.exists()){
        setProfileName(snapshot.get('displayName') || user.displayName || user.email?.split('@')[0] || 'مستخدم IMI');
        setProfileCity(snapshot.get('city') || '');
      }
      setProfileReady(true);
    },()=>{
      setPermissions({presence:false,read:false});
      setProfileReady(false);
      setError('تعذّر تحميل إعدادات الخصوصية. توقّف تحديث حالة الاتصال والقراءة.');
    });
  }, [user.uid, user.displayName, user.email]);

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
    return onSnapshot(q, snapshot => {
      const rows = snapshot.docs.map(item => ({
        id: item.id,
        participants: (item.get('participants') as string[]) ?? [],
        lastMessage: item.get('lastMessage') ?? '',
        lastMessageAt: item.get('lastMessageAt') ?? null,
        type: item.get('type') ?? 'direct', name: item.get('name') ?? '', status: item.get('status') ?? 'active'
      })).filter(row => row.status !== 'blocked');
      setChats(rows);
      if(!selectedRef.current) setSelectedId(rows[0]?.id ?? '');
      else if(!snapshot.metadata.fromCache && !rows.some(row=>row.id===selectedRef.current)) {
        // A friend may open a thread older than the first page of 50 chats.
        const pinned=selectedRef.current;
        void getDoc(doc(db,'conversations',pinned)).then(s=>{
          if(selectedRef.current!==pinned)return;
          if(!s.exists()||s.get('status')==='blocked'){setSelectedId(rows[0]?.id??'');return;}
          setChats(prev=>prev.some(c=>c.id===pinned)?prev:[{...s.data(),id:pinned} as Conversation,...prev]);
        }).catch(()=>{if(selectedRef.current===pinned)setSelectedId(rows[0]?.id??'');});
      }
      setLoadingChats(false);
      setError('');
    }, reason => {
      setLoadingChats(false);
      setError(reason.message);
    });
  }, [user.uid, setSelectedId]);

  useEffect(() => {
    setMessageQuery('');setNearEnd(true);setNewBelow(false);
    setLoadedChat('');setLoadingOlder(false);setMediaUrls({});
    if (!selectedId) { setMessages([]); setHasMoreMessages(false); return; }
    setMessages([]);
    setHasMoreMessages(true);
    setLoadingMessages(true);
    const q = query(
      collection(db, 'conversations', selectedId, 'messages'),
      orderBy('createdAt', 'desc'),
      orderBy(documentId(), 'desc'),
      limit(50)
    );
    return onSnapshot(q, {includeMetadataChanges:true}, snapshot => {
      if (selectedRef.current!==selectedId) return;
      setLoadedChat(selectedId);
      const latest = snapshot.docs.map(item => ({
        id: item.id,
        senderUid: item.get('senderUid') ?? '',
        type: item.get('type') ?? 'text',
        text: item.get('text') ?? '',
        createdAt: item.get('createdAt') ?? null,
        pending: item.metadata.hasPendingWrites,
        mediaPath: item.get('mediaPath') ?? undefined,
        contentType: item.get('contentType') ?? undefined,
        fileName: item.get('fileName') ?? undefined
      })).reverse();
      setMessages(current => {
        const latestIds = new Set(latest.map(item => item.id));
        return [...current.filter(item => !item.pending && !latestIds.has(item.id)), ...latest];
      });
      if (snapshot.size < 50) setHasMoreMessages(false);
      setLoadingMessages(false);
      setError('');
    }, reason => {
      setLoadingMessages(false);
      setError(reason.message);
    });
  }, [selectedId]);

  const selected = useMemo(() => chats.find(chat => chat.id === selectedId), [chats, selectedId]);

  const otherUid = selected?.type === 'group' ? '' : (selected?.participants.find(uid => uid !== user.uid) ?? '');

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
    {
      setOtherReadAt(null);
      setOtherDeliveredAt(null);
      setOtherTyping(false);
      setOtherPresenceAt(null);
      if(!selectedId || !otherUid)return;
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
      setOtherPresenceAt(snapshot.exists() ? snapshot.get('lastSeenAt') ?? null : null);
    });
    const stopTyping = onSnapshot(typingRef, snapshot => {
      const active = snapshot.exists() && snapshot.get('isTyping') === true;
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
    const latestIncoming = [...messages].reverse().find(message => message.senderUid !== user.uid);
    const messageId = latestIncoming?.id;
    const receiptKey = messageId ? `${selectedId}:${messageId}` : '';
    if (loadedChat!==selectedId || !selectedId || !messageId || lastDeliveredMessageRef.current === receiptKey) return;
    lastDeliveredMessageRef.current = receiptKey;
    setDoc(doc(db, 'conversations', selectedId, 'deliveryReceipts', user.uid), {
      uid: user.uid,
      lastDeliveredAt: serverTimestamp(),
      lastDeliveredMessageId: messageId
    }, { merge: true }).catch(() => {
      lastDeliveredMessageRef.current = '';
    });
  }, [messages, selectedId, loadedChat, user.uid]);

  useEffect(() => {
    if (offline || !selectedId || !pageVisible || !permissions.presence) return;
    const ownPresenceRef = doc(db, 'conversations', selectedId, 'presence', user.uid);
    const heartbeat = () => setDoc(ownPresenceRef, {
      uid: user.uid,
      isOnline: true,
      lastSeenAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    }, { merge: true }).catch(() => {});
    heartbeat();
    const heartbeatTimer = setInterval(heartbeat, 45_000);
    return () => clearInterval(heartbeatTimer);
  }, [selectedId,user.uid,pageVisible,permissions.presence,offline]);

  useEffect(()=>{
    if(!otherPresenceAt || !pageVisible)return;
    setPresenceNow(Date.now());
    const timer=setInterval(()=>setPresenceNow(Date.now()),15000);
    return ()=>clearInterval(timer);
  },[otherPresenceAt,pageVisible]);

  useEffect(() => {
    const lastMessage = [...messages].reverse().find(m => !m.pending && m.senderUid !== user.uid);
    const receiptKey = lastMessage?.id ? `${selectedId}:${lastMessage.id}` : '';
    if (!lastMessage || needle || !nearEnd || loadedChat!==selectedId || !permissions.read || !selectedId || !pageVisible || !receiptKey || lastReadMessageRef.current === receiptKey) return;
    lastReadMessageRef.current = receiptKey;
    setDoc(doc(db, 'conversations', selectedId, 'readReceipts', user.uid), {
      uid: user.uid,
      lastReadAt: serverTimestamp(),
      lastReadMessageId: lastMessage.id
    }, { merge: true }).catch(() => {
      lastReadMessageRef.current = '';
    });
  }, [messages, selectedId, user.uid, pageVisible,loadedChat,permissions.read,nearEnd,needle]);

  useEffect(() => {
    if (!selectedId || offline) return;
    const typingRef = doc(db, 'conversations', selectedId, 'typing', user.uid);
    if (!draft.trim()) {
      lastTypingSentAtRef.current = 0;
      setDoc(typingRef, { uid: user.uid, isTyping: false, updatedAt: serverTimestamp() }, { merge: true }).catch(() => {});
      return;
    }
    const now = Date.now();
    if (now - lastTypingSentAtRef.current >= 4000) {
      lastTypingSentAtRef.current = now;
      setDoc(typingRef, { uid: user.uid, isTyping: true, updatedAt: serverTimestamp() }, { merge: true }).catch(() => {});
    }
    const stopTimer = setTimeout(() => {
      setDoc(typingRef, { uid: user.uid, isTyping: false, updatedAt: serverTimestamp() }, { merge: true }).catch(() => {});
      lastTypingSentAtRef.current = 0;
    }, 8000);
    return () => clearTimeout(stopTimer);
  }, [draft, selectedId, user.uid, offline]);


  async function loadOlderMessages() {
    const oldest = messages[0];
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
      const list=listRef.current; const oldHeight=list?.scrollHeight??0;
      const snapshot = await getDocs(olderQuery);
      if (selectedRef.current!==selectedId) return;
      const older = snapshot.docs.map(item => ({
        id: item.id,
        senderUid: item.get('senderUid') ?? '',
        type: item.get('type') ?? 'text',
        text: item.get('text') ?? '',
        createdAt: item.get('createdAt') ?? null,
        pending: item.metadata.hasPendingWrites,
        mediaPath: item.get('mediaPath') ?? undefined,
        contentType: item.get('contentType') ?? undefined,
        fileName: item.get('fileName') ?? undefined
      })).reverse();
      setMessages(current => {
        const known = new Set(current.map(message => message.id));
        return [...older.filter(message => !known.has(message.id)), ...current];
      });
      setHasMoreMessages(snapshot.size === 50);
      if(list)requestAnimationFrame(()=>{if(selectedRef.current===selectedId)list.scrollTop+=list.scrollHeight-oldHeight;});
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر تحميل الرسائل الأقدم.');
    } finally {
      if(selectedRef.current===selectedId)setLoadingOlder(false);
    }
  }

  useEffect(() => {
    let active = true;
    const mediaMessages = messages.filter(message => message.mediaPath && !message.mediaPath.startsWith("local/") && mediaUrls[message.id] === undefined);
    if (!mediaMessages.length) return;
    Promise.all(mediaMessages.map(async message => {
      try {
        return [message.id, await getDownloadURL(storageRef(storage, message.mediaPath!))] as const;
      } catch {
        return [message.id, null] as const;
      }
    })).then(entries => {
      if (!active) return;
      setMediaUrls(current => ({ ...current, ...Object.fromEntries(entries) }));
    });
    return () => { active = false; };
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
      const batch = writeBatch(db);
      batch.set(doc(db, 'users', user.uid), {
        displayName: name,
        city,
        updatedAt
      }, { merge: true });
      batch.set(doc(db, 'publicProfiles', user.uid), {
        uid: user.uid,
        displayName: name,
        city,
        updatedAt: serverTimestamp()
      }, { merge: true });
      await batch.commit();
      setNotice('تم حفظ الملف الشخصي.');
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

  async function startConversation(otherUid: string) {
    if (!otherUid || otherUid === user.uid || busy) return;
    setBusy(true);
    setError('');
    try {
      const response = await postAuthenticated<{ conversationId: string }>(
        user, '/api/v1/conversations/direct', { otherUid }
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
      const response = await postAuthenticated<{ conversationId: string }>(user, '/api/v1/conversations/groups', { name: groupName.trim(), participantUids: groupMembers });
      setSelectedId(response.conversationId);
      setGroupMembers([]); setGroupName(''); setSearchResults([]);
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
      await postAuthenticated(user, '/api/v1/conversations/groups/members', { conversationId: selectedId, participantUids: groupMembers });
      setGroupMembers([]);
      setNotice('تمت إضافة الأعضاء إلى المجموعة.');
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
      setMessages([]);
      setNotice('تم حظر المستخدم وإيقاف المحادثة المباشرة.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر حظر المستخدم.');
    } finally { setBlockBusy(false); }
  }

  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const text = draft.trim();
    if (!selectedId || !text || busy || sending || !navigator.onLine || loadedChat !== selectedId) return;
    if (text.length > 1000) { setError('الرسالة أطول من 1000 حرف.'); return; }
    setWaiting(prev => new Set(prev).add(selectedId));
    setFailed(prev => {const next = new Set(prev); next.delete(selectedId); return next;});
    setError('');
    try {
      const conversationRef = doc(db, 'conversations', selectedId);
      const retry = retries.current.get(selectedId);
      const messageRef = retry?.text === text
        ? doc(conversationRef, 'messages', retry.id)
        : doc(collection(conversationRef, 'messages'));
      retries.current.set(selectedId, {text, id:messageRef.id});
      const batch = writeBatch(db);
      batch.set(messageRef, {
        senderUid: user.uid,
        type: 'text',
        text,
        createdAt: serverTimestamp()
      });
      batch.update(conversationRef, {
        lastMessage: text,
        lastMessageId: messageRef.id,
        lastMessageAt: serverTimestamp(),
        lastSenderUid: user.uid
      });
      try {
        await batch.commit();
      } catch (error) {
        // A reconnect can replay a committed create after the acknowledgement was lost.
        // Only a server-confirmed copy of this exact message counts as success.
        const saved = await getDocFromServer(messageRef);
        if (!saved.exists() || saved.metadata.hasPendingWrites || saved.metadata.fromCache ||
            saved.get('senderUid') !== user.uid || saved.get('type') !== 'text' ||
            saved.get('text') !== text || !saved.get('createdAt')) throw error;
      }
      retries.current.delete(selectedId);
      setDrafts(prev=>prev[selectedId]===draft ? {...prev,[selectedId]:''} : prev);
      if(selectedRef.current===selectedId)setMessageQuery('');
      void postAuthenticated(user,'/api/v1/conversations/notify',{conversationId:selectedId,messageId:messageRef.id}).catch(()=>{});
    } catch {
      setFailed(prev => new Set(prev).add(selectedId));
    } finally {
      setWaiting(prev => {const next = new Set(prev); next.delete(selectedId); return next;});
    }
  }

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
            <div className="flex items-center justify-between gap-2"><span className="truncate text-sm font-semibold">{chat.type === 'group' ? (chat.name || 'مجموعة IMI') : (other ? people[other] || `مستخدم ${other.slice(0, 8)}` : 'محادثة')}</span><span className="shrink-0 text-[10px] text-slate-500">{timeLabel(chat.lastMessageAt)}</span></div>
            <p className="mt-2 truncate text-xs text-slate-400">{chat.lastMessage || 'ابدأ المحادثة'}</p>
          </button>;
        })}</div>}
    </aside>
    <div className="flex min-h-[420px] min-w-0 flex-col">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-white/10 px-4 py-3"><div><h3 className="font-bold">{selected?.type === 'group' ? (selected.name || 'مجموعة IMI') : (selected ? (people[otherUid] || 'المحادثة') : 'الرسائل')}</h3><p className="mt-1 text-xs text-slate-500">{selected ? (selected.type === 'group' ? 'محادثة جماعية' : 'محادثة فردية') : 'اختر محادثة من القائمة'}</p>{otherTyping && <p className="mt-1 text-xs text-emerald-300" aria-live="polite">يكتب الآن…</p>}{otherPresenceAt && <p className="mt-1 text-[11px] text-slate-400">{presenceNow - otherPresenceAt.toMillis() < 90_000 ? 'نشط الآن في هذه المحادثة' : `آخر نشاط في المحادثة: ${timeLabel(otherPresenceAt)}`}</p>}</div>{selected && selected.type !== 'group' && otherUid && <button type="button" onClick={blockSelectedUser} disabled={blockBusy} className="rounded-lg border border-red-400/25 px-3 py-2 text-xs text-red-200 disabled:opacity-40">{blockBusy?'جارٍ الحظر…':'حظر المستخدم'}</button>}</header>
      {selected?.type !== 'group' && <CallControls calleeUid={otherUid || undefined} />}
      {selectedId&&<div className="flex flex-wrap items-center gap-2 border-b border-white/10 p-3">
        <input type="search" placeholder="بحث في الرسائل المحمّلة…" aria-label="بحث في الرسائل المحمّلة" value={messageQuery}
          onChange={e=>setMessageQuery(e.target.value)} className="min-w-0 flex-1 rounded-xl bg-slate-900 px-3 py-2 text-sm"/>
        {needle&&<><span aria-live="polite" className="text-xs">{visibleMessages.length} نتيجة</span>
          <button type="button" className="text-xs text-blue-200" onClick={()=>{setMessageQuery('');setNearEnd(true)}}>مسح البحث</button></>}
      </div>}
      <div className="max-h-[65dvh] flex-1 space-y-3 overflow-y-auto p-4" ref={listRef}
        onScroll={event=>{
          if(needle)return;
          const list=event.currentTarget;
          const atEnd=list.scrollHeight-list.clientHeight-list.scrollTop<36;
          setNearEnd(atEnd);if(atEnd)setNewBelow(false);
        }}>
        {selectedId && hasMoreMessages && <button type="button" onClick={loadOlderMessages} disabled={loadingOlder || loadingMessages} className="mx-auto block rounded-lg border border-white/10 px-4 py-2 text-xs text-slate-300 disabled:opacity-50">{loadingOlder ? 'جارٍ تحميل الأقدم…' : 'تحميل رسائل أقدم'}</button>}
        {!selectedId && <p className="py-16 text-center text-sm text-slate-500">لا توجد محادثة محددة.</p>}
        {selectedId && loadingMessages && <p className="text-sm text-slate-400">جارٍ تحميل الرسائل…</p>}
        {selectedId && !loadingMessages && messages.length === 0 && <p className="py-16 text-center text-sm text-slate-500">لا توجد رسائل بعد. أرسل أول رسالة.</p>}
        {loadedChat===selectedId && visibleMessages.map(message => <div key={message.id} className={`flex ${message.senderUid === user.uid ? 'justify-start' : 'justify-end'}`}><article className={`max-w-[85%] rounded-2xl px-4 py-3 ${message.senderUid === user.uid ? 'bg-blue-600 text-white' : 'bg-white/10 text-slate-100'}`}>{message.mediaPath==='local/'+message.id && <LocalMedia key={selectedId+message.id} user={user} chat={selectedId} id={message.id} photo={message.type==='image'} controls playsInline className="max-h-72 max-w-full rounded-xl"/>}{message.type === 'image' && mediaUrls[message.id] && <a href={mediaUrls[message.id] || undefined} target="_blank" rel="noreferrer"><img src={mediaUrls[message.id] || undefined} alt={message.fileName || 'صورة مرفقة'} className="mb-2 max-h-72 max-w-full rounded-xl object-contain" /></a>}{message.type === 'video' && mediaUrls[message.id] && <video src={mediaUrls[message.id] || undefined} controls playsInline className="mb-2 max-h-72 max-w-full rounded-xl" />}{message.type === 'audio' && mediaUrls[message.id] && <audio src={mediaUrls[message.id] || undefined} controls className="mb-2 max-w-full" />}{message.mediaPath && !message.mediaPath.startsWith("local/") && mediaUrls[message.id] === undefined && <p className="mb-2 text-xs opacity-70">جارٍ تحميل المرفق…</p>}{message.mediaPath && !message.mediaPath.startsWith("local/") && mediaUrls[message.id] === null && <p className="mb-2 text-xs opacity-70">تعذر تحميل المرفق.</p>}{message.text && <p className="whitespace-pre-wrap break-words text-sm">{message.text}</p>}<time className="mt-2 block text-left text-[10px] opacity-60">{timeLabel(message.createdAt)}{message.senderUid === user.uid ? (message.pending ? ' · بانتظار التأكيد' : otherReadAt && message.createdAt && otherReadAt.toMillis() >= message.createdAt.toMillis() ? ' · تمت القراءة' : otherDeliveredAt && message.createdAt && otherDeliveredAt.toMillis() >= message.createdAt.toMillis() ? ' · تم التسليم' : ' · تم الإرسال') : ''}</time></article></div>)}
      </div>
      {newBelow&&!needle&&<button type="button" className="mx-auto rounded-full bg-blue-600 px-4 py-2 text-sm" onClick={jumpToEnd}>رسائل جديدة ↓</button>}
      <form onSubmit={send} className="border-t border-white/10 p-3">
        {selectedId && (offline || sending || failed.has(selectedId)) && <p className="mb-2 text-sm text-amber-300" role="status">
          {sending ? 'بانتظار تأكيد الخادم. أبقِ الصفحة مفتوحة.' :
            offline ? 'انقطع الاتصال. يمكنك متابعة الكتابة هنا وإرسال المسودة عند عودة الاتصال.' :
            'تعذر تأكيد الإرسال. أعد المحاولة بنفس النص لتفادي تكرار الرسالة.'}
        </p>}
         {canAttach && selectedId && <div className="mb-3 flex flex-wrap items-center gap-2 text-sm">
          <label className="cursor-pointer rounded-xl bg-blue-600/20 px-3 py-2 focus-within:ring-2">صورة أو فيديو
            <input type="file" className="sr-only" accept="image/jpeg,image/png,image/webp,video/mp4,video/webm" disabled={uploading!==null}
              onChange={e=>{const file=e.target.files?.[0];e.target.value='';if(file){setAttachment({file,chat:selectedId});setAttachmentError('');}}}/>
          </label>
          {attachment?.chat===selectedId ? <>
            <span className="max-w-40 truncate">{attachment.file.name}</span>
            <button type="button" className="rounded-lg bg-blue-600 px-3 py-2 text-white" disabled={offline||uploading!==null} onClick={sendFile}>
              {uploading===null?'إرسال المرفق':uploading+'%'}
            </button>
            <button type="button" disabled={uploading!==null} onClick={()=>setAttachment(null)}>إلغاء</button>
            {attachmentError&&<span role="alert">{attachmentError}</span>}
          </>:<span>حتى 25 ميغابايت</span>}
        </div>}
        <div className="flex gap-2"><input value={draft} onChange={event => setDraft(event.target.value)} maxLength={1000} disabled={!selectedId || busy || sending} placeholder="اكتب رسالتك…" className="min-w-0 flex-1 rounded-xl border border-white/10 bg-slate-900 px-4 py-3 text-sm outline-none focus:border-blue-500 disabled:opacity-50" /><button disabled={!selectedId || !draft.trim() || busy || offline || sending || loadedChat !== selectedId} className="rounded-xl bg-blue-600 px-5 text-sm font-bold disabled:opacity-40">{sending ? 'جارٍ الإرسال…' : 'إرسال'}</button></div></form>
    </div>
    {notice && <p role="status" className="col-span-full border-t border-emerald-500/20 bg-emerald-500/10 p-3 text-xs leading-6 text-emerald-200">{notice}</p>}
    {error && <p role="alert" className="col-span-full border-t border-amber-500/20 bg-amber-500/10 p-3 text-xs leading-6 text-amber-200">تعذر تحميل البيانات أو تنفيذ العملية: {error}. قد يتطلب الاستعلام فهرس Firestore أو صلاحيات مناسبة.</p>}
  </section>;
}
