import { chromium, expect, test, type Browser, type BrowserContext, type Page } from '@playwright/test';

const PASSWORD = 'IMI-Emulator-Password-2026!';

async function loginOnPage(page: Page, email: string) {
  await page.goto('/login');
  await page.getByLabel('البريد الإلكتروني').fill(email);
  await page.getByLabel('كلمة المرور', { exact: true }).fill(PASSWORD);
  await page.getByRole('button', { name: 'تسجيل الدخول' }).click();
  await expect(page).toHaveURL(/\/app$/, { timeout: 20_000 });
}

async function openAcademyLive(page: Page) {
  await page.goto('/academy');
  await expect(page.getByTestId('academy-tab-live')).toBeVisible({ timeout: 15_000 });
  await page.getByTestId('academy-tab-live').click();
  await expect(page.getByTestId('academy-live-tab')).toBeVisible();
}

async function createMediaInstrumentedContext(browser: Browser): Promise<BrowserContext> {
  const ctx = await browser.newContext({
    baseURL: 'http://127.0.0.1:3000',
    permissions: ['camera', 'microphone'],
  });
  await ctx.addInitScript(() => {
    const OrigPC = window.RTCPeerConnection;
    const list: RTCPeerConnection[] = [];
    (window as unknown as { __imiPeerConnections: RTCPeerConnection[] }).__imiPeerConnections = list;
    const WrappedPC = function (this: RTCPeerConnection, config?: RTCConfiguration) {
      const pc = new OrigPC(config);
      list.push(pc);
      return pc;
    } as unknown as typeof RTCPeerConnection;
    WrappedPC.prototype = OrigPC.prototype;
    Object.setPrototypeOf(WrappedPC, OrigPC);
    window.RTCPeerConnection = WrappedPC;
  });
  return ctx;
}

async function waitForReceivingVideoAndStats(page: Page, timeoutMs = 25_000) {
  await expect
    .poll(
      async () =>
        page.evaluate(async () => {
          const v = document.querySelector('[data-testid="live-remote-video"]') as HTMLVideoElement | null;
          const pcs = ((window as unknown as { __imiPeerConnections?: RTCPeerConnection[] }).__imiPeerConnections || []);
          let inboundVideoBytes = 0;
          let inboundVideoFrames = 0;
          let connectedCount = 0;
          const states: string[] = [];
          for (const pc of pcs) {
            states.push(`${pc.connectionState}/${pc.iceConnectionState}/${pc.signalingState}`);
            if (pc.connectionState === 'connected' || pc.iceConnectionState === 'connected' || pc.iceConnectionState === 'completed') {
              connectedCount += 1;
            }
            const stats = await pc.getStats().catch(() => null);
            if (!stats) continue;
            stats.forEach(report => {
              if (report.type === 'inbound-rtp' && (report.kind === 'video' || report.mediaType === 'video')) {
                inboundVideoBytes += Number(report.bytesReceived || 0);
                inboundVideoFrames += Number(report.framesDecoded || 0);
              }
            });
          }
          return {
            hasVideoEl: Boolean(v),
            videoWidth: v?.videoWidth ?? 0,
            videoHeight: v?.videoHeight ?? 0,
            pcCount: pcs.length,
            states,
            connectedCount,
            inboundVideoBytes,
            inboundVideoFrames,
            ready: (v?.videoWidth ?? 0) > 0 && inboundVideoBytes > 0 && inboundVideoFrames > 0,
          };
        }),
      { timeout: timeoutMs, intervals: [500] },
    )
    .toMatchObject({
      ready: true,
    });
}

async function getIdbChunkCount(page: Page, sessionId: string): Promise<number> {
  return page.evaluate(
    sid =>
      new Promise<number>(resolve => {
        const req = indexedDB.open('imi_academy_temp_replays', 1);
        req.onupgradeneeded = () => resolve(0);
        req.onerror = () => resolve(0);
        req.onsuccess = () => {
          const db = req.result;
          if (!db.objectStoreNames.contains('chunks')) {
            db.close();
            resolve(0);
            return;
          }
          const tx = db.transaction('chunks', 'readonly');
          const idx = tx.objectStore('chunks').index('sessionId');
          const countReq = idx.count(sid);
          countReq.onsuccess = () => {
            db.close();
            resolve(Number(countReq.result || 0));
          };
          countReq.onerror = () => {
            db.close();
            resolve(0);
          };
        };
      }),
    sessionId,
  );
}

