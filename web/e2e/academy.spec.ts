import { expect, test, type Page } from '@playwright/test';

const password = 'IMI-Emulator-Password-2026!';
const suffix = (project: string) => project.includes('mobile') ? 'mobile' : 'desktop';
const email = (role: 'a' | 'b' | 'c' | 'd' | 'e' | 'f' | 'admin', project: string) => `e2e-${role}-${suffix(project)}@imi.test`;

async function login(page: Page, address: string) {
  await page.goto('/login');
  await page.getByLabel('البريد الإلكتروني').fill(address);
  await page.getByLabel('كلمة المرور', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'تسجيل الدخول' }).click();
  try {
    await expect(page).toHaveURL(/\/app$/, { timeout: 15000 });
  } catch {
    const messages = await page.locator('[role="status"], [role="alert"]').allTextContents();
    throw new Error(`Login did not reach /app. Visible Firebase/auth messages: ${messages.join(' | ') || 'none'}`);
  }
}

test('public academy shows Cours | Live | Video tabs and v3 curriculum fixes', async ({ page }) => {
  const response = await page.goto('/academy');
  await expect(response).not.toBeNull();
  expect(response?.status()).toBe(200);
  await expect(page.getByTestId('academy-workspace')).toHaveAttribute('dir', 'rtl');
  await expect(page.getByTestId('academy-tab-cours')).toBeVisible();
  await expect(page.getByTestId('academy-tab-live')).toBeVisible();
  await expect(page.getByTestId('academy-tab-video')).toBeVisible();

  await page.getByTestId('cours-level-1BAC').click();
  await page.getByTestId('cours-track-1BAC-PRO').click();
  await page.getByTestId('cours-subject-FR').click();
  await expect(page.getByTestId('cours-section-lecons')).not.toContainText('(0)');
  await expect(page.getByTestId('cours-section-examens')).not.toContainText('(0)');

  await page.getByTestId('cours-level-2BAC').click();
  await page.getByTestId('cours-track-2BAC-PRO').click();
  await page.getByTestId('cours-subject-MATH').click();
  await expect(page.locator('[data-testid^="cours-lesson-card-"]')).not.toHaveCount(0);
  await expect(page.locator('[data-testid^="cours-lesson-card-"]')).not.toHaveCount(1);

  await page.getByTestId('cours-track-2BAC-LET').click();
  await page.getByTestId('cours-subject-MATH').click();
  await expect(page.getByTestId('cours-lesson-card-2BAC-MATH-12')).toHaveCount(0);
  await expect(page.getByTestId('cours-lesson-card-2BAC-MATH-13')).toHaveCount(0);
  await expect(page.getByTestId('cours-lesson-card-2BAC-MATH-14')).toHaveCount(0);

  await page.locator('[data-testid^="cours-lesson-card-"]').first().click();
  await expect(page.getByTestId('cours-lesson-reader')).toBeVisible();
  await expect(page.getByTestId('lesson-objectives')).toBeVisible();
  await expect(page.getByTestId('lesson-worked-examples')).toBeVisible();
  await expect(page.getByTestId('lesson-common-mistakes')).toBeVisible();
  await expect(page.getByTestId('lesson-summary')).toBeVisible();

  await page.getByTestId('cours-lesson-exercises-btn').click();
  const firstToggle = page.locator('[data-testid^="cours-exercise-toggle-"]').first();
  await expect(firstToggle).toBeVisible();
  await firstToggle.click();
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
    await expect(page.getByText('تلميذ فاء ' + fixture, { exact: true })).toBeVisible();
    await page.getByTestId('start-chat-imi-e2e-f-' + fixture).click();
    await page.getByPlaceholder('اكتب رسالتك…').fill('رسالة اختبار من IMI');
    await expect(page.getByRole('button', { name: 'إرسال' })).toBeDisabled();
    await page.getByRole('button', { name: 'مشاركة مفتاحي' }).click();

    await secondPage.getByRole('button', { name: /المحادثات/ }).first().click();
    await secondPage.getByRole('button', { name: /مستخدم imi-e2e-|تلميذ ألف/ }).first().click();
    await secondPage.getByRole('button', { name: 'مشاركة مفتاحي' }).click();

    await expect(page.getByRole('button', { name: 'إرسال' })).toBeEnabled({ timeout: 15000 });
    await page.getByRole('button', { name: 'إرسال' }).click();
    await expect(page.locator('article').getByText('رسالة اختبار من IMI')).toBeVisible({ timeout: 15000 });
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

test('signed-in learner opens the Academy v3 workspace with 3 tabs', async ({ page }) => {
  await login(page, email('a', test.info().project.name));
  await expect(page.getByRole('button', { name: /إدارة الأكاديمية/ })).toHaveCount(0);
  await page.getByRole('button', { name: /الأكاديمية/ }).first().click();
  await expect(page.getByTestId('academy-workspace')).toBeVisible();
  await expect(page.getByTestId('academy-tab-cours')).toBeVisible();
  await expect(page.getByTestId('academy-tab-live')).toBeVisible();
  await expect(page.getByTestId('academy-tab-video')).toBeVisible();
});
test('admin claim exposes the protected Academy administration panel', async ({ page }) => {
  const project = test.info().project.name;
  const fixture = test.info().retry > 0 ? `${suffix(project)}-retry${test.info().retry}` : suffix(project);
  await login(page, `e2e-admin-${fixture}@imi.test`);
  await expect(page.getByRole('button', { name: /إدارة الأكاديمية/ }).first()).toBeVisible();
  await page.getByRole('button', { name: /إدارة الأكاديمية/ }).first().click();
  await expect(page.getByRole('heading', { name: 'إدارة الأكاديمية' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'إدارة شجرة المنهاج' })).toBeVisible();
  const teacherUid = 'imi-e2e-a-' + fixture;
  const contentTitle = 'درس أستاذ اختبار منشور ' + fixture;
  await expect(page.getByText(contentTitle, { exact: true })).toBeVisible();
  const draftCard = page.locator('article').filter({ has: page.getByText(contentTitle, { exact: true }) });
  await expect(draftCard.getByRole('button', { name: 'اعتماد ونشر' })).toBeDisabled();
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
  const reviewBody = await reviewResponse.json().catch(() => ({})) as { ok?: boolean; error?: string };
  expect(reviewResponse.status(), JSON.stringify(reviewBody)).toBe(200);
  expect(reviewBody.ok, JSON.stringify(reviewBody)).toBe(true);
  await expect(page.getByRole('status')).toContainText('تم اعتماد الطلب ومنح صلاحية الأستاذ الموثق.');
  await expect(page.getByText('UID: ' + teacherUid, { exact: true })).toHaveCount(0);
  await expect(page.getByText(/إدارة محتوى الأساتذة والدورات والبلاغات ما زالت معطلة/)).toBeVisible();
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

test('public academy Live and Video tabs plus Service Worker offline reload work cleanly', async ({ page, context }) => {
  await page.goto('/academy');
  await expect(page.getByTestId('academy-cours-tab')).toBeVisible();
  await page.getByTestId('academy-tab-live').click();
  await expect(page.getByTestId('academy-tab-live')).toHaveAttribute('aria-pressed', 'true');
  await page.getByTestId('academy-tab-video').click();
  await expect(page.getByTestId('academy-tab-video')).toHaveAttribute('aria-pressed', 'true');
  await page.getByTestId('academy-tab-cours').click();

  await page.evaluate(async () => {
    if (!('serviceWorker' in navigator)) return;
    await navigator.serviceWorker.ready;
    const cache = await caches.open('imi-academy-v3');
    await Promise.allSettled([
      cache.add('/academy'),
      cache.add('/data/imi-academy-v1.json'),
    ]);
  });

  await context.setOffline(true);
  try {
    await page.reload({ waitUntil: 'domcontentloaded' });
    await expect(page.getByTestId('academy-cours-tab')).toBeVisible({ timeout: 15000 });
    await page.getByTestId('cours-level-1BAC').click();
    await page.locator('[data-testid^="cours-lesson-card-"]').first().click();
    await expect(page.getByTestId('cours-lesson-reader')).toBeVisible();
  } finally {
    await context.setOffline(false);
  }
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

test('login supports email and password only without guest or phone OTP', async ({ page }) => {
  await page.goto('/login');
  await expect(page.getByLabel('البريد الإلكتروني')).toBeVisible();
  await expect(page.getByLabel('كلمة المرور', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'تسجيل الدخول' })).toBeVisible();
  await expect(page.getByRole('button', { name: /الدخول السريع كضيف/ })).toHaveCount(0);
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
  await expect(page.getByTestId('academy-workspace')).toBeVisible();
  const width = await page.locator('body').evaluate(element => element.scrollWidth);
  expect(width).toBeLessThanOrEqual(390);
});
