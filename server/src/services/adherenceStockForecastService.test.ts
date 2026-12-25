import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import {
  AdherenceStockForecastService,
  StockForecastCoordinator,
  buildStockForecastRequest,
  createDefaultAdherenceStockForecastService,
  type StockForecastDeps,
  type StockForecastResult,
} from './adherenceStockForecastService.js';

const NOW = new Date('2026-10-11T00:00:00.000Z');
const request = (medicineId = 'med_opaque_1') => ({
  medicineId, currentStock: 12, lead_time_days: 7, asOf: NOW.toISOString(),
});
const result = (medicineId = 'med_opaque_1') => ({
  medicineId, p10: 3, p50: 6, p90: 10, refill_by: '2026-10-20',
  urgency: 'MEDIUM', has_history: true, warnings: [],
});

function harness(opts: {
  response?: unknown; status?: number; fetchImpl?: typeof fetch; enabled?: boolean;
} = {}) {
  const fetchCalls: Array<{ url: string; init: RequestInit }> = [];
  const logs: string[] = [];
  const deps: StockForecastDeps = {
    baseUrl: 'http://dosezy-adherence-ml:8000', token: 'secret-token-0123456789',
    enabled: opts.enabled ?? true, timeoutMs: 1000, minIntervalMs: 60_000,
    fetchImpl: opts.fetchImpl ?? (async (url: string | URL | Request, init?: RequestInit) => {
      fetchCalls.push({ url: String(url), init: init ?? {} });
      const medicineId = (JSON.parse(String(init?.body)) as { medicineId: string }).medicineId;
      return new Response(JSON.stringify(opts.response ?? result(medicineId)), { status: opts.status ?? 200 });
    }) as typeof fetch,
    now: () => NOW, log: (message) => logs.push(message),
  };
  return { service: new AdherenceStockForecastService(deps), fetchCalls, logs };
}

