# ADR 0002: Model selection and calibration

## Status
Accepted

## Context
Task 5.2 asks for out-of-fold ROC-AUC >= 0.84 and Brier score <= 0.12, with
calibrated probabilities. The data is simulated (see ADR 0001).

## Results (400 patients, 5-fold out-of-fold, seed 42, noise 1.0)

Features are the Week 6 set (no refill-delay feature, see ADR 0004).

| model | calibration | ROC-AUC | Brier |
|---|---|---|---|
| logistic | raw | 0.9464 | 0.0913 |
| logistic | isotonic | 0.9384 | 0.0934 |
| logistic | sigmoid (Platt) | 0.9466 | 0.0924 |
| random_forest | raw | 0.9406 | 0.0930 |
| random_forest | isotonic | 0.9361 | 0.0958 |
| random_forest | sigmoid | 0.9412 | 0.0941 |
| lightgbm | raw | 0.9316 | 0.1252 (misses the 0.12 target) |
| lightgbm | isotonic | 0.9357 | 0.0975 |
| lightgbm | sigmoid | 0.9360 | 0.0988 |

Noise sweep (generator noise 0.5, 1.0, 1.5, 2.0): the best model per level had
ROC-AUC between 0.929 and 0.950 and Brier between 0.081 and 0.102. Both targets
were met at every level by the best model.

## Decision
Use logistic regression with Platt (sigmoid) calibration. This is the model in
`model_store.py` that the API loads.

Reasons:
- Every model and calibration variant meets both targets, so accuracy does not
  decide the choice. The gaps between the best models are tiny (about 0.001 in
  Brier score on this run).
- The API has a 20 ms budget. Logistic regression is the cheapest and simplest
  to run, and its coefficients are easy to read and explain.
- The task requires calibration, and Platt scaling on logistic regression is
  simple. It gave ROC-AUC 0.9466 and Brier 0.0924. Raw logistic regression had
  a slightly lower Brier (0.0913); I still calibrate because the task requires
  calibrated probabilities and the difference is small.
- LightGBM shows why calibration matters: its raw Brier score of 0.1252 misses
  the 0.12 target, and Platt scaling brings it to 0.0988.

I did not pick random forest even though its numbers are close: it is a
slower, harder to explain model, and it cannot be exported as a handful of
weights for the phone (ADR 0004).

## Limitations
- The main table uses one random seed. I cannot claim that one model is truly
  better than another from it. I chose by speed and simplicity.
- The simulator creates the history and the future from the same hidden traits,
  so the task is easy. These results do not show real-world performance.
