import { readFileSync } from 'node:fs';
import { after, before, test } from 'node:test';
import assert from 'node:assert/strict';
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} from '@firebase/rules-unit-testing';
import { ref, uploadBytes, getBytes, deleteObject } from 'firebase/storage';
import {
  collection,
  doc,
  getDoc,
  getDocs,
  orderBy,
  runTransaction,
  query,
  setDoc,
  deleteDoc,
  serverTimestamp,
  Timestamp,
  where
} from 'firebase/firestore';

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-imi-security',
    firestore: { rules: readFileSync('firestore.rules', 'utf8') },
    storage: { rules: readFileSync('storage.rules', 'utf8') }
  });

  await env.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await setDoc(doc(db, 'users/alice'), { privateEmail: 'alice@example.invalid' });
    await setDoc(doc(db, 'users/bob'), { privateEmail: 'bob@example.invalid' });
    await setDoc(doc(db, 'publicProfiles/alice'), { uid: 'alice', displayName: 'Alice' });
    await setDoc(doc(db, 'publicProfiles/bob'), { uid: 'bob', displayName: 'Bob' });
    await setDoc(doc(db, 'publicProfiles/mallory'), { uid: 'mallory', displayName: 'Mallory' });
    await setDoc(doc(db, 'users/alice/friends/bob'), { uid: 'bob', status: 'accepted' });
    await setDoc(doc(db, 'users/bob/friends/alice'), { uid: 'alice', status: 'accepted' });
    await setDoc(doc(db, 'friendRequests/alice__bob'), { fromUid: 'alice', toUid: 'bob', status: 'pending' });
    await setDoc(doc(db, 'courses/math-basics'), { title: 'أساسيات الرياضيات', description: 'دورة اختبار', category: 'رياضيات', published: true });
    await setDoc(doc(db, 'courses/math-basics/lessons/lesson-1'), { title: 'الأعداد', content: 'محتوى اختبار', published: true });
    await setDoc(doc(db, 'courses/draft-course'), { title: 'مسودة', published: false });
    await setDoc(doc(db, 'users/alice/enrollments/math-basics'), { courseId: 'math-basics', completedLessonIds: [] });
    await setDoc(doc(db, 'calls/call-1'), { callerUid: 'alice', calleeUid: 'bob', conversationId: 'chat-1', kind: 'video', status: 'ringing', offerRevision: 0, answerRevision: -1, iceRestartCount: 0, createdAt: new Date(), expiresAt: Timestamp.fromDate(new Date(Date.now() + 60000)) });
    await setDoc(doc(db, 'conversations/chat-1'), {
      participants: ['alice', 'bob'],
      type: 'direct',
      createdBy: 'alice',
      createdAt: new Date(),
      lastMessageAt: new Date()
    });
    await setDoc(doc(db, 'conversations/chat-1/messages/receipt-target'), {
      senderUid: 'bob',
      type: 'text',
      text: 'رسالة اختبار موجودة',
      createdAt: new Date()
    });
    await setDoc(doc(db, 'conversations/chat-1/messages/own-message'), {
      senderUid: 'alice',
      type: 'text',
      text: 'رسالة أرسلها صاحب الإيصال',
      createdAt: new Date()
    });
  });
});

after(async () => {
  await env?.cleanup();
});


test('FCM registration tokens are private and owner-managed', async () => {
  const token = 'fcm-token-abcdefghijklmnopqrstuvwxyz0123456789';
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const tokenRef = doc(aliceDb, 'users/alice/fcmTokens', token);
  await assertSucceeds(setDoc(tokenRef, {
    token, createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertSucceeds(getDoc(tokenRef));
  await assertFails(getDoc(doc(bobDb, 'users/alice/fcmTokens', token)));
  await assertFails(setDoc(doc(aliceDb, 'users/alice/fcmTokens/forged-token-abcdefghijklmnopqrstuvwxyz'), {
    token: 'different-token-abcdefghijklmnopqrstuvwxyz', createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(tokenRef, {
    token: 'forged-token-abcdefghijklmnopqrstuvwxyz'
  }));
  await assertSucceeds((await import('firebase/firestore')).updateDoc(tokenRef, {
    updatedAt: serverTimestamp()
  }));
});

test('notifications are server-created, private to their owner, and clients may only mark them read', async () => {
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'users/alice/notifications/chat-1_msg-1'), {
      type: 'message', senderUid: 'bob', conversationId: 'chat-1',
      messageId: 'msg-1', preview: 'مرحبا', createdAt: serverTimestamp(), readAt: null
    });
  });
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const aliceNotification = doc(aliceDb, 'users/alice/notifications/chat-1_msg-1');
  await assertSucceeds(getDoc(aliceNotification));
  await assertFails(getDoc(doc(bobDb, 'users/alice/notifications/chat-1_msg-1')));
  await assertFails(setDoc(doc(aliceDb, 'users/alice/notifications/forged'), {
    type: 'message', senderUid: 'alice', preview: 'مزيف', readAt: null
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(aliceNotification, {
    preview: 'تعديل محتوى الإشعار'
  }));
  await assertSucceeds((await import('firebase/firestore')).updateDoc(aliceNotification, {
    readAt: serverTimestamp()
  }));
});

test('friend requests are visible only to their sender and recipient and clients cannot forge them', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  await assertSucceeds(getDoc(doc(aliceDb, 'friendRequests/alice__bob')));
  await assertSucceeds(getDoc(doc(bobDb, 'friendRequests/alice__bob')));
  await assertFails(getDoc(doc(malloryDb, 'friendRequests/alice__bob')));
  await assertFails(setDoc(doc(aliceDb, 'friendRequests/forged'), {
    fromUid: 'alice', toUid: 'mallory', status: 'accepted'
  }));
});

test('status documents are readable only by the owner and a reciprocal accepted friend', async () => {
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), 'users/alice/statuses/friend-visible'), {
      ownerUid: 'alice',
      text: 'حالة مرئية للصديق',
      createdAt: serverTimestamp(),
      expiresAt: Timestamp.fromDate(new Date(Date.now() + 60 * 60 * 1000))
    });
    await setDoc(doc(context.firestore(), 'users/alice/friends/mallory'), { status: 'accepted' });
  });
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  const statusPath = 'users/alice/statuses/friend-visible';
  await assertSucceeds(getDoc(doc(aliceDb, statusPath)));
  await assertSucceeds(getDoc(doc(bobDb, statusPath)));
  await assertFails(getDoc(doc(malloryDb, statusPath)));
});


test('content reports and moderation logs are admin-readable but never client-writable', async () => {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'contentReports/report-1'), {
      reporterUid: 'alice', targetType: 'academyLesson', courseId: 'math-basics',
      lessonId: 'lesson-1', reason: 'incorrect', details: 'اختبار', status: 'open', createdAt: new Date()
    });
    await setDoc(doc(db, 'moderationLogs/log-1'), {
      actorUid: 'admin', action: 'report_resolved', reportId: 'report-1', createdAt: new Date()
    });
  });
  const aliceDb = env.authenticatedContext('alice').firestore();
  const adminDb = env.authenticatedContext('admin', { admin: true }).firestore();
  await assertFails(getDoc(doc(aliceDb, 'contentReports/report-1')));
  await assertSucceeds(getDoc(doc(adminDb, 'contentReports/report-1')));
  await assertFails(setDoc(doc(aliceDb, 'contentReports/forged'), { reporterUid: 'alice', status: 'open' }));
  await assertFails(setDoc(doc(adminDb, 'contentReports/admin-forged'), { reporterUid: 'admin', status: 'open' }));
  await assertFails(deleteDoc(doc(adminDb, 'contentReports/report-1')));
  await assertFails(getDoc(doc(aliceDb, 'moderationLogs/log-1')));
  await assertSucceeds(getDoc(doc(adminDb, 'moderationLogs/log-1')));
  await assertFails(setDoc(doc(adminDb, 'moderationLogs/forged'), { actorUid: 'admin' }));
  await assertFails(getDoc(doc(aliceDb, 'reportRateLimits/alice')));
});

test('only reviewed published curriculum is public; hidden and unreviewed nodes stay admin-only', async () => {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'curriculumNodes/primary'), {
      id: 'primary', parentId: null, type: 'level', nameAr: 'التعليم الابتدائي',
      nameFr: 'Enseignement primaire', language: 'ar', order: 1,
      semester: null, officialSource: 'https://pw.men.gov.ma/', needsReview: false,
      status: 'published', createdAt: new Date(), updatedAt: new Date()
    });
    await setDoc(doc(db, 'curriculumNodes/hidden-unit'), {
      id: 'hidden-unit', parentId: 'primary', type: 'unit', nameAr: 'محاور قيد التوثيق',
      nameFr: 'Axes à documenter', language: 'unknown', order: 1,
      semester: null, officialSource: null, needsReview: true,
      status: 'hidden', createdAt: new Date(), updatedAt: new Date()
    })
    await setDoc(doc(db, 'curriculumNodes/unreviewed-published'), {
      id: 'unreviewed-published', parentId: 'primary', type: 'subject', nameAr: 'مادة غير مراجعة',
      nameFr: 'Matière non révisée', language: 'ar', order: 2,
      semester: null, officialSource: null, needsReview: true,
      status: 'published', createdAt: new Date(), updatedAt: new Date()
    });
  });
  const guestDb = env.unauthenticatedContext().firestore();
  const aliceDb = env.authenticatedContext('alice').firestore();
  const adminDb = env.authenticatedContext('admin', { admin: true }).firestore();
  await assertSucceeds(getDoc(doc(guestDb, 'curriculumNodes/primary')));
  await assertFails(getDoc(doc(guestDb, 'curriculumNodes/hidden-unit')));
  await assertFails(getDoc(doc(guestDb, 'curriculumNodes/unreviewed-published')));
  const publicNodes = await getDocs(query(collection(guestDb, 'curriculumNodes'), where('status', '==', 'published'), where('needsReview', '==', false), where('type', 'in', ['level', 'track', 'subject', 'unit'])));
  assert.deepEqual(publicNodes.docs.map(item => item.id), ['primary']);
  await assertSucceeds(getDoc(doc(adminDb, 'curriculumNodes/unreviewed-published')));
  await assertSucceeds(getDoc(doc(adminDb, 'curriculumNodes/hidden-unit')));
  await assertFails(setDoc(doc(aliceDb, 'curriculumNodes/forged'), {
    id: 'forged', parentId: null, type: 'level', nameAr: 'مزيف', nameFr: 'Fake',
    language: 'ar', order: 1, semester: null, officialSource: null,
    needsReview: false, status: 'published', createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'curriculumNodes/hidden-unit'), {
    status: 'published', updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(adminDb, 'curriculumNodes/hidden-unit'), {
    status: 'published', updatedAt: serverTimestamp()
  }));
  await assertSucceeds((await import('firebase/firestore')).updateDoc(doc(adminDb, 'curriculumNodes/hidden-unit'), {
    status: 'hidden', updatedAt: serverTimestamp()
  }));
});

test('learners can read published Academy content but cannot publish or modify it', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  await assertSucceeds(getDoc(doc(aliceDb, 'courses/math-basics')));
  await assertSucceeds(getDoc(doc(bobDb, 'courses/math-basics/lessons/lesson-1')));
  await assertFails(getDoc(doc(aliceDb, 'courses/draft-course')));
  await assertFails(getDoc(doc(aliceDb, 'courses/math-basics/lessons/not-published')));
  await assertFails(setDoc(doc(aliceDb, 'courses/fake-course'), { title: 'مزيف', published: true }));
  await assertFails(setDoc(doc(aliceDb, 'courses/math-basics/lessons/lesson-2'), { title: 'درس مزيف', published: true }));
});

