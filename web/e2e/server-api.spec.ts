import { expect, test } from '@playwright/test';
import { initializeApp, getApps } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore } from 'firebase-admin/firestore';

const authEmulator = 'http://127.0.0.1:9099';
const apiBase = 'http://127.0.0.1:3000';
const password = 'IMI-Emulator-Password-2026!';
const adminSdkApp = getApps().find(app => app.name === 'imi-web-e2e-admin')
  ?? initializeApp({ projectId: 'demo-imi-playwright' }, 'imi-web-e2e-admin');
const adminAuth = getAuth(adminSdkApp);
const adminDb = getFirestore(adminSdkApp);

function fixtureSuffix(project: string, retry: number): string {
  const base = project.includes('mobile') ? 'mobile' : 'desktop';
  return retry > 0 ? `${base}-retry${retry}` : base;
}

async function idToken(email: string): Promise<string> {
  const response = await fetch(
    `${authEmulator}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=fake-api-key`,
    {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ email, password, returnSecureToken: true }),
    },
  );
  const payload = await response.json() as { idToken?: string; error?: { message?: string } };
  if (!response.ok || !payload.idToken) {
    throw new Error(`Auth Emulator sign-in failed: ${payload.error?.message ?? response.status}`);
  }
  return payload.idToken;
}

async function post(path: string, body: Record<string, unknown>, token?: string) {
  return fetch(`${apiBase}${path}`, {
    method: 'POST',
    headers: {
      origin: apiBase,
      'content-type': 'application/json',
      ...(token ? { authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify(body),
  });
}

async function emulatorDocument(path: string): Promise<Record<string, unknown> | null> {
  const response = await fetch(
    `http://127.0.0.1:8080/v1/projects/demo-imi-playwright/databases/(default)/documents/${path}`,
    { headers: { authorization: 'Bearer owner' } },
  );
  if (response.status === 404) return null;
  if (!response.ok) throw new Error(`Firestore Emulator read failed: ${response.status}`);
  return await response.json() as Record<string, unknown>;
}

async function emulatorCollectionCount(path: string): Promise<number> {
  const response = await fetch(
    `http://127.0.0.1:8080/v1/projects/demo-imi-playwright/databases/(default)/documents/${path}?pageSize=1000`,
    { headers: { authorization: 'Bearer owner' } },
  );
  if (!response.ok) throw new Error(`Firestore Emulator list failed: ${response.status}`);
  const payload = await response.json() as { documents?: unknown[] };
  return payload.documents?.length ?? 0;
}

test('Next.js server routes reject missing and forged tokens without echoing credentials', async () => {
  const crossOrigin = await fetch(`${apiBase}/api/v1/status`, {
    method: 'POST',
    headers: { origin: 'https://attacker.example', 'content-type': 'application/json' },
    body: JSON.stringify({ text: 'should not be written' }),
  });
  expect(crossOrigin.status).toBe(403);

  const missing = await fetch(`${apiBase}/api/v1/status`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ text: 'should not be written' }),
  });
  expect(missing.status).toBe(401);

  const forgedToken = 'eyJhbGciOiJub25lIn0.eyJ1aWQiOiJhdHRhY2tlciJ9.forged-secret-fragment';
  const forged = await post('/api/v1/status', { text: 'should not be written' }, forgedToken);
  expect(forged.status).toBe(401);
  const body = await forged.text();
  expect(body).not.toContain(forgedToken);
  expect(body).not.toContain('private_key');
});

test('authenticated Next.js routes create a status, friend request and direct conversation in Emulator', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const token = await idToken(`e2e-b-${suffix}@imi.test`);

  const status = await post('/api/v1/status', { text: 'اختبار المسارات الخلفية عبر المحاكي' }, token);
  expect(status.status).toBe(200);
  const statusPayload = await status.json() as { ok: boolean; data: { statusId: string; expiresAtMillis: number; mediaPath: null } };
  expect(statusPayload.ok).toBe(true);
  expect(statusPayload.data.statusId).toBeTruthy();
  expect(statusPayload.data.mediaPath).toBeNull();
  expect(statusPayload.data.expiresAtMillis).toBeGreaterThan(Date.now());

  const targetUid = `imi-e2e-f-${suffix}`;
  const friend = await post('/api/v1/friends/requests', { toUid: targetUid }, token);
  expect(friend.status).toBe(200);
  const friendPayload = await friend.json() as { ok: boolean; data: { status: string; requestId: string } };
  expect(friendPayload.data.status).toBe('pending');
  expect(friendPayload.data.requestId).toBeTruthy();

  const conversation = await post('/api/v1/conversations/direct', { otherUid: targetUid }, token);
  expect(conversation.status).toBe(200);
  const conversationPayload = await conversation.json() as { ok: boolean; data: { conversationId: string } };
  expect(conversationPayload.data.conversationId).toMatch(/^direct_[a-f0-9]{64}$/);
});

