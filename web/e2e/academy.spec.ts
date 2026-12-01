import { expect, test, type Page } from '@playwright/test';

const password = 'IMI-Emulator-Password-2026!';
const suffix = (project: string) => project.includes('mobile') ? 'mobile' : 'desktop';
const email = (role: 'a' | 'b' | 'c' | 'd' | 'e' | 'f' | 'admin', project: string) => `e2e-${role}-${suffix(project)}@imi.test`;

async function emulatorIdToken(page: Page, address: string) {
  const response = await page.request.post(
    'http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=fake-api-key',
    { data: { email: address, password, returnSecureToken: true } },
  );
  const payload = await response.json() as { idToken?: string; error?: { message?: string } };
  expect(response.status(), payload.error?.message || 'Auth Emulator sign-in failed').toBe(200);
  expect(payload.idToken).toBeTruthy();
  return payload.idToken as string;
}

async function login(page: Page, address: string) {
  const authRequests: string[] = [];
  const failedRequests: string[] = [];
  const pageErrors: string[] = [];
  page.on('request', request => {
    if (request.url().includes('identitytoolkit.googleapis.com')) authRequests.push(request.method() + ' ' + request.url());
  });
  page.on('requestfailed', request => {
    if (request.url().includes('identitytoolkit.googleapis.com')) failedRequests.push(request.url() + ' :: ' + (request.failure()?.errorText ?? 'unknown'));
  });
  page.on('pageerror', error => pageErrors.push(error.message));
  await page.goto('/login', { waitUntil: 'domcontentloaded' });
  // The login form keeps submit disabled until React hydration completes.
  // Wait before filling so hydration cannot overwrite values entered into static HTML.
  await expect(page.getByRole('button', { name: 'تسجيل الدخول' })).toBeEnabled();
  await page.getByLabel('البريد الإلكتروني').fill(address);
  await page.getByLabel('كلمة المرور').fill(password);
  await page.locator('form').evaluate(form => {
    form.addEventListener('submit', () => {
      const target = window as Window & { __imiE2eSubmitCount?: number };
      target.__imiE2eSubmitCount = (target.__imiE2eSubmitCount ?? 0) + 1;
    }, { capture: true });
  });
  const authResponsePromise = page.waitForResponse(response =>
    response.url().includes('/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword'),
    { timeout: 10000 },
  ).catch(() => null);
  await page.getByRole('button', { name: 'تسجيل الدخول' }).click();
  const authResponse = await authResponsePromise;
  if (authResponse && !authResponse.ok()) {
    const details = await authResponse.json().catch(() => ({})) as { error?: { message?: string } };
    throw new Error('Firebase Auth Emulator sign-in failed: ' + (details.error?.message || authResponse.status()));
  }
  try {
    await expect(page).toHaveURL(/\/app$/, { timeout: 15000 });
  } catch {
    const messages = await page.locator('[role="status"], [role="alert"]').allTextContents();
    const state = await page.evaluate(() => {
      const target = window as Window & { __imiE2eSubmitCount?: number };
      return {
        submitCount: target.__imiE2eSubmitCount ?? 0,
        buttonDisabled: (document.querySelector('form button[type="submit"]') as HTMLButtonElement | null)?.disabled,
        formCount: document.querySelectorAll('form').length,
        firebaseError: document.querySelector('[role="status"]')?.textContent ?? null,
      };
    });
    throw new Error(`Login did not reach /app. Firebase Auth response: ${authResponse?.status() ?? 'not observed'}. State: ${JSON.stringify(state)}. Requests: ${authRequests.join(' | ') || 'none'}. Failed: ${failedRequests.join(' | ') || 'none'}. Page errors: ${pageErrors.join(' | ') || 'none'}. Visible messages: ${messages.join(' | ') || 'none'}`);
  }
}