test('WebRTC P2P multi-viewer (1, 2, 3, 6 concurrent viewers + 7th cap + disconnect/rejoin + local recording Save/Decline)', async () => {
  test.skip(test.info().project.name.includes('mobile'), 'Multi-viewer 8-context WebRTC P2P mesh runs once on chromium-desktop');
  test.setTimeout(360_000);

  const browser = await chromium.launch({
    headless: true,
    args: [
      '--allow-loopback-in-peer-connection',
      '--disable-features=WebRtcHideLocalIpsWithMdns',
      '--use-fake-ui-for-media-stream',
      '--use-fake-device-for-media-stream',
      '--autoplay-policy=no-user-gesture-required',
    ],
  });

  const contexts: BrowserContext[] = [];
  try {
    const teacherCtx = await createMediaInstrumentedContext(browser);
    contexts.push(teacherCtx);
    const teacherPage = await teacherCtx.newPage();

    // 1. Verified teacher signs in and creates page on first use only
    await loginOnPage(teacherPage, 'e2e-c-desktop@imi.test');
    await openAcademyLive(teacherPage);
    await teacherPage.getByTestId('academy-live-plus-btn').click();

    const createNameInput = teacherPage.getByTestId('teacher-page-name-input');
    if (await createNameInput.isVisible({ timeout: 2_000 }).catch(() => false)) {
      await createNameInput.fill('Professeur P2P Physique');
      await teacherPage.getByTestId('teacher-page-save-btn').click();
    }

    await expect(teacherPage.getByTestId('live-title-input')).toBeVisible({ timeout: 10_000 });
    const sessionTitle1 = `WebRTC P2P Mesh Test ${Date.now()}`;
    await teacherPage.getByTestId('live-title-input').fill(sessionTitle1);
    await teacherPage.getByTestId('live-duration-preset-15').click();
    await teacherPage.getByTestId('live-start-submit-btn').click();

    await expect(teacherPage.getByTestId('academy-live-broadcaster-panel')).toBeVisible({ timeout: 20_000 });
    await expect(teacherPage.getByTestId('live-recording-meter')).toBeVisible({ timeout: 10_000 });

    const liveCardSelector = teacherPage.locator('[data-testid^="live-card-"]').filter({ hasText: sessionTitle1 });
    await expect(liveCardSelector).toBeVisible({ timeout: 15_000 });
    const cardTestId = await liveCardSelector.getAttribute('data-testid');
    const sessionId1 = (cardTestId || '').replace('live-card-', '');
    expect(sessionId1.length).toBeGreaterThan(3);

    // 2. Connect 6 concurrent viewers (verify 1, 2, 3, and 6 active P2P connections + real video frames)
    const viewerEmails = [
      'e2e-a-desktop@imi.test',
      'e2e-b-desktop@imi.test',
      'e2e-d-desktop@imi.test',
      'e2e-e-desktop@imi.test',
      'e2e-f-desktop@imi.test',
      'e2e-g-desktop@imi.test',
    ];
    const viewerPages: Page[] = [];

    for (let i = 0; i < viewerEmails.length; i += 1) {
      const vCtx = await createMediaInstrumentedContext(browser);
      contexts.push(vCtx);
      const vPage = await vCtx.newPage();
      await loginOnPage(vPage, viewerEmails[i]);
      await openAcademyLive(vPage);
      await vPage.getByTestId(`live-watch-btn-${sessionId1}`).click();
      await expect(vPage.getByTestId('live-watch-modal')).toBeVisible();
      await waitForReceivingVideoAndStats(vPage);
      viewerPages.push(vPage);

      const expectedPeers = i + 1;
      if (expectedPeers === 1 || expectedPeers === 2 || expectedPeers === 3 || expectedPeers === 6) {
        await expect(teacherPage.getByTestId('live-connected-peers')).toContainText(`${expectedPeers} / 6`, {
          timeout: 15_000,
        });
      }
    }

    // 3. Enforce 6-viewer cap: 7th viewer connects to page but broadcaster refuses >6 P2P peers
    const capCtx = await createMediaInstrumentedContext(browser);
    contexts.push(capCtx);
    const seventhPage = await capCtx.newPage();
    await loginOnPage(seventhPage, 'e2e-h-desktop@imi.test');
    await openAcademyLive(seventhPage);
    await seventhPage.getByTestId(`live-watch-btn-${sessionId1}`).click();
    await expect(seventhPage.getByTestId('live-watch-modal')).toBeVisible();
    await seventhPage.waitForTimeout(2_500);
    await expect(teacherPage.getByTestId('live-connected-peers')).toContainText('6 / 6');
    const seventhVideoWidth = await seventhPage.evaluate(() => {
      const v = document.querySelector('[data-testid="live-remote-video"]') as HTMLVideoElement | null;
      return v?.videoWidth ?? 0;
    });
    expect(seventhVideoWidth).toBe(0);
    await seventhPage.getByTestId('live-watch-close-btn').click();

    // 4. Viewer disconnect & rejoin: Viewer 1 leaves -> drops to 5/6 -> rejoins -> back to 6/6 with real frames
    await viewerPages[0].getByTestId('live-watch-close-btn').click();
    await expect(teacherPage.getByTestId('live-connected-peers')).toContainText('5 / 6', { timeout: 15_000 });
    await viewerPages[0].getByTestId(`live-watch-btn-${sessionId1}`).click();
    await waitForReceivingVideoAndStats(viewerPages[0]);
    await expect(teacherPage.getByTestId('live-connected-peers')).toContainText('6 / 6', { timeout: 15_000 });

    // Close viewer watch modals cleanly before ending
    for (const vp of viewerPages) {
      await vp.getByTestId('live-watch-close-btn').click().catch(() => undefined);
    }

    // 5. Verify temporary local recording stored real chunks in IndexedDB while live, then Decline clears IndexedDB
    await expect
      .poll(() => getIdbChunkCount(teacherPage, sessionId1), { timeout: 10_000, intervals: [500] })
      .toBeGreaterThan(0);

    await teacherPage.getByTestId('live-end-btn').click();
    await expect(teacherPage.getByTestId('local-replay-consent-modal')).toBeVisible({ timeout: 15_000 });
    await teacherPage.getByTestId('live-consent-decline-btn').click();
    await expect(teacherPage.getByTestId('local-replay-consent-modal')).toHaveCount(0);

    await expect
      .poll(() => getIdbChunkCount(teacherPage, sessionId1), { timeout: 10_000, intervals: [400] })
      .toBe(0);

    await teacherPage.getByTestId('academy-tab-video').click();
    await expect(teacherPage.getByText(sessionTitle1)).toHaveCount(0);

    // 6. Second live: Save & Publish flow updates Vidéo tab & Teacher Page + cleans IndexedDB
    await teacherPage.getByTestId('academy-tab-live').click();
    await teacherPage.getByTestId('academy-live-plus-btn').click();
    const sessionTitle2 = `WebRTC Published Replay ${Date.now()}`;
    await teacherPage.getByTestId('live-title-input').fill(sessionTitle2);
    await teacherPage.getByTestId('live-duration-preset-30').click();
    await teacherPage.getByTestId('live-start-submit-btn').click();
    await expect(teacherPage.getByTestId('academy-live-broadcaster-panel')).toBeVisible({ timeout: 20_000 });

    const card2 = teacherPage.locator('[data-testid^="live-card-"]').filter({ hasText: sessionTitle2 });
    await expect(card2).toBeVisible({ timeout: 15_000 });
    const sessionId2 = ((await card2.getAttribute('data-testid')) || '').replace('live-card-', '');
    await teacherPage.route('https://api.cloudinary.com/**', async route => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          secure_url: `https://res.cloudinary.com/demo-imi/video/upload/v1/imi_academy_replays/imi-e2e-c-desktop/replay_${sessionId2}.webm`,
          duration: 3,
        }),
      });
    });
    await expect
      .poll(() => getIdbChunkCount(teacherPage, sessionId2), { timeout: 10_000, intervals: [500] })
      .toBeGreaterThan(0);

    await teacherPage.getByTestId('live-end-btn').click();
    await expect(teacherPage.getByTestId('local-replay-consent-modal')).toBeVisible({ timeout: 15_000 });
    await teacherPage.getByTestId('live-consent-approve-btn').click();
    await expect(teacherPage.getByTestId('local-replay-consent-modal')).toHaveCount(0, { timeout: 20_000 });

    await expect
      .poll(() => getIdbChunkCount(teacherPage, sessionId2), { timeout: 10_000, intervals: [400] })
      .toBe(0);

    await teacherPage.getByTestId('academy-tab-video').click();
    await expect(teacherPage.getByText(sessionTitle2)).toBeVisible({ timeout: 15_000 });
  } finally {
    await Promise.all(contexts.map(c => c.close().catch(() => undefined)));
    await browser.close().catch(() => undefined);
  }
});
