import { AdherenceAlertEvent, CaregiverPatientSummary, Medicine } from '../api/types';
import { MaterialIcon } from './MaterialIcon';

interface MedicalAlertsProps {
  patient: CaregiverPatientSummary;
  medicines: Medicine[];
  adherenceAlert?: AdherenceAlertEvent | null;
  onDismissAdherenceAlert?: () => void;
}

export const MedicalAlerts: React.FC<MedicalAlertsProps> = ({
  patient,
  medicines,
  adherenceAlert = null,
  onDismissAdherenceAlert,
}) => {
  const lowStockMeds = medicines.filter(
    m => m.stockCount !== null && m.stockCount !== undefined && m.stockCount <= (m.refillReminderThreshold || 5)
  );

  return (
    <div className="space-y-6">

      {/* Live Adherence Risk Alert Card (from optional dosezy-adherence-ml SSE stream) */}
      {adherenceAlert && (
        <div className="glass-card p-6 rounded-3xl border border-amber-500/35 bg-amber-500/[0.06]">
          <div className="flex items-start justify-between gap-3 mb-3">
            <div className="flex items-center space-x-2 text-amber-300">
              <MaterialIcon name="warning" filled className="text-xl" />
              <div>
                <h3 className="text-base font-bold text-white font-display">
                  Adherence Risk Alert
                </h3>
                <span className="text-[10px] font-mono uppercase text-amber-300">
                  {adherenceAlert.riskTier} Risk ({Math.round(adherenceAlert.riskProbability * 100)}%)
                </span>
              </div>
            </div>
            {onDismissAdherenceAlert && (
              <button
                type="button"
                onClick={onDismissAdherenceAlert}
                className="px-2.5 py-1 rounded-lg text-[11px] font-medium bg-white/5 hover:bg-white/10 text-neutral-300 border border-white/10 transition-colors cursor-pointer"
              >
                Dismiss
              </button>
            )}
          </div>

          <p className="text-xs text-neutral-200 leading-relaxed">
            {adherenceAlert.message}
          </p>

          {adherenceAlert.reasons.length > 0 && (
            <ul className="mt-3 space-y-1 text-[11px] text-amber-200/90 font-mono">
              {adherenceAlert.reasons.map((reason, idx) => (
                <li key={idx}>• {reason}</li>
              ))}
            </ul>
          )}

          <p className="mt-3 pt-2.5 border-t border-white/10 text-[10px] text-neutral-400">
            Non-diagnostic pattern indicator. Medication names are omitted for privacy.
          </p>
        </div>
      )}
      
      {/* Emergency & Clinical Safety Card */}
      <div className="glass-card p-6 rounded-3xl border border-red-500/20">
        <div className="flex items-center space-x-2 text-red-400 mb-4">
          <MaterialIcon name="health_and_safety" filled className="text-xl" />
          <h3 className="text-base font-bold text-white font-display">
            Emergency & Safety Profile
          </h3>
        </div>

        <div className="space-y-4 text-xs">
          
          {/* Allergies */}
          <div>
            <span className="text-neutral-400 font-mono uppercase block text-[10px]">
              Known Drug Allergies
            </span>
            <p className="text-red-300 font-semibold mt-0.5">
              {patient.allergies || 'No documented drug allergies'}
            </p>
          </div>

          {/* Chronic Conditions */}
          <div>
            <span className="text-neutral-400 font-mono uppercase block text-[10px]">
              Chronic Medical Conditions
            </span>
            <p className="text-neutral-200 mt-0.5">
              {patient.chronicConditions || 'None documented'}
            </p>
          </div>

          {/* Emergency Contact */}
          {patient.emergencyContactName && (
            <div className="pt-3 border-t border-white/5 flex items-center justify-between">
              <div>
                <span className="text-neutral-400 font-mono uppercase block text-[10px]">
                  Emergency Contact
                </span>
                <span className="text-white font-semibold block mt-0.5">
                  {patient.emergencyContactName}
                </span>
              </div>

              {patient.emergencyContactPhone && (
                <a
                  href={`tel:${patient.emergencyContactPhone}`}
                  className="px-3 py-1.5 rounded-xl bg-red-500/20 text-red-300 border border-red-500/30 hover:bg-red-500/30 text-xs font-bold flex items-center space-x-1.5 transition-all"
                >
                  <MaterialIcon name="call" className="text-sm" />
                  <span>Call</span>
                </a>
              )}
            </div>
          )}

        </div>
      </div>

      {/* Refill / Stock Warnings */}
      {lowStockMeds.length > 0 && (
        <div className="glass-card p-6 rounded-3xl border border-amber-500/20">
          <div className="flex items-center space-x-2 text-amber-400 mb-3">
            <MaterialIcon name="inventory_2" filled className="text-lg" />
            <h3 className="text-base font-bold text-white font-display">
              Prescription Refill Alerts
            </h3>
          </div>

          <div className="space-y-2.5">
            {lowStockMeds.map(m => (
              <div key={m.id} className="p-3 rounded-xl bg-white/[0.02] border border-amber-500/10 flex items-center justify-between text-xs">
                <div>
                  <span className="font-bold text-white block">{m.name}</span>
                  <span className="text-neutral-400 text-[11px] font-mono">
                    Threshold: {m.refillReminderThreshold} units
                  </span>
                </div>
                <span className="px-2.5 py-1 rounded-full text-xs font-mono font-bold bg-amber-500/20 text-amber-300 border border-amber-500/30">
                  {m.stockCount} Left
                </span>
              </div>
            ))}
          </div>
        </div>
      )}

    </div>
  );
};
