# ADR 0001: Train on simulated patient cohorts

## Status
Draft (fill in before the PR)

## Context
Dosezy is offline-first and collects no data, so no real adherence logs exist.

## Decision
Generate cohorts with `adherence.simulate`. Each patient has latent traits
(reliability, weekend drop, timing noise). The label is non-adherence above 25%
in the 14 days after `as_of`. Features only use data before `as_of`.

## Consequences
- ROC-AUC and Brier score depend on the generator noise (`CohortConfig.noise`).
  Report results at several noise levels, not just the best one.
- Metrics on simulated data do not prove real-world performance.

## Alternatives considered
TODO: public adherence datasets, hand-written rules only.
