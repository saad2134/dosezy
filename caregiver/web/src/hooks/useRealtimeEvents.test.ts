import test from 'node:test';
import assert from 'node:assert/strict';
import { parseAdherenceAlertEvent } from './useRealtimeEvents.ts';

test('parseAdherenceAlertEvent parses valid High-risk SSE payload', () => {
  const payload = JSON.stringify({
    userId: 'user-123',
    riskTier: 'High',
    riskProbability: 0.84,
    priority: 'high',
    message: 'Missed-dose risk is elevated based on recent timing.',
    reasons: ['Missed 3 recent morning doses', 'Frequent snoozes'],
  });

  const parsed = parseAdherenceAlertEvent(payload, '2026-12-14T10:00:00.000Z');
  assert.ok(parsed);
  assert.equal(parsed.userId, 'user-123');
  assert.equal(parsed.riskTier, 'High');
  assert.equal(parsed.riskProbability, 0.84);
  assert.equal(parsed.reasons.length, 2);
  assert.equal(parsed.receivedAt, '2026-12-14T10:00:00.000Z');
});

test('parseAdherenceAlertEvent rejects malformed JSON or missing required fields', () => {
  assert.equal(parseAdherenceAlertEvent('{not valid json'), null);
  assert.equal(parseAdherenceAlertEvent(JSON.stringify({ userId: 'u1' })), null);
  assert.equal(
    parseAdherenceAlertEvent(
      JSON.stringify({ userId: 'u1', riskTier: 'High', riskProbability: 'NaN', message: 'msg' })
    ),
    null
  );
});
