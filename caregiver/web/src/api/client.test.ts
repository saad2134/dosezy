import test from 'node:test';
import assert from 'node:assert/strict';
import { buildCaregiverHeaders } from './client.ts';

test('buildCaregiverHeaders includes trimmed x-caregiver-id when present', () => {
  assert.deepEqual(buildCaregiverHeaders('  cg-123  '), { 'x-caregiver-id': 'cg-123' });
});

test('buildCaregiverHeaders returns empty object when id is missing or blank', () => {
  assert.deepEqual(buildCaregiverHeaders(undefined), {});
  assert.deepEqual(buildCaregiverHeaders(null), {});
  assert.deepEqual(buildCaregiverHeaders(''), {});
  assert.deepEqual(buildCaregiverHeaders('   '), {});
});