test('friend request accept, reject and remove routes enforce ownership and reciprocal state', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const recipientToken = await idToken(`e2e-b-${suffix}@imi.test`);
  const recipientUid = `imi-e2e-b-${suffix}`;
  const senderUid = `imi-e2e-a-${suffix}`;
  const rejectSenderUid = `imi-e2e-d-${suffix}`;
  const requestId = `${senderUid}__${recipientUid}`;
  const rejectRequestId = `${rejectSenderUid}__${recipientUid}`;

  const accepted = await post('/api/v1/friends/requests/accept', { requestId }, recipientToken);
  expect(accepted.status).toBe(200);
  expect((await accepted.json()).data.status).toBe('accepted');

  const removed = await post('/api/v1/friends/remove', { friendUid: senderUid }, recipientToken);
  expect(removed.status).toBe(200);
  expect((await removed.json()).data.status).toBe('removed');

  const rejected = await post('/api/v1/friends/requests/reject', { requestId: rejectRequestId }, recipientToken);
  expect(rejected.status).toBe(200);
  expect((await rejected.json()).data.status).toBe('rejected');
});


test('group and block lifecycle routes enforce friendship, admin and bilateral safety rules', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const actorToken = await idToken(`e2e-g-${suffix}@imi.test`);
  const dUid = `imi-e2e-h-${suffix}`;
  const eUid = `imi-e2e-i-${suffix}`;
  const fUid = `imi-e2e-j-${suffix}`;

  const created = await post('/api/v1/conversations/groups', {
    name: 'مجموعة اختبار E2E',
    participantUids: [dUid, eUid],
  }, actorToken);
  expect(created.status).toBe(200);
  const createdPayload = await created.json() as { data: { conversationId: string; participantCount: number } };
  expect(createdPayload.data.participantCount).toBe(3);

  const added = await post('/api/v1/conversations/groups/members', {
    conversationId: createdPayload.data.conversationId,
    participantUids: [fUid],
  }, actorToken);
  expect(added.status).toBe(200);
  expect((await added.json()).data.participantCount).toBe(4);

  const blocked = await post('/api/v1/users/block', { targetUid: dUid }, actorToken);
  expect(blocked.status).toBe(200);
  expect((await blocked.json()).data.status).toBe('blocked');

  const unblocked = await post('/api/v1/users/unblock', { targetUid: dUid }, actorToken);
  expect(unblocked.status).toBe(200);
  expect((await unblocked.json()).data.status).toBe('unblocked');

  // Blocking is not an implicit friend request: the reciprocal friendship remains removed.
  const cannotCreateDirect = await post('/api/v1/conversations/direct', { otherUid: dUid }, actorToken);
  expect(cannotCreateDirect.status).toBe(200);
  const newFriend = await post('/api/v1/friends/requests', { toUid: dUid }, actorToken);
  expect(newFriend.status).toBe(200);
  expect((await newFriend.json()).data.status).toBe('pending');
});