test('published Academy content is readable without an account while drafts stay private', async () => {
  const guestDb = env.unauthenticatedContext().firestore();
  await assertSucceeds(getDoc(doc(guestDb, 'courses/math-basics')));
  await assertSucceeds(getDoc(doc(guestDb, 'courses/math-basics/lessons/lesson-1')));
  await assertFails(getDoc(doc(guestDb, 'courses/draft-course')));
  await assertFails(getDoc(doc(guestDb, 'courses/draft-course/lessons/lesson-1')));
});

test('only verified Academy admins can read draft content; client writes remain denied', async () => {
  const learnerDb = env.authenticatedContext('learner').firestore();
  const adminDb = env.authenticatedContext('academy-admin', { admin: true }).firestore();
  await assertFails(getDoc(doc(learnerDb, 'courses/draft-course')));
  await assertSucceeds(getDoc(doc(adminDb, 'courses/draft-course')));
  await assertSucceeds(getDoc(doc(adminDb, 'courses/math-basics/lessons/lesson-1')));
  await assertFails(setDoc(doc(adminDb, 'courses/admin-forged-course'), {
    title: 'كتابة من العميل', published: true
  }));
  await assertFails(setDoc(doc(adminDb, 'courses/draft-course/lessons/admin-forged-lesson'), {
    title: 'درس مزيف', published: true
  }));
});

test('enrollment and lesson progress are private and server-write-only', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  await assertSucceeds(getDoc(doc(aliceDb, 'users/alice/enrollments/math-basics')));
  await assertFails(getDoc(doc(bobDb, 'users/alice/enrollments/math-basics')));
  await assertFails(setDoc(doc(aliceDb, 'users/alice/enrollments/forged-course'), {
    courseId: 'forged-course', completedLessonIds: ['lesson-1']
  }));
});

test('public profile photoPath is restricted to the owner avatar namespace', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  await assertSucceeds(setDoc(doc(aliceDb, 'publicProfiles/alice'), {
    uid: 'alice', displayName: 'Alice Updated',
    photoPath: 'users/alice/avatars/profile.webp',
    updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(aliceDb, 'publicProfiles/alice'), {
    uid: 'alice', displayName: 'Alice Updated',
    photoPath: 'https://attacker.invalid/avatar.png',
    updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(aliceDb, 'publicProfiles/bob'), {
    uid: 'bob', displayName: 'Forged Bob',
    photoPath: 'users/bob/avatars/profile.webp',
    updatedAt: serverTimestamp()
  }));
});

test('unauthenticated clients cannot read private user documents', async () => {
  const db = env.unauthenticatedContext().firestore();
  await assertFails(getDoc(doc(db, 'users/alice')));
});

test('a user can read their own private document but another user cannot', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  await assertSucceeds(getDoc(doc(aliceDb, 'users/alice')));
  await assertFails(getDoc(doc(bobDb, 'users/alice')));
});

test('clients cannot create conversations directly; trusted callable owns creation', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const base = {
    participants: ['alice', 'bob'],
    createdBy: 'alice',
    createdAt: serverTimestamp(),
    lastMessage: '',
    lastMessageAt: serverTimestamp()
  };

  await assertFails(setDoc(doc(aliceDb, 'conversations/direct-created'), base));
  await assertFails(setDoc(doc(aliceDb, 'conversations/group-injection'), {
    ...base,
    participants: ['alice', 'bob', 'mallory']
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/duplicate-self'), {
    ...base,
    participants: ['alice', 'alice']
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/unknown-profile'), {
    ...base,
    participants: ['alice', 'unknown-user']
  }));
});

test('conversation members can list only conversations containing their UID', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  const aliceQuery = query(collection(aliceDb, 'conversations'), where('participants', 'array-contains', 'alice'), orderBy('lastMessageAt', 'desc'));
  const bobQuery = query(collection(bobDb, 'conversations'), where('participants', 'array-contains', 'bob'), orderBy('lastMessageAt', 'desc'));
  const aliceChats = await getDocs(aliceQuery);
  const bobChats = await getDocs(bobQuery);
  assert.equal(aliceChats.size, 1);
  assert.equal(bobChats.size, 1);
  assert.equal(aliceChats.docs[0].id, 'chat-1');
  assert.equal(bobChats.docs[0].id, 'chat-1');
  const unauthorizedQuery = query(collection(malloryDb, 'conversations'), where('participants', 'array-contains', 'alice'), orderBy('lastMessageAt', 'desc'));
  await assertFails(getDocs(unauthorizedQuery));
});

test('blocked conversations keep participant-only list access but hide the document and messages', async () => {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'conversations/blocked-chat'), {
      participants: ['alice', 'bob'], type: 'direct', status: 'blocked',
      lastMessage: '', createdAt: new Date(), lastMessageAt: new Date()
    });
    await setDoc(doc(db, 'conversations/blocked-chat/messages/hidden-message'), {
      senderUid: 'alice', type: 'text', text: 'يجب ألا تظهر بعد الحظر', createdAt: new Date()
    });
  });
  const aliceDb = env.authenticatedContext('alice').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  await assertFails(getDoc(doc(aliceDb, 'conversations/blocked-chat')));
  await assertFails(getDoc(doc(aliceDb, 'conversations/blocked-chat/messages/hidden-message')));
  const memberQuery = query(collection(aliceDb, 'conversations'), where('participants', 'array-contains', 'alice'));
  const memberResults = await getDocs(memberQuery);
  assert.equal(memberResults.docs.some(item => item.id === 'blocked-chat'), true);
  const outsiderQuery = query(collection(malloryDb, 'conversations'), where('participants', 'array-contains', 'alice'));
  await assertFails(getDocs(outsiderQuery));
});

test('conversation preview updates must reference a message created in the same batch by the sender', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const conversation = doc(aliceDb, 'conversations/chat-1');
  const message = doc(aliceDb, 'conversations/chat-1/messages/preview-batch-message');
  const { writeBatch } = await import('firebase/firestore');

  const validBatch = writeBatch(aliceDb);
  validBatch.set(message, {
    senderUid: 'alice', type: 'text', text: 'رسالة أصلية', createdAt: serverTimestamp()
  });
  validBatch.update(conversation, {
    lastMessage: 'رسالة أصلية', lastMessageAt: serverTimestamp(),
    lastSenderUid: 'alice', lastMessageId: message.id
  });
  await assertSucceeds(validBatch.commit());

  const forgedBatch = writeBatch(aliceDb);
  forgedBatch.update(conversation, {
    lastMessage: 'معاينة مزيفة', lastMessageAt: serverTimestamp(),
    lastSenderUid: 'alice', lastMessageId: 'not-created'
  });
  await assertFails(forgedBatch.commit());

  const mismatchBatch = writeBatch(aliceDb);
  const mismatchMessage = doc(aliceDb, 'conversations/chat-1/messages/preview-mismatch');
  mismatchBatch.set(mismatchMessage, {
    senderUid: 'alice', type: 'text', text: 'النص الحقيقي', createdAt: serverTimestamp()
  });
  mismatchBatch.update(conversation, {
    lastMessage: 'نص مختلف مزيف', lastMessageAt: serverTimestamp(),
    lastSenderUid: 'alice', lastMessageId: mismatchMessage.id
  });
  await assertFails(mismatchBatch.commit());
});

test('media message previews must match the real image, audio, or video message', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const conversation = doc(aliceDb, 'conversations/chat-1');
  const { writeBatch, collection } = await import('firebase/firestore');
  const cases = [
    { type: 'image', contentType: 'image/png', fileName: 'photo.png', label: '📷 صورة' },
    { type: 'audio', contentType: 'audio/webm', fileName: 'voice.webm', label: '🎤 رسالة صوتية' },
    { type: 'video', contentType: 'video/mp4', fileName: 'clip.mp4', label: '🎬 فيديو' }
  ];

  for (const item of cases) {
    const message = doc(collection(conversation, 'messages'), `preview-${item.type}`);
    const batch = writeBatch(aliceDb);
    batch.set(message, {
      senderUid: 'alice',
      type: item.type,
      mediaPath: `conversations/chat-1/alice/${message.id}/${item.fileName}`,
      contentType: item.contentType,
      fileName: item.fileName,
      createdAt: serverTimestamp()
    });
    batch.update(conversation, {
      lastMessage: item.label,
      lastMessageAt: serverTimestamp(),
      lastSenderUid: 'alice',
      lastMessageId: message.id
    });
    await assertSucceeds(batch.commit());
  }

  const captionedMessage = doc(collection(conversation, 'messages'), 'preview-captioned-image');
  const captionedBatch = writeBatch(aliceDb);
  captionedBatch.set(captionedMessage, {
    senderUid: 'alice',
    type: 'image',
    text: 'صورة من الرحلة',
    mediaPath: `conversations/chat-1/alice/${captionedMessage.id}/photo.png`,
    contentType: 'image/png',
    fileName: 'photo.png',
    createdAt: serverTimestamp()
  });
  captionedBatch.update(conversation, {
    lastMessage: 'صورة من الرحلة',
    lastMessageAt: serverTimestamp(),
    lastSenderUid: 'alice',
    lastMessageId: captionedMessage.id
  });
  await assertSucceeds(captionedBatch.commit());

  const forgedMessage = doc(collection(conversation, 'messages'), 'preview-forged-image');
  const forgedBatch = writeBatch(aliceDb);
  forgedBatch.set(forgedMessage, {
    senderUid: 'alice',
    type: 'image',
    mediaPath: `conversations/chat-1/alice/${forgedMessage.id}/photo.png`,
    contentType: 'image/png',
    fileName: 'photo.png',
    createdAt: serverTimestamp()
  });
  forgedBatch.update(conversation, {
    lastMessage: 'معاينة غير صحيحة',
    lastMessageAt: serverTimestamp(),
    lastSenderUid: 'alice',
    lastMessageId: forgedMessage.id
  });
  await assertFails(forgedBatch.commit());
});

test('conversation presence is visible only to members and each user owns their heartbeat', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  const alicePresence = doc(aliceDb, 'conversations/chat-1/presence/alice');
  await assertSucceeds(setDoc(alicePresence, {
    uid: 'alice', isOnline: true, lastSeenAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertSucceeds(getDoc(alicePresence));
  await assertSucceeds(getDoc(doc(bobDb, 'conversations/chat-1/presence/alice')));
  await assertFails(getDoc(doc(malloryDb, 'conversations/chat-1/presence/alice')));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/presence/bob'), {
    uid: 'bob', isOnline: true, lastSeenAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'conversations/chat-1/presence/alice'), {
      uid: 'alice', isOnline: true,
      lastSeenAt: Timestamp.fromDate(new Date(Date.now() - 60_000)),
      updatedAt: Timestamp.fromDate(new Date(Date.now() - 60_000))
    });
  });
  await assertSucceeds((await import('firebase/firestore')).updateDoc(alicePresence, {
    isOnline: true, lastSeenAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
});

test('conversation read receipts and typing state are private to members and self-writable only', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  const aliceReceipt = doc(aliceDb, 'conversations/chat-1/readReceipts/alice');
  await assertSucceeds(setDoc(aliceReceipt, {
    uid: 'alice', lastReadAt: serverTimestamp(), lastReadMessageId: 'receipt-target'
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/readReceipts/alice'), {
    uid: 'alice', lastReadAt: serverTimestamp(), lastReadMessageId: 'missing-message'
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/readReceipts/bob'), {
    uid: 'bob', lastReadAt: serverTimestamp(), lastReadMessageId: 'receipt-target'
  }));
  await assertSucceeds(getDoc(aliceReceipt));
  await assertFails(getDoc(doc(malloryDb, 'conversations/chat-1/readReceipts/alice')));
  const aliceDelivery = doc(aliceDb, 'conversations/chat-1/deliveryReceipts/alice');
  await assertSucceeds(setDoc(aliceDelivery, {
    uid: 'alice', lastDeliveredAt: serverTimestamp(), lastDeliveredMessageId: 'receipt-target'
  }));
  await assertFails(setDoc(aliceDelivery, {
    uid: 'alice', lastDeliveredAt: serverTimestamp(), lastDeliveredMessageId: 'missing-message'
  }));
  await assertFails(setDoc(aliceDelivery, {
    uid: 'alice', lastDeliveredAt: serverTimestamp(), lastDeliveredMessageId: 'own-message'
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/deliveryReceipts/bob'), {
    uid: 'bob', lastDeliveredAt: serverTimestamp(), lastDeliveredMessageId: 'receipt-target'
  }));
  await assertFails(getDoc(doc(malloryDb, 'conversations/chat-1/deliveryReceipts/alice')));

  const aliceTyping = doc(aliceDb, 'conversations/chat-1/typing/alice');
  await assertSucceeds(setDoc(aliceTyping, {
    uid: 'alice', isTyping: true, updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/typing/bob'), {
    uid: 'bob', isTyping: true, updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(malloryDb, 'conversations/chat-1/typing/mallory'), {
    uid: 'mallory', isTyping: true, updatedAt: serverTimestamp()
  }));
  await new Promise(resolve => setTimeout(resolve, 1100));
  await assertSucceeds((await import('firebase/firestore')).updateDoc(aliceTyping, {
    isTyping: false, updatedAt: serverTimestamp()
  }));
});

test('only conversation participants can read a conversation', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  await assertSucceeds(getDoc(doc(aliceDb, 'conversations/chat-1')));
  await assertFails(getDoc(doc(malloryDb, 'conversations/chat-1')));
});

