import { expect, test, type Page } from '@playwright/test';

// These peers run only on loopback with generated media and the isolated demo project.
const origin = 'http://127.0.0.1:3000';
const docs = 'http://127.0.0.1:8080/v1/projects/demo-imi-playwright/databases/(default)/documents';
test.use({
  launchOptions: { args: [
    '--allow-loopback-in-peer-connection', '--disable-features=WebRtcHideLocalIpsWithMdns',
    '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream',
    '--autoplay-policy=no-user-gesture-required',
  ] },
});

async function signIn(role: string, variant: string): Promise<string> {
  const response = await fetch('http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=fake-api-key', {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({
      email: `e2e-${role}-${variant}@imi.test`, password: 'IMI-Emulator-Password-2026!', returnSecureToken: true,
    }),
  });
  expect(response.ok).toBeTruthy();
  return (await response.json()).idToken;
}

async function request(url: string, token: string, body?: object, method = body ? 'POST' : 'GET') {
  const response = await fetch(url, {
    method,
    headers: { origin, 'content-type': 'application/json', authorization: 'Bearer ' + token },
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await response.json();
  if (!response.ok) throw Error(`Call request failed (${response.status}): ${data.error?.message ?? data.error}`);
  return data;
}

type PeerWindow = Window & { peer: RTCPeerConnection; ice: RTCIceCandidateInit[] };
async function prepare(page: Page, video: boolean) {
  await page.goto(origin + '/login');
  await page.evaluate(async useCamera => {
    const w = window as unknown as PeerWindow;
    w.peer = new RTCPeerConnection({ iceServers: [] });
    w.ice = [];
    w.peer.onicecandidate = event => { if (event.candidate) w.ice.push(event.candidate.toJSON()); };
    w.peer.ontrack = event => {
      const player = document.createElement('video');
      player.autoplay = true;
      player.srcObject = event.streams[0];
      document.body.appendChild(player);
    };
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true, video: useCamera });
    for (const track of stream.getTracks()) w.peer.addTrack(track, stream);
  }, video);
}

async function exchange(call: string, from: Page, to: Page, sender: string, recipient: string, type: 'offer' | 'answer') {
  const sdp = await from.evaluate(async () => {
    const { peer } = window as unknown as PeerWindow;
    await peer.setLocalDescription();
    return peer.localDescription!.sdp;
  });
  const fields = {
    [type]: { mapValue: { fields: { type: { stringValue: type }, sdp: { stringValue: sdp } } } },
    ...(type === 'answer' ? { answerRevision: { integerValue: '0' } } : {}),
  };
  const mask = Object.keys(fields).map(k => 'updateMask.fieldPaths=' + k).join('&');
  await request(call + '?' + mask, sender, { fields }, 'PATCH');
  const doc = await request(call, recipient);
  const remote = doc.fields[type].mapValue.fields.sdp.stringValue;
  await to.evaluate(description => (window as unknown as PeerWindow).peer.setRemoteDescription(description),
    { type, sdp: remote });
}

async function candidates(path: string, from: Page, to: Page, sender: string, recipient: string) {
  await from.waitForFunction(() => (window as unknown as PeerWindow).peer.iceGatheringState === 'complete');
  const items = await from.evaluate(() => (window as unknown as PeerWindow).ice);
  expect(items.length).toBeGreaterThan(0);
  for (const item of items) {
    const saved = await request(path, sender, { fields: {
      candidate: { stringValue: item.candidate }, sdpMid: { stringValue: item.sdpMid },
      sdpMLineIndex: { integerValue: item.sdpMLineIndex },
    } });
    const { fields } = await request(path + '/' + saved.name.split('/').pop(), recipient);
    await to.evaluate(candidate => (window as unknown as PeerWindow).peer.addIceCandidate(candidate), {
      candidate: fields.candidate.stringValue, sdpMid: fields.sdpMid.stringValue,
      sdpMLineIndex: Number(fields.sdpMLineIndex.integerValue),
    });
  }
}

for (const kind of ['audio', 'video']) {
  test('calls API and Firestore exchange two-way ' + kind + ' and end the call', async ({ browser }, info) => {
    test.setTimeout(60_000);
    const suffix = (info.project.name.includes('mobile') ? 'mobile' : 'desktop') + (info.retry ? '-retry1' : '');
    const [a, b] = await Promise.all([signIn('g', suffix), signIn('i', suffix)]);
    const permissions = ['microphone', 'camera'];
    const caller = await browser.newPage({ permissions });
    const callee = await browser.newPage({ permissions });
    try {
      await Promise.all([prepare(caller, kind === 'video'), prepare(callee, kind === 'video')]);
      const { data } = await request(origin + '/api/v1/calls/create', a, { kind, calleeUid: 'imi-e2e-i-' + suffix });
      const { callId } = data;
      const call = docs + '/calls/' + callId;
      const respond = origin + '/api/v1/calls/respond';
      expect((await request(call, b)).fields.status.stringValue).toBe('ringing');
      await exchange(call, caller, callee, a, b, 'offer');
      await request(respond, b, { callId, decision: 'accepted' });
      await exchange(call, callee, caller, b, a, 'answer');
      await candidates(call + '/callerCandidates', caller, callee, a, b);
      await candidates(call + '/calleeCandidates', callee, caller, b, a);
      for (const page of [caller, callee]) {
        await expect.poll(() => page.evaluate(async () => {
          const stats = await (window as unknown as PeerWindow).peer.getStats();
          const received = new Set<string>();
          stats.forEach(r => {
            if (r.type === 'inbound-rtp' && r.bytesReceived > 0 && (r.kind === 'audio' || r.framesDecoded > 0)) {
              received.add(r.kind);
            }
          });
          return Array.from(received).sort();
        }), { timeout: 10_000 }).toEqual(kind === 'video' ? ['audio', 'video'] : ['audio']);
      }
      await request(respond, a, { callId, decision: 'ended' });
      expect((await request(call, b)).fields.status.stringValue).toBe('ended');
    } finally {
      await Promise.all([caller.close(), callee.close()]);
    }
  });
}