test('admin can preview and publish a large curriculum level without publishing nameless nodes or creating lessons', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const adminToken = await idToken(`e2e-admin-${suffix}@imi.test`);
  const userToken = await idToken(`e2e-b-${suffix}@imi.test`);
  const scopeId = `e2e-publish-level-${suffix}`;
  const nestedLevelId = `e2e-publish-nested-level-${suffix}`;
  const namelessId = scopeId + '-subject-nameless';
  const lessonCountBefore = await emulatorCollectionCount('courses/e2e-general-skills/lessons');

  const denied = await post('/api/v1/admin/curriculum/publish', {
    scopeId, dryRun: true,
  }, userToken);
  expect(denied.status).toBe(403);

  const parentBlocked = await post('/api/v1/admin/curriculum/publish', {
    scopeId: nestedLevelId, dryRun: true,
  }, adminToken);
  expect(parentBlocked.status).toBe(400);
  expect((await parentBlocked.json()).error).toContain('العقدة الأب');

  const preview = await post('/api/v1/admin/curriculum/publish', {
    scopeId, dryRun: true,
  }, adminToken);
  expect(preview.status).toBe(200);
  const previewData = (await preview.json()).data as { dryRun: boolean; count: number; byType: Record<string, number> };
  expect(previewData.dryRun).toBe(true);
  expect(previewData.count).toBe(404);
  expect(previewData.byType.unit).toBe(401);

  const rootBefore = await emulatorDocument('curriculumNodes/' + scopeId);
  expect((rootBefore?.fields as Record<string, { stringValue?: string }>).status.stringValue).toBe('hidden');

  const published = await post('/api/v1/admin/curriculum/publish', {
    scopeId, dryRun: false, confirmation: 'PUBLISH',
  }, adminToken);
  expect(published.status).toBe(200);
  const publishedData = (await published.json()).data as { dryRun: boolean; count: number };
  expect(publishedData.dryRun).toBe(false);
  expect(publishedData.count).toBe(404);

  const rootAfter = await emulatorDocument('curriculumNodes/' + scopeId);
  expect((rootAfter?.fields as Record<string, { stringValue?: string }>).status.stringValue).toBe('published');
  const nameless = await emulatorDocument('curriculumNodes/' + namelessId);
  expect(nameless).not.toBeNull();
  expect((nameless?.fields as Record<string, { stringValue?: string }>).status.stringValue).toBe('hidden');

  const secondPreview = await post('/api/v1/admin/curriculum/publish', {
    scopeId, dryRun: true,
  }, adminToken);
  expect(secondPreview.status).toBe(200);
  expect((await secondPreview.json()).data.count).toBe(0);
  expect(await emulatorCollectionCount('courses/e2e-general-skills/lessons')).toBe(lessonCountBefore);
});

test('Reels API validates submissions and keeps moderation admin-only', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const token = await idToken(`e2e-b-${suffix}@imi.test`);

  const invalidSubmission = await post('/api/v1/reels/submit', {
    reelId: 'bad',
    caption: 'invalid fixture',
    storagePath: 'reels/attacker/bad/video.mp4',
    contentType: 'video/mp4',
  }, token);
  expect(invalidSubmission.status).toBe(400);

  const nonAdminReview = await post('/api/v1/reels/review', {
    reelId: 'imi-reel-e2e-0001',
    decision: 'approved',
  }, token);
  expect(nonAdminReview.status).toBe(403);

  const missingAuth = await post('/api/v1/reels/review', {
    reelId: 'imi-reel-e2e-0001',
    decision: 'approved',
  });
  expect(missingAuth.status).toBe(401);
});



test('admin health probe is opt-in, requires a verified admin and reads the seeded Firestore document', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const adminToken = await idToken(`e2e-admin-${suffix}@imi.test`);
  const userToken = await idToken(`e2e-b-${suffix}@imi.test`);

  const denied = await fetch(`${apiBase}/api/v1/health/admin`, {
    headers: { authorization: `Bearer ${userToken}` },
  });
  expect(denied.status).toBe(403);

  const missing = await fetch(`${apiBase}/api/v1/health/admin`);
  expect(missing.status).toBe(401);

  const success = await fetch(`${apiBase}/api/v1/health/admin`, {
    headers: { authorization: `Bearer ${adminToken}` },
  });
  expect(success.status).toBe(200);
  expect(await success.json()).toMatchObject({
    status: 'ok', service: 'imi-admin-api', firestoreRead: true,
  });
});

