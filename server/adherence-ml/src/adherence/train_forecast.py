"""Evaluate and calibrate stockout intervals on reproducible synthetic data."""
from __future__ import annotations

import hashlib
import json
from datetime import datetime, timedelta, timezone
from pathlib import Path

import numpy as np

from .forecast import classify_regime, forecast, load_weights
from .schema import DoseObservation, StockForecastRequest

COHORTS = ("regular", "high-skip", "fractional-dose", "PRN-heavy")
TARGET_COVERAGE = 0.80


def _pinball(actual: np.ndarray, predicted: np.ndarray, quantile: float) -> float:
    error = actual - predicted
    return float(np.mean(np.maximum(quantile * error, (quantile - 1) * error)))


def _cohort_samples(
    rng: np.random.Generator, cohort: str, count: int
) -> tuple[np.ndarray, list[tuple[float, list[float], float]]]:
    rows = []
    samples: list[tuple[float, list[float], float]] = []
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
        samples.append((stock, observed, actual))
    return np.asarray(rows, dtype=float), samples


def _cohort_rows(rng: np.random.Generator, cohort: str, count: int) -> np.ndarray:
    rows, _ = _cohort_samples(rng, cohort, count)
    return rows


def _calibrate_split(train: np.ndarray, calibration: np.ndarray) -> dict[str, float]:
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


def _calibrate(rows: np.ndarray) -> dict[str, float]:
    return _calibrate_split(rows[:100], rows[100:175])


def _make_request(
    idx: int, stock: float, observed: list[float], as_of: datetime
) -> StockForecastRequest:
    doses = [
        DoseObservation(
            day=as_of - timedelta(days=len(observed) - 1 - day_idx),
            status="TAKEN_ON_TIME" if amount > 0 else "SKIPPED",
            amount=amount if amount > 0 else 1.0,
        )
        for day_idx, amount in enumerate(observed)
    ]
    return StockForecastRequest(
        medicineId=f"eval-{idx}",
        currentStock=stock,
        lead_time_days=2.0,
        asOf=as_of,
        doses=doses,
    )


def run(seed: int = 17, n: int = 250) -> dict[str, dict[str, float]]:
    rng = np.random.default_rng(seed)
    datasets: dict[str, np.ndarray] = {}
    samples_by_cohort: dict[str, list[tuple[float, list[float], float]]] = {}
    for name in COHORTS:
        rows, samples = _cohort_samples(rng, name, n)
        datasets[name] = rows
        samples_by_cohort[name] = samples
    pooled_train = np.concatenate([datasets[name][:100] for name in COHORTS], axis=0)
    pooled_cal = np.concatenate([datasets[name][100:175] for name in COHORTS], axis=0)
    pooled = _calibrate_split(pooled_train, pooled_cal)
    # Mondrian split conformal calibration per router-assigned regime so held-out
    # conditional coverage reflects the exact inference-time routing policy.
    routed_train: dict[str, list[tuple[float, float]]] = {name: [] for name in COHORTS}
    routed_cal: dict[str, list[tuple[float, float]]] = {name: [] for name in COHORTS}
    for name in COHORTS:
        for row, (_, observed, _) in zip(datasets[name][:100], samples_by_cohort[name][:100]):
            regime = classify_regime(observed)
            if regime in routed_train:
                routed_train[regime].append((float(row[0]), float(row[1])))
        for row, (_, observed, _) in zip(datasets[name][100:175], samples_by_cohort[name][100:175]):
            regime = classify_regime(observed)
            if regime in routed_cal:
                routed_cal[regime].append((float(row[0]), float(row[1])))
    calibrations = {}
    for name in COHORTS:
        if len(routed_train[name]) >= 10 and len(routed_cal[name]) >= 10:
            calibrations[name] = _calibrate_split(
                np.asarray(routed_train[name], dtype=float),
                np.asarray(routed_cal[name], dtype=float),
            )
        else:
            calibrations[name] = _calibrate(datasets[name])
    output = Path(__file__).resolve().parents[2] / "models" / "stock_forecast_weights.json"
    raw = (json.dumps({"cohorts": calibrations, "pooled": pooled,
                       "method": "split_conformal_v1"},
                      sort_keys=True, separators=(",", ":")) + "\n").encode()
    output.write_bytes(raw)
    Path(str(output) + ".sha256").write_text(hashlib.sha256(raw).hexdigest() + "\n",
                                             encoding="utf-8")
    loaded = load_weights(output)
    as_of = datetime(2026, 10, 30, tzinfo=timezone.utc)
    pooled_actuals: list[float] = []
    pooled_p10: list[float] = []
    pooled_p50: list[float] = []
    pooled_p90: list[float] = []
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
        cohort_actuals: list[float] = []
        cohort_p10: list[float] = []
        cohort_p90: list[float] = []
        for idx, (stock, observed, target) in enumerate(samples_by_cohort[name][175:]):
            pred = forecast(_make_request(idx, stock, observed, as_of), loaded)
            cohort_actuals.append(target)
            cohort_p10.append(pred.p10)
            cohort_p90.append(pred.p90)
            pooled_p50.append(pred.p50)
        ca = np.asarray(cohort_actuals, dtype=float)
        cp10 = np.asarray(cohort_p10, dtype=float)
        cp90 = np.asarray(cohort_p90, dtype=float)
        prod_cov = float(np.mean((ca >= cp10) & (ca <= cp90)))
        print(f"{name} (regime_routed_production): interval_coverage={prod_cov:.3f}")
        pooled_actuals.extend(cohort_actuals)
        pooled_p10.extend(cohort_p10)
        pooled_p90.extend(cohort_p90)
    pa = np.asarray(pooled_actuals, dtype=float)
    pp10 = np.asarray(pooled_p10, dtype=float)
    pp50 = np.asarray(pooled_p50, dtype=float)
    pp90 = np.asarray(pooled_p90, dtype=float)
    pooled_coverage = float(np.mean((pa >= pp10) & (pa <= pp90)))
    pooled_losses = (_pinball(pa, pp10, .1), _pinball(pa, pp50, .5),
                     _pinball(pa, pp90, .9))
    print(f"overall (regime_routed_production): "
          f"interval_coverage={pooled_coverage:.3f} "
          f"pinball_p10={pooled_losses[0]:.3f} pinball_p50={pooled_losses[1]:.3f} "
          f"pinball_p90={pooled_losses[2]:.3f}")
    print(f"pooled (fallback): center={loaded['center']:.4f} "
          f"low={loaded['low']:.4f} high={loaded['high']:.4f}")
    return calibrations


def main() -> None:
    run()


if __name__ == "__main__":
    main()
