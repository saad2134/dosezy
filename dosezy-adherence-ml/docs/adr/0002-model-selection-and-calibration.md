# ADR 0002: Model selection and calibration

## Status
Draft (confirm the decision, then fill in latency after Task 5.4)

## Context
Task 5.2 requires out-of-fold ROC-AUC >= 0.84 and Brier <= 0.12, with
calibrated probabilities. Data is simulated (see ADR 0001).

## Results (400 patients, 5-fold out-of-fold, seed 42, noise 1.0)

| model | calibration | ROC-AUC | Brier |
|---|---|---|---|
| logistic | raw | 0.9459 | 0.0891 |
| logistic | isotonic | 0.9414 | 0.0892 |
| logistic | sigmoid (Platt) | 0.9478 | 0.0893 |
| random_forest | raw | 0.9471 | 0.0886 |
| random_forest | isotonic | 0.9449 | 0.0885 |
| random_forest | sigmoid | 0.9457 | 0.0902 |
| lightgbm | raw | 0.9375 | 0.1194 |
| lightgbm | isotonic | 0.9349 | 0.0962 |
| lightgbm | sigmoid | 0.9400 | 0.0953 |

All variants meet both targets. Calibration matters most for LightGBM
(Brier 0.1194 raw -> 0.0953 with Platt scaling). Logistic regression and
random forest were already close to calibrated.

Noise sweep (generator noise 0.5 / 1.0 / 1.5 / 2.0): best out-of-fold ROC-AUC
stays between 0.924 and 0.954 and Brier between 0.078 and 0.109.

## Decision
TODO (choose one and justify). Differences between logistic and random forest
are within fold-to-fold noise, so latency (< 20 ms) and simplicity should
decide. Candidate: logistic regression with Platt scaling.

## Limitations
- The label and the features come from the same simulated traits, so the task
  is easier than real patient data. Passing these targets here does not show
  they would be met on real logs.
- Results from a single seed; report variance across seeds before claiming a
  winner.