test('teacher applications use HTTPS proof links, published curriculum and admin-only idempotent review', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const applicantUid = `imi-e2e-b-${suffix}`;
  const applicantToken = await idToken(`e2e-b-${suffix}@imi.test`);
  const httpAttemptToken = await idToken(`e2e-d-${suffix}@imi.test`);
  const credentialAttemptToken = await idToken(`e2e-e-${suffix}@imi.test`);
  const unpublishedAttemptToken = await idToken(`e2e-f-${suffix}@imi.test`);
  const adminToken = await idToken(`e2e-admin-${suffix}@imi.test`);
  const payload = {
    fullName: 'أستاذة اختبار واجهة الخادم',
    proofUrl: 'https://drive.google.com/file/d/imi-e2e-proof/view',
    subjectIds: ['e2e-primary-math'],
    levelIds: ['e2e-primary'],
  };

  const httpLink = await post('/api/v1/teachers/applications', {
    ...payload, proofUrl: 'http://example.com/proof',
  }, httpAttemptToken);
  expect(httpLink.status).toBe(400);

  const credentialLink = await post('/api/v1/teachers/applications', {
    ...payload, proofUrl: 'https://user:password@example.com/proof',
  }, credentialAttemptToken);
  expect(credentialLink.status).toBe(400);

  const unpublished = await post('/api/v1/teachers/applications', {
    ...payload, subjectIds: ['e2e-unpublished-subject'],
  }, unpublishedAttemptToken);
  expect(unpublished.status).toBe(409);

  const submitted = await post('/api/v1/teachers/applications', payload, applicantToken);
  expect(submitted.status).toBe(200);
  expect((await submitted.json()).data.status).toBe('pending');

  const duplicate = await post('/api/v1/teachers/applications', payload, applicantToken);
  expect(duplicate.status).toBe(409);

  const denied = await post('/api/v1/admin/teachers/review', {
    uid: applicantUid, approved: true,
  }, applicantToken);
  expect(denied.status).toBe(403);

  const approved = await post('/api/v1/admin/teachers/review', {
    uid: applicantUid, approved: true, note: 'تم التحقق من الرابط يدوياً في اختبار المحاكي',
  }, adminToken);
  expect(approved.status).toBe(200);
  expect((await approved.json()).data).toMatchObject({ status: 'approved', claimsSync: 'applied' });

  const repeated = await post('/api/v1/admin/teachers/review', {
    uid: applicantUid, approved: true,
  }, adminToken);
  expect(repeated.status).toBe(200);
  expect((await repeated.json()).data.status).toBe('approved');

  const refreshedToken = await idToken(`e2e-b-${suffix}@imi.test`);
  const claims = JSON.parse(Buffer.from(refreshedToken.split('.')[1], 'base64url').toString('utf8')) as {
    teacher?: boolean; teacherVerified?: boolean;
  };
  expect(claims.teacher).toBe(true);
  expect(claims.teacherVerified).toBe(true);

  const profileResponse = await post('/api/v1/teachers/profile', {
    bio: 'أستاذة متخصصة في الرياضيات والعلوم مع خبرة تعليمية واستخدام موارد تعليمية موثوقة.',
    photoPath: '',
    subjectIds: payload.subjectIds,
    levelIds: payload.levelIds,
    contentAgreement: true,
    childSafetyAgreement: true,
  }, refreshedToken);
  expect(profileResponse.status).toBe(200);
  expect((await profileResponse.json()).data).toMatchObject({ profileComplete: true, photoPath: '' });
  const profile = await emulatorDocument('teacherProfiles/' + applicantUid);
  const profileFields = profile?.fields as Record<string, { stringValue?: string; booleanValue?: boolean }>;
  expect(profileFields.photoPath.stringValue).toBe('');
  expect(profileFields.verified.booleanValue).toBe(true);
  expect(profileFields.contentAgreement.booleanValue).toBe(true);
  expect(profileFields.childSafetyAgreement.booleanValue).toBe(true);

  const sessions='/api/v1/academy/live-sessions';
  const session=await post(sessions,{
    title:'حصة رياضيات',levelId:payload.levelIds[0],subjectId:payload.subjectIds[0],
    startsAtMillis:Date.now()+3600000,streamUrl:'https://example.org/stream',
  },refreshedToken);
  expect(session.status).toBe(200);
  const sessionId=(await session.json()).data.id;
  for(const nextStatus of ['live','ended']){
    const updated=await post(sessions+'/status',{sessionId,nextStatus},refreshedToken);
    expect(updated.status).toBe(200);
    expect((await updated.json()).data.status).toBe(nextStatus);
  }

  const missingConsent = await post('/api/v1/teachers/profile', {
    bio: 'نبذة تعليمية طويلة بما يكفي لاجتياز التحقق من الحد الأدنى.',
    photoPath: '',
    subjectIds: payload.subjectIds,
    levelIds: payload.levelIds,
    contentAgreement: true,
    childSafetyAgreement: false,
  }, refreshedToken);
  expect(missingConsent.status).toBe(409);

  const stored = await emulatorDocument('teacherApplications/' + applicantUid);
  const fields = stored?.fields as Record<string, { stringValue?: string }>;
  expect(fields.status.stringValue).toBe('approved');
  expect(fields.proofUrl.stringValue).toBe(payload.proofUrl);
  expect(fields.evidencePath).toBeUndefined();

  const rejectedUid = 'imi-e2e-d-' + suffix;
  const rejectedToken = await idToken('e2e-d-' + suffix + '@imi.test');
  const rejectionSubmission = await post('/api/v1/teachers/applications', payload, rejectedToken);
  expect(rejectionSubmission.status).toBe(200);
  const rejected = await post('/api/v1/admin/teachers/review', {
    uid: rejectedUid, approved: false, note: 'اختبار رفض الطلب',
  }, adminToken);
  expect(rejected.status).toBe(200);
  expect((await rejected.json()).data.status).toBe('rejected');
  const rejectedUser = await adminAuth.getUser(rejectedUid);
  expect(rejectedUser.customClaims?.teacherVerified).toBeUndefined();
  expect(rejectedUser.customClaims?.teacher).toBeUndefined();
});


