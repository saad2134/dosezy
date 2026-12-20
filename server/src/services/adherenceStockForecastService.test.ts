import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import {
  AdherenceStockForecastService,
  createDefaultAdherenceStockForecastService,
  type StockForecastDeps,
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
});
