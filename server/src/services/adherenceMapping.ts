/**
 * Pure mapping from Dosezy server rows to the dosezy-adherence-ml request
 * (see POST /api/v1/adherence/score in api/openapi.yaml).
 *
 * Privacy: every field sent is listed explicitly below. Medicine names, dose
 * notes, instructions and user profile data are never read here, so they cannot
 * leak into the scoring request.
 */

export type MedicationStatus =
  | 'PENDING'
  | 'TAKEN_ON_TIME'
  | 'TAKEN_LATE'
  | 'MISSED'
  | 'SKIPPED';

/** Only the columns needed for scoring (no doseNotes, no names). */
export interface ScoringScheduleRow {
  id: string;
  medicineId: string;
  scheduledTime: string;
  status: string;
  takenTime?: string | null;
}

export interface ScoringMedicineRow {
  id: string;
  stockCount?: number | null;
  refillReminderThreshold?: number | null;
  scheduledTimes: string;
  active: boolean;
}

export interface AdherenceScoreRequest {
  userId: string;
  asOf: string;
  currentSnoozeMin: number;
  schedules: Array<{
    entryId: string;
    medicineId: string;
    scheduledDateTime: string;
    status: MedicationStatus;
    takenAt: string | null;
  }>;
  medicines: Array<{
    medicineId: string;
    timesPerDay: number;
    currentStock: number | null;
    refillThreshold: number | null;
  }>;
}

export const SNOOZE_OPTIONS = [5, 10, 15, 20, 30] as const;
export const MAX_SCHEDULES = 5000;
export const MAX_MEDICINES = 50;
const ON_TIME_MINUTES = 30;
const USER_ID_PATTERN = /^[A-Za-z0-9_.-]{1,64}$/;

/**
 * The cloud API stores `TAKEN`; the scoring contract uses the app's finer
 * `TAKEN_ON_TIME` / `TAKEN_LATE`. A dose taken more than 30 minutes after its
 * scheduled time counts as late. Unknown statuses return null (row is skipped).
 */
export function toMedicationStatus(
  status: string,
  scheduledTime: string,
  takenTime?: string | null,
): MedicationStatus | null {
  switch (status) {
    case 'PENDING':
    case 'MISSED':
    case 'SKIPPED':
    case 'TAKEN_ON_TIME':
    case 'TAKEN_LATE':
      return status;
    case 'TAKEN': {
      const lateMinutes = takenTime
        ? (Date.parse(takenTime) - Date.parse(scheduledTime)) / 60000
        : 0;
      return Number.isFinite(lateMinutes) && lateMinutes > ON_TIME_MINUTES
        ? 'TAKEN_LATE'
        : 'TAKEN_ON_TIME';
    }
    default:
      return null;
  }
}

export function timesPerDay(scheduledTimesJson: string): number {
  try {
    const parsed: unknown = JSON.parse(scheduledTimesJson || '[]');
    const count = Array.isArray(parsed) ? parsed.length : 0;
    return Math.min(24, Math.max(1, count));
  } catch {
    return 1;
  }
}

/** Nearest snooze length the scoring service accepts. */
export function nearestSnooze(minutes: number | null | undefined): number {
  if (typeof minutes !== 'number' || !Number.isFinite(minutes)) return 15;
  return SNOOZE_OPTIONS.reduce((best, option) =>
    Math.abs(option - minutes) < Math.abs(best - minutes) ? option : best,
  );
}

export function buildScoreRequest(
  userId: string,
  asOf: string,
  schedules: ScoringScheduleRow[],
  medicines: ScoringMedicineRow[],
  snoozeMinutes?: number | null,
): AdherenceScoreRequest | null {
  if (!USER_ID_PATTERN.test(userId)) return null;

  const mappedSchedules: AdherenceScoreRequest['schedules'] = [];
  for (const row of schedules) {
    if (Number.isNaN(Date.parse(row.scheduledTime))) continue;
    const status = toMedicationStatus(row.status, row.scheduledTime, row.takenTime);
    if (!status) continue;
    mappedSchedules.push({
      entryId: row.id,
      medicineId: row.medicineId,
      scheduledDateTime: row.scheduledTime,
      status,
      takenAt: row.takenTime && !Number.isNaN(Date.parse(row.takenTime)) ? row.takenTime : null,
    });
  }
  // Keep the most recent entries if a user has more than the service accepts.
  mappedSchedules.sort((a, b) => Date.parse(b.scheduledDateTime) - Date.parse(a.scheduledDateTime));

  const mappedMedicines = medicines
    .filter((m) => m.active)
    .slice(0, MAX_MEDICINES)
    .map((m) => ({
      medicineId: m.id,
      timesPerDay: timesPerDay(m.scheduledTimes),
      currentStock: typeof m.stockCount === 'number' && m.stockCount >= 0 ? m.stockCount : null,
      refillThreshold:
        typeof m.refillReminderThreshold === 'number' && m.refillReminderThreshold >= 0
          ? m.refillReminderThreshold
          : null,
    }));

  return {
    userId,
    asOf,
    currentSnoozeMin: nearestSnooze(snoozeMinutes),
    schedules: mappedSchedules.slice(0, MAX_SCHEDULES),
    medicines: mappedMedicines,
  };
}