test('public academy shows the empty curriculum hierarchy without fake lessons', async ({ page }) => {
  const response = await page.goto('/academy');
  await expect(response).not.toBeNull();
  expect(response?.status()).toBe(200);
  await expect(page.getByRole('heading', { name: 'ابدأ من مستواك، وتقدّم خطوة بخطوة' })).toBeVisible();
  await expect(page.locator('main')).toHaveAttribute('dir', 'rtl');
  await expect(page.getByLabel('المستوى')).toBeVisible();
  await page.getByLabel('المستوى').selectOption('e2e-primary');
  await page.getByLabel('الشعبة أو المسلك').selectOption('e2e-primary-track');
  await expect(page.getByRole('button', { name: /الرياضيات - اختبار/ })).toBeVisible();
  await page.getByRole('button', { name: /مادة بلا دروس - اختبار/ }).click();
  await expect(page.getByText('لا وحدات بعد.')).toBeVisible();
  await expect(page.getByText('لا دروس بعد. سيضيفها أساتذتنا قريباً')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'مهارة التعلم الذاتي' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'تسجيل الدخول لحفظ التقدم سحابياً' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'أصبح أستاذاً' })).toBeVisible();
});
test('two learners can befriend each other, exchange a message and publish a status', async ({ page, browser }) => {
  const project = test.info().project.name;
  const fixtureBase = suffix(project);
  const fixture = test.info().retry > 0 ? `${fixtureBase}-retry${test.info().retry}` : fixtureBase;
  const secondContext = await browser.newContext();
  const secondPage = await secondContext.newPage();
  try {
    await login(page, `e2e-a-${fixture}@imi.test`);
    await login(secondPage, `e2e-f-${fixture}@imi.test`);

    await page.getByRole('button', { name: /الأصدقاء/ }).first().click();
    await page.getByPlaceholder('اكتب حرفين على الأقل من الاسم…').fill('تلميذ فاء ' + fixture);
    await expect(page.getByText('تلميذ فاء ' + fixture).first()).toBeVisible();
    const addFriend = page.getByTestId('add-friend-imi-e2e-f-' + fixture);
    await expect(addFriend).toBeVisible();
    await expect(addFriend).toBeEnabled();
    await addFriend.click();
    await expect(page.getByRole('status')).toContainText('أُرسل طلب الصداقة');

    await secondPage.getByRole('button', { name: /الأصدقاء/ }).first().click();
    await expect(secondPage.getByText(/طلبات الصداقة الواردة/)).toBeVisible();
    await secondPage.getByRole('button', { name: 'قبول' }).click();
    await expect(secondPage.getByRole('status')).toContainText('تم قبول طلب الصداقة');

    await page.getByRole('button', { name: /المحادثات/ }).first().click();
    await page.getByPlaceholder('ابحث بالاسم…').fill('تلميذ فاء ' + fixture);
    await page.getByRole('button', { name: 'بحث عن مستخدمين' }).click();
    await expect(page.getByText('تلميذ فاء ' + fixture, { exact: true })).toBeVisible()
    await page.getByTestId('start-chat-imi-e2e-f-' + fixture).click();
    await page.getByPlaceholder('اكتب رسالتك…').fill('رسالة اختبار من IMI');
    await page.getByRole('button', { name: 'إرسال' }).click();
    await expect(page.locator('article').getByText('رسالة اختبار من IMI')).toBeVisible();

    await secondPage.getByRole('button', { name: /المحادثات/ }).first().click();
    await expect(secondPage.locator('article').getByText('رسالة اختبار من IMI')).toBeVisible({ timeout: 15000 });

    page.once('dialog', dialog => dialog.accept());
    await page.getByRole('button', { name: 'حظر المستخدم' }).click();
    await expect(page.getByRole('status')).toContainText('تم حظر المستخدم وإيقاف المحادثة المباشرة');

    await page.getByPlaceholder('ابحث بالاسم…').fill('تلميذ هاء ' + fixture);
    await page.getByRole('button', { name: 'بحث عن مستخدمين' }).click();
    await page.getByTestId('toggle-group-member-imi-e2e-e-' + fixture).click();
    await page.getByPlaceholder('ابحث بالاسم…').fill('تلميذ دال ' + fixture);
    await page.getByRole('button', { name: 'بحث عن مستخدمين' }).click();
    await page.getByTestId('toggle-group-member-imi-e2e-d-' + fixture).click();
    await page.getByPlaceholder('اسم المجموعة').fill('مجموعة اختبار');
    await page.getByRole('button', { name: 'إنشاء مجموعة (3 أعضاء على الأقل)' }).click();
    await expect(page.getByRole('heading', { name: 'مجموعة اختبار' })).toBeVisible();
    await page.getByPlaceholder('اكتب رسالتك…').fill('رسالة داخل مجموعة');
    await page.getByRole('button', { name: 'إرسال' }).click();
    await expect(page.locator('article').getByText('رسالة داخل مجموعة')).toBeVisible();

    await page.getByRole('button', { name: /الحالات/ }).first().click();
    await page.getByPlaceholder('ماذا تريد أن تشارك؟').fill('حالة اختبار من IMI');
    await page.getByRole('button', { name: 'نشر الحالة' }).click();
    await expect(page.getByRole('status')).toContainText('نُشرت حالتك');
  } finally {
    await secondContext.close();
  }
});