describe('adherence stock forecast service', () => {
  test('sends an authenticated request with opaque medicine data only', async () => {
    const h = harness();
    assert.deepEqual(await h.service.forecast(request()), result());
    const call = h.fetchCalls[0];
    assert.equal(call.url, 'http://dosezy-adherence-ml:8000/api/v1/adherence/stock-forecast');
    assert.equal((call.init.headers as Record<string, string>).Authorization, 'Bearer secret-token-0123456789');
    assert.deepEqual(Object.keys(JSON.parse(String(call.init.body))).sort(),
      ['asOf', 'currentStock', 'lead_time_days', 'medicineId']);
    assert.ok(!String(call.init.body).includes('medicineName'));
  });

  test('returns null when the opt-in flag is disabled', async () => {
    const h = harness({ enabled: false });
    assert.equal(await h.service.forecast(request()), null);
    assert.equal(h.fetchCalls.length, 0);
    const envService = createDefaultAdherenceStockForecastService({
      ADHERENCE_ML_URL: 'http://internal', ADHERENCE_ML_TOKEN: 'token',
    } as NodeJS.ProcessEnv);
    assert.equal(envService.isEnabled(), false);
  });

  test('timeout is caught and returns null', async () => {
    const h = harness({ fetchImpl: ((_: unknown, init?: RequestInit) =>
      new Promise((_resolve, reject) => init?.signal?.addEventListener('abort', () => reject(new Error('aborted'))))) as typeof fetch });
    (h.service as unknown as { deps: StockForecastDeps }).deps.timeoutMs = 10;
    assert.equal(await h.service.forecast(request()), null);
    assert.ok(h.logs.length > 0);
  });

  test('401 is a fail-safe null result', async () => {
    const h = harness({ status: 401 });
    assert.equal(await h.service.forecast(request()), null);
    assert.ok(h.logs.some((message) => message.includes('401')));
  });

  test('malformed response is rejected', async () => {
    const h = harness({ response: { ...result(), p50: 'six' } });
    assert.equal(await h.service.forecast(request()), null);
  });

  test('debounces each medicine independently', async () => {
    const h = harness();
    assert.ok(await h.service.forecast(request('m1')));
    assert.equal(await h.service.forecast(request('m1')), null);
    assert.ok(await h.service.forecast(request('m2')));
    assert.equal(h.fetchCalls.length, 2);
  });

  test('buildStockForecastRequest sends only allow-listed opaque fields', () => {
    const req = buildStockForecastRequest(
      {
        id: 'med-42',
        stockCount: 20,
        scheduledTimes: '["08:00","20:00"]',
        dosage: 0.5,
        active: true,
        // Extra sensitive fields that must never appear in the payload:
        ...({ name: 'SECRET_NAME', notes: 'SECRET_NOTE' } as object),
      },
      [
        {
          medicineId: 'med-42',
          scheduledTime: '2026-10-10T08:00:00.000Z',
          status: 'TAKEN',
          dosage: 0.5,
          takenTime: '2026-10-10T08:10:00.000Z',
          ...({ doseNotes: 'SECRET_DOSE_NOTE' } as object),
        },
        {
          medicineId: 'med-42',
          scheduledTime: '2026-10-10T20:00:00.000Z',
          status: 'PENDING',
          dosage: 0.5,
        },
      ],
      NOW.toISOString(),
      5,
    );
    assert.ok(req);
    assert.equal(req.medicineId, 'med-42');
    assert.equal(req.lead_time_days, 5);
    assert.equal(req.planned_daily_amount, 1.0);
    assert.equal(req.doses?.length, 1);
    assert.equal(req.doses?.[0].status, 'TAKEN_ON_TIME');
    assert.ok(!JSON.stringify(req).includes('SECRET'));
  });

  test('buildStockForecastRequest skips inactive, missing-stock, or bad-id medicines', () => {
    const base = {
      id: 'med-1',
      stockCount: 10,
      scheduledTimes: '["08:00"]',
      dosage: 1,
      active: true,
    };
    assert.equal(buildStockForecastRequest({ ...base, active: false }, [], NOW.toISOString()), null);
    assert.equal(buildStockForecastRequest({ ...base, stockCount: null }, [], NOW.toISOString()), null);
    assert.equal(buildStockForecastRequest({ ...base, id: 'bad id!' }, [], NOW.toISOString()), null);
  });

  test('coordinator stays idle when disabled and notifies caregivers when enabled', async () => {
    const notified: Array<{ ids: string[]; event: string; data: unknown }> = [];
    let loadCalls = 0;
    const disabled = new StockForecastCoordinator({
      service: { isEnabled: () => false, forecast: async () => result() as StockForecastResult },
      windowDays: 30,
      leadTimeDays: 7,
      now: () => NOW,
      loadInputs: async () => {
        loadCalls++;
        return null;
      },
      findCaregiverIds: async () => ['cg-1'],
      notifyCaregivers: (ids, event, data) => notified.push({ ids, event, data }),
      log: () => {},
    });
    assert.deepEqual(await disabled.forecastUser('user-1'), []);
    assert.equal(loadCalls, 0);
    assert.equal(notified.length, 0);

    const h = harness();
    const enabled = new StockForecastCoordinator({
      service: h.service,
      windowDays: 30,
      leadTimeDays: 7,
      now: () => NOW,
      loadInputs: async () => ({
        medicines: [{
          id: 'med_opaque_1', stockCount: 12, scheduledTimes: '["08:00"]', dosage: 1, active: true,
        }],
        schedules: [],
      }),
      findCaregiverIds: async () => ['cg-1'],
      notifyCaregivers: (ids, event, data) => notified.push({ ids, event, data }),
      log: () => {},
    });
    const out = await enabled.forecastUser('user-1');
    assert.equal(out.length, 1);
    assert.equal(out[0].medicineId, 'med_opaque_1');
    assert.equal(enabled.getCachedForecasts('user-1').length, 1);
    assert.equal(notified.length, 1);
    assert.deepEqual(notified[0].ids, ['cg-1']);
    assert.equal(notified[0].event, 'stock_forecast');
  });
});
