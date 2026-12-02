# ADR 0003: API design and a pandas-free scoring path

## Status
Accepted

## Context
The API must score one patient in under 20 ms. Feature extraction with pandas
(`build_features`) has a large fixed cost on very small tables, and together
with the model (about 4 ms in `predict_proba`) it leaves little room under
20 ms. `python -m adherence.benchmark` measures the pandas path next to the
serving path on the same patients.

## Decision
- Training keeps the pandas version (`features.py`) as the reference.
- Serving uses `fast_features.single_patient_features`, a pure-Python version
  of the same features for one patient. `fast_features`, `tiers` and `schema`
  do not import pandas or `features.py`; shared constants live in `schema.py`.
- `tests/test_fast_features.py` checks that both versions give the same
  features for 25 simulated patients and for mixed timezone offsets, so they
  cannot drift apart.
- The model is loaded once at startup (`lifespan`), not on every request.
  Training code is imported only if no saved model exists.
- Requests are validated strictly with Pydantic: unknown fields are rejected,
  and lists have a maximum length.
- `as_of` is required. The server cannot know the client's timezone, so it
  never falls back to its own clock.

## Results
Latency is measured by `python -m adherence.benchmark` for the scoring function
and for a full HTTP round trip to a local uvicorn server. The same run writes
`docs/figures/latency.png`, and the PR description reports numbers from that
run. The benchmark also reports how many requests exceeded the 20 ms target.

## Behaviour choices
- No usable history: the API returns 200 with `has_history=false`, a warning,
  and no caregiver alert. A score built from default values could cause false
  alarms.
- Caregiver alerts contain the patient id and reasons only, never medicine
  names, to limit exposure of health data. A High-risk alert always has at
  least one reason (7 and 30 day skips, dose timing, late refills, low stock,
  weekend gap, or a general fallback).
- Timestamps keep the written local wall-clock time (any offset is dropped) in
  both the pandas and the pure-Python path. Mixed offsets are never converted
  to UTC.
- Refill timelines are computed per patient and medicine, so two patients who
  share a `medicine_id` are never mixed.
- If a patient takes no doses, `days_of_stock_left` is capped at 365, so a
  patient who stops taking medicine is not flagged for low stock.

## Limitations
- Latency numbers come from one machine; HTTP is measured on localhost, so
  real network time is not included.
- Stock estimation is coarse: it sums initial stock across all medicines and
  subtracts all taken doses. The Android app tracks a live `currentStock` per
  medicine (deducted when doses are taken), per-dose `dosage` and
  `customDosages`, and `AS_NEEDED` schedules. Before integrating with the app,
  stock should be estimated per medicine from `currentStock`.
- The model file is a joblib pickle tied to library versions. If loading
  fails, the service trains a default model at startup. A safer format should
  be used before any production deployment.
- The endpoint has no authentication and is not deployed.