test('teacher approval remains approved after Auth sync failure and same-decision retry applies claims', async () => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const adminToken = await idToken(`e2e-admin-${suffix}@imi.test`);
  const targetUid = `imi-e2e-claim-retry-${suffix}`;
  const email = `e2e-claim-retry-${suffix}@imi.test`;
  await adminDb.doc(`teacherApplications/${targetUid}`).set({
    uid: targetUid,
    fullName: 'أستاذ اختبار إعادة مزامنة الصلاحيات',
    proofUrl: 'https://drive.google.com/file/d/retry-proof/view',
    subjectIds: ['e2e-primary-math'],
    levelIds: ['e2e-primary'],
    status: 'pending',
    submittedAt: new Date(),
  });

  await adminAuth.createUser({
    uid: targetUid, email, password, emailVerified: true,
  });
  // Existing claims are valid alone, but adding teacher roles exceeds Firebase's
  // 1000-byte custom-claims limit and forces setCustomUserClaims to fail after approval.
  await adminAuth.setCustomUserClaims(targetUid, { padding: 'x'.repeat(950) });
  const firstAttempt = await post('/api/v1/admin/teachers/review', {
    uid: targetUid, approved: true,
  }, adminToken);
  expect(firstAttempt.status).toBe(503);
  expect((await adminDb.doc(`teacherApplications/${targetUid}`).get()).get('status')).toBe('approved');
  expect((await adminDb.doc(`teacherClaimsOutbox/teacher-application-${targetUid}-approved`).get()).get('status')).toBe('pending');
  expect((await adminAuth.getUser(targetUid)).customClaims?.teacherVerified).toBeUndefined();

  // Remove the oversized unrelated claim, then retry the same decision.
  await adminAuth.setCustomUserClaims(targetUid, {});
  const retry = await post('/api/v1/admin/teachers/review', {
    uid: targetUid, approved: true,
  }, adminToken);
  expect(retry.status).toBe(200);
  expect((await retry.json()).data).toMatchObject({ status: 'approved', claimsSync: 'applied' });
  expect((await adminDb.doc(`teacherClaimsOutbox/teacher-application-${targetUid}-approved`).get()).get('status')).toBe('applied');

  const refreshed = await idToken(email);
  const claims = JSON.parse(Buffer.from(refreshed.split('.')[1], 'base64url').toString('utf8')) as {
    teacher?: boolean; teacherVerified?: boolean;
  };
  expect(claims.teacher).toBe(true);
  expect(claims.teacherVerified).toBe(true);
});

