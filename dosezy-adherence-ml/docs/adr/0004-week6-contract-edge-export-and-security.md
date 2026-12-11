# ADR 0004: Week 6 contract, edge export and security hardening

## Status
Accepted

## Context
Week 5 delivered a prototype whose request fields (`initial_stock`, a refill log,
snake_case names) did not match Dosezy's real schemas, loaded a pickle, and had
no authentication. Week 6 prepares offline on-device parity and `v3-development`
backend integration without touching the offline-first `patient/android` release.

## Decisions

### 1. The contract follows the OpenAPI `ScheduleEntry` and `Medicine` schemas
- Field names and the `MedicationStatus` enum are the ones in `api/openapi.yaml`
  (`scheduledDateTime`, `takenAt`, `timesPerDay`, `currentStock`, `refillThreshold`).
- The cloud schema has `currentStock` and `refillThreshold` but no initial stock
  and no refill log, so the refill-delay feature was removed and stock features
  are computed per medicine from `currentStock`. The model was retrained
  (ADR 0002). `tests/test_openapi_contract.py` fails if the spec and the Pydantic
  models drift apart.
- Privacy by allow-list: `medicationName`, `doseNotes`, `skipReason`, dosage and
  all profile fields are rejected with HTTP 422 (never silently ignored), and
  validation errors never echo submitted values. Alert payloads contain only
  the user id, probability, tier, a message and reasons.

### 2. The winning model is exported as plain weights
- Logistic regression + Platt scaling (5 calibration members) is exported to
  `models/adherence_weights.json` with a `.sha256` file. Serving evaluates it
  in pure Python (`edge_model.py`): no pickle, no scikit-learn, no numpy.
- A zero-dependency Kotlin scorer (`edge/kotlin`) does the same arithmetic.
  132 shared vectors (random patients, extremes, and vectors placed 1e-6 either
  side of the 0.3 and 0.7 tier boundaries) must match scikit-learn, the Python
  scorer and Kotlin to 1e-9. Measured maximum difference: 2.2e-16.
- Tiers: Low below 0.3, Moderate from 0.3 to 0.7 inclusive, High above 0.7.
- The Kotlin code lives inside `dosezy-adherence-ml/edge/kotlin` for now. It is
  not wired into `patient/android`, so the v2.5.x release track is unchanged.
  Computing the feature vector on the phone from Room data is future work.

### 3. Integrity and authentication
- The weights loader checks the file against its `.sha256` sidecar and, if
  `ADHERENCE_WEIGHTS_SHA256` is set, against that pinned value. The sidecar alone
  only catches accidental damage; someone who can edit both files can forge them.
  The pinned value in deployment config is what protects against that.
- The service refuses to start without `ADHERENCE_SERVICE_TOKEN` (at least 16
  characters) or with weights that fail verification. Scoring requires
  `Authorization: Bearer <token>`, compared in constant time, and the token is
  checked before the body is validated. `/health` reveals nothing. Interactive
  docs are disabled.

### 4. Internal-only deployment and the server hook
- `docker-compose.yml` adds the service under the opt-in `adherence` profile
  with no published port, only an `internal: true` network, a read-only
  filesystem, dropped capabilities and a non-root user.
- `server/src/services/adherenceService.ts` is called after dose logs sync. It
  is off unless the URL and token are set, never blocks or fails a sync, reads
  only an explicit list of columns, and notifies only caregivers with a
  CONFIRMED pairing whose sharing scope shares adherence data, through a new
  targeted `sendToCaregivers` (never `broadcast`). Alerts have a cooldown.

## Limitations
- Traffic between the server and the service is plain HTTP on the internal
  Compose network. Use TLS or a service mesh if the services are ever split
  across hosts. There is a single shared token with no rotation mechanism.
- The cloud stores times as the clients send them. The service keeps the
  written wall-clock time, so weekday/weekend features are only as local as the
  timestamps clients upload.
- One unit per taken dose is assumed for stock. `AS_NEEDED` schedules and
  per-dose dosages are not modelled.
- The server's `TAKEN` status is mapped to on-time or late with a 30 minute rule.
- The Docker build and compose file were not run in the environment where this
  was written (no Docker available); only their structure is tested.
- All model results still come from simulated cohorts (ADR 0001).
