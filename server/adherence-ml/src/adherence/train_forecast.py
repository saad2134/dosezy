"""Evaluate and calibrate stockout intervals on reproducible synthetic data."""
from __future__ import annotations

import hashlib
import json
from pathlib import Path

import numpy as np

COHORTS = ("regular", "high-skip", "fractional-dose", "PRN-heavy")
TARGET_COVERAGE = 0.80


def _pinball(actual: np.ndarray, predicted: np.ndarray, quantile: float) -> float:
    error = actual - predicted
    return float(np.mean(np.maximum(quantile * error, (quantile - 1) * error)))


def _cohort_rows(rng: np.random.Generator, cohort: str, count: int):
    rows = []
    for _ in range(count):
        base = {"regular": 1.0, "high-skip": 0.55,
                "fractional-dose": 0.7, "PRN-heavy": 0.5}[cohort]
        stock = float(rng.integers(8, 35))
        true_daily = {"regular": base, "high-skip": base * 0.6,
                      "fractional-dose": 0.625, "PRN-heavy": 0.6}[cohort]
        observed = []
        for _day in range(30):
            if cohort == "high-skip" and rng.random() < 0.4:
                observed.append(0.0)
            elif cohort == "PRN-heavy" and rng.random() < 0.7:
                observed.append(0.0)
            elif cohort == "fractional-dose":
                observed.append(float(rng.choice([0.25, 0.5, 0.75, 1.0])))
            elif cohort == "PRN-heavy":
                observed.append(float(rng.integers(1, 4)))
            else:
                observed.append(base)
        # Independent day-to-day variability gives a known latent rate and target.
        observed_values = np.asarray(observed, dtype=float)
        actual = stock / max(true_daily, 0.01)
        center = stock / max(float(np.mean(observed_values)), 0.01)
        rows.append((center, actual))
    return np.asarray(rows, dtype=float)


def _calibrate(rows: np.ndarray) -> dict[str, float]:
    train, calibration = rows[:100], rows[100:175]
    # Fit the center on training data, then use held-out calibration residuals.
    center_scale = float(np.median(train[:, 1] / train[:, 0]))
    actual = calibration[:, 1]
    center = calibration[:, 0] * center_scale
    # Split conformal order statistic for an 80% central interval.
    alpha = 1 - TARGET_COVERAGE
    rank = min(len(actual), int(np.ceil((len(actual) + 1) * (1 - alpha)))) - 1
    residual = np.sort(np.abs(actual - center) / np.maximum(center, 1e-9))
    radius = float(residual[rank])
    return {"center": center_scale, "low": radius, "high": radius}


def run(seed: int = 17, n: int = 250) -> dict[str, dict[str, float]]:
    rng = np.random.default_rng(seed)
    datasets = {name: _cohort_rows(rng, name, n) for name in COHORTS}
    calibrations = {name: _calibrate(datasets[name]) for name in COHORTS}
    output = Path(__file__).resolve().parents[2] / "models" / "stock_forecast_weights.json"
    raw = (json.dumps({"cohorts": calibrations, "method": "split_conformal_v1"},
                      sort_keys=True, separators=(",", ":")) + "\n").encode()
    output.write_bytes(raw)
    Path(str(output) + ".sha256").write_text(hashlib.sha256(raw).hexdigest() + "\n",
                                             encoding="utf-8")
    for name in COHORTS:
        rows = datasets[name]
        # Fixed, disjoint train/calibration/test partitions for the reported test.
        test = rows[175:]
        params = calibrations[name]
        center = test[:, 0] * params["center"]
        p10 = np.maximum(0, center * (1 - params["low"]))
        p50 = center
        p90 = center * (1 + params["high"])
        actual = test[:, 1]
        coverage = float(np.mean((actual >= p10) & (actual <= p90)))
        losses = (_pinball(actual, p10, .1), _pinball(actual, p50, .5),
                  _pinball(actual, p90, .9))
        print(f"{name}: interval_coverage={coverage:.3f} "
              f"pinball_p10={losses[0]:.3f} pinball_p50={losses[1]:.3f} "
              f"pinball_p90={losses[2]:.3f}")
    return calibrations


def main() -> None:
    run()


if __name__ == "__main__":
    main()
