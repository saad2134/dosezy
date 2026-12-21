/** Optional stock depletion forecast hook. Disabled unless explicitly enabled. */

export interface StockForecastDose {
  day: string;
  status: 'TAKEN_ON_TIME' | 'TAKEN_LATE' | 'SKIPPED' | 'MISSED';
  amount: number;
}

export interface StockForecastRequest {
  medicineId: string;
  currentStock: number;
  lead_time_days: number;
  asOf: string;
  planned_daily_amount?: number | null;
  doses?: StockForecastDose[];
}

export interface StockForecastResult {
  medicineId: string;
  p10: number;
  p50: number;
  p90: number;
  refill_by: string | null;
  urgency: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
  has_history: boolean;
  warnings: string[];
}

export interface StockForecastDeps {
  baseUrl?: string;
  token?: string;
  enabled: boolean;
  timeoutMs: number;
  minIntervalMs: number;
  fetchImpl: typeof fetch;
  now: () => Date;
  log: (message: string) => void;
}

export class AdherenceStockForecastService {
  private readonly lastRequested = new Map<string, number>();
  private readonly inFlight = new Set<string>();

  constructor(private readonly deps: StockForecastDeps) {}

  isEnabled(): boolean {
    return this.deps.enabled && Boolean(this.deps.baseUrl && this.deps.token);
  }

  /** Returns null for disabled, debounced, failed, or malformed requests. */
  async forecast(request: StockForecastRequest): Promise<StockForecastResult | null> {
    if (!this.isEnabled() || !validRequest(request)) return null;
    const nowMs = this.deps.now().getTime();
    const last = this.lastRequested.get(request.medicineId);
    if (this.inFlight.has(request.medicineId)
      || (last !== undefined && nowMs - last < this.deps.minIntervalMs)) return null;

    this.lastRequested.set(request.medicineId, nowMs);
    this.inFlight.add(request.medicineId);
    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), this.deps.timeoutMs);
      let response: Response;
      try {
        response = await this.deps.fetchImpl(
          `${this.deps.baseUrl!.replace(/\/+$/, '')}/api/v1/adherence/stock-forecast`,
          {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              Authorization: `Bearer ${this.deps.token}`,
            },
            body: JSON.stringify(request),
            signal: controller.signal,
          },
        );
      } finally {
        clearTimeout(timer);
      }
      if (!response.ok) {
        this.deps.log(`adherence stock forecast returned HTTP ${response.status}`);
        return null;
      }
      return extractStockForecast(await response.json(), request.medicineId);
    } catch (err: unknown) {
      this.deps.log(`adherence stock forecast failed: ${errorName(err)}`);
      return null;
    } finally {
      this.inFlight.delete(request.medicineId);
    }
  }
}

export function extractStockForecast(result: unknown, medicineId: string): StockForecastResult | null {
  if (typeof result !== 'object' || result === null) return null;
  const r = result as Record<string, unknown>;
  if (r.medicineId !== medicineId
    || !nonNegative(r.p10) || !nonNegative(r.p50) || !nonNegative(r.p90)
    || !(r.refill_by === null || (typeof r.refill_by === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(r.refill_by)))
    || !['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].includes(String(r.urgency))
    || typeof r.has_history !== 'boolean'
    || !Array.isArray(r.warnings) || !r.warnings.every((w) => typeof w === 'string')) return null;
  return {
    medicineId,
    p10: r.p10 as number,
    p50: r.p50 as number,
    p90: r.p90 as number,
    refill_by: r.refill_by as string | null,
    urgency: r.urgency as StockForecastResult['urgency'],
    has_history: r.has_history,
    warnings: [...r.warnings] as string[],
  };
}

function validRequest(r: StockForecastRequest): boolean {
  return /^[A-Za-z0-9_.-]{1,64}$/.test(r.medicineId)
    && nonNegative(r.currentStock) && r.currentStock <= 100_000
    && nonNegative(r.lead_time_days) && r.lead_time_days <= 365
    && typeof r.asOf === 'string' && Number.isFinite(Date.parse(r.asOf))
    && (r.planned_daily_amount === undefined || r.planned_daily_amount === null
      || (typeof r.planned_daily_amount === 'number' && r.planned_daily_amount > 0 && r.planned_daily_amount <= 100))
    && (r.doses === undefined || (Array.isArray(r.doses) && r.doses.length <= 5000
      && r.doses.every((d) => Number.isFinite(Date.parse(d.day))
        && ['TAKEN_ON_TIME', 'TAKEN_LATE', 'SKIPPED', 'MISSED'].includes(d.status)
        && typeof d.amount === 'number' && d.amount > 0 && d.amount <= 100)));
}

function nonNegative(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0;
}

function errorName(err: unknown): string {
  return err instanceof Error ? err.name : 'UnknownError';
}

export function createDefaultAdherenceStockForecastService(
  env: NodeJS.ProcessEnv = process.env,
): AdherenceStockForecastService {
  const num = (value: string | undefined, fallback: number) => {
    const parsed = Number(value);
    return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback;
  };
  return new AdherenceStockForecastService({
    baseUrl: env.ADHERENCE_ML_URL?.trim() || undefined,
    token: env.ADHERENCE_ML_TOKEN?.trim() || undefined,
    enabled: env.ADHERENCE_STOCK_FORECAST_ENABLED?.trim().toLowerCase() === 'true',
    timeoutMs: num(env.ADHERENCE_ML_TIMEOUT_MS, 3000),
    minIntervalMs: num(env.ADHERENCE_STOCK_FORECAST_MIN_INTERVAL_MS, 5 * 60_000),
    fetchImpl: (...args) => fetch(...args),
    now: () => new Date(),
    log: (message) => console.warn(message),
  });
}

export const adherenceStockForecastService = createDefaultAdherenceStockForecastService();