test('a participant can create a message only under their own UID', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  await assertSucceeds(setDoc(doc(aliceDb, 'conversations/chat-1/messages/msg-1'), {
    senderUid: 'alice',
    type: 'text',
    text: 'مرحبا',
    createdAt: serverTimestamp()
  }));
  await assertSucceeds(setDoc(doc(aliceDb, 'conversations/chat-1/messages/image-1'), {
    senderUid: 'alice',
    type: 'image',
    mediaPath: 'conversations/chat-1/alice/image-1/photo.png',
    contentType: 'image/png',
    fileName: 'photo.png',
    createdAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/messages/foreign-path'), {
    senderUid: 'alice',
    type: 'image',
    mediaPath: 'conversations/chat-1/bob/foreign-path/photo.png',
    contentType: 'image/png',
    fileName: 'photo.png',
    createdAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/messages/invalid-type'), {
    senderUid: 'alice',
    type: 'image',
    mediaPath: 'conversations/chat-1/alice/invalid-type/file.exe',
    contentType: 'application/octet-stream',
    fileName: 'file.exe',
    createdAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/chat-1/messages/msg-2'), {
    senderUid: 'bob',
    type: 'text',
    text: 'انتحال هوية',
    createdAt: serverTimestamp()
  }));
});

test('non-members cannot write messages into another conversation', async () => {
  const malloryDb = env.authenticatedContext('mallory').firestore();
  await assertFails(setDoc(doc(malloryDb, 'conversations/chat-1/messages/msg-3'), {
    senderUid: 'mallory',
    type: 'text',
    text: 'غير مصرح',
    createdAt: serverTimestamp()
  }));
});


test('block records are owner-readable, server-managed, and block direct conversations', async () => {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'users/carol/blockedUsers/dave'), { uid: 'dave', blockedAt: new Date() });
    await setDoc(doc(db, 'conversations/blocked-direct'), { participants: ['carol', 'dave'], type: 'direct', status: 'blocked', lastMessage: '', createdBy: 'carol' });
    await setDoc(doc(db, 'conversations/blocked-group'), { type: 'group', participants: ['carol', 'dave', 'alice'], createdBy: 'carol' });
  });
  const carol = env.authenticatedContext('carol').firestore();
  const dave = env.authenticatedContext('dave').firestore();
  await assertSucceeds(getDoc(doc(carol, 'users/carol/blockedUsers/dave')));
  await assertFails(getDoc(doc(dave, 'users/carol/blockedUsers/dave')));
  await assertFails(setDoc(doc(carol, 'users/carol/blockedUsers/mallory'), { uid: 'mallory' }));
  await assertFails(getDoc(doc(carol, 'conversations/blocked-direct')));
  await assertFails(getDoc(doc(dave, 'conversations/blocked-direct')));
  await assertSucceeds(getDoc(doc(carol, 'conversations/blocked-group')));
  await assertSucceeds(getDoc(doc(dave, 'conversations/blocked-group')));
});

test('teacher applications and profiles are private and client writes cannot grant roles', async () => {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'teacherApplications/alice'), { uid: 'alice', fullName: 'أستاذة اختبار', proofUrl: 'https://drive.google.com/file/d/test/view', status: 'pending' });
    await setDoc(doc(db, 'teacherProfiles/alice'), { uid: 'alice', published: true, profileComplete: true });
    await setDoc(doc(db, 'teacherProfiles/bob'), { uid: 'bob', published: false, profileComplete: false });
    await setDoc(doc(db, 'teacherProfiles/carol'), { uid: 'carol', profileComplete: true });
    await setDoc(doc(db, 'teacherLiveSessions/mock-room'), { teacherUid: 'alice', status: 'mock_scheduled' });
    await setDoc(doc(db, 'teacherLiveSessions/real-room'), { teacherUid: 'alice', status: 'scheduled' });
    await setDoc(doc(db, 'moderationAudit/audit-1'), { actorUid: 'admin', action: 'teacher_application_approved' });
  });
  const alice = env.authenticatedContext('alice').firestore();
  const mallory = env.authenticatedContext('mallory').firestore();
  const admin = env.authenticatedContext('admin', { admin: true }).firestore();
  const guest = env.unauthenticatedContext().firestore();
  await assertSucceeds(getDoc(doc(alice, 'teacherApplications/alice')));
  await assertFails(getDoc(doc(mallory, 'teacherApplications/alice')));
  await assertSucceeds(getDoc(doc(admin, 'teacherApplications/alice')));
  await assertFails(setDoc(doc(alice, 'teacherApplications/alice'), { uid: 'alice', status: 'approved' }));
  await assertFails(setDoc(doc(admin, 'teacherApplications/alice'), { uid: 'alice', status: 'approved' }));
  const newApplicant = env.authenticatedContext('charlie').firestore();
  await assertFails(setDoc(doc(newApplicant, 'teacherApplications/charlie'), {
    uid: 'charlie', fullName: 'أستاذ اختبار',
    proofUrl: 'https://drive.google.com/file/d/test/view',
    subjectIds: ['math'], levelIds: ['primary'], status: 'pending'
  }));
  await assertFails(setDoc(doc(newApplicant, 'teacherApplications/forged'), {
    uid: 'forged', fullName: 'أستاذ مزيف',
    proofUrl: 'https://drive.google.com/file/d/test/view',
    subjectIds: ['math'], levelIds: ['primary'], status: 'pending'
  }));
  await assertFails(getDoc(doc(guest, 'teacherProfiles/alice')));
  await assertSucceeds(getDoc(doc(mallory, 'teacherProfiles/alice')));
  await assertFails(getDoc(doc(mallory, 'teacherProfiles/bob')));
  await assertFails(getDoc(doc(mallory, 'teacherProfiles/carol')));
  await assertSucceeds(getDoc(doc(alice, 'teacherProfiles/alice')));
  await assertSucceeds(getDoc(doc(admin, 'teacherProfiles/bob')));
  await assertFails(setDoc(doc(alice, 'teacherProfiles/alice'), { published: true, verified: true }));
  await assertFails(getDoc(doc(guest, 'teacherLiveSessions/real-room')));
  await assertSucceeds(getDoc(doc(mallory, 'teacherLiveSessions/real-room')));
  await assertFails(getDoc(doc(guest, 'teacherLiveSessions/mock-room')));
  await assertSucceeds(getDoc(doc(alice, 'teacherLiveSessions/mock-room')));
  await assertFails(getDoc(doc(admin, 'moderationAudit/audit-1')));
  await assertFails(setDoc(doc(alice, 'moderationAudit/client-forged'), { actorUid: 'alice' }));
  await assertFails(setDoc(doc(admin, 'moderationAudit/admin-forged'), { actorUid: 'admin' }));
  await assertFails(getDoc(doc(alice, 'moderationAudit/audit-1')));
});

test('blocked direct conversation media becomes unreadable to both participants', async () => {
  let mediaPath = 'conversations/blocked-media/carol/message-1/photo.png';
  await env.withSecurityRulesDisabled(async context => {
    await uploadBytes(ref(context.storage(), mediaPath), new Blob(['image-data'], { type: 'image/png' }));
    const db = context.firestore();
    await setDoc(doc(db, 'conversations/blocked-media'), { participants: ['carol', 'dave'] });
    await setDoc(doc(db, 'users/carol/blockedUsers/dave'), { uid: 'dave' });
  });
  const carol = env.authenticatedContext('carol').storage();
  const dave = env.authenticatedContext('dave').storage();
  await assertFails(getBytes(ref(carol, mediaPath)));
  await assertFails(getBytes(ref(dave, mediaPath)));
});

test('teacher content drafts stay private until server publication', async () => {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'teacherContent/draft-1'), { ownerUid: 'alice', title: 'مسودة', published: false, status: 'draft' });
    await setDoc(doc(db, 'teacherContent/published-1'), { ownerUid: 'alice', title: 'درس منشور', published: true, status: 'published' });
  });
  const alice = env.authenticatedContext('alice').firestore();
  const bob = env.authenticatedContext('bob').firestore();
  const admin = env.authenticatedContext('admin', { admin: true }).firestore();
  const guest = env.unauthenticatedContext().firestore();
  await assertSucceeds(getDoc(doc(alice, 'teacherContent/draft-1')));
  await assertFails(getDoc(doc(bob, 'teacherContent/draft-1')));
  await assertFails(getDoc(doc(guest, 'teacherContent/draft-1')));
  await assertSucceeds(getDoc(doc(guest, 'teacherContent/published-1')));
  await assertSucceeds(getDoc(doc(bob, 'teacherContent/published-1')));
  await assertSucceeds(getDoc(doc(admin, 'teacherContent/draft-1')));
  await assertFails(setDoc(doc(alice, 'teacherContent/forged'), { ownerUid: 'alice', published: true }));
});

test('teacher media uploads require a complete verified profile and stay private until published', async () => {
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'teacherProfiles/alice'), { uid: 'alice', profileComplete: true, published: true });
  });
  const teacher = env.authenticatedContext('alice', { teacherVerified: true }).storage();
  const unverified = env.authenticatedContext('bob').storage();
  const admin = env.authenticatedContext('admin', { admin: true }).storage();
  const guest = env.unauthenticatedContext().storage();
  const path = 'teacher-content/alice/draft-1/lesson.mp4';
  const file = ref(teacher, path);
  await assertSucceeds(uploadBytes(file, new Blob(['video-data'], { type: 'video/mp4' })));
  await assertSucceeds(getBytes(file));
  await assertFails(getBytes(ref(guest, path)));
  await assertSucceeds(getBytes(ref(admin, path)));
  await assertFails(uploadBytes(ref(unverified, 'teacher-content/bob/draft-2/lesson.mp4'), new Blob(['video-data'], { type: 'video/mp4' })));
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'teacherContent/draft-1'), { ownerUid: 'alice', published: false });
  });
  await assertFails(getBytes(ref(guest, path)));
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'teacherContent/draft-1'), { ownerUid: 'alice', published: true }, { merge: true });
  });
  await assertSucceeds(getBytes(ref(guest, path)));
});

