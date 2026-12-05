# ADR 0001: Train on simulated patient cohorts

## Status
Accepted

## Context
Dosezy is offline-first and privacy-first. It stores everything on the user's
phone and collects no data, so there are no real adherence logs to train on.
The Week 5 task also asks for models trained on simulated patient cohorts.

## Decision
Generate fake patients with `adherence.simulate` (`simulate_cohort`).

- Each patient has hidden traits: how reliable they are, how much worse they
  are on weekends, and how much their dose times vary.
- For every scheduled dose, the code randomly decides if it was taken on time,
  taken late, skipped or missed. Reliable patients take more doses.
- Medicines, stock and refill dates are also generated. The fields match the
  app's `ScheduleEntry` and `Medicine` models.
- The label is 1 if the patient misses more than 25% of doses in the 14 days
  after the history ends, otherwise 0.
- Features only use data before the cut-off date (`as_of`), so the future
  cannot leak into the features.

## Consequences
- The ROC-AUC and Brier numbers depend on how noisy the generator is
  (`CohortConfig.noise`). I report results at four noise levels, not only one.
- Past behaviour and future behaviour come from the same hidden traits, so the
  task is easier than it would be with real patients. Meeting the targets here
  does not prove the model works on real patients.

## Alternatives considered
- **Public adherence datasets:** I did not search for or evaluate any in this
  sprint. Such a dataset may not have Dosezy's fields (scheduled time, status,
  taken time, stock, refills), so using one could need extra mapping work.
  Testing on real data is future work.
- **Real data from Dosezy users:** not possible now. The app collects no
  data, and starting to collect it would change its privacy design.
- **Simple rules only (for example "more than 30% skipped means high risk"):**
  a rule gives a label but no probability. The task needs probabilities that
  can be calibrated and checked with the Brier score.