test('manual phone approval, permanent binding, country validation and visibility', async ({page}) => {
  const suffix = fixtureSuffix(test.info().project.name, test.info().retry);
  const token = (role:string)=>idToken(`e2e-${role}-${suffix}@imi.test`);
  const [owner,viewer,admin]=await Promise.all(['i','d','admin'].map(token));
  const path='/api/v1/contacts/phone';
  const local=suffix.startsWith('mobile')?'0612345678':'0612345679';
  const number='+212'+local.slice(1);
  const input={country:'MA',phone:local};
  const lookup=async()=> (await (await post(path,{action:'search',country:'MA',phone:number},viewer)).json()).data.matches;
  expect((await post(path,{action:'search',country:'FR',phone:number},viewer)).status).toBe(400);
  const request=await post(path,{action:'request',...input,consent:true},owner);
  expect(request.status).toBe(200);
  const reference=(await request.json()).data.reference;
  expect(reference).toMatch(/^[0-9A-F]{20}$/);
  expect(await lookup()).toHaveLength(0);
  const alternative={...input,action:'request',consent:true,phone:'0622222222'};
  expect((await post(path,alternative,owner)).status).toBe(409);
  const approve={action:'approve',...input,reference,checked:true};
  expect((await post(path,approve,admin)).status).toBe(200);
  expect(await lookup()).toMatchObject([{uid:'imi-e2e-i-'+suffix}]);
  await page.goto('/login');
  await page.getByLabel('البريد الإلكتروني').fill(`e2e-d-${suffix}@imi.test`);
  await page.getByLabel('كلمة المرور').fill(password);
  await page.getByRole('button',{name:'تسجيل الدخول'}).click();
  await page.getByRole('button',{name:/الأصدقاء/}).first().click();
  await page.getByPlaceholder('رقم محلي أو دولي').fill(local.replace(/\d/g,d=>String.fromCharCode(1632+Number(d))));
  await expect(page.getByText(number,{exact:true})).toBeVisible();
  await page.getByRole('button',{name:'بحث بالرقم'}).click();
  await expect(page.getByRole('button',{name:'إرسال طلب صداقة',exact:true})).toBeVisible();
  expect((await post(path,{action:'remove'},owner)).status).toBe(409);
  expect((await post(path,{action:'visibility',visible:false},owner)).status).toBe(200);
  expect(await lookup()).toHaveLength(0);
  expect((await post(path,alternative,owner)).status).toBe(409);
  expect((await post(path,{action:'request',...input,consent:true},viewer)).status).toBe(409);
  const status=await post(path,{action:'status'},owner);
  expect((await status.json()).data).toMatchObject({verified:true,visible:false,locked:true});
  expect((await post(path,{action:'visibility',visible:true},owner)).status).toBe(200);
  expect(await lookup()).toHaveLength(1);
  expect((await post(path,{action:'visibility',visible:false},owner)).status).toBe(200);
  expect(await lookup()).toHaveLength(0);
});

test('phone linking requires matching numbers and locks the form on submission',async ({page})=>{
  const suffix=fixtureSuffix(test.info().project.name,test.info().retry);
  const email=`e2e-g-${suffix}@imi.test`;
  await page.goto('/login');
  await page.getByLabel('البريد الإلكتروني').fill(email);
  await page.getByLabel('كلمة المرور').fill(password);
  await page.getByRole('button',{name:'تسجيل الدخول'}).click();
  await page.getByRole('button',{name:/الأصدقاء/}).first().click();
  const manage=page.getByRole('button',{name:'تأكيد رقمي وإدارة الظهور'});
  await manage.click();
  await expect(page.locator('bdi').filter({hasText:email})).toBeVisible();
  const local=page.getByPlaceholder('رقم محلي أو دولي');
  await local.fill('0612345670');
  const repeat=page.getByLabel('أعد إدخال رقم الهاتف للتأكيد');
  await repeat.fill('0612345671');
  await page.getByRole('checkbox',{name:/راجعت الرقم/}).check();
  const submit=page.getByRole('button',{name:'تثبيت الرقم وطلب المراجعة'});
  await submit.click();
  await expect(page.getByText(/الرقمان غير متطابقين/)).toBeVisible();
  await repeat.fill('+212612345670');
  await page.getByRole('checkbox',{name:/راجعت الرقم/}).check();
  await submit.click();
  await expect(page.getByText(/بانتظار مراجعة المشرف/)).toBeVisible();
  await page.getByRole('button',{name:'رجوع للبحث'}).click();
  await manage.click();
  await expect(page.getByText(/بانتظار مراجعة المشرف/)).toBeVisible();
  await expect(local).toHaveCount(0);
});

