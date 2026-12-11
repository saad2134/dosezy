import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import type { FastifyReply } from 'fastify';
import { realtimeService } from './realtimeService.js';

function fakeReply() {
  const written: string[] = [];
  const reply = {
    raw: { destroyed: false, write: (chunk: string) => { written.push(chunk); }, on: () => undefined },
  } as unknown as FastifyReply;
  return { reply, written };
}

const alertEvents = (written: string[]) => written.filter((w) => w.startsWith('event: adherence_alert'));

describe('RealtimeService.sendToCaregivers', () => {
  test('delivers only to the listed caregivers, never to anyone else', () => {
    const paired = fakeReply();
    const other = fakeReply();
    const patientApp = fakeReply();
    realtimeService.addClient('c-paired', paired.reply, 'cg-1');
    realtimeService.addClient('c-other', other.reply, 'cg-9');
    realtimeService.addClient('c-patient', patientApp.reply); // no caregiverId

    realtimeService.sendToCaregivers(['cg-1'], 'adherence_alert', { userId: 'u1' });

    assert.equal(alertEvents(paired.written).length, 1);
    assert.equal(alertEvents(other.written).length, 0);
    assert.equal(alertEvents(patientApp.written).length, 0);
    realtimeService.removeClient('c-paired');
    realtimeService.removeClient('c-other');
    realtimeService.removeClient('c-patient');
  });

  test('an empty list delivers to nobody', () => {
    const client = fakeReply();
    realtimeService.addClient('c-1', client.reply, 'cg-1');
    realtimeService.sendToCaregivers([], 'adherence_alert', {});
    assert.equal(alertEvents(client.written).length, 0);
    realtimeService.removeClient('c-1');
  });

  test('a destroyed connection is skipped without throwing', () => {
    const client = fakeReply();
    realtimeService.addClient('c-2', client.reply, 'cg-2');
    (client.reply.raw as unknown as { destroyed: boolean }).destroyed = true;
    assert.doesNotThrow(() => realtimeService.sendToCaregivers(['cg-2'], 'adherence_alert', {}));
    assert.equal(alertEvents(client.written).length, 0);
    realtimeService.removeClient('c-2');
  });
});
