# ADR 0003: API design and a pandas-free scoring path

## Status
Draft (confirm and add your own measurements)

## Context
The API must score one patient in under 20 ms. Measured with pandas,
`build_features` alone took ~24 ms (p50) for a 60-event patient, because
pandas has a large fixed cost on tiny frames.

## Decision
- Training keeps the pandas implementation (`features.py`) as the reference.
- Serving uses `fast_features.single_patient_features`, a pure-Python
  implementation of the same features for one patient.
- `tests/test_fast_features.py` asserts both paths agree on 25 simulated
  patients, so the two cannot silently drift apart.
- The model is loaded once at startup (`lifespan`), never per request.
- Requests are validated strictly (Pydantic, `extra="forbid"`, bounded lists).

## Results (laptop-class CPU, 1000 calls, median request 240 events)
p50 4.5 ms, p95 7.2 ms, p99 7.9 ms. Re-run `python -m adherence.benchmark` on
your machine and paste your own numbers and `docs/figures/latency.png`.
Most of the time is sklearn's `predict_proba`; features take well under 1 ms.

## Behaviour choices
- No usable history: respond 200 with `has_history=false`, a warning, and no
  caregiver alert. A score built on defaults would cause false alarms.
- Caregiver payloads contain the patient id and reasons only, never medicine
  names, to limit exposure of health data.
- Timezones: timestamps keep local wall-clock time (tz info dropped), because
  alarms are tied to the user's daily routine.

## Limitations
- Latency measured on the scoring function; real HTTP adds a little more.
- The model file is a pickle tied to library versions. If loading fails, the
  service retrains a default model at startup.
