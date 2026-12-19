import { expect, test, type Page } from '@playwright/test';

const password = 'IMI-Emulator-Password-2026!';
const suffix = (project: string) => project.includes('mobile') ? 'mobile' : 'desktop';
const email = (role: 'a' | 'b' | 'c' | 'd' | 'e' | 'f' | 'admin', project: string) => `e2e-${role}-${suffix(project)}@imi.test`;

async function login(page: Page, address: string) {
  await page.goto('/login');
  await page.getByLabel('البريد الإلكتروني').fill(address);
  await page.getByLabel('كلمة المرور').fill(password);
  await page.getByRole('button', { name: 'تسجيل الدخول' }).click();
  try {
    await expect(page).toHaveURL(/\/app$/, { timeout: 15000 });
  } catch {
    const messages = await page.locator('[role="status"], [role="alert"]').allTextContents();
    throw new Error(`Login did not reach /app. Visible Firebase/auth messages: ${messages.join(' | ') || 'none'}`);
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
  test.setTimeout(90000);
  const fixtureBase = suffix(project);
  const fixture = test.info().retry > 0 ? `${fixtureBase}-retry${test.info().retry}` : fixtureBase;
  const secondContext = await browser.newContext();
  const secondPage = await secondContext.newPage();
  for (const peer of [page, secondPage]) {
    await peer.addInitScript(() => {
      const Original = window.RTCPeerConnection;
      window.RTCPeerConnection = class extends Original {
        constructor(config?: RTCConfiguration) {
          super(config);
          Object.assign(window, { activeTestPeer: this });
        }
      };
    });
  }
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

    const searchMessages=secondPage.getByRole('searchbox',{name:'بحث في الرسائل المحمّلة'});
    await searchMessages.fill('رِسَالَة');
    await expect(secondPage.getByText('1 نتيجة',{exact:true})).toBeVisible();
    await searchMessages.fill('عبارة لا توجد في هذه المحادثة');
    await expect(secondPage.getByText('0 نتيجة',{exact:true})).toBeVisible();
    await secondPage.getByRole('button',{name:'مسح البحث'}).click();
    await expect(secondPage.locator('article').getByText('رسالة اختبار من IMI')).toBeVisible();

    await test.step('offline draft waits for explicit send and reaches the peer once', async () => {
      const input = page.getByPlaceholder('اكتب رسالتك…');
      const send = page.getByRole('button', { name: 'إرسال', exact: true });
      const text = 'أكملت الكتابة بعد انقطاع الاتصال';
      const received = secondPage.locator('article').getByText(text, {exact:true});
      await expect(input).toHaveValue('');
      await page.context().setOffline(true);
      try {
        await expect(page.getByText(/انقطع الاتصال. يمكنك متابعة الكتابة/)).toBeVisible();
        await input.fill(text);
        await expect(send).toBeDisabled();
        await input.press('Enter');
        await expect(page.locator('article').getByText(text)).toHaveCount(0);
      } finally {
        await page.context().setOffline(false);
      }
      await expect(send).toBeEnabled();
      await expect(input).toHaveValue(text);
      await expect(received).toHaveCount(0);
      await send.click();
      await expect(input).toHaveValue('', {timeout:15000});
      await expect(received).toHaveCount(1, {timeout:15000});
      await expect(page.locator('article').filter({hasText:text}).locator('time')).toHaveText(/تم الإرسال|تم التسليم|تمت القراءة/);
    });

    await test.step('send a photo and a video and decode both on the recipient device', async () => {
      for(const file of ['frame.png','sample.webm']){
        await page.getByLabel('صورة أو فيديو').setInputFiles('e2e/media/'+file);
        const result=page.waitForResponse(r=>r.url().includes('/api/v1/media?chat=')&&r.request().method()==='POST');
        await page.getByRole('button',{name:'إرسال المرفق'}).click();
        const response=await result;
        expect(response.status()).toBe(200);
        const media=secondPage.locator(file.endsWith('png')?'article img':'article video').last();
        await media.scrollIntoViewIfNeeded();
        if(file.endsWith('png'))await expect.poll(()=>media.evaluate(e=>(e as HTMLImageElement).naturalWidth)).toBe(96);
        else {
          await expect(media).toHaveAttribute('src',/^blob:/);
          await media.evaluate(e=>(e as HTMLVideoElement).play());
          await expect.poll(()=>media.evaluate(e=>(e as HTMLVideoElement).videoWidth)).toBe(96);
        }
      }
    });

    for(const kind of ['مكالمة صوتية','مكالمة فيديو']){
      await page.getByRole('button',{name:kind,exact:true}).click();
      await secondPage.getByRole('button',{name:'قبول المكالمة'}).click({timeout:10000});
      await expect(page.getByText('المكالمة متصلة')).toBeVisible({timeout:12000});
      for (const peer of [page, secondPage]) {
        await expect.poll(() => peer.evaluate(async needsVideo => {
          const pc = (window as Window & { activeTestPeer?: RTCPeerConnection }).activeTestPeer;
          if (!pc || pc.connectionState !== 'connected') return false;
          let audio = false, video = false;
          (await pc.getStats()).forEach(stat => {
            if (stat.type !== 'inbound-rtp' || !(stat.bytesReceived > 0)) return;
            if (stat.kind === 'audio' && stat.totalSamplesReceived > 0) audio = true;
            if (stat.kind === 'video' && stat.framesDecoded > 0) video = true;
          });
          return audio && (!needsVideo || video);
        }, kind === 'مكالمة فيديو'), { timeout: 12000 }).toBe(true);
      }
      await page.getByRole('button',{name:'كتم الميكروفون'}).click();
      await expect(page.getByRole('button',{name:'تشغيل الميكروفون'})).toBeVisible();
      await page.getByRole('button',{name:'إنهاء المكالمة'}).click();
      await expect(secondPage.getByRole('dialog')).toHaveCount(0);
    }
    page.once('dialog', dialog => dialog.accept());
    await page.getByRole('button', { name: 'حظر المستخدم' }).click();
    await expect(page.getByRole('status').filter({ hasText: 'تم حظر المستخدم' })).toContainText('تم حظر المستخدم وإيقاف المحادثة المباشرة');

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
    await expect(page.getByRole('status').filter({ hasText: 'نُشرت حالتك' })).toContainText('نُشرت حالتك');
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
  await expect(draftCard.getByRole('button', { name: 'اعتماد ونشر' })).toBeEnabled();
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

test('creates an email account, restores the session and signs out without a verification gate', async ({ page }) => {
  const address = `new-${Date.now()}-${suffix(test.info().project.name)}@imi.test`;
  await page.goto('/login');
  await page.getByRole('button', { name: /ليس لديك حساب/ }).click();
  await page.getByLabel('البريد الإلكتروني').fill(address);
  await page.getByLabel('كلمة المرور').fill(password);
  await page.getByRole('button', { name: 'إنشاء الحساب', exact: true }).click();
  await expect(page).toHaveURL(/\/app$/);
  await expect(page.getByRole('button', { name: 'خروج' })).toBeVisible();
  await page.reload();
  await page.getByRole('button', { name: 'خروج' }).click();
  await expect(page).toHaveURL(/\/login$/);
  await login(page, address);
  await expect(page.getByRole('button', { name: 'خروج' })).toBeVisible();
});

test('email-only login has no Google, guest or phone options', async ({ page }) => {
  await page.goto('/login');
  await expect(page.getByLabel('البريد الإلكتروني')).toBeVisible();
  await expect(page.getByRole('button', { name: /ضيف|Google/ })).toHaveCount(0);
  await expect(page.getByLabel('رقم الهاتف')).toHaveCount(0);
  await page.getByRole('button', { name: 'نسيت كلمة المرور؟' }).click();
  await expect(page.getByRole('status')).toContainText('أدخل بريدك الإلكتروني');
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

test('local reel upload, moderation, playback, like and comment',async({page,browser})=>{
  test.setTimeout(60000);
  const project=test.info().project.name;
  const title='اختبار مقطع محلي '+suffix(project);
  const admin=await browser.newPage(),viewer=await browser.newPage();
  const open=async(p:Page,role:'b'|'f'|'admin')=>{
    await login(p,email(role,project));
    await p.getByRole('button',{name:/Reels/}).first().click();
  };
  try{
    await open(page,'b');
    await page.locator('input[type=file]').first().setInputFiles('e2e/media/sample.webm');
    await page.getByPlaceholder('اكتب وصفاً مختصراً لمقطعك…').fill(title);
    const uploaded=page.waitForResponse(r=>r.url().includes('/api/v1/media?kind=reel'));
    await page.getByRole('button',{name:'رفع ونشر الفيديو'}).click();
    const response=await uploaded;
    expect(response.status()).toBe(200);
    await expect(page.locator('article').filter({hasText:title})).toContainText('قيد المراجعة');
    await open(viewer,'f');
    await expect(viewer.getByText(title)).toHaveCount(0);
    await open(admin,'admin');
    await admin.getByRole('button',{name:/تحت المراجعة/}).click();
    const pending=admin.locator('article').filter({hasText:title});
    await pending.scrollIntoViewIfNeeded();
    await expect(pending.locator('video')).toHaveAttribute('src',/^blob:/);
    await pending.getByRole('button',{name:'اعتماد ونشر'}).click();
    const card=viewer.locator('article').filter({hasText:title});
    await card.scrollIntoViewIfNeeded();
    const video=card.locator('video');
    await expect(video).toHaveAttribute('src',/^blob:/);
    await video.evaluate((e:HTMLVideoElement)=>{e.muted=true;return e.play();});
    await expect.poll(()=>video.evaluate((e:HTMLVideoElement)=>e.videoWidth)).toBe(96);
    await card.getByRole('button',{name:/إعجاب/}).click();
    await expect(card.getByRole('button',{name:/إعجاب/})).toContainText('♥');
    await card.getByRole('button',{name:/تعليقات/}).click();
    await viewer.getByPlaceholder('أضف تعليقاً…').fill('أعجبني هذا المقطع');
    await viewer.getByRole('button',{name:'إرسال',exact:true}).click();
    await expect(viewer.getByText('أعجبني هذا المقطع',{exact:true})).toBeVisible();
  }finally{await admin.close();await viewer.close();}
});
