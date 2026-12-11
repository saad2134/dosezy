import { realtimeService } from './realtimeService.js';
import {
  buildScoreRequest,
  type ScoringMedicineRow,
  type ScoringScheduleRow,
} from './adherenceMapping.js';

/**
 * Async hook that asks the internal dosezy-adherence-ml service for a missed-dose
 * risk score after dose logs sync, and tells the user's paired caregivers when
 * the risk is High.
 *
 * - Off unless ADHERENCE_ML_URL and ADHERENCE_ML_TOKEN are both set. It never
 *   sends an unauthenticated request.
 * - Fire-and-forget: sync never waits for scoring and never fails because of it.
 * - Privacy: only an allow-listed subset of schedule/medicine fields is sent
 *   (no names, notes or profile data) and alerts contain no medicine names.
 *   Only caregivers with a CONFIRMED pairing whose sharing scope includes
 *   adherence data are notified; alerts are broadcast to nobody else.
 */

export interface ScoringInputs {
  schedules: ScoringScheduleRow[];
  medicines: ScoringMedicineRow[];
  snoozeMinutes?: number | null;
}

export interface AdherenceDeps {
  baseUrl?: string;
  token?: string;
  timeoutMs: number;
  minIntervalMs: number;
  alertCooldownMs: number;
  windowDays: number;
  fetchImpl: typeof fetch;
  now: () => Date;
  loadInputs: (userId: string, sinceIso: string) => Promise<ScoringInputs | null>;
  findCaregiverIds: (userId: string) => Promise<string[]>;
  notifyCaregivers: (caregiverIds: string[], event: string, data: unknown) => void;
  log: (message: string) => void;
}

export interface AlertPayload {
  userId: string;
  riskTier: string;
  riskProbability: number;
  priority: string;
  message: string;
  reasons: string[];
}

export class AdherenceService {
  private lastScored = new Map<string, number>();
  private lastAlerted = new Map<string, number>();
  private inFlight = new Set<string>();

  constructor(private readonly deps: AdherenceDeps) {}

  isEnabled(): boolean {
    return Boolean(this.deps.baseUrl && this.deps.token);
  }

  /** Fire-and-forget. Never throws and never blocks the caller. */
  requestScoring(userIds: Iterable<string>): void {
    if (!this.isEnabled()) return;
    for (const userId of new Set(userIds)) {
      const nowMs = this.deps.now().getTime();
      const last = this.lastScored.get(userId);
      if (this.inFlight.has(userId)) continue;
      if (last !== undefined && nowMs - last < this.deps.minIntervalMs) continue;
      this.lastScored.set(userId, nowMs);
      this.inFlight.add(userId);
      void this.scoreUser(userId)
        .catch((err: unknown) => this.deps.log(`adherence scoring failed: ${errorName(err)}`))
        .finally(() => this.inFlight.delete(userId));
    }
  }