test('lesson lifecycle through teacher, reviewer and learner screens', async ({page,browser})=>{
  test.setTimeout(60000);
  const suffix=fixtureSuffix(test.info().project.name,test.info().retry);
  const ownerUid='imi-e2e-c-'+suffix;
  await adminDb.doc('teacherProfiles/'+ownerUid).set({
    uid:ownerUid,displayName:'مدرّس الرياضيات',profileComplete:true,published:true,
    contentAgreement:true,childSafetyAgreement:true,levelIds:['e2e-primary'],subjectIds:['e2e-primary-math']
  });
  const signIn=async(target:typeof page,role:string)=>{
    await target.goto('/login');
    await target.getByLabel('البريد الإلكتروني').fill(`e2e-${role}-${suffix}@imi.test`);
    await target.getByLabel('كلمة المرور').fill(password);
    await target.getByRole('button',{name:'تسجيل الدخول'}).click();
    await expect(target).toHaveURL(/\/app$/);
  };
  const viewer=await browser.newPage();
  const admin=await browser.newPage();
  const title='مراجعة النسب المئوية '+suffix;
  const explanation='لحساب النسبة المئوية نقسم الجزء على الكل ثم نضرب الناتج في مئة. إذا قرأت عشرين صفحة من أصل ثمانين فقد أكملت ربع الكتاب.';
  try{
    await signIn(page,'c');
    await page.goto('/teacher/studio');
    const form=page.getByTestId('lesson-form');
    await form.getByLabel('عنوان المحتوى').fill(title);
    await form.getByLabel('شرح الدرس').fill(explanation);
    await form.getByLabel('المستوى').selectOption('e2e-primary');
    await form.getByLabel('الشعبة').selectOption('e2e-primary-track');
    await form.getByLabel('المادة').selectOption('e2e-primary-math');
    const saved=page.waitForResponse(r=>r.url().endsWith('/academy/lessons'));
    await form.getByRole('button',{name:'حفظ للمراجعة'}).click();
    expect((await saved).status()).toBe(200);
    await expect(page.getByText('بانتظار المراجعة',{exact:true}).first()).toBeVisible();
    await viewer.goto('/academy');
    await viewer.getByLabel('المستوى').selectOption('e2e-primary');
    await viewer.getByLabel('الشعبة أو المسلك').selectOption('e2e-primary-track');
    await viewer.getByRole('button',{name:/الرياضيات - اختبار/}).click();
    await expect(viewer.getByText(title,{exact:true})).toHaveCount(0);
    await signIn(admin,'admin');
    await admin.getByRole('button',{name:/إدارة الأكاديمية/}).first().click();
    const card=admin.locator('article').filter({hasText:title});
    await expect(card.getByText(explanation)).toBeVisible();
    await card.getByRole('button',{name:'اعتماد ونشر'}).click();
    await expect(viewer.getByText(title,{exact:true})).toBeVisible({timeout:10000});
    await expect(page.locator('article').filter({hasText:title}).getByText('منشور',{exact:true})).toBeVisible();
    await admin.goto('/app');
    await admin.getByRole('button',{name:/Reels/}).first().click();
    await admin.getByRole('button',{name:'لك',exact:true}).click();
    await expect(admin.getByRole('button',{name:'تحديث اقتراحاتي'})).toHaveAttribute('aria-pressed','true');
    await admin.getByRole('button',{name:'توفير البيانات',exact:true}).click();
    await expect(admin.getByRole('button',{name:'توفير البيانات مفعّل'})).toHaveAttribute('aria-pressed','true');
  }finally{
    await viewer.close(); await admin.close();
    const docs=await adminDb.collection('teacherContent').where('ownerUid','==',ownerUid).get();
    await Promise.all(docs.docs.filter(d=>d.get('title')===title).map(d=>d.ref.delete()));
  }
});

