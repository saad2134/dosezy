import type { StockForecastAlert } from '../api/types';
import { MaterialIcon } from './MaterialIcon';

export interface QuickRefillAlertProps {
  forecast: StockForecastAlert | null;
  loading?: boolean;
  error?: string | null;
  index?: number;
  total?: number;
}

function formatOpaqueMedicineRef(medicineId: string): string {
  const trimmed = medicineId.trim();
  if (trimmed.length <= 6) return trimmed;
  return `...${trimmed.slice(-4)}`;
}

const urgencyStyle: Record<StockForecastAlert['urgency'], string> = {
  LOW: 'border-emerald-500/25 bg-emerald-500/[0.05] text-emerald-300',
  MEDIUM: 'border-amber-500/25 bg-amber-500/[0.05] text-amber-300',
  HIGH: 'border-orange-500/30 bg-orange-500/[0.06] text-orange-300',
  CRITICAL: 'border-red-500/35 bg-red-500/[0.06] text-red-300',
};

export const QuickRefillAlert: React.FC<QuickRefillAlertProps> = ({
  forecast,
  loading = false,
  error = null,
  index,
  total,
}) => {
  const hasPosition = typeof index === 'number' && typeof total === 'number' && total > 0;
  return (
    <section className={`glass-card p-6 rounded-3xl border ${forecast ? urgencyStyle[forecast.urgency] : 'border-white/10'}`} aria-live="polite">
      <div className="flex items-center space-x-2 mb-3">
        <MaterialIcon name="inventory_2" filled className="text-lg" />
        <h3 className="text-base font-bold text-white font-display">Quick Refill Forecast</h3>
      </div>
      {loading ? <p className="text-xs text-neutral-300">Checking stock forecast…</p> : null}
      {!loading && error ? <p role="alert" className="text-xs text-neutral-300">Refill forecast is temporarily unavailable.</p> : null}
      {!loading && !error && !forecast ? <p className="text-xs text-neutral-400">No refill forecast is available.</p> : null}
      {!loading && !error && forecast ? (
        <div className="space-y-2 text-xs">
          <p className="font-mono text-[11px] text-neutral-300">
            {hasPosition ? `Medicine ${index + 1} of ${total} · ` : ''}
            Ref #{formatOpaqueMedicineRef(forecast.medicineId)}
          </p>
          <p className="text-neutral-200">Predicted stockout: <strong>{forecast.p10}-{forecast.p90} days</strong> (median {forecast.p50} days)</p>
          <p className="font-mono">Urgency: <strong>{forecast.urgency}</strong></p>
          <p className="text-neutral-200">Recommended refill by: <strong>{forecast.refill_by ? new Date(`${forecast.refill_by}T00:00:00`).toLocaleDateString() : 'now'}</strong></p>
          {!forecast.has_history && <p className="text-neutral-400">Cold start: there is not enough dose history yet, so treat this estimate as provisional.</p>}
          {forecast.warnings.length > 0 && (
            <ul className="space-y-1 text-neutral-400" aria-label="Forecast notes">
              {forecast.warnings.map((warning, index) => <li key={`${index}-${warning}`}>{warning}</li>)}
            </ul>
          )}
        </div>
      ) : null}
      <p className="mt-3 pt-2.5 border-t border-white/10 text-[10px] text-neutral-400">Forecasts use an opaque medicine ID and omit medication names.</p>
    </section>
  );
};