test('only verified teachers can upload avatars and published teacher avatars are public', async () => {
  const verifiedStorage = env.authenticatedContext('alice', { teacherVerified: true }).storage();
  const unpublishedTeacherStorage = env.authenticatedContext('carol', { teacherVerified: true }).storage();
  const unverifiedStorage = env.authenticatedContext('bob').storage();
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'teacherProfiles/alice'), { uid: 'alice', published: true });
    await setDoc(doc(context.firestore(), 'teacherProfiles/carol'), { uid: 'carol', published: false });
  });
  const avatar = ref(verifiedStorage, 'teachers/alice/avatar/profile.png');
  await assertSucceeds(uploadBytes(avatar, new Blob(['png-data'], { type: 'image/png' })));
  await assertFails(uploadBytes(ref(unverifiedStorage, 'teachers/bob/avatar/profile.png'), new Blob(['png-data'], { type: 'image/png' })));
  const privateAvatar = ref(unpublishedTeacherStorage, 'teachers/carol/avatar/private.png');
  await assertSucceeds(uploadBytes(privateAvatar, new Blob(['png-data'], { type: 'image/png' })));
  await assertSucceeds(getBytes(privateAvatar));
  await assertFails(getBytes(ref(env.authenticatedContext('alice').storage(), 'teachers/carol/avatar/private.png')));
  await assertFails(getBytes(ref(env.unauthenticatedContext().storage(), 'teachers/carol/avatar/private.png')));
  await assertSucceeds(getBytes(ref(env.unauthenticatedContext().storage(), 'teachers/alice/avatar/profile.png')));
});

test('users can upload only their own avatar files', async () => {
  const aliceStorage = env.authenticatedContext('alice').storage();
  const bobStorage = env.authenticatedContext('bob').storage();
  const aliceAvatar = ref(aliceStorage, 'users/alice/avatars/avatar.png');
  const foreignAvatar = ref(bobStorage, 'users/alice/avatars/attacker.png');
  await assertSucceeds(uploadBytes(aliceAvatar, new Blob(['png-data'], { type: 'image/png' })));
  await assertFails(uploadBytes(foreignAvatar, new Blob(['png-data'], { type: 'image/png' })));
});

test('only conversation members can upload conversation media', async () => {
  const aliceStorage = env.authenticatedContext('alice').storage();
  const malloryStorage = env.authenticatedContext('mallory').storage();
  const orphanRef = ref(aliceStorage, 'conversations/chat-1/alice/orphan-message/photo.png');
  await assertSucceeds(uploadBytes(orphanRef, new Blob(['png-data'], { type: 'image/png' })));
  await assertSucceeds(deleteObject(orphanRef));
  const referencedRef = ref(aliceStorage, 'conversations/chat-1/alice/message-1/photo.png');
  await assertSucceeds(uploadBytes(referencedRef, new Blob(['png-data'], { type: 'image/png' })));
  await assertSucceeds(setDoc(doc(env.authenticatedContext('alice').firestore(), 'conversations/chat-1/messages/message-1'), {
    senderUid: 'alice', type: 'image',
    mediaPath: 'conversations/chat-1/alice/message-1/photo.png',
    contentType: 'image/png', fileName: 'photo.png', createdAt: serverTimestamp()
  }));
  await assertFails(deleteObject(referencedRef));
  await assertSucceeds(uploadBytes(
    ref(aliceStorage, 'conversations/chat-1/alice/message-2/voice.webm'),
    new Blob(['audio-data'], { type: 'audio/webm' })
  ));
  await assertSucceeds(uploadBytes(
    ref(aliceStorage, 'conversations/chat-1/alice/message-3/clip.mp4'),
    new Blob(['video-data'], { type: 'video/mp4' })
  ));
  await assertFails(uploadBytes(
    ref(malloryStorage, 'conversations/chat-1/mallory/message-4/attack.png'),
    new Blob(['png-data'], { type: 'image/png' })
  ));
  await assertFails(uploadBytes(
    ref(aliceStorage, 'conversations/chat-1/bob/message-5/forged.png'),
    new Blob(['png-data'], { type: 'image/png' })
  ));
  await assertFails(uploadBytes(
    ref(aliceStorage, 'conversations/chat-1/alice/message-6/file.exe'),
    new Blob(['executable'], { type: 'application/octet-stream' })
  ));
});

test('Reels metadata is server-created and visible to others only after approval', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const adminDb = env.authenticatedContext('admin', { admin: true }).firestore();
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'reels/pending01'), {
      ownerUid: 'alice', caption: 'قيد المراجعة',
      storagePath: 'reels/alice/pending01/video.mp4', contentType: 'video/mp4',
      status: 'pending', createdAt: new Date()
    });
    await setDoc(doc(db, 'reels/approved1'), {
      ownerUid: 'alice', caption: 'مقطع تمت الموافقة عليه',
      storagePath: 'reels/alice/approved1/video.mp4', contentType: 'video/mp4',
      status: 'approved', createdAt: new Date(), reviewedBy: 'admin'
    });
  });

  await assertSucceeds(getDoc(doc(aliceDb, 'reels/pending01')));
  await assertFails(getDoc(doc(bobDb, 'reels/pending01')));
  await assertSucceeds(getDoc(doc(adminDb, 'reels/pending01')));
  await assertSucceeds(getDoc(doc(bobDb, 'reels/approved1')));
  const payload = {
    ownerUid: 'alice', caption: 'محاولة نشر مباشرة',
    storagePath: 'reels/alice/forged01/video.mp4', contentType: 'video/mp4',
    status: 'approved', createdAt: serverTimestamp()
  };
  await assertFails(setDoc(doc(aliceDb, 'reels/forged01'), payload));
  await assertFails(setDoc(doc(aliceDb, 'reels/pending01'), { ...payload, caption: 'تعديل غير مسموح' }));
});

test('Reels storage keeps uploads private until server approval', async () => {
  const aliceStorage = env.authenticatedContext('alice').storage();
  const bobStorage = env.authenticatedContext('bob').storage();
  const adminStorage = env.authenticatedContext('admin', { admin: true }).storage();
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'reels/pending02'), {
      ownerUid: 'alice', status: 'uploading', contentType: 'video/mp4',
      storagePath: 'reels/alice/pending02/video.mp4'
    });
    await setDoc(doc(db, 'reels/approved2'), {
      ownerUid: 'alice', status: 'uploading', contentType: 'video/mp4',
      storagePath: 'reels/alice/approved2/video.mp4'
    });
  });

  const pendingVideo = ref(aliceStorage, 'reels/alice/pending02/video.mp4');
  await assertFails(uploadBytes(ref(aliceStorage, 'reels/alice/unprepared01/video.mp4'), new Blob(['video-data'], { type: 'video/mp4' })));
  await assertFails(uploadBytes(ref(aliceStorage, 'reels/alice/pending02/not-the-declared-file.mp4'), new Blob(['video-data'], { type: 'video/mp4' })));
  await assertSucceeds(uploadBytes(pendingVideo, new Blob(['video-data'], { type: 'video/mp4' })));
  await assertSucceeds(getBytes(pendingVideo));
  await assertFails(getBytes(ref(bobStorage, 'reels/alice/pending02/video.mp4')));
  await assertSucceeds(getBytes(ref(adminStorage, 'reels/alice/pending02/video.mp4')));
  await assertSucceeds(uploadBytes(
    ref(aliceStorage, 'reels/alice/approved2/video.mp4'),
    new Blob(['approved-video'], { type: 'video/mp4' })
  ));
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'reels/approved2'), { status: 'approved' }, { merge: true });
  });
  await assertSucceeds(getBytes(ref(bobStorage, 'reels/alice/approved2/video.mp4')));
  await assertFails(uploadBytes(
    ref(bobStorage, 'reels/alice/attacker01/video.mp4'),
    new Blob(['video-data'], { type: 'video/mp4' })
  ));
  await assertFails(uploadBytes(
    ref(aliceStorage, 'reels/alice/invalid01/video.jpg'),
    new Blob(['image-data'], { type: 'image/jpeg' })
  ));
  await assertFails(getBytes(ref(env.unauthenticatedContext().storage(), 'reels/alice/approved2/video.mp4')));
});

test('API rate-limit counters are inaccessible to clients', async () => {
  const alice = env.authenticatedContext('alice').firestore();
  await assertFails(getDoc(doc(alice, 'apiRateLimits/private-counter')));
  await assertFails(setDoc(doc(alice, 'apiRateLimits/private-counter'), {
    operation: 'createStatus',
    count: 999,
    windowStartedAt: serverTimestamp()
  }));
});

test('clients cannot create statuses because trusted server time is required', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  await assertFails(setDoc(doc(aliceDb, 'users/alice/statuses/status-1'), {
    ownerUid: 'alice',
    text: 'حالة تجريبية للاختبار',
    mediaPath: 'users/alice/statuses/status-1/status.jpg',
    createdAt: serverTimestamp(),
    expiresAt: Timestamp.fromDate(new Date(Date.now() + 27 * 60 * 60 * 1000))
  }));
  await assertFails(setDoc(doc(aliceDb, 'users/alice/statuses/status-2'), {
    ownerUid: 'bob',
    text: 'محاولة نشر باسم مستخدم آخر',
    createdAt: serverTimestamp(),
    expiresAt: Timestamp.fromDate(new Date(Date.now() + 27 * 60 * 60 * 1000))
  }));
  await assertFails(setDoc(doc(aliceDb, 'users/alice/statuses/status-3'), {
    ownerUid: 'alice',
    mediaPath: 'users/bob/statuses/status-3/status.jpg',
    createdAt: serverTimestamp(),
    expiresAt: Timestamp.fromDate(new Date(Date.now() + 27 * 60 * 60 * 1000))
  }));
  await assertFails(setDoc(doc(aliceDb, 'users/alice/statuses/status-4'), {
    ownerUid: 'alice',
    text: 'انتهاء بعد أكثر من 28 ساعة',
    createdAt: serverTimestamp(),
    expiresAt: Timestamp.fromDate(new Date(Date.now() + 30 * 60 * 60 * 1000))
  }));
});

test('status media uploads require owner, are visible to accepted friends, and can be deleted by owner', async () => {
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), 'users/alice/statuses/status-storage'), {
      ownerUid: 'alice',
      text: 'صورة الحالة',
      createdAt: serverTimestamp(),
      expiresAt: Timestamp.fromDate(new Date(Date.now() + 27 * 60 * 60 * 1000))
    });
  });
  const aliceStorage = env.authenticatedContext('alice').storage();
  const bobStorage = env.authenticatedContext('bob').storage();
  const path = 'users/alice/statuses/status-storage/status.jpg';
  const aliceFile = ref(aliceStorage, path);
  const bobFile = ref(bobStorage, path);
  await assertSucceeds(uploadBytes(aliceFile, new Blob(['image-data'], { type: 'image/jpeg' })));
  await assertFails(uploadBytes(aliceFile, new Blob(['replacement-image'], { type: 'image/jpeg' })));
  await assertSucceeds(getBytes(bobFile));
  await assertFails(uploadBytes(ref(bobStorage, 'users/alice/statuses/status-storage/attacker.jpg'), new Blob(['bad'], { type: 'image/jpeg' })));
  await assertFails(uploadBytes(ref(aliceStorage, 'users/alice/statuses/status-storage/status.mp4'), new Blob(['video-data'], { type: 'video/mp4' })));
  await assertSucceeds(deleteObject(aliceFile));

  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), 'users/alice/statuses/expired-storage'), {
      ownerUid: 'alice',
      text: 'حالة منتهية',
      createdAt: Timestamp.fromDate(new Date(Date.now() - 29 * 60 * 60 * 1000)),
      expiresAt: Timestamp.fromDate(new Date(Date.now() - 60 * 1000))
    });
  });
  const expiredPath = 'users/alice/statuses/expired-storage/status.jpg';
  await assertFails(uploadBytes(ref(aliceStorage, expiredPath), new Blob(['expired'], { type: 'image/jpeg' })));
  await assertFails(getBytes(ref(bobStorage, expiredPath)));
});

test('expired statuses cannot be read even by their owner', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const expiredAt = Timestamp.fromDate(new Date(Date.now() - 60 * 1000));
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), 'users/alice/statuses/expired-status'), {
      ownerUid: 'alice',
      text: 'حالة منتهية',
      createdAt: Timestamp.fromDate(new Date(Date.now() - 29 * 60 * 60 * 1000)),
      expiresAt: expiredAt
    });
  });
  await assertFails(getDoc(doc(aliceDb, 'users/alice/statuses/expired-status')));
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), 'users/alice/statuses/invalid-type'), {
      ownerUid: 'alice',
      text: 'حالة غير صالحة',
      createdAt: serverTimestamp(),
      expiresAt: '9999-12-31T00:00:00Z'
    });
  });
  await assertFails(getDoc(doc(aliceDb, 'users/alice/statuses/invalid-type')));
});

test('active statuses list queries succeed for owner and accepted friends while blocking unfiltered, expired, and non-friend reads', async () => {
  const { collection, getDocs, query, where } = await import('firebase/firestore');
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  const activeExpiry = Timestamp.fromDate(new Date(Date.now() + 2 * 60 * 60 * 1000));
  const expiredExpiry = Timestamp.fromDate(new Date(Date.now() - 2 * 60 * 1000));

  await env.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await setDoc(doc(db, 'users/alice/friends/bob'), { status: 'accepted' });
    await setDoc(doc(db, 'users/bob/friends/alice'), { status: 'accepted' });
    await setDoc(doc(db, 'users/alice/statuses/active-status'), {
      ownerUid: 'alice',
      text: 'حالة نشطة',
      createdAt: serverTimestamp(),
      expiresAt: activeExpiry
    });
    await setDoc(doc(db, 'users/alice/statuses/past-status'), {
      ownerUid: 'alice',
      text: 'حالة منتهية',
      createdAt: Timestamp.fromDate(new Date(Date.now() - 29 * 60 * 60 * 1000)),
      expiresAt: expiredExpiry
    });
  });

  const minValidExpiry = Timestamp.fromDate(new Date(Date.now() + 60 * 1000));
  const ownActive = await assertSucceeds(getDocs(query(
    collection(aliceDb, 'users/alice/statuses'),
    where('expiresAt', '>', minValidExpiry)
  )));
  assert.equal(ownActive.docs.some((d) => d.id === 'active-status'), true);
  assert.equal(ownActive.docs.some((d) => d.id === 'past-status'), false);

  const friendActive = await assertSucceeds(getDocs(query(
    collection(bobDb, 'users/alice/statuses'),
    where('expiresAt', '>', minValidExpiry)
  )));
  assert.equal(friendActive.docs.some((d) => d.id === 'active-status'), true);

  await assertFails(getDocs(query(
    collection(malloryDb, 'users/alice/statuses'),
    where('expiresAt', '>', minValidExpiry)
  )));
  await assertFails(getDocs(collection(aliceDb, 'users/alice/statuses')));
  await assertFails(getDocs(query(
    collection(aliceDb, 'users/alice/statuses'),
    where('expiresAt', '>', Timestamp.fromDate(new Date(Date.now() - 60 * 1000)))
  )));
});


test('incoming call queries return only calls addressed to the authenticated recipient', async () => {
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  const { collection, getDocs, query, where } = await import('firebase/firestore');
  const incoming = await getDocs(query(
    collection(bobDb, 'calls'),
    where('calleeUid', '==', 'bob'),
    where('status', '==', 'ringing'),
    where('expiresAt', '>', Timestamp.now())
  ));
  assert.equal(incoming.size, 1);
  await assertFails(getDocs(query(
    collection(malloryDb, 'calls'),
    where('calleeUid', '==', 'bob'),
    where('status', '==', 'ringing')
  )));
});

test('WebRTC signaling is limited to call participants and each side owns its SDP and ICE candidates', async () => {
  const alice = env.authenticatedContext('alice').firestore();
  const bob = env.authenticatedContext('bob').firestore();
  const mallory = env.authenticatedContext('mallory').firestore();
  const call = doc(alice, 'calls/call-1');
  await assertSucceeds(getDoc(call));
  await assertFails(getDoc(doc(mallory, 'calls/call-1')));
  await assertFails(setDoc(doc(alice, 'calls/forged-call'), {
    callerUid: 'alice', calleeUid: 'mallory', status: 'ringing'
  }));
  await assertFails(deleteDoc(call));
  await assertFails(getDoc(doc(mallory, 'calls/call-1/callerCandidates/a1')));
  await assertSucceeds(setDoc(doc(alice, 'calls/call-1/callerCandidates/a1'), {
    candidate: 'candidate:1 1 udp 1 127.0.0.1 1234 typ host', sdpMid: '0', sdpMLineIndex: 0
  }));
  await assertFails(setDoc(doc(bob, 'calls/call-1/callerCandidates/bad'), {
    candidate: 'forged caller candidate', sdpMid: '0', sdpMLineIndex: 0
  }));
  await assertFails(setDoc(doc(alice, 'calls/call-1/callerCandidates/bad-index'), {
    candidate: 'candidate:bad', sdpMid: '0', sdpMLineIndex: 'zero'
  }));
  await assertFails(setDoc(doc(alice, 'calls/call-1/callerCandidates/bad-mid'), {
    candidate: 'candidate:bad', sdpMid: { value: '0' }, sdpMLineIndex: 0
  }));
  await assertSucceeds(setDoc(doc(bob, 'calls/call-1/calleeCandidates/b1'), {
    candidate: 'candidate:2 1 udp 1 127.0.0.1 1235 typ host', sdpMid: '0', sdpMLineIndex: 0
  }));
  await assertFails(setDoc(doc(mallory, 'calls/call-1/calleeCandidates/x'), {
    candidate: 'unauthorized', sdpMid: '0', sdpMLineIndex: 0
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(bob, 'calls/call-1'), {
    offer: { type: 'offer', sdp: 'v=0\\r\\n' }
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(call, {
    answer: { type: 'answer', sdp: 'v=0\\r\\n' }, answerRevision: 0
  }));
  await assertSucceeds((await import('firebase/firestore')).updateDoc(call, {
    offer: { type: 'offer', sdp: 'v=0\\r\\n' }
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(call, {
    offer: { type: 'offer', sdp: 'v=1\\r\\n' }
  }));
  await env.withSecurityRulesDisabled(async context => {
    await (await import('firebase/firestore')).updateDoc(doc(context.firestore(), 'calls/call-1'), {
      status: 'accepted'
    });
  });
  await assertSucceeds((await import('firebase/firestore')).updateDoc(doc(bob, 'calls/call-1'), {
    answer: { type: 'answer', sdp: 'v=0\\r\\n' }, answerRevision: 0
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(bob, 'calls/call-1'), {
    answer: { type: 'answer', sdp: 'v=duplicate\\r\\n' }, answerRevision: 0
  }));
  await env.withSecurityRulesDisabled(async context => {
    await (await import('firebase/firestore')).updateDoc(doc(context.firestore(), 'calls/call-1'), {
      offer: { type: 'offer', sdp: 'v=1\\r\\n' },
      offerRevision: 1,
      iceRestartCount: 1
    });
  });
  await assertSucceeds((await import('firebase/firestore')).updateDoc(doc(bob, 'calls/call-1'), {
    answer: { type: 'answer', sdp: 'v=1\\r\\n' }, answerRevision: 1
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(bob, 'calls/call-1'), {
    answer: { type: 'answer', sdp: 'v=2\\r\\n' }, answerRevision: 2
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(mallory, 'calls/call-1'), {
    status: 'accepted'
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(call, {
    status: 'ended'
  }));
  await env.withSecurityRulesDisabled(async context => {
    await (await import('firebase/firestore')).updateDoc(doc(context.firestore(), 'calls/call-1'), {
      status: 'ended'
    });
  });
  await assertFails(setDoc(doc(alice, 'calls/call-1/callerCandidates/late'), {
    candidate: 'candidate:late', sdpMid: '0', sdpMLineIndex: 0
  }));

  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'users/alice/blockedUsers/bob'), { uid: 'bob' });
    await (await import('firebase/firestore')).updateDoc(doc(context.firestore(), 'calls/call-1'), {
      status: 'accepted'
    });
  });
  await assertFails(getDoc(doc(alice, 'calls/call-1/calleeCandidates/b1')));
  await assertFails(getDoc(doc(bob, 'calls/call-1/callerCandidates/a1')));
  await assertFails(setDoc(doc(bob, 'calls/call-1/calleeCandidates/blocked'), {
    candidate: 'candidate:blocked', sdpMid: '0', sdpMLineIndex: 0
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(call, {
    offer: { type: 'offer', sdp: 'v=blocked\\r\\n' }
  }));
});

test('Storage claim checks deny access when admin or teacherVerified claim is absent', async () => {
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'teacherProfiles/alice'), {
      uid: 'alice', profileComplete: true, published: true
    });
    await setDoc(doc(context.firestore(), 'teacherProfiles/alice-verified'), {
      uid: 'alice-verified', profileComplete: true, published: true
    });
  });

  const noClaims = env.authenticatedContext('mallory').storage();
  const admin = env.authenticatedContext('admin', { admin: true }).storage();
  const unverified = env.authenticatedContext('alice').storage();
  const verified = env.authenticatedContext('alice-verified', { teacherVerified: true }).storage();

  const mediaPath = 'teacher-content/alice-verified/content-1/lesson.mp4';
  await assertFails(uploadBytes(ref(unverified, mediaPath), new Uint8Array([1, 2, 3]), {
    contentType: 'video/mp4'
  }));
  await assertSucceeds(uploadBytes(ref(verified, mediaPath), new Uint8Array([1, 2, 3]), {
    contentType: 'video/mp4'
  }));
});

test('users root document allows only profile fields and rejects self-escalation or protected-field edits', async () => {
  const aliceDb = env.authenticatedContext('alice').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();

  await assertSucceeds((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    displayName: 'Alice Updated',
    city: 'Casablanca',
    bio: 'نبذة خاصة للاختبار',
    languages: ['ar', 'fr'],
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    displayName: 'Alice Avatar',
    city: 'Casablanca',
    photoPath: 'users/alice/avatars/avatar.webp',
    updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    displayName: 'Alice Avatar',
    city: 'Casablanca',
    photoPath: 'users/bob/avatars/avatar.webp',
    updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    bio: 'x'.repeat(301), updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    languages: Array.from({ length: 11 }, (_, index) => `lang-${index}`), updatedAt: serverTimestamp()
  }));
  const newUserDb = env.authenticatedContext('new-user').firestore();
  await assertSucceeds(setDoc(doc(newUserDb, 'users/new-user'), {
    displayName: 'مستخدم جديد', city: 'Casablanca', bio: 'نبذة خاصة', languages: ['ar'], updatedAt: serverTimestamp()
  }));
  await assertFails(getDoc(doc(malloryDb, 'users/new-user')));

  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    admin: true,
    updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    teacherVerified: true,
    updatedAt: serverTimestamp()
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'users/alice'), {
    privateEmail: 'attacker@example.invalid',
    updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(malloryDb, 'users/mallory'), {
    displayName: 'Mallory', city: 'Casa', admin: true, updatedAt: serverTimestamp()
  }));
  await assertFails(deleteDoc(doc(aliceDb, 'users/alice')));
});

test('Academy reactions allow signed-in reads while blocking client writes', async () => {
  await env.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    const { doc, setDoc } = await import('firebase/firestore');
    await setDoc(doc(db, 'reactions/video-1'), {
      targetId: 'video-1',
      targetType: 'video',
      counts: { like: 1 },
      userReactions: { alice: 'like' },
    });
  });
  const unauthDb = env.unauthenticatedContext().firestore();
  const aliceDb = env.authenticatedContext('alice').firestore();
  await assertFails(getDoc(doc(unauthDb, 'reactions/video-1')));
  await assertSucceeds(getDoc(doc(aliceDb, 'reactions/video-1')));
  await assertFails(setDoc(doc(aliceDb, 'reactions/video-1'), {
    targetId: 'video-1',
    targetType: 'video',
    counts: { like: 2 },
  }));
  await assertFails((await import('firebase/firestore')).updateDoc(doc(aliceDb, 'reactions/video-1'), {
    counts: { like: 2 },
  }));
  await assertFails(deleteDoc(doc(aliceDb, 'reactions/video-1')));
});

test('phoneDirectory allows self registration matching users.phoneHash and single-doc get while blocking collection listing and mismatched hashes', async () => {
  const { writeBatch } = await import('firebase/firestore');
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const hashA = 'a'.repeat(64);
  const hashB = 'b'.repeat(64);

  // Batch creating users/alice.phoneHash and phoneDirectory/{hashA} succeeds
  const aliceBatch = writeBatch(aliceDb);
  aliceBatch.set(doc(aliceDb, 'users/alice'), {
    displayName: 'Alice IMI',
    phoneHash: hashA,
    phonePromptCompleted: true,
    updatedAt: serverTimestamp()
  }, { merge: true });
  aliceBatch.set(doc(aliceDb, `phoneDirectory/${hashA}`), {
    uid: 'alice',
    phoneHash: hashA,
    discoverable: true,
    updatedAt: serverTimestamp()
  });
  await assertSucceeds(aliceBatch.commit());
  // Owner Alice can read her own existing phoneDirectory document
  await assertSucceeds(getDoc(doc(aliceDb, `phoneDirectory/${hashA}`)));
  // Non-owner Bob CANNOT read Alice's phoneDirectory document (eliminates phone enumeration)
  await assertFails(getDoc(doc(bobDb, `phoneDirectory/${hashA}`)));
  // Non-existent hash CANNOT be probed (BUG-008: eliminates resource == null existence oracle)
  await assertFails(getDoc(doc(bobDb, `phoneDirectory/${'f'.repeat(64)}`)));
  await assertFails(getDoc(doc(aliceDb, `phoneDirectory/${'f'.repeat(64)}`)));
  await assertFails(getDocs(collection(bobDb, 'phoneDirectory')));
  // Server-only HMAC collections deny all client access
  await assertFails(getDoc(doc(aliceDb, 'contactDirectory/alice')));
  await assertFails(setDoc(doc(aliceDb, 'contactDirectory/alice'), { uid: 'alice', phoneHmac: hashA }));
  await assertFails(getDoc(doc(aliceDb, `contactHmacIndex/${hashA}`)));
  await assertFails(setDoc(doc(aliceDb, `contactHmacIndex/${hashA}`), { uid: 'alice', phoneHmac: hashA }));
  // Alice cannot register a mismatched phoneDirectory entry
  await assertFails(setDoc(doc(aliceDb, `phoneDirectory/${hashB}`), {
    uid: 'alice',
    phoneHash: hashB,
    discoverable: true,
    updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(bobDb, `phoneDirectory/${hashA}`), {
    uid: 'bob',
    phoneHash: hashA,
    discoverable: true,
    updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(bobDb, `phoneDirectory/${hashB}`), {
    uid: 'alice',
    phoneHash: hashB,
    discoverable: true,
    updatedAt: serverTimestamp()
  }));
  await assertFails(deleteDoc(doc(bobDb, `phoneDirectory/${hashA}`)));
  await assertSucceeds(deleteDoc(doc(aliceDb, `phoneDirectory/${hashA}`)));
});

test('users root document locks phoneHash and phonePromptCompleted once set while allowing normal profile updates', async () => {
  const bobDb = env.authenticatedContext('bob').firestore();
  const { updateDoc } = await import('firebase/firestore');
  const hashBob = 'c'.repeat(64);
  const hashOther = 'd'.repeat(64);

  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'users/bob'), {
      displayName: 'Bob IMI',
      updatedAt: new Date()
    });
  });

  await assertFails(updateDoc(doc(bobDb, 'users/bob'), {
    phoneHash: 'not-a-valid-sha256-hex',
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(bobDb, 'users/bob'), {
    phoneHash: hashBob,
    phonePromptCompleted: true,
    updatedAt: serverTimestamp()
  }));
  // Normal profile updates keeping phoneHash untouched or unchanged succeed
  await assertSucceeds(updateDoc(doc(bobDb, 'users/bob'), {
    city: 'Casablanca',
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(bobDb, 'users/bob'), {
    phoneHash: hashBob,
    updatedAt: serverTimestamp()
  }));
  // Mutating or clearing phoneHash or unsetting phonePromptCompleted on the server fails
  await assertFails(updateDoc(doc(bobDb, 'users/bob'), {
    phoneHash: hashOther,
    updatedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(doc(bobDb, 'users/bob'), {
    phoneHash: '',
    updatedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(doc(bobDb, 'users/bob'), {
    phonePromptCompleted: false,
    updatedAt: serverTimestamp()
  }));
});

test('Spark direct conversations allow canonical 2-member direct_<64hex> creation and block forged or blocked pairs', async () => {
  const { setDoc: setDocUnsafe } = await import('firebase/firestore');
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDocUnsafe(doc(db, 'publicProfiles/sara'), { uid: 'sara', displayName: 'Sara' });
    await setDocUnsafe(doc(db, 'publicProfiles/tariq'), { uid: 'tariq', displayName: 'Tariq' });
    await setDocUnsafe(doc(db, 'publicProfiles/blockedUser'), { uid: 'blockedUser', displayName: 'Blocked' });
    await setDocUnsafe(doc(db, 'users/sara/blockedUsers/blockedUser'), { uid: 'blockedUser' });
  });

  const saraDb = env.authenticatedContext('sara').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();
  const validDirectId = 'direct_' + '1'.repeat(64);
  const blockedDirectId = 'direct_' + '2'.repeat(64);

  await assertSucceeds(setDoc(doc(saraDb, `conversations/${validDirectId}`), {
    type: 'direct',
    participants: ['sara', 'tariq'],
    createdBy: 'sara',
    lastMessage: '',
    createdAt: serverTimestamp(),
    lastMessageAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(malloryDb, `conversations/direct_${'3'.repeat(64)}`), {
    type: 'direct',
    participants: ['sara', 'tariq'],
    createdBy: 'mallory',
    lastMessage: '',
    createdAt: serverTimestamp(),
    lastMessageAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(saraDb, `conversations/${blockedDirectId}`), {
    type: 'direct',
    participants: ['blockedUser', 'sara'],
    createdBy: 'sara',
    lastMessage: '',
    createdAt: serverTimestamp(),
    lastMessageAt: serverTimestamp()
  }));
});

test('senders can edit their own text messages and sync lastMessage atomically', async () => {
  const { updateDoc, writeBatch } = await import('firebase/firestore');
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'conversations/edit-chat'), {
      type: 'direct',
      participants: ['alice', 'bob'],
      createdBy: 'alice',
      lastMessage: 'Original',
      lastSenderUid: 'alice',
      lastMessageId: 'msg-1',
      createdAt: new Date(),
      lastMessageAt: new Date()
    });
    await setDoc(doc(db, 'conversations/edit-chat/messages/msg-1'), {
      senderUid: 'alice',
      type: 'text',
      text: 'Original',
      createdAt: new Date()
    });
  });

  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();

  await assertFails(updateDoc(doc(bobDb, 'conversations/edit-chat/messages/msg-1'), {
    text: 'Tampered',
    editedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(doc(aliceDb, 'conversations/edit-chat/messages/msg-1'), {
    senderUid: 'bob',
    text: 'Reattributed',
    editedAt: serverTimestamp()
  }));

  const batch = writeBatch(aliceDb);
  batch.update(doc(aliceDb, 'conversations/edit-chat/messages/msg-1'), {
    text: 'Edited text',
    editedAt: serverTimestamp()
  });
  batch.update(doc(aliceDb, 'conversations/edit-chat'), {
    lastMessage: 'Edited text'
  });
  await assertSucceeds(batch.commit());
});

test('Spark Reels allow validated HTTPS-URL creation and engagement while rejecting storagePath or http URLs', async () => {
  const { updateDoc, writeBatch } = await import('firebase/firestore');
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();

  await assertFails(setDoc(doc(aliceDb, 'reels/http-bad'), {
    ownerUid: 'alice',
    caption: 'Insecure URL',
    videoUrl: 'http://example.com/video.mp4',
    status: 'approved',
    likesCount: 0,
    commentsCount: 0,
    viewsCount: 0,
    createdAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(aliceDb, 'reels/forged-likes'), {
    ownerUid: 'alice',
    caption: 'Forged Likes',
    videoUrl: 'https://example.com/video.mp4',
    status: 'approved',
    likesCount: 99,
    commentsCount: 0,
    viewsCount: 0,
    createdAt: serverTimestamp()
  }));

  await assertSucceeds(setDoc(doc(aliceDb, 'reels/spark-reel-1'), {
    ownerUid: 'alice',
    caption: 'Arabic Grammar Lesson 1',
    videoUrl: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4',
    contentType: 'video/mp4',
    status: 'approved',
    likesCount: 0,
    commentsCount: 0,
    viewsCount: 0,
    durationSec: 15,
    ownerHandle: 'alice',
    createdAt: serverTimestamp()
  }));

  await assertSucceeds(getDoc(doc(bobDb, 'reels/spark-reel-1')));
  // Standalone likesCount inflation without atomic like document must fail.
  await assertFails(updateDoc(doc(bobDb, 'reels/spark-reel-1'), {
    likesCount: 1
  }));
  // Atomic batch creating likes/bob + incrementing likesCount must succeed (matches Android client).
  const likeBatch = writeBatch(bobDb);
  likeBatch.set(doc(bobDb, 'reels/spark-reel-1/likes/bob'), {
    uid: 'bob',
    createdAt: serverTimestamp()
  });
  likeBatch.update(doc(bobDb, 'reels/spark-reel-1'), {
    likesCount: 1
  });
  await assertSucceeds(likeBatch.commit());
  await assertSucceeds(setDoc(doc(bobDb, 'reels/spark-reel-1/comments/c-1'), {
    authorUid: 'bob',
    authorName: 'Bob',
    text: 'شرح ممتاز!',
    createdAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(bobDb, 'reels/spark-reel-1'), {
    commentsCount: 1
  }));
  // Standalone viewsCount inflation without atomic view document must fail.
  await assertFails(updateDoc(doc(bobDb, 'reels/spark-reel-1'), {
    viewsCount: 1
  }));
  const viewBatch = writeBatch(bobDb);
  viewBatch.set(doc(bobDb, 'reels/spark-reel-1/views/bob'), {
    uid: 'bob',
    createdAt: serverTimestamp()
  });
  viewBatch.update(doc(bobDb, 'reels/spark-reel-1'), {
    viewsCount: 1
  });
  await assertSucceeds(viewBatch.commit());
  await assertFails(updateDoc(doc(bobDb, 'reels/spark-reel-1/views/bob'), {
    uid: 'bob'
  }));
});

test('phoneDirectory blocks forged verified=true and protects non-discoverable uid from other users', async () => {
  const { writeBatch } = await import('firebase/firestore');
  const aliceDb = env.authenticatedContext('privacy_alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const privateHash = 'c'.repeat(64);

  const badBatch = writeBatch(aliceDb);
  badBatch.set(doc(aliceDb, 'users/privacy_alice'), {
    displayName: 'Privacy Alice',
    phoneHash: privateHash,
    phoneDiscoverable: false,
    updatedAt: serverTimestamp()
  });
  badBatch.set(doc(aliceDb, `phoneDirectory/${privateHash}`), {
    uid: 'privacy_alice',
    phoneHash: privateHash,
    discoverable: false,
    verified: true,
    verificationMethod: 'format_only',
    updatedAt: serverTimestamp()
  });
  await assertFails(badBatch.commit());

  const okBatch = writeBatch(aliceDb);
  okBatch.set(doc(aliceDb, 'users/privacy_alice'), {
    displayName: 'Privacy Alice',
    phoneHash: privateHash,
    phoneDiscoverable: false,
    updatedAt: serverTimestamp()
  });
  okBatch.set(doc(aliceDb, `phoneDirectory/${privateHash}`), {
    uid: 'privacy_alice',
    phoneHash: privateHash,
    discoverable: false,
    verified: false,
    verificationMethod: 'format_only',
    updatedAt: serverTimestamp()
  });
  await assertSucceeds(okBatch.commit());

  await assertSucceeds(getDoc(doc(aliceDb, `phoneDirectory/${privateHash}`)));
  await assertFails(getDoc(doc(bobDb, `phoneDirectory/${privateHash}`)));
});

test('Spark Reels allow owner chunked MP4 uploads, atomic publish transition, authorized reads, and cleanup', async () => {
  const { updateDoc, deleteDoc } = await import('firebase/firestore');
  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();

  await assertFails(setDoc(doc(aliceDb, 'reels/chunk-bad-url'), {
    ownerUid: 'alice',
    caption: 'Bad uri',
    storageMode: 'firestore_chunks',
    videoUrl: 'https://example.com/fake.mp4',
    chunkCount: 1,
    byteSize: 1024,
    status: 'uploading',
    likesCount: 0,
    commentsCount: 0,
    viewsCount: 0,
    createdAt: serverTimestamp()
  }));

  await assertSucceeds(setDoc(doc(aliceDb, 'reels/chunk-reel-1'), {
    ownerUid: 'alice',
    caption: 'فيديو مباشر من الهاتف',
    storageMode: 'firestore_chunks',
    videoUrl: 'imi://firestore/reels/chunk-reel-1',
    contentType: 'video/mp4',
    chunkCount: 1,
    byteSize: 512,
    status: 'uploading',
    likesCount: 0,
    commentsCount: 0,
    viewsCount: 0,
    durationSec: 12,
    ownerHandle: '@alice',
    createdAt: serverTimestamp()
  }));

  await assertFails(getDoc(doc(bobDb, 'reels/chunk-reel-1')));
  await assertFails(getDoc(doc(bobDb, 'reels/chunk-reel-1/chunks/0')));

  await assertSucceeds(setDoc(doc(aliceDb, 'reels/chunk-reel-1/chunks/0'), {
    index: 0,
    data: 'AAAAIGZ0eXBtcDQy'
  }));
  await assertFails(setDoc(doc(bobDb, 'reels/chunk-reel-1/chunks/1'), {
    index: 1,
    data: 'forged'
  }));

  await assertFails(updateDoc(doc(bobDb, 'reels/chunk-reel-1'), { status: 'approved' }));
  await assertSucceeds(updateDoc(doc(aliceDb, 'reels/chunk-reel-1'), { status: 'approved' }));

  await assertSucceeds(getDoc(doc(bobDb, 'reels/chunk-reel-1')));
  await assertSucceeds(getDoc(doc(bobDb, 'reels/chunk-reel-1/chunks/0')));
  await assertFails(deleteDoc(doc(bobDb, 'reels/chunk-reel-1/chunks/0')));
  await assertSucceeds(deleteDoc(doc(aliceDb, 'reels/chunk-reel-1/chunks/0')));
  await assertSucceeds(deleteDoc(doc(aliceDb, 'reels/chunk-reel-1')));
});

test('publicProfiles allows owner updates when server-owned fields exist while blocking mutation of server-owned fields', async () => {
  const { updateDoc } = await import('firebase/firestore');
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'publicProfiles/p6_owner'), {
      uid: 'p6_owner',
      displayName: 'Original Name',
      username: 'p6_handle',
      usernameLower: 'p6_handle',
      followersCount: 7,
      city: 'Rabat',
      searchTokens: ['original'],
      updatedAt: serverTimestamp()
    });
  });

  const ownerDb = env.authenticatedContext('p6_owner').firestore();
  const otherDb = env.authenticatedContext('bob').firestore();

  await assertSucceeds(updateDoc(doc(ownerDb, 'publicProfiles/p6_owner'), {
    displayName: 'Updated Name',
    city: 'Casablanca',
    searchTokens: ['updated', 'name'],
    updatedAt: serverTimestamp()
  }));

  await assertFails(updateDoc(doc(ownerDb, 'publicProfiles/p6_owner'), {
    username: 'spoofed_handle',
    updatedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(doc(ownerDb, 'publicProfiles/p6_owner'), {
    followersCount: 999,
    updatedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(doc(ownerDb, 'publicProfiles/p6_owner'), {
    phoneHmac: 'f'.repeat(64),
    updatedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(doc(otherDb, 'publicProfiles/p6_owner'), {
    displayName: 'Hacked',
    updatedAt: serverTimestamp()
  }));
});

test('Academy v2 teacherPages, academyCatalogPaths, liveReplayConsents, and liveRecordingAssets enforce server-only writes and privacy', async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'teacherPages/t_owner'), {
      teacherUid: 't_owner',
      teacherName: 'Prof Karim',
      subjectId: 'MATH',
      verified: true
    });
    await setDoc(doc(db, 'academyCatalogPaths/imi_v1_path_1'), {
      levelId: '1AC',
      trackId: '1AC-GEN',
      subjectId: 'MATH'
    });
    await setDoc(doc(db, 'liveReplayConsents/sess_priv'), {
      sessionId: 'sess_priv',
      teacherUid: 't_owner',
      decision: 'pending'
    });
    await setDoc(doc(db, 'liveRecordingAssets/sess_priv'), {
      sessionId: 'sess_priv',
      teacherUid: 't_owner',
      ready: true
    });
    await setDoc(doc(db, 'teacherLiveSessions/sess_await'), {
      teacherUid: 't_owner',
      status: 'awaiting_consent',
      workflowState: 'awaiting_consent',
      title: 'Private Ending'
    });
    await setDoc(doc(db, 'teacherLiveSessions/sess_live'), {
      teacherUid: 't_owner',
      status: 'live',
      workflowState: 'live',
      title: 'Active Live'
    });
  });

  const owner = env.authenticatedContext('t_owner').firestore();
  const student = env.authenticatedContext('student_1').firestore();
  const admin = env.authenticatedContext('admin', { admin: true }).firestore();
  const guest = env.unauthenticatedContext().firestore();

  // teacherPages: signedIn read, guest denied, client write denied
  await assertSucceeds(getDoc(doc(student, 'teacherPages/t_owner')));
  await assertFails(getDoc(doc(guest, 'teacherPages/t_owner')));
  await assertFails(setDoc(doc(owner, 'teacherPages/t_owner'), { teacherName: 'Spoof' }));

  // academyCatalogPaths: public read, client write denied
  await assertSucceeds(getDoc(doc(guest, 'academyCatalogPaths/imi_v1_path_1')));
  await assertFails(setDoc(doc(admin, 'academyCatalogPaths/imi_v1_path_1'), { subjectId: 'FR' }));

  // liveReplayConsents & liveRecordingAssets: owner/admin read only, client write denied
  await assertSucceeds(getDoc(doc(owner, 'liveReplayConsents/sess_priv')));
  await assertSucceeds(getDoc(doc(admin, 'liveReplayConsents/sess_priv')));
  await assertFails(getDoc(doc(student, 'liveReplayConsents/sess_priv')));
  await assertFails(getDoc(doc(guest, 'liveReplayConsents/sess_priv')));
  await assertFails(setDoc(doc(owner, 'liveReplayConsents/sess_priv'), { decision: 'approved' }));

  await assertSucceeds(getDoc(doc(owner, 'liveRecordingAssets/sess_priv')));
  await assertSucceeds(getDoc(doc(admin, 'liveRecordingAssets/sess_priv')));
  await assertFails(getDoc(doc(student, 'liveRecordingAssets/sess_priv')));
  await assertFails(setDoc(doc(owner, 'liveRecordingAssets/sess_priv'), { ready: true }));

  // teacherLiveSessions private states owner/admin-only, live readable by signed-in users
  await assertSucceeds(getDoc(doc(student, 'teacherLiveSessions/sess_live')));
  await assertSucceeds(getDoc(doc(owner, 'teacherLiveSessions/sess_await')));
  await assertSucceeds(getDoc(doc(admin, 'teacherLiveSessions/sess_await')));
  await assertFails(getDoc(doc(student, 'teacherLiveSessions/sess_await')));
  await assertFails(getDoc(doc(guest, 'teacherLiveSessions/sess_await')));
});

test('Academy Live WebRTC signaling enforces viewer offer ownership, teacher-only answers, and active live status', async () => {
  const { updateDoc } = await import('firebase/firestore');
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, 'teacherLiveSessions/rtc_live'), {
      teacherUid: 't_owner',
      status: 'live',
      workflowState: 'live',
      broadcastMode: 'webrtc_p2p',
      title: 'WebRTC Live Room'
    });
    await setDoc(doc(db, 'teacherLiveSessions/rtc_ended'), {
      teacherUid: 't_owner',
      status: 'ended',
      workflowState: 'ended',
      broadcastMode: 'webrtc_p2p',
      title: 'Ended Live Room'
    });
  });

  const owner = env.authenticatedContext('t_owner').firestore();
  const viewer1 = env.authenticatedContext('viewer_1').firestore();
  const viewer2 = env.authenticatedContext('viewer_2').firestore();
  const guest = env.unauthenticatedContext().firestore();

  const viewer1Doc = doc(viewer1, 'teacherLiveSessions/rtc_live/viewers/viewer_1');
  await assertSucceeds(setDoc(viewer1Doc, {
    viewerUid: 'viewer_1',
    offer: { type: 'offer', sdp: 'v=0...' },
    createdAt: serverTimestamp()
  }));

  // Viewer cannot impersonate another UID or join an ended session
  await assertFails(setDoc(doc(viewer2, 'teacherLiveSessions/rtc_live/viewers/viewer_1'), {
    viewerUid: 'viewer_1',
    offer: { type: 'offer', sdp: 'v=0...' },
    createdAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(viewer2, 'teacherLiveSessions/rtc_ended/viewers/viewer_2'), {
    viewerUid: 'viewer_2',
    offer: { type: 'offer', sdp: 'v=0...' },
    createdAt: serverTimestamp()
  }));

  // Cross-viewer reads & guest reads denied; owner teacher & viewer1 can read
  await assertSucceeds(getDoc(viewer1Doc));
  await assertSucceeds(getDoc(doc(owner, 'teacherLiveSessions/rtc_live/viewers/viewer_1')));
  await assertFails(getDoc(doc(viewer2, 'teacherLiveSessions/rtc_live/viewers/viewer_1')));
  await assertFails(getDoc(doc(guest, 'teacherLiveSessions/rtc_live/viewers/viewer_1')));

  // Viewer cannot spoof answer; owning teacher can write answer + teacherCandidates
  await assertFails(updateDoc(viewer1Doc, {
    answer: { type: 'answer', sdp: 'v=0-spoof' },
    answeredAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(owner, 'teacherLiveSessions/rtc_live/viewers/viewer_1'), {
    answer: { type: 'answer', sdp: 'v=0-answer' },
    answeredAt: serverTimestamp()
  }));

  await assertSucceeds(setDoc(doc(viewer1, 'teacherLiveSessions/rtc_live/viewers/viewer_1/viewerCandidates/c1'), {
    candidate: 'candidate:1 1 udp 2122260223 192.0.2.1 50000 typ host',
    sdpMid: '0',
    sdpMLineIndex: 0
  }));
  await assertFails(setDoc(doc(viewer2, 'teacherLiveSessions/rtc_live/viewers/viewer_1/viewerCandidates/c2'), {
    candidate: 'candidate:bad',
    sdpMid: '0',
    sdpMLineIndex: 0
  }));
  await assertSucceeds(setDoc(doc(owner, 'teacherLiveSessions/rtc_live/viewers/viewer_1/teacherCandidates/t1'), {
    candidate: 'candidate:2 1 udp 2122260223 192.0.2.2 50001 typ host',
    sdpMid: '0',
    sdpMLineIndex: 0
  }));
  await assertFails(setDoc(doc(viewer2, 'teacherLiveSessions/rtc_live/viewers/viewer_1/teacherCandidates/t2'), {
    candidate: 'candidate:bad',
    sdpMid: '0',
    sdpMLineIndex: 0
  }));

  // Viewer may delete own signaling doc when leaving
  await assertSucceeds(deleteDoc(viewer1Doc));
});

test('groupKeyEnvelopes restrict reads to recipient member and validate E2EE wrapped key payloads', async () => {
  const validPubA = 'hSDwCYkwp1R0i33ctD73Wg2_Og0mOBr066SpjqqbTmo';
  const validPubB = '3p7bfXt9wbTTW2HC7OQ1Nz-DQ8hbeGdNrfx-FG-IK08';
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), 'conversations/group_srv_e2ee'), {
      type: 'group',
      name: 'Math Group',
      participants: ['alice', 'bob'],
      admins: ['alice'],
      keyEpoch: 1,
      lastMessage: '',
      createdAt: serverTimestamp(),
      lastMessageAt: serverTimestamp(),
    });
  });

  const aliceDb = env.authenticatedContext('alice').firestore();
  const bobDb = env.authenticatedContext('bob').firestore();
  const malloryDb = env.authenticatedContext('mallory').firestore();

  // Owner can publish valid e2eePublicKey on publicProfiles, invalid key rejected
  await assertSucceeds(setDoc(doc(aliceDb, 'publicProfiles/alice'), {
    uid: 'alice',
    displayName: 'Alice',
    e2eePublicKey: validPubA,
    updatedAt: serverTimestamp(),
  }, { merge: true }));
  await assertFails(setDoc(doc(aliceDb, 'publicProfiles/alice'), {
    uid: 'alice',
    displayName: 'Alice',
    e2eePublicKey: 'not-valid',
    updatedAt: serverTimestamp(),
  }, { merge: true }));

  // Alice creates wrapped group key envelope for Bob and backup for herself
  await assertSucceeds(setDoc(doc(aliceDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_bob'), {
    senderUid: 'alice',
    recipientUid: 'bob',
    senderPubKey: validPubA,
    epoch: 1,
    wrappedKey: 'imi:e2ee:grpkey:v1:1:imi:e2ee:v2:nonce123456:cipherPayloadData',
    createdAt: serverTimestamp(),
  }));
  await assertSucceeds(setDoc(doc(aliceDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_alice'), {
    senderUid: 'alice',
    recipientUid: 'alice',
    senderPubKey: validPubA,
    epoch: 1,
    wrappedKey: 'imi:e2ee:grpkey:v1:1:imi:e2ee:v2:nonce654321:cipherSelfData',
    createdAt: serverTimestamp(),
  }));

  // Bob reads his own envelope, CANNOT read Alice's envelope; Mallory denied both and writes
  await assertSucceeds(getDoc(doc(bobDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_bob')));
  await assertFails(getDoc(doc(bobDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_alice')));
  await assertFails(getDoc(doc(malloryDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_bob')));
  await assertFails(setDoc(doc(malloryDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_mallory'), {
    senderUid: 'mallory',
    recipientUid: 'bob',
    senderPubKey: validPubB,
    epoch: 1,
    wrappedKey: 'imi:e2ee:grpkey:v1:1:imi:e2ee:v2:nonce:cipher',
    createdAt: serverTimestamp(),
  }));

  // Invalid wrappedKey prefix or non-participant recipient rejected
  await assertFails(setDoc(doc(aliceDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_mallory_invalid'), {
    senderUid: 'alice',
    recipientUid: 'mallory',
    senderPubKey: validPubA,
    epoch: 1,
    wrappedKey: 'imi:e2ee:grpkey:v1:1:imi:e2ee:v2:nonce:cipher',
    createdAt: serverTimestamp(),
  }));
  await assertFails(setDoc(doc(aliceDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_bob_plain'), {
    senderUid: 'alice',
    recipientUid: 'bob',
    senderPubKey: validPubA,
    epoch: 1,
    wrappedKey: 'plaintext-secret',
    createdAt: serverTimestamp(),
  }));
  await assertFails(deleteDoc(doc(aliceDb, 'conversations/group_srv_e2ee/groupKeyEnvelopes/1_bob')));
});






test('Android Spark Reels round trip preserves a multi-part video for a second viewer', async () => {
  const { updateDoc } = await import('firebase/firestore');
  const { writeFileSync } = await import('node:fs');
  const owner = env.authenticatedContext('alice').firestore();
  const viewer = env.authenticatedContext('bob').firestore();
  const path = 'reels/android-roundtrip';
  const size = 450000;
  const sample = process.env.IMI_TEST_MP4 ? readFileSync(process.env.IMI_TEST_MP4) :
    Buffer.from(Uint8Array.from({ length: size * 2 + 17 }, (_, i) => i % 251));
  const count = Math.ceil(sample.length / size);
  assert.ok(count > 1 && sample.length <= 12582912);
  await assertSucceeds(setDoc(doc(owner, path), {
    ownerUid: 'alice', caption: 'MP4', contentType: 'video/mp4', durationSec: 8,
    videoUrl: 'imi://firestore/' + path, storageMode: 'firestore_chunks',
    status: 'uploading', chunkCount: count, byteSize: sample.length,
    likesCount: 0, commentsCount: 0, viewsCount: 0, createdAt: serverTimestamp()
  }));
  for (let index = 0; index < count; index++) {
    const data = sample.subarray(index * size, (index + 1) * size).toString('base64');
    await assertSucceeds(setDoc(doc(owner, path + '/chunks/chunk_' + String(index).padStart(2, '0')), { index, data }));
  }
  const parts = query(collection(viewer, path + '/chunks'), orderBy('index'));
  await assertFails(getDocs(parts));
  await assertSucceeds(updateDoc(doc(owner, path), { status: 'approved' }));
  const chunks = await assertSucceeds(getDocs(parts));
  assert.equal(chunks.size, count);
  const restored = Buffer.concat(chunks.docs.map(d => Buffer.from(d.data().data, 'base64')));
  assert.equal(restored.equals(sample), true);
  if (process.env.IMI_TEST_MP4 && process.env.IMI_TEST_RESTORED_MP4) {
    writeFileSync(process.env.IMI_TEST_RESTORED_MP4, restored, { flag: 'wx' });
  }
});

test('Spark uploader can discard an interrupted 12 MiB draft and missing final chunk in one batch', async () => {
  const { writeBatch } = await import('firebase/firestore');
  const db = env.authenticatedContext('alice').firestore();
  const path = 'reels/interrupted-upload';
  const reel = doc(db, path);
  const refs = Array.from({ length: 28 }, (_, index) =>
    doc(db, path + '/chunks/chunk_' + String(index).padStart(2, '0')));
  await assertSucceeds(setDoc(reel, {
    ownerUid: 'alice', caption: '', contentType: 'video/mp4', durationSec: 15,
    videoUrl: 'imi://firestore/' + path, storageMode: 'firestore_chunks',
    status: 'uploading', chunkCount: refs.length, byteSize: 12 * 1024 * 1024,
    likesCount: 0, commentsCount: 0, viewsCount: 0, createdAt: serverTimestamp()
  }));
  // The last network write was attempted but never acknowledged.
  for (const index of [0, 1, 26]) {
    await assertSucceeds(setDoc(refs[index], { index, data: 'AQID' }));
  }
  const cleanup = writeBatch(db);
  for (const ref of refs) cleanup.delete(ref);
  cleanup.delete(reel);
  await assertSucceeds(cleanup.commit());
  await env.withSecurityRulesDisabled(async ctx => {
    const reader = ctx.firestore();
    assert.equal((await getDoc(doc(reader, path))).exists(), false);
    assert.equal((await getDocs(collection(reader, path + '/chunks'))).empty, true);
  });
});

test('Phone link transaction accepts one owner and retries without exposing the directory', async () => {
  const hash = '45'.repeat(32);
  const users = ['phone_owner_a', 'phone_owner_b'].map(uid => ({
    uid, db: env.authenticatedContext(uid).firestore()
  }));
  const link = ({ uid, db }, targetHash = hash) => runTransaction(db, async tx => {
    const ref = doc(db, 'users', uid);
    const existing = await tx.get(ref);
    tx.set(ref, {
      ...(existing.exists() ? {} : { displayName: 'IMI User', city: '' }),
      phoneHash: targetHash, phonePromptCompleted: true, updatedAt: serverTimestamp()
    }, { merge: true });
    tx.set(doc(db, 'phoneDirectory', targetHash), {
      uid, phoneHash: targetHash, discoverable: false, verificationMethod: 'format_only',
      verified: false, updatedAt: serverTimestamp()
    });
  });
  const attempts = await Promise.allSettled(users.map(user => link(user)));
  assert.equal(attempts.filter(result => result.status === 'fulfilled').length, 1);
  const owner = users[attempts.findIndex(result => result.status === 'fulfilled')];
  const other = users.find(user => user.uid !== owner.uid);
  assert.equal(attempts.find(result => result.status === 'rejected').reason.code, 'permission-denied');
  await assertSucceeds(link(owner));
  await assertFails(link(owner, '46'.repeat(32)));
  const saved = await getDoc(doc(owner.db, 'users', owner.uid));
  assert.equal(saved.get('phoneHash'), hash);
  assert.equal(saved.get('phonePromptCompleted'), true);
  assert.equal((await getDoc(doc(other.db, 'users', other.uid))).exists(), false);
  await assertFails(getDoc(doc(other.db, 'phoneDirectory', hash)));
  const index = await getDoc(doc(owner.db, 'phoneDirectory', hash));
  assert.equal(index.get('uid'), owner.uid);
  assert.equal(index.get('verified'), false);
  assert.equal(index.get('discoverable'), false);
});

test('Teacher page save permits owner creation and editing but preserves verification and creation time', async () => {
  const uid = 'teacher_fallback';
  const db = env.authenticatedContext(uid).firestore();
  const ref = doc(db, 'teacherPages', uid);
  const save = (teacherName, subjectId) => runTransaction(db, async tx => {
    const snap = await tx.get(ref);
    const change = { teacherName, subjectId, photoUrl: null, updatedAt: serverTimestamp() };
    if (snap.exists()) tx.update(ref, change);
    else tx.set(ref, { ...change, teacherUid: uid, verified: false, createdAt: serverTimestamp() });
  });
  await assertSucceeds(save('Test Prof', 'FR'));
  const first = await getDoc(ref);
  assert.equal(first.get('teacherName'), 'Test Prof');
  assert.equal(first.get('subjectId'), 'FR');
  assert.equal(first.get('verified'), false);
  await assertFails(setDoc(ref, { verified: true, updatedAt: serverTimestamp() }, { merge: true }));
  await assertFails(save('Test Prof', 'INVALID'));
  const other = env.authenticatedContext('other_teacher').firestore();
  await assertFails(setDoc(doc(other, 'teacherPages', uid), {
    teacherName: 'Other', updatedAt: serverTimestamp()
  }, { merge: true }));
  await env.withSecurityRulesDisabled(async ctx => {
    await setDoc(doc(ctx.firestore(), 'teacherPages', uid), { verified: true }, { merge: true });
  });
  await assertSucceeds(save('Updated Prof', 'MATH'));
  const updated = await getDoc(ref);
  assert.equal(updated.get('verified'), true);
  assert.equal(updated.get('teacherUid'), uid);
  assert.equal(updated.get('subjectId'), 'MATH');
  assert.equal(updated.get('teacherName'), 'Updated Prof');
  assert.ok(updated.get('createdAt').isEqual(first.get('createdAt')));
});
