# ADR 0003: API design and a pandas-free scoring path

## Status
Accepted

## Context
The API must score one patient in under 20 ms. Feature extraction with pandas
(`build_features`) took about <FILL IN: p50 ms> ms for one 60-event patient on
my machine. pandas has a large fixed cost on very small tables, and together
with the model (about 4 ms) this leaves little room under 20 ms.

## Decision
- Training keeps the pandas version (`features.py`) as the reference.
- Serving uses `fast_features.single_patient_features`, a pure-Python version
  of the same features for one patient.
- `tests/test_fast_features.py` checks that both versions give the same
  features for 25 simulated patients, so they cannot drift apart.
- The model is loaded once at startup (`lifespan`), not on every request.
- Requests are validated strictly with Pydantic: unknown fields are rejected,
  and lists have a maximum length.

## Results (Windows laptop, Python 3.12)
Benchmark, 1000 calls, median request 240 events: p50 3.9 ms, p95 6.7 ms,
p99 9.2 ms, max 22.3 ms.
Ten manual calls to the running API took 6.3 to 13.3 ms. One earlier manual
call took 30.2 ms.
The p95 is well below the 20 ms target, but a few single requests were above
it. I have not investigated the cause. Most of the time is spent in
scikit-learn's `predict_proba` (about 4 ms in my test), not in feature
extraction.

## Behaviour choices
- No usable history: the API returns 200 with `has_history=false`, a warning,
  and no caregiver alert. A score built from default values could cause false
  alarms.
- Caregiver alerts contain the patient id and reasons only, never medicine
  names, to limit exposure of health data.
- Timestamps keep local wall-clock time (timezone dropped), because alarms
  follow the user's daily routine.
- If a patient takes no doses, `days_of_stock_left` is capped at 365, so a
  patient who stops taking medicine is not flagged for low stock.

## Limitations
- Latency is measured on the scoring function. Real HTTP adds a little more.
- The model file is a pickle tied to library versions. If loading fails, the
  service trains a default model at startup.
- The endpoint has no authentication and is not deployed.