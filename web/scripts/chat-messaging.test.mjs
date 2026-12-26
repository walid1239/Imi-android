import assert from 'node:assert/strict';
import test from 'node:test';
import {
  buildKeyAnnouncementMessageId,
  classifyMessagingError,
  computeMessageDeliveryState,
  createClientMessageId,
  createDoubleTapGuard,
  isPresenceActive,
  maxDeliveryStatus,
  mergeAndOrderMessages,
  sanitizeClientMessageId,
  sanitizeReplyPayload,
  shouldAdvanceCursor,
  shouldEmitTyping,
  validateOutboundText
} from '../src/lib/messaging/chat-engine-core.mjs';

test('Phase 3.1 clientMessageId generation, sanitization, and key announcement determinism', () => {
  const id1 = createClientMessageId('web');
  const id2 = createClientMessageId('web');
  assert.ok(id1.startsWith('web_'));
  assert.notEqual(id1, id2);
  assert.equal(sanitizeClientMessageId('  bad/id:123  ', 'web'), 'bad_id_123');
  assert.equal(
    buildKeyAnnouncementMessageId('alice_uid_123', 'direct_abc'),
    'e2ee_key_alice_uid_123_direct_abc'
  );
});

test('Phase 3.1 message validation enforces non-empty, 1000-char text, and 640-byte E2EE limit', () => {
  assert.equal(validateOutboundText('   ').ok, false);
  assert.equal(validateOutboundText('a'.repeat(1001)).ok, false);
  assert.equal(validateOutboundText('مرحبا', false).ok, true);
  assert.equal(validateOutboundText('م'.repeat(350), true).ok, false); // >640 UTF-8 bytes
  assert.equal(validateOutboundText('hello world', true).ok, true);

  const sanitizedReply = sanitizeReplyPayload({
    replyToId: ' msg_1 ',
    replyToText: 'x'.repeat(600),
    replyToSender: 'y'.repeat(100),
  });
  assert.equal(sanitizedReply.replyToId, 'msg_1');
  assert.equal(sanitizedReply.replyToText?.length, 500);
  assert.equal(sanitizedReply.replyToSender?.length, 80);
});

test('Phase 3.1 causal merge deduplicates pending vs committed server messages without jumping', () => {
  const pending = [{
    id: 'web_abc123',
    clientMessageId: 'web_abc123',
    senderUid: 'alice',
    type: 'text',
    text: 'أهلا بك',
    createdAt: null,
    clientCreatedAtMillis: 2_000,
    status: 'sending'
  }];
  const serverCommitted = [{
    id: 'web_abc123',
    clientMessageId: 'web_abc123',
    senderUid: 'alice',
    type: 'text',
    text: 'أهلا بك',
    createdAt: 2_500,
    clientCreatedAtMillis: 2_000,
    status: 'sent'
  }, {
    id: 'srv_1',
    senderUid: 'bob',
    type: 'text',
    text: 'أهلا أليس',
    createdAt: 1_500,
    status: 'sent'
  }];

  const merged = mergeAndOrderMessages(pending, serverCommitted, pending, 5_000);
  assert.equal(merged.length, 2);
  assert.equal(merged[0].id, 'srv_1');
  assert.equal(merged[1].id, 'web_abc123');
  assert.equal(merged[1].status, 'sent');
});

test('Phase 3.1 monotonic status, receipts cursor, typing throttle, presence TTL, and double-tap guard', () => {
  assert.equal(maxDeliveryStatus('read', 'delivered'), 'read');
  assert.equal(maxDeliveryStatus('sent', 'failed'), 'sent');
  assert.equal(maxDeliveryStatus('failed', 'sending'), 'sending');

  assert.equal(shouldAdvanceCursor('m1', 'm1'), false);
  assert.equal(shouldAdvanceCursor('m1', 'm2'), true);

  assert.equal(shouldEmitTyping(5000, 3000, 'hi', 3500), false);
  assert.equal(shouldEmitTyping(7000, 3000, 'hi', 3500), true);
  assert.equal(shouldEmitTyping(7000, 0, '   ', 3500), false);

  assert.equal(isPresenceActive(true, 10_000, 50_000, 95_000), true);
  assert.equal(isPresenceActive(true, 10_000, 120_000, 95_000), false);

  assert.equal(computeMessageDeliveryState({
    isMine: true, status: 'sent', createdAtMillis: 1000, otherDeliveredAtMillis: 1200, otherReadAtMillis: 1500
  }), 'read');
  assert.equal(computeMessageDeliveryState({
    isMine: true, status: 'sending', createdAtMillis: 0, otherDeliveredAtMillis: 2000, otherReadAtMillis: 2000
  }), 'sending');

  const guard = createDoubleTapGuard(350);
  assert.equal(guard.shouldAccept('chat1', 'hello', 1000), true);
  assert.equal(guard.shouldAccept('chat1', 'hello', 1200), false);
  assert.equal(guard.shouldAccept('chat1', 'hello', 1500), true);
});

test('Phase 3.1 messaging error classification separates permanent vs retryable errors', () => {
  const perm = classifyMessagingError({ code: 'permission-denied', message: 'blocked' });
  assert.equal(perm.retryable, false);
  assert.equal(perm.code, 'PERMISSION_DENIED');

  const net = classifyMessagingError({ code: 'unavailable', message: 'offline' });
  assert.equal(net.retryable, true);
  assert.equal(net.code, 'NETWORK_ERROR');
});
