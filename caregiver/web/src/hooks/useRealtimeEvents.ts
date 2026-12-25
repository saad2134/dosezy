import { useCallback, useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { AdherenceAlertEvent, RefillUrgency, StockForecastAlert } from '../api/types';

const VALID_URGENCIES = new Set<RefillUrgency>(['LOW', 'MEDIUM', 'HIGH', 'CRITICAL']);

/**
 * Validates and normalizes an incoming `stock_forecast` SSE JSON payload.
 */
export function parseStockForecastEvent(
  rawData: string
): (StockForecastAlert & { userId: string }) | null {
  try {
    const parsed = JSON.parse(rawData) as Record<string, unknown>;
    const validNum = (v: unknown): v is number =>
      typeof v === 'number' && Number.isFinite(v) && v >= 0;
    if (
      typeof parsed?.userId !== 'string' ||
      typeof parsed?.medicineId !== 'string' ||
      !validNum(parsed?.p10) ||
      !validNum(parsed?.p50) ||
      !validNum(parsed?.p90) ||
      !(parsed.refill_by === null || (typeof parsed.refill_by === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(parsed.refill_by))) ||
      typeof parsed?.urgency !== 'string' ||
      !VALID_URGENCIES.has(parsed.urgency as RefillUrgency) ||
      typeof parsed?.has_history !== 'boolean' ||
      !Array.isArray(parsed?.warnings) ||
      !parsed.warnings.every((w) => typeof w === 'string')
    ) {
      return null;
    }
    return {
      userId: parsed.userId,
      medicineId: parsed.medicineId,
      p10: parsed.p10,
      p50: parsed.p50,
      p90: parsed.p90,
      refill_by: parsed.refill_by,
      urgency: parsed.urgency as RefillUrgency,
      has_history: parsed.has_history,
      warnings: parsed.warnings as string[],
    };
  } catch {
    return null;
  }
}

/**
 * Validates and normalizes an incoming `adherence_alert` SSE JSON payload
 * emitted by the backend adherence scoring hook.
 */
export function parseAdherenceAlertEvent(
  rawData: string,
  receivedAt: string = new Date().toISOString()
): AdherenceAlertEvent | null {
  try {
    const parsed = JSON.parse(rawData) as Record<string, unknown>;
    if (
      typeof parsed?.userId !== 'string' ||
      typeof parsed?.riskTier !== 'string' ||
      typeof parsed?.riskProbability !== 'number' ||
      !Number.isFinite(parsed.riskProbability) ||
      typeof parsed?.message !== 'string'
    ) {
      return null;
    }
    const reasons = Array.isArray(parsed.reasons)
      ? parsed.reasons.filter((r): r is string => typeof r === 'string').slice(0, 10)
      : [];
    return {
      userId: parsed.userId,
      riskTier: parsed.riskTier,
      riskProbability: parsed.riskProbability,
      priority: typeof parsed.priority === 'string' ? parsed.priority : 'high',
      message: parsed.message,
      reasons,
      receivedAt,
    };
  } catch {
    return null;
  }
}

export function useRealtimeEvents() {
  const queryClient = useQueryClient();
  const [isConnected, setIsConnected] = useState(false);
  const [lastEvent, setLastEvent] = useState<{ event: string; data: any; time: string } | null>(null);
  const [adherenceAlerts, setAdherenceAlerts] = useState<Record<string, AdherenceAlertEvent>>({});
  const [stockForecasts, setStockForecasts] = useState<Record<string, Record<string, StockForecastAlert>>>({});

  const dismissAdherenceAlert = useCallback((userId: string) => {
    setAdherenceAlerts((prev) => {
      if (!(userId in prev)) return prev;
      const next = { ...prev };
      delete next[userId];
      return next;
    });
  }, []);

  useEffect(() => {
    let eventSource: EventSource | null = null;
    let reconnectTimeout: number | undefined;

    function connect() {
      try {
        eventSource = new EventSource('/v1/caregiver/events');

        eventSource.onopen = () => {
          setIsConnected(true);
        };

        eventSource.addEventListener('connected', () => {
          setIsConnected(true);
        });

        eventSource.addEventListener('dose_taken', (e) => {
          const data = JSON.parse(e.data);
          setLastEvent({ event: 'Dose Taken', data, time: new Date().toLocaleTimeString() });
          queryClient.invalidateQueries({ queryKey: ['schedules'] });
          queryClient.invalidateQueries({ queryKey: ['patients'] });
        });

        eventSource.addEventListener('dose_undo', (e) => {
          const data = JSON.parse(e.data);
          setLastEvent({ event: 'Dose Undone', data, time: new Date().toLocaleTimeString() });
          queryClient.invalidateQueries({ queryKey: ['schedules'] });
          queryClient.invalidateQueries({ queryKey: ['patients'] });
        });

        eventSource.addEventListener('schedules_updated', (e) => {
          const data = JSON.parse(e.data);
          setLastEvent({ event: 'Schedules Synced', data, time: new Date().toLocaleTimeString() });
          queryClient.invalidateQueries({ queryKey: ['schedules'] });
          queryClient.invalidateQueries({ queryKey: ['patients'] });
        });

        eventSource.addEventListener('pairing_confirmed', (e) => {
          const data = JSON.parse(e.data);
          setLastEvent({ event: 'New Patient Paired', data, time: new Date().toLocaleTimeString() });
          queryClient.invalidateQueries({ queryKey: ['patients'] });
        });

        eventSource.addEventListener('adherence_alert', (e) => {
          const alert = parseAdherenceAlertEvent(e.data);
          if (!alert) return;
          setAdherenceAlerts((prev) => ({
            ...prev,
            [alert.userId]: alert,
          }));
          setLastEvent({ event: 'Adherence Risk Alert', data: alert, time: new Date().toLocaleTimeString() });
          queryClient.invalidateQueries({ queryKey: ['patients'] });
        });

        eventSource.addEventListener('stock_forecast', (e) => {
          const item = parseStockForecastEvent(e.data);
          if (!item) return;
          const { userId, ...forecast } = item;
          setStockForecasts((prev) => ({
            ...prev,
            [userId]: {
              ...(prev[userId] ?? {}),
              [forecast.medicineId]: forecast,
            },
          }));
          setLastEvent({ event: 'Stock Forecast Updated', data: forecast, time: new Date().toLocaleTimeString() });
        });

        eventSource.onerror = () => {
          setIsConnected(false);
          eventSource?.close();
          reconnectTimeout = window.setTimeout(connect, 4000);
        };
      } catch (err) {
        setIsConnected(false);
        reconnectTimeout = window.setTimeout(connect, 5000);
      }
    }

    connect();

    return () => {
      clearTimeout(reconnectTimeout);
      eventSource?.close();
    };
  }, [queryClient]);

  return { isConnected, lastEvent, adherenceAlerts, dismissAdherenceAlert, stockForecasts };
}