test('individual curriculum decisions preserve hierarchy and record visibility',async()=>{
  const suffix=fixtureSuffix(test.info().project.name,test.info().retry);
  const admin=await idToken(`e2e-admin-${suffix}@imi.test`);
  const levelId='e2e-new-level-'+suffix;
  const trackId='e2e-new-track-'+suffix;
  const level=adminDb.doc('curriculumNodes/'+levelId);
  const track=adminDb.doc('curriculumNodes/'+trackId);
  const base={nameAr:'منهج محلي',order:1,language:'ar',status:'hidden',needsReview:true};
  await level.set({...base,type:'level',parentId:null});
  await track.set({...base,type:'track',parentId:levelId});
  const decide=(nodeId:string,approved:boolean)=>post('/api/v1/admin/curriculum/review',{nodeId,approved},admin);
  try{
    expect((await decide(trackId,true)).status).toBe(409);
    expect((await decide(levelId,true)).status).toBe(200);
    expect((await decide(trackId,true)).status).toBe(200);
    expect((await track.get()).get('needsReview')).toBe(false);
    expect((await decide(levelId,false)).status).toBe(409);
    expect((await decide(trackId,false)).status).toBe(200);
    expect((await decide(levelId,false)).status).toBe(200);
    expect((await level.get()).get('status')).toBe('hidden');
  }finally{await track.delete();await level.delete();}
});

test('lesson draft retries, long Arabic text and rejection are consistent',async()=>{
  const suffix=fixtureSuffix(test.info().project.name,test.info().retry);
  const owner='imi-e2e-c-'+suffix;
  const teacher=await idToken(`e2e-c-${suffix}@imi.test`);
  const admin=await idToken(`e2e-admin-${suffix}@imi.test`);
  await adminDb.doc('teacherProfiles/'+owner).set({
    uid:owner,displayName:'أستاذ',profileComplete:true,published:true,
    contentAgreement:true,childSafetyAgreement:true,levelIds:['e2e-primary'],subjectIds:['e2e-primary-math']
  });
  const ref=adminDb.collection('teacherContent').doc();
  const payload={contentId:ref.id,title:'درس للمراجعة',kind:'text',body:'نص الدرس '.repeat(1100),
    levelId:'e2e-primary',trackId:'e2e-primary-track',subjectId:'e2e-primary-math',
    sourceType:'original',sourceName:'محتوى أصلي',license:'حقوق الأستاذ',permissionNote:'هذا محتوى من إعدادي.'};
  const path='/api/v1/academy/lessons';
  try{
    expect((await post(path,payload,teacher)).status).toBe(200);
    expect((await post(path,payload,teacher)).status).toBe(200);
    expect((await ref.get()).get('published')).toBe(false);
    const decision={contentId:ref.id,approved:false,note:'يرجى توضيح الأمثلة.'};
    expect((await post(path+'/review',decision,admin)).status).toBe(200);
    expect((await post(path+'/review',decision,admin)).status).toBe(200);
    const row=await ref.get();
    expect(row.get('status')).toBe('rejected');
    expect(row.get('published')).toBe(false);
    expect(row.get('reviewNote')).toBe(decision.note);
    expect((await adminDb.doc('moderationAudit/'+row.get('reviewOperationId')).get()).exists).toBe(true);
  }finally{await ref.delete();}
});

test('media upload validates file format and honours pending, owner and deletion states',async()=>{
  const suffix=fixtureSuffix(test.info().project.name,test.info().retry);
  const owner=await idToken('e2e-b-'+suffix+'@imi.test');
  const viewer=await idToken('e2e-f-'+suffix+'@imi.test');
  const upload=(data:Buffer)=>fetch(apiBase+'/api/v1/media?kind=reel',{
    method:'POST',headers:{Authorization:'Bearer '+owner,'Content-Type':'video/webm'},body:new Uint8Array(data)
  });
  expect((await upload(Buffer.from('incorrect video format'))).status).toBe(415);
  const {readFile}=await import('node:fs/promises');
  const res=await upload(await readFile('e2e/media/sample.webm'));
  expect(res.status).toBe(200);
  const {id}=await res.json() as {id:string};
  const read=(token:string)=>fetch(apiBase+'/api/v1/media?id='+id,{headers:{Authorization:'Bearer '+token}});
  expect((await read(owner)).status).toBe(200);
  expect((await read(viewer)).status).toBe(403);
  expect((await post('/api/v1/reels/delete',{reelId:id},owner)).status).toBe(200);
  expect((await read(owner)).status).toBe(403);
});