  /** Score one user; returns the alert that was sent, if any. */
  async scoreUser(userId: string): Promise<AlertPayload | null> {
    if (!this.isEnabled()) return null;
    const asOf = this.deps.now();
    const since = new Date(asOf.getTime() - this.deps.windowDays * 86_400_000);
    const inputs = await this.deps.loadInputs(userId, since.toISOString());
    if (!inputs) return null;
    const body = buildScoreRequest(
      userId, asOf.toISOString(), inputs.schedules, inputs.medicines, inputs.snoozeMinutes);
    if (!body || body.schedules.length === 0) return null;

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), this.deps.timeoutMs);
    let response: Response;
    try {
      response = await this.deps.fetchImpl(
        `${this.deps.baseUrl!.replace(/\/+$/, '')}/api/v1/adherence/score`,
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${this.deps.token}`,
          },
          body: JSON.stringify(body),
          signal: controller.signal,
        },
      );
    } finally {
      clearTimeout(timer);
    }
    if (!response.ok) {
      this.deps.log(`adherence service returned HTTP ${response.status}`);
      return null;
    }
    return this.handleResult(userId, await response.json());
  }

  private async handleResult(userId: string, result: unknown): Promise<AlertPayload | null> {
    const alert = extractAlert(userId, result);
    if (!alert) return null;
    const nowMs = this.deps.now().getTime();
    const last = this.lastAlerted.get(userId);
    if (last !== undefined && nowMs - last < this.deps.alertCooldownMs) return null;
    const caregiverIds = await this.deps.findCaregiverIds(userId);
    if (caregiverIds.length === 0) return null;
    this.lastAlerted.set(userId, nowMs);
    this.deps.notifyCaregivers(caregiverIds, 'adherence_alert', alert);
    return alert;
  }
}

/** Copy only the expected string/number fields; never forward unknown data. */
export function extractAlert(userId: string, result: unknown): AlertPayload | null {
  if (typeof result !== 'object' || result === null) return null;
  const record = result as Record<string, unknown>;
  const alert = record.caregiverAlert;
  if (record.riskTier !== 'High' || typeof alert !== 'object' || alert === null) return null;
  const a = alert as Record<string, unknown>;
  if (typeof a.message !== 'string' || typeof a.riskProbability !== 'number') return null;
  const reasons = Array.isArray(a.reasons)
    ? a.reasons.filter((r): r is string => typeof r === 'string').slice(0, 10)
    : [];
  return {
    userId, // our own id, not whatever the service echoed back
    riskTier: 'High',
    riskProbability: a.riskProbability,
    priority: 'high',
    message: a.message,
    reasons,
  };
}

function errorName(err: unknown): string {
  return err instanceof Error ? err.name : 'UnknownError';
}

const SCOPES_THAT_SHARE_ADHERENCE = new Set(['FULL', 'ADHERENCE']);

export function createDefaultAdherenceService(
  env: NodeJS.ProcessEnv = process.env,
): AdherenceService {
  const num = (value: string | undefined, fallback: number) => {
    const parsed = Number(value);
    return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback;
  };
  const baseUrl = env.ADHERENCE_ML_URL?.trim() || undefined;
  const token = env.ADHERENCE_ML_TOKEN?.trim() || undefined;
  if (baseUrl && !token) {
    console.warn('ADHERENCE_ML_URL is set without ADHERENCE_ML_TOKEN; adherence scoring is disabled');
  }

  return new AdherenceService({
    baseUrl,
    token,
    timeoutMs: num(env.ADHERENCE_ML_TIMEOUT_MS, 3000),
    minIntervalMs: num(env.ADHERENCE_MIN_INTERVAL_MS, 5 * 60_000),
    alertCooldownMs: num(env.ADHERENCE_ALERT_COOLDOWN_MS, 6 * 3_600_000),
    windowDays: 30,
    fetchImpl: (...args) => fetch(...args),
    now: () => new Date(),
    log: (message) => console.warn(message),
    // The database is imported lazily so importing this module never opens it.
    loadInputs: async (userId, sinceIso) => {
      const { db } = await import('../db/index.js');
      const { users, medicines, schedules } = await import('../db/schema.js');
      const { and, eq, gte } = await import('drizzle-orm');
      const user = db
        .select({ snooze: users.snoozeDurationMinutes })
        .from(users)
        .where(eq(users.id, userId))
        .get();
      if (!user) return null;
      // Explicit column lists: names, notes and instructions are never selected.
      const scheduleRows = db
        .select({
          id: schedules.id,
          medicineId: schedules.medicineId,
          scheduledTime: schedules.scheduledTime,
          status: schedules.status,
          takenTime: schedules.takenTime,
        })
        .from(schedules)
        .where(and(eq(schedules.userId, userId), gte(schedules.scheduledTime, sinceIso)))
        .all();
      const medicineRows = db
        .select({
          id: medicines.id,
          stockCount: medicines.stockCount,
          refillReminderThreshold: medicines.refillReminderThreshold,
          scheduledTimes: medicines.scheduledTimes,
          active: medicines.active,
        })
        .from(medicines)
        .where(eq(medicines.userId, userId))
        .all();
      return { schedules: scheduleRows, medicines: medicineRows, snoozeMinutes: user.snooze };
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
        .filter((r) => SCOPES_THAT_SHARE_ADHERENCE.has(r.scope))
        .map((r) => r.caregiverId)
        .filter((id): id is string => Boolean(id));
    },
    notifyCaregivers: (caregiverIds, event, data) =>
      realtimeService.sendToCaregivers(caregiverIds, event, data),
  });
}

export const adherenceService = createDefaultAdherenceService();
