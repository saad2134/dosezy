import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import {
  AdherenceService,
  extractAlert,
  type AdherenceDeps,
  type ScoringInputs,
} from './adherenceService.js';
import {
  buildScoreRequest,
  nearestSnooze,
  timesPerDay,
  toMedicationStatus,
  type ScoringMedicineRow,
  type ScoringScheduleRow,
} from './adherenceMapping.js';

const NOW = new Date('2026-10-11T00:00:00.000Z');

const schedule = (over: Partial<ScoringScheduleRow> = {}): ScoringScheduleRow => ({
  id: 's1',
  medicineId: 'm1',
  scheduledTime: '2026-10-10T08:00:00.000Z',
  status: 'TAKEN',
  takenTime: '2026-10-10T08:05:00.000Z',
  ...over,
});

const medicine = (over: Partial<ScoringMedicineRow> = {}): ScoringMedicineRow => ({
  id: 'm1',
  stockCount: 12,
  refillReminderThreshold: 5,
  scheduledTimes: '["08:00","20:00"]',
  active: true,
  ...over,
});

describe('adherence mapping', () => {
  test('maps the cloud TAKEN status to on-time or late', () => {
    assert.equal(toMedicationStatus('TAKEN', '2026-10-10T08:00:00Z', '2026-10-10T08:20:00Z'), 'TAKEN_ON_TIME');
    assert.equal(toMedicationStatus('TAKEN', '2026-10-10T08:00:00Z', '2026-10-10T08:45:00Z'), 'TAKEN_LATE');
    assert.equal(toMedicationStatus('TAKEN', '2026-10-10T08:00:00Z', null), 'TAKEN_ON_TIME');
  });

  test('passes through the app statuses and skips unknown ones', () => {
    for (const s of ['PENDING', 'MISSED', 'SKIPPED', 'TAKEN_ON_TIME', 'TAKEN_LATE']) {
      assert.equal(toMedicationStatus(s, '2026-10-10T08:00:00Z'), s);
    }
    assert.equal(toMedicationStatus('WEIRD', '2026-10-10T08:00:00Z'), null);
  });

  test('timesPerDay is clamped and tolerant of bad JSON', () => {
    assert.equal(timesPerDay('["08:00","20:00"]'), 2);
    assert.equal(timesPerDay('[]'), 1);
    assert.equal(timesPerDay('not json'), 1);
    assert.equal(timesPerDay(JSON.stringify(Array(40).fill('08:00'))), 24);
  });

  test('nearestSnooze picks an option the service accepts', () => {
    assert.equal(nearestSnooze(5), 5);
    assert.equal(nearestSnooze(12), 10);
    assert.equal(nearestSnooze(29), 30);
    assert.equal(nearestSnooze(undefined), 15);
    assert.equal(nearestSnooze(Number.NaN), 15);
  });

  test('builds a request that only contains allow-listed fields', () => {
    const req = buildScoreRequest('user-1', NOW.toISOString(), [schedule()], [medicine()], 5);
    assert.ok(req);
    assert.deepEqual(Object.keys(req).sort(),
      ['asOf', 'currentSnoozeMin', 'medicines', 'schedules', 'userId']);
    assert.deepEqual(Object.keys(req.schedules[0]).sort(),
      ['entryId', 'medicineId', 'scheduledDateTime', 'status', 'takenAt']);
    assert.deepEqual(Object.keys(req.medicines[0]).sort(),
      ['currentStock', 'medicineId', 'refillThreshold', 'timesPerDay']);
    assert.equal(req.medicines[0].timesPerDay, 2);
  });

  test('never forwards names, notes or profile data even if rows carry them', () => {
    const dirtySchedule = { ...schedule(), doseNotes: 'felt dizzy', name: 'Aspirin' };
    const dirtyMedicine = { ...medicine(), name: 'Metformin 500mg', notes: 'with food' };
    const req = buildScoreRequest('user-1', NOW.toISOString(),
      [dirtySchedule], [dirtyMedicine], 5);
    const text = JSON.stringify(req);
    for (const secret of ['felt dizzy', 'Aspirin', 'Metformin', 'with food']) {
      assert.ok(!text.includes(secret), secret);
    }
  });

  test('rejects an id the service would refuse', () => {
    assert.equal(buildScoreRequest('bad id/../x', NOW.toISOString(), [schedule()], [medicine()]), null);
  });

  test('skips unparseable timestamps, unknown statuses and inactive medicines', () => {
    const req = buildScoreRequest('user-1', NOW.toISOString(), [
      schedule({ id: 'ok' }),
      schedule({ id: 'bad-time', scheduledTime: 'yesterday-ish' }),
      schedule({ id: 'bad-status', status: 'WEIRD' }),
    ], [medicine(), medicine({ id: 'm2', active: false })]);
    assert.ok(req);
    assert.deepEqual(req.schedules.map((s) => s.entryId), ['ok']);
    assert.deepEqual(req.medicines.map((m) => m.medicineId), ['m1']);
  });

  test('unknown or negative stock becomes null', () => {
    const req = buildScoreRequest('user-1', NOW.toISOString(), [schedule()],
      [medicine({ stockCount: null, refillReminderThreshold: -1 })]);
    assert.ok(req);
    assert.equal(req.medicines[0].currentStock, null);
    assert.equal(req.medicines[0].refillThreshold, null);
  });

  test('caps the number of schedules at what the service accepts', () => {
    const many = Array.from({ length: 5200 }, (_, i) =>
      schedule({ id: `s${i}`, scheduledTime: new Date(NOW.getTime() - i * 60000).toISOString() }));
    const req = buildScoreRequest('user-1', NOW.toISOString(), many, [medicine()]);
    assert.equal(req?.schedules.length, 5000);
  });
});

