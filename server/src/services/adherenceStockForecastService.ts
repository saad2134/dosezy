/** Optional stock depletion forecast hook. Disabled unless explicitly enabled. */

import { toMedicationStatus, timesPerDay } from './adherenceMapping.js';
import { realtimeService } from './realtimeService.js';

export interface StockForecastMedicineRow {
  id: string;
  stockCount?: number | null;
  scheduledTimes: string;
  dosage: number;
  active: boolean;
}

export interface StockForecastScheduleRow {
  medicineId: string;
  scheduledTime: string;
  status: string;
  dosage: number;
  takenTime?: string | null;
}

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

const MAX_FORECAST_DOSES = 5000;
const MEDICINE_ID_PATTERN = /^[A-Za-z0-9_.-]{1,64}$/;
const DEFAULT_LEAD_TIME_DAYS = 7;
const SCOPES_THAT_SHARE_STOCK = new Set(['FULL', 'ADHERENCE']);

/**
 * Pure privacy-minimised mapping from DB rows to StockForecastRequest.
 * Medicine names, notes, instructions and dose notes are never read here.
 */
export function buildStockForecastRequest(
  medicine: StockForecastMedicineRow,
  schedules: StockForecastScheduleRow[],
  asOfIso: string,
  leadTimeDays: number = DEFAULT_LEAD_TIME_DAYS,
): StockForecastRequest | null {
  if (!medicine.active || !MEDICINE_ID_PATTERN.test(medicine.id)) return null;
  if (typeof medicine.stockCount !== 'number'
    || !Number.isFinite(medicine.stockCount)
    || medicine.stockCount < 0
    || medicine.stockCount > 100_000) return null;
  const asOfMs = Date.parse(asOfIso);
  if (!Number.isFinite(asOfMs)) return null;
  const safeLeadTime = Number.isFinite(leadTimeDays)
    ? Math.min(365, Math.max(0, leadTimeDays))
    : DEFAULT_LEAD_TIME_DAYS;

  const doses: StockForecastDose[] = [];
  for (const row of schedules) {
    if (row.medicineId !== medicine.id) continue;
    const dayMs = Date.parse(row.scheduledTime);
    if (!Number.isFinite(dayMs) || dayMs > asOfMs) continue;
    if (typeof row.dosage !== 'number' || !Number.isFinite(row.dosage)
      || row.dosage <= 0 || row.dosage > 100) continue;
    const mapped = toMedicationStatus(row.status, row.scheduledTime, row.takenTime);
    if (!mapped || mapped === 'PENDING') continue;
    doses.push({
      day: new Date(dayMs).toISOString(),
      status: mapped,
      amount: row.dosage,
    });
  }
  doses.sort((a, b) => Date.parse(b.day) - Date.parse(a.day));
  const boundedDoses = doses.slice(0, MAX_FORECAST_DOSES);

  const planned = medicine.dosage * timesPerDay(medicine.scheduledTimes);
  const request: StockForecastRequest = {
    medicineId: medicine.id,
    currentStock: medicine.stockCount,
    lead_time_days: safeLeadTime,
    asOf: new Date(asOfMs).toISOString(),
    doses: boundedDoses,
  };
  if (Number.isFinite(planned) && planned > 0 && planned <= 100) {
    request.planned_daily_amount = planned;
  }
  return request;
}

export interface StockForecastCoordinatorDeps {
  service: Pick<AdherenceStockForecastService, 'isEnabled' | 'forecast'>;
  windowDays: number;
  leadTimeDays: number;
  now: () => Date;
  loadInputs: (userId: string, sinceIso: string) => Promise<{
    medicines: StockForecastMedicineRow[];
    schedules: StockForecastScheduleRow[];
  } | null>;
  findCaregiverIds: (userId: string) => Promise<string[]>;
  notifyCaregivers: (caregiverIds: string[], event: string, data: unknown) => void;
  log: (message: string) => void;
}

export class StockForecastCoordinator {
  private readonly latest = new Map<string, Map<string, StockForecastResult>>();
  private readonly inFlightUsers = new Set<string>();

  constructor(private readonly deps: StockForecastCoordinatorDeps) {}

  isEnabled(): boolean {
    return this.deps.service.isEnabled();
  }

  getCachedForecasts(userId: string): StockForecastResult[] {
    const byMed = this.latest.get(userId);
    return byMed ? Array.from(byMed.values()) : [];
  }