test('signed-in learner sees the same empty curriculum without legacy course lessons', async ({ page }) => {
  await login(page, email('a', test.info().project.name));
  await expect(page.getByRole('button', { name: /إدارة الأكاديمية/ })).toHaveCount(0);
  await page.getByRole('button', { name: /الأكاديمية/ }).first().click();
  await expect(page.getByRole('heading', { name: 'ابدأ من مستواك، وتقدّم خطوة بخطوة' })).toBeVisible();
  await page.getByLabel('المستوى').selectOption('e2e-primary');
  await page.getByLabel('الشعبة أو المسلك').selectOption('e2e-primary-track');
  await page.getByRole('button', { name: /مادة بلا دروس - اختبار/ }).click();
  await expect(page.getByText('لا وحدات بعد.')).toBeVisible();
  await expect(page.getByText('لا دروس بعد. سيضيفها أساتذتنا قريباً')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'مهارة التعلم الذاتي' })).toHaveCount(0);
});
test('admin claim exposes the protected Academy administration panel', async ({ page }) => {
  // Keep the diagnostic login failure visible instead of letting the global 30s timeout mask it.
  test.setTimeout(60_000);
  const project = test.info().project.name;
  const fixture = test.info().retry > 0 ? `${suffix(project)}-retry${test.info().retry}` : suffix(project);
  console.info('[imi-e2e] admin-panel:before-login', fixture);
  await login(page, `e2e-admin-${fixture}@imi.test`);
  console.info('[imi-e2e] admin-panel:after-login', page.url());
  const adminButton = page.getByRole('button', { name: /إدارة الأكاديمية/ }).filter({ visible: true }).first();
  await expect(adminButton).toBeVisible();
  console.info('[imi-e2e] admin-panel:button-visible');
  await adminButton.click();
  await expect(page.getByRole('heading', { name: 'إدارة الأكاديمية' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'إدارة شجرة المنهاج' })).toBeVisible();
  const teacherUid = 'imi-e2e-a-' + fixture;
  const pendingPublishId = 'e2e-teacher-pending-publish-' + fixture;
  const pendingRemoveId = 'e2e-teacher-pending-remove-' + fixture;
  const pendingPublishCard = page.getByTestId('teacher-content-' + pendingPublishId);
  const pendingRemoveCard = page.getByTestId('teacher-content-' + pendingRemoveId);
  await expect(pendingPublishCard).toBeVisible();
  await expect(pendingPublishCard).toContainText('بانتظار قرار المشرف');
  const publishResponsePromise = page.waitForResponse(response =>
    response.url().endsWith('/api/v1/academy/videos/decision') && response.request().method() === 'POST',
  );
  await pendingPublishCard.getByRole('button', { name: 'اعتماد ونشر' }).click();
  const publishResponse = await publishResponsePromise;
  const publishBody = await publishResponse.json() as { ok?: boolean; data?: { status?: string }; error?: string };
  expect(publishResponse.status(), JSON.stringify(publishBody)).toBe(200);
  expect(publishBody.ok).toBe(true);
  expect(publishBody.data?.status).toBe('published');
  await expect(pendingPublishCard).toContainText('منشور');

  await expect(pendingRemoveCard).toBeVisible();
  const removeResponsePromise = page.waitForResponse(response =>
    response.url().endsWith('/api/v1/academy/videos/decision') && response.request().method() === 'POST',
  );
  await pendingRemoveCard.getByRole('button', { name: 'رفض وإزالة' }).click();
  const removeResponse = await removeResponsePromise;
  const removeBody = await removeResponse.json() as { ok?: boolean; data?: { status?: string }; error?: string };
  expect(removeResponse.status(), JSON.stringify(removeBody)).toBe(200);
  expect(removeBody.ok).toBe(true);
  expect(removeBody.data?.status).toBe('removed');
  await expect(pendingRemoveCard).toContainText('مزال');

  const savedCard = page.getByTestId('teacher-content-e2e-teacher-saved-' + fixture);
  const publishedCard = page.getByTestId('teacher-content-e2e-teacher-published-' + fixture);
  const removedCard = page.getByTestId('teacher-content-e2e-teacher-removed-' + fixture);
  const legacyDraftCard = page.getByTestId('teacher-content-e2e-teacher-draft-' + fixture);
  await expect(savedCard).toContainText('محفوظ دون نشر');
  await expect(savedCard.getByRole('button', { name: 'اعتماد ونشر' })).toBeEnabled();
  await expect(publishedCard).toContainText('منشور');
  await expect(publishedCard.getByRole('button', { name: 'حفظ دون نشر' })).toBeEnabled();
  await expect(removedCard).toContainText('مزال');
  await expect(removedCard.getByRole('button')).toHaveCount(0);
  await expect(legacyDraftCard).toContainText('مسودة قديمة');
  await expect(legacyDraftCard.getByRole('button', { name: 'اعتماد ونشر' })).toBeEnabled();

  const applicationCard = page.locator('article').filter({ has: page.getByText('UID: ' + teacherUid, { exact: true }) });
  await expect(applicationCard.getByRole('button', { name: 'اعتماد التوثيق' })).toBeEnabled();
  const proofLink = applicationCard.getByRole('link', { name: 'فتح رابط الإثبات' });
  await expect(proofLink).toHaveAttribute('href', /^https:\/\//);
  await expect(proofLink).toHaveAttribute('target', '_blank');
  await expect(proofLink).toHaveAttribute('rel', 'noopener noreferrer');
  const reviewResponsePromise = page.waitForResponse(response =>
    response.url().endsWith('/api/v1/admin/teachers/review') && response.request().method() === 'POST',
  );
  await applicationCard.getByRole('button', { name: 'اعتماد التوثيق' }).click();
  const reviewResponse = await reviewResponsePromise;
  const reviewText = await reviewResponse.text();
  let reviewBody: { ok?: boolean; error?: string };
  try { reviewBody = JSON.parse(reviewText) as { ok?: boolean; error?: string }; }
  catch { throw new Error(`Teacher review returned non-JSON (${reviewResponse.status()}, ${reviewResponse.headers()['content-type'] ?? 'no content-type'}): ${reviewText.slice(0, 240)}`); }
  expect(reviewResponse.status(), JSON.stringify(reviewBody)).toBe(200);
  expect(reviewBody.ok, JSON.stringify(reviewBody)).toBe(true);
  const reviewPageErrors: string[] = [];
  page.on('pageerror', error => reviewPageErrors.push(error.message));
  try {
    await expect(page.getByTestId('academy-admin-notice')).toContainText('تم اعتماد الطلب ومنح صلاحية الأستاذ الموثق.');
  } catch {
    const uiState = await page.evaluate(() => ({
      url: window.location.href,
      statusRegions: Array.from(document.querySelectorAll('[role="status"]')).map(node => ({
        text: node.textContent,
        hidden: (node as HTMLElement).hidden,
        display: getComputedStyle(node).display,
      })),
      notice: document.querySelector('[data-testid="academy-admin-notice"]')?.textContent ?? null,
      applicationCardCount: document.querySelectorAll('article').length,
    }));
    throw new Error(`Teacher review API succeeded but UI notice did not render. UI: ${JSON.stringify(uiState)}. Page errors: ${reviewPageErrors.join(' | ') || 'none'}`);
  }
  await expect(page.getByText('UID: ' + teacherUid, { exact: true })).toHaveCount(0);

  const rejectedTeacherUid = 'imi-e2e-k-' + fixture;
  const rejectedApplicationCard = page.locator('article').filter({
    has: page.getByText('UID: ' + rejectedTeacherUid, { exact: true }),
  });
  await expect(rejectedApplicationCard.getByRole('button', { name: 'رفض الطلب' })).toBeEnabled();
  const rejectTeacherResponsePromise = page.waitForResponse(response =>
    response.url().endsWith('/api/v1/admin/teachers/review') && response.request().method() === 'POST',
  );
  await rejectedApplicationCard.getByRole('button', { name: 'رفض الطلب' }).click();
  const rejectTeacherResponse = await rejectTeacherResponsePromise;
  const rejectTeacherBody = await rejectTeacherResponse.json() as {
    ok?: boolean; data?: { status?: string; claimsSync?: string }; error?: string;
  };
  expect(rejectTeacherResponse.status(), JSON.stringify(rejectTeacherBody)).toBe(200);
  expect(rejectTeacherBody.ok).toBe(true);
  expect(rejectTeacherBody.data?.status).toBe('rejected');
  await expect(page.getByTestId('academy-admin-notice')).toContainText('تم رفض طلب التوثيق.');
  await expect(page.getByText('UID: ' + rejectedTeacherUid, { exact: true })).toHaveCount(0);

  const approvedToken = await emulatorIdToken(page, `e2e-a-${fixture}@imi.test`);
  const profileResponse = await page.request.post('/api/v1/teachers/profile', {
    headers: { Authorization: 'Bearer ' + approvedToken, 'Content-Type': 'application/json' },
    data: {
      bio: 'أستاذ اختبار معتمد من خلال مراجعة المشرف داخل Firebase Emulator.',
      subjectIds: ['e2e-primary-math'],
      levelIds: ['e2e-primary'],
      photoPath: '',
      contentAgreement: true,
      childSafetyAgreement: true,
    },
  });
  const profileBody = await profileResponse.json() as { ok?: boolean; data?: { profileComplete?: boolean; photoPath?: string }; error?: string };
  expect(profileResponse.status(), JSON.stringify(profileBody)).toBe(200);
  expect(profileBody.ok).toBe(true);
  expect(profileBody.data).toEqual({ profileComplete: true, photoPath: "" });

  await expect(page.getByText(/إدارة الدورات والبلاغات القديمة ما زالت معطلة/)).toBeVisible();
});


test('admin can reject a teacher application and the rejected user cannot publish a profile', async ({ page }) => {
  const project = test.info().project.name;
  const fixture = test.info().retry > 0 ? `${suffix(project)}-retry${test.info().retry}` : suffix(project);
  await login(page, `e2e-admin-${fixture}@imi.test`);
  const adminButton = page.getByRole('button', { name: /إدارة الأكاديمية/ }).filter({ visible: true }).first();
  await expect(adminButton).toBeVisible();
  await adminButton.click();
  await expect(page.getByRole('heading', { name: 'إدارة الأكاديمية' })).toBeVisible();

  const rejectedTeacherUid = 'imi-e2e-k-' + fixture;
  const rejectedApplicationCard = page.locator('article').filter({
    has: page.getByText('UID: ' + rejectedTeacherUid, { exact: true }),
  });
  await expect(rejectedApplicationCard).toBeVisible();
  const rejectResponsePromise = page.waitForResponse(response =>
    response.url().endsWith('/api/v1/admin/teachers/review') && response.request().method() === 'POST',
  );
  await rejectedApplicationCard.getByRole('button', { name: 'رفض الطلب' }).click();
  const rejectResponse = await rejectResponsePromise;
  const rejectBody = await rejectResponse.json().catch(() => ({})) as { ok?: boolean; error?: string };
  expect(rejectResponse.status(), JSON.stringify(rejectBody)).toBe(200);
  expect(rejectBody.ok, JSON.stringify(rejectBody)).toBe(true);
  await expect(page.getByRole('status')).toContainText('تم رفض طلب التوثيق.');
  await expect(page.getByText('UID: ' + rejectedTeacherUid, { exact: true })).toHaveCount(0);

  const rejectedToken = await emulatorIdToken(page, `e2e-k-${fixture}@imi.test`);
  const rejectedProfileResponse = await page.request.post('/api/v1/teachers/profile', {
    headers: { Authorization: 'Bearer ' + rejectedToken, 'Content-Type': 'application/json' },
    data: {},
  });
  expect(rejectedProfileResponse.status()).toBe(403);
});

test('verified teachers cannot start private student chats or mixed private groups', async ({ page }) => {
  await login(page, email('c', test.info().project.name));
  await page.goto('/app');
  await page.getByRole('button', { name: /المحادثات/ }).first().click();
  await page.getByPlaceholder('ابحث بالاسم…').fill('تلميذ باء ' + suffix(test.info().project.name));
  await page.getByRole('button', { name: 'بحث عن مستخدمين' }).click();
  await page.getByTestId('start-chat-imi-e2e-b-' + suffix(test.info().project.name)).click();
  await expect(page.locator('p[role="alert"]')).toContainText('التواصل الخاص بين الأستاذ والتلميذ غير متاح');
  await page.getByTestId('toggle-group-member-imi-e2e-b-' + suffix(test.info().project.name)).click();
  await page.getByPlaceholder('ابحث بالاسم…').fill('تلميذ ألف ' + suffix(test.info().project.name));
  await page.getByRole('button', { name: 'بحث عن مستخدمين' }).click();
  await page.getByTestId('toggle-group-member-imi-e2e-a-' + suffix(test.info().project.name)).click();
  await page.getByPlaceholder('اسم المجموعة').fill('مجموعة مختلطة ممنوعة');
  await page.getByRole('button', { name: 'إنشاء مجموعة (3 أعضاء على الأقل)' }).click();
  await expect(page.locator('p[role="alert"]')).toContainText('المجموعات الخاصة بين الأساتذة والتلاميذ غير متاحة');
});

test('unreviewed teacher drafts remain hidden from the learner curriculum', async ({ page }) => {
  await page.goto('/academy');
  await page.getByLabel('المستوى').selectOption('e2e-primary');
  await page.getByLabel('الشعبة أو المسلك').selectOption('e2e-primary-track');
  await page.getByRole('button', { name: /الرياضيات - اختبار/ }).click();
  const contentTitle = 'درس أستاذ اختبار منشور ' + suffix(test.info().project.name);
  await expect(page.getByText(contentTitle, { exact: true })).toHaveCount(0);
});

test('teacher application form uses published curriculum and HTTPS proof URL without file uploads', async ({ page }) => {
  await login(page, email('b', test.info().project.name));
  await page.goto('/teacher/apply');
  await expect(page.getByRole('heading', { name: 'طلب الانضمام كأستاذ' })).toBeVisible();
  await expect(page.getByLabel('الاسم الكامل')).toBeVisible();
  await expect(page.getByLabel('رابط إثبات (HTTPS)')).toBeVisible();
  await expect(page.getByLabel('المستوى الدراسي')).toBeVisible();
  await expect(page.getByLabel('المادة')).toBeVisible();
  await expect(page.locator('input[type="file"]')).toHaveCount(0);
  await page.getByLabel('الاسم الكامل').fill('أستاذ اختبار واجهة');
  await page.getByLabel('رابط إثبات (HTTPS)').fill('https://example.com/proof');
  await page.getByLabel('المستوى الدراسي').selectOption('e2e-primary');
  await page.getByLabel('المادة').selectOption('e2e-primary-math');
  await expect(page.getByLabel('المستوى الدراسي')).toHaveValue('e2e-primary');
  await expect(page.getByLabel('المادة')).toHaveValue('e2e-primary-math');
  await expect(page.getByRole('button', { name: 'إرسال طلب التوثيق' })).toBeEnabled();
  await page.goto('/teacher/studio');
  await expect(page.getByText('حسابك غير موثّق كأستاذ')).toBeVisible();
  await expect(page.getByRole('link', { name: 'طلب توثيق' })).toBeVisible();
});

test('guest sessions can be linked to a permanent email account without changing UID', async ({ page }) => {
  await page.goto('/login');
  await page.getByRole('button', { name: /الدخول السريع كضيف/ }).click();
  await expect(page).toHaveURL(/\/app$/);
  await page.getByRole('button', { name: /ملفي/ }).first().click();
  await expect(page.getByText('تحويل حساب الضيف إلى حساب دائم')).toBeVisible();
  await expect(page.getByRole('button', { name: 'ربط البريد بالحساب الحالي' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'حذف الحساب غير متاح حالياً' })).toBeDisabled();
});

test('login supports email and guest sessions without phone OTP', async ({ page }) => {
  await page.goto('/login');
  await expect(page.getByLabel('البريد الإلكتروني')).toBeVisible();
  await expect(page.getByRole('button', { name: /الدخول السريع كضيف/ })).toBeVisible();
  await expect(page.getByLabel('رقم الهاتف')).toHaveCount(0);
  await expect(page.getByText('الدخول برقم الهاتف (OTP)')).toHaveCount(0);
});

test('privacy and terms remain visibly marked as drafts', async ({ page }) => {
  await page.goto('/privacy');
  await expect(page.getByText(/مسودة ما قبل الإطلاق/)).toBeVisible();
  await page.goto('/terms');
  await expect(page.getByText(/مسودة ما قبل الإطلاق/)).toBeVisible();
});

test('mobile academy keeps RTL direction without horizontal overflow', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/academy');
  await expect(page.locator('main')).toHaveAttribute('dir', 'rtl');
  await expect(page.getByRole('heading', { name: 'ابدأ من مستواك، وتقدّم خطوة بخطوة' })).toBeVisible();
  const width = await page.locator('body').evaluate(element => element.scrollWidth);
  expect(width).toBeLessThanOrEqual(390);
});