interface Harness {
  service: AdherenceService;
  fetchCalls: Array<{ url: string; init: RequestInit }>;
  notifications: Array<{ ids: string[]; event: string; data: unknown }>;
  logs: string[];
  clock: { now: Date };
}

function harness(opts: {
  response?: unknown;
  status?: number;
  fetchError?: Error;
  caregivers?: string[];
  inputs?: ScoringInputs | null;
  env?: Partial<AdherenceDeps>;
} = {}): Harness {
  const fetchCalls: Harness['fetchCalls'] = [];
  const notifications: Harness['notifications'] = [];
  const logs: string[] = [];
  const clock = { now: NOW };
  const highAlert = {
    riskTier: 'High',
    riskProbability: 0.97,
    caregiverAlert: { userId: 'user-1', riskProbability: 0.97, riskTier: 'High',
      priority: 'high', message: 'High risk of missed doses.', reasons: ['100% skipped'] },
  };
  const deps: AdherenceDeps = {
    baseUrl: 'http://dosezy-adherence-ml:8000',
    token: 'secret-token-0123456789',
    timeoutMs: 1000,
    minIntervalMs: 60_000,
    alertCooldownMs: 3_600_000,
    windowDays: 30,
    fetchImpl: (async (url: string | URL | Request, init?: RequestInit) => {
      fetchCalls.push({ url: String(url), init: init ?? {} });
      if (opts.fetchError) throw opts.fetchError;
      return new Response(JSON.stringify(opts.response ?? highAlert),
        { status: opts.status ?? 200 });
    }) as typeof fetch,
    now: () => clock.now,
    loadInputs: async () => opts.inputs === undefined
      ? { schedules: [schedule()], medicines: [medicine()], snoozeMinutes: 5 }
      : opts.inputs,
    findCaregiverIds: async () => opts.caregivers ?? ['cg-1', 'cg-2'],
    notifyCaregivers: (ids, event, data) => notifications.push({ ids, event, data }),
    log: (m) => logs.push(m),
    ...opts.env,
  };
  return { service: new AdherenceService(deps), fetchCalls, notifications, logs, clock };
}

const settle = () => new Promise((resolve) => setTimeout(resolve, 20));