  /** Fire-and-forget sync hook. Never throws and never blocks sync. */
  requestForecasts(userIds: Iterable<string>): void {
    if (!this.isEnabled()) return;
    for (const userId of new Set(userIds)) {
      if (this.inFlightUsers.has(userId)) continue;
      this.inFlightUsers.add(userId);
      void this.forecastUser(userId)
        .catch((err: unknown) => this.deps.log(`stock forecast sync failed: ${errorName(err)}`))
        .finally(() => this.inFlightUsers.delete(userId));
    }
  }

  /** Runs debounced forecasts for a user's active stocked medicines and caches results. */
  async forecastUser(userId: string): Promise<StockForecastResult[]> {
    if (!this.isEnabled()) return [];
    const asOf = this.deps.now();
    const since = new Date(asOf.getTime() - this.deps.windowDays * 86_400_000);
    const inputs = await this.deps.loadInputs(userId, since.toISOString());
    if (!inputs) return this.getCachedForecasts(userId);

    const activeIds = new Set<string>();
    const fresh: StockForecastResult[] = [];
    for (const med of inputs.medicines) {
      const req = buildStockForecastRequest(
        med,
        inputs.schedules,
        asOf.toISOString(),
        this.deps.leadTimeDays,
      );
      if (!req) continue;
      activeIds.add(med.id);
      const result = await this.deps.service.forecast(req);
      if (result) {
        fresh.push(result);
      }
    }

    const byMed = this.latest.get(userId) ?? new Map<string, StockForecastResult>();
    for (const existingId of Array.from(byMed.keys())) {
      if (!activeIds.has(existingId)) {
        byMed.delete(existingId);
      }
    }
    for (const result of fresh) {
      byMed.set(result.medicineId, result);
    }
    this.latest.set(userId, byMed);

    if (fresh.length > 0) {
      const caregiverIds = await this.deps.findCaregiverIds(userId);
      if (caregiverIds.length > 0) {
        for (const result of fresh) {
          this.deps.notifyCaregivers(caregiverIds, 'stock_forecast', { userId, ...result });
        }
      }
    }
    return Array.from(byMed.values());
  }
}

export function createDefaultStockForecastCoordinator(
  service: AdherenceStockForecastService = adherenceStockForecastService,
  env: NodeJS.ProcessEnv = process.env,
): StockForecastCoordinator {
  const leadRaw = Number(env.ADHERENCE_STOCK_FORECAST_LEAD_TIME_DAYS);
  const leadTimeDays = Number.isFinite(leadRaw) && leadRaw >= 0 && leadRaw <= 365
    ? leadRaw
    : DEFAULT_LEAD_TIME_DAYS;

  return new StockForecastCoordinator({
    service,
    windowDays: 30,
    leadTimeDays,
    now: () => new Date(),
    log: (message) => console.warn(message),
    loadInputs: async (userId, sinceIso) => {
      const { db } = await import('../db/index.js');
      const { medicines, schedules } = await import('../db/schema.js');
      const { and, eq, gte } = await import('drizzle-orm');
      // Explicit column lists: names, notes and instructions are never selected.
      const medicineRows = db
        .select({
          id: medicines.id,
          stockCount: medicines.stockCount,
          scheduledTimes: medicines.scheduledTimes,
          dosage: medicines.dosage,
          active: medicines.active,
        })
        .from(medicines)
        .where(eq(medicines.userId, userId))
        .all();
      const scheduleRows = db
        .select({
          medicineId: schedules.medicineId,
          scheduledTime: schedules.scheduledTime,
          status: schedules.status,
          dosage: schedules.dosage,
          takenTime: schedules.takenTime,
        })
        .from(schedules)
        .where(and(eq(schedules.userId, userId), gte(schedules.scheduledTime, sinceIso)))
        .all();
      return { medicines: medicineRows, schedules: scheduleRows };
    },
    findCaregiverIds: async (userId) => {
      const { db } = await import('../db/index.js');
      const { pairings } = await import('../db/schema.js');
      const { and, eq } = await import('drizzle-orm');
      const rows = db
        .select({ caregiverId: pairings.caregiverId, scope: pairings.sharingScope })
        .from(pairings)
        .where(and(eq(pairings.patientId, userId), eq(pairings.status, 'CONFIRMED')))
        .all();
      return rows
        .filter((r) => SCOPES_THAT_SHARE_STOCK.has(r.scope))
        .map((r) => r.caregiverId)
        .filter((id): id is string => Boolean(id));
    },
    notifyCaregivers: (caregiverIds, event, data) =>
      realtimeService.sendToCaregivers(caregiverIds, event, data),
  });
}

export const stockForecastCoordinator = createDefaultStockForecastCoordinator();