describe('adherence service', () => {
  test('sends an authenticated request to the internal service', async () => {
    const h = harness();
    await h.service.scoreUser('user-1');
    assert.equal(h.fetchCalls.length, 1);
    assert.equal(h.fetchCalls[0].url, 'http://dosezy-adherence-ml:8000/api/v1/adherence/score');
    const headers = h.fetchCalls[0].init.headers as Record<string, string>;
    assert.equal(headers.Authorization, 'Bearer secret-token-0123456789');
  });

  test('High risk notifies exactly the paired caregivers with a minimal payload', async () => {
    const h = harness();
    const alert = await h.service.scoreUser('user-1');
    assert.ok(alert);
    assert.equal(h.notifications.length, 1);
    assert.deepEqual(h.notifications[0].ids, ['cg-1', 'cg-2']);
    assert.equal(h.notifications[0].event, 'adherence_alert');
    assert.deepEqual(Object.keys(h.notifications[0].data as object).sort(),
      ['message', 'priority', 'reasons', 'riskProbability', 'riskTier', 'userId']);
  });

  test('is disabled without a URL or without a token and never calls out', async () => {
    for (const env of [{ baseUrl: undefined }, { token: undefined }, { token: '' }]) {
      const h = harness({ env });
      assert.equal(h.service.isEnabled(), false);
      h.service.requestScoring(['user-1']);
      assert.equal(await h.service.scoreUser('user-1'), null);
      await settle();
      assert.equal(h.fetchCalls.length, 0);
    }
  });

  test('a failing service never throws into the caller', async () => {
    const h = harness({ fetchError: new Error('connect ECONNREFUSED') });
    assert.doesNotThrow(() => h.service.requestScoring(['user-1']));
    await settle();
    assert.equal(h.notifications.length, 0);
    assert.ok(h.logs.some((m) => m.includes('adherence scoring failed')));
  });

  test('a timeout aborts the request', async () => {
    const h = harness({ env: {
      timeoutMs: 20,
      fetchImpl: ((_: unknown, init?: RequestInit) => new Promise((_resolve, reject) => {
        init?.signal?.addEventListener('abort', () => reject(new Error('aborted')));
      })) as typeof fetch,
    } });
    await assert.rejects(h.service.scoreUser('user-1'), /aborted/);
  });

  test('HTTP errors are logged and produce no alert', async () => {
    for (const status of [401, 422, 500]) {
      const h = harness({ status, response: { error: 'x' } });
      assert.equal(await h.service.scoreUser('user-1'), null);
      assert.equal(h.notifications.length, 0);
      assert.ok(h.logs.some((m) => m.includes(String(status))));
    }
  });

  test('Low and Moderate risk send no alert', async () => {
    for (const tier of ['Low', 'Moderate']) {
      const h = harness({ response: { riskTier: tier, riskProbability: 0.2, caregiverAlert: null } });
      assert.equal(await h.service.scoreUser('user-1'), null);
      assert.equal(h.notifications.length, 0);
    }
  });

  test('no paired caregivers means no notification', async () => {
    const h = harness({ caregivers: [] });
    assert.equal(await h.service.scoreUser('user-1'), null);
    assert.equal(h.notifications.length, 0);
  });

  test('alerts respect a cooldown per user', async () => {
    const h = harness();
    await h.service.scoreUser('user-1');
    h.clock.now = new Date(NOW.getTime() + 60_000);
    await h.service.scoreUser('user-1');
    assert.equal(h.notifications.length, 1);
    h.clock.now = new Date(NOW.getTime() + 2 * 3_600_000);
    await h.service.scoreUser('user-1');
    assert.equal(h.notifications.length, 2);
  });

  test('scoring requests are debounced per user and de-duplicated', async () => {
    const h = harness();
    h.service.requestScoring(['user-1', 'user-1', 'user-2']);
    await settle();
    assert.equal(h.fetchCalls.length, 2);
    h.service.requestScoring(['user-1']);
    await settle();
    assert.equal(h.fetchCalls.length, 2);
    h.clock.now = new Date(NOW.getTime() + 120_000);
    h.service.requestScoring(['user-1']);
    await settle();
    assert.equal(h.fetchCalls.length, 3);
  });

  test('users without data or unknown users are skipped without a request', async () => {
    assert.equal(await harness({ inputs: null }).service.scoreUser('user-1'), null);
    const empty = harness({ inputs: { schedules: [], medicines: [] } });
    assert.equal(await empty.service.scoreUser('user-1'), null);
    assert.equal(empty.fetchCalls.length, 0);
  });

  test('the request body sent over the network contains no medicine names or notes', async () => {
    const dirty: ScoringInputs = {
      schedules: [{ ...schedule(), doseNotes: 'secret note' } as ScoringScheduleRow],
      medicines: [{ ...medicine(), name: 'Secret Drug 10mg' } as ScoringMedicineRow],
    };
    const h = harness({ inputs: dirty });
    await h.service.scoreUser('user-1');
    const sent = String(h.fetchCalls[0].init.body);
    assert.ok(!sent.includes('secret note') && !sent.includes('Secret Drug'));
  });
});

describe('extractAlert', () => {
  test('does not forward unknown fields from the service response', () => {
    const alert = extractAlert('user-1', {
      riskTier: 'High',
      caregiverAlert: { message: 'm', riskProbability: 0.9, reasons: ['r', 5],
        medicationName: 'Aspirin', userId: 'someone-else' },
    });
    assert.ok(alert);
    assert.ok(!JSON.stringify(alert).includes('Aspirin'));
    assert.equal(alert.userId, 'user-1');
    assert.deepEqual(alert.reasons, ['r']);
  });

  test('rejects malformed or non-High responses', () => {
    assert.equal(extractAlert('u', null), null);
    assert.equal(extractAlert('u', 'text'), null);
    assert.equal(extractAlert('u', { riskTier: 'Low', caregiverAlert: {} }), null);
    assert.equal(extractAlert('u', { riskTier: 'High', caregiverAlert: null }), null);
    assert.equal(extractAlert('u', { riskTier: 'High', caregiverAlert: { message: 1 } }), null);
  });
});
