"""Task 5.2: calibrated classifiers and out-of-fold validation.

Every reported number comes from out-of-fold predictions: each patient is
scored by a model that never saw them. Calibration (isotonic or Platt/sigmoid)
is fitted on the training part of each fold only.
"""

from __future__ import annotations

from dataclasses import replace
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd
from lightgbm import LGBMClassifier
from sklearn.base import BaseEstimator
from sklearn.calibration import CalibratedClassifierCV
from sklearn.ensemble import RandomForestClassifier
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import brier_score_loss, roc_auc_score
from sklearn.model_selection import StratifiedKFold
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

from .features import FEATURE_COLUMNS, build_features
from .simulate import CohortConfig, simulate_cohort

AUC_TARGET = 0.84
BRIER_TARGET = 0.12


def make_dataset(config: CohortConfig) -> tuple[pd.DataFrame, pd.Series]:
    """Simulate a cohort and return (features, label) aligned by patient."""
    logs, medicines, refills, labels, as_of = simulate_cohort(config)
    features = build_features(logs, medicines, refills, as_of)
    if features.empty:
        raise ValueError("Cohort has no patients; increase n_patients")
    y = labels.set_index("patient_id")["non_adherent"].reindex(features.index)
    if y.isna().any():
        raise ValueError("Some patients have no label")
    return features[FEATURE_COLUMNS], y.astype(int)


def get_models(seed: int = 42) -> dict[str, BaseEstimator]:
    return {
        "logistic": make_pipeline(
            StandardScaler(), LogisticRegression(max_iter=1000, random_state=seed)
        ),
        "random_forest": RandomForestClassifier(
            n_estimators=200, min_samples_leaf=5, random_state=seed, n_jobs=-1
        ),
        "lightgbm": LGBMClassifier(
            n_estimators=200, learning_rate=0.05, num_leaves=15,
            min_child_samples=10, subsample=0.8, subsample_freq=1,
            random_state=seed, verbose=-1,
        ),
    }


def wrap(model: BaseEstimator, method: str | None) -> BaseEstimator:
    """method: None (raw), 'isotonic', or 'sigmoid' (Platt scaling)."""
    if method is None:
        return model
    return CalibratedClassifierCV(model, method=method, cv=3)


def _clone(model: BaseEstimator) -> BaseEstimator:
    from sklearn.base import clone
    return clone(model)


def out_of_fold(model: BaseEstimator, X: pd.DataFrame, y: pd.Series,
                n_splits: int = 5, seed: int = 42) -> np.ndarray:
    """Out-of-fold probability of the positive class for every row."""
    oof = np.zeros(len(y))
    skf = StratifiedKFold(n_splits=n_splits, shuffle=True, random_state=seed)
    for train_idx, val_idx in skf.split(X, y):
        m = _clone(model)
        m.fit(X.iloc[train_idx], y.iloc[train_idx])  # type: ignore[attr-defined]
        oof[val_idx] = m.predict_proba(X.iloc[val_idx])[:, 1]  # type: ignore[attr-defined]
    return oof


def benchmark(X: pd.DataFrame, y: pd.Series, seed: int = 42,
              n_splits: int = 5) -> tuple[pd.DataFrame, dict[str, np.ndarray]]:
    """Out-of-fold ROC-AUC and Brier for each model and calibration method."""
    rows: list[dict[str, Any]] = []
    preds: dict[str, np.ndarray] = {}
    for name, model in get_models(seed).items():
        for method in (None, "isotonic", "sigmoid"):
            key = f"{name}/{method or 'raw'}"
            oof = out_of_fold(wrap(model, method), X, y, n_splits, seed)
            preds[key] = oof
            rows.append({
                "model": name, "calibration": method or "raw",
                "roc_auc": roc_auc_score(y, oof),
                "brier": brier_score_loss(y, oof),
            })
    table = pd.DataFrame(rows)
    table["meets_targets"] = (table["roc_auc"] >= AUC_TARGET) & (
        table["brier"] <= BRIER_TARGET)
    return table, preds


def noise_sweep(base: CohortConfig, noise_levels: tuple[float, ...] = (0.5, 1.0, 1.5, 2.0),
                ) -> pd.DataFrame:
    """Best calibrated result at several generator noise levels.

    Simulated data makes the metrics depend on how noisy the generator is, so
    always report the sweep, not a single favourable setting.
    """
    rows = []
    for noise in noise_levels:
        X, y = make_dataset(replace(base, noise=noise))
        table, _ = benchmark(X, y, seed=base.seed)
        best = table.sort_values("brier").iloc[0]
        rows.append({"noise": noise, "positive_rate": float(y.mean()),
                     "best": f"{best['model']}/{best['calibration']}",
                     "roc_auc": best["roc_auc"], "brier": best["brier"]})
    return pd.DataFrame(rows)


SELECTED_MODEL = "logistic/sigmoid"  # the model the API serves
PLOTTED = [SELECTED_MODEL, "lightgbm/raw", "lightgbm/sigmoid"]


def plot_calibration(y: pd.Series, preds: dict[str, np.ndarray], path: Path) -> None:
    """Reliability curves: the selected model plus LightGBM before/after calibration."""
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    from sklearn.calibration import calibration_curve

    keys = [k for k in PLOTTED if k in preds] or list(preds)
    fig, ax = plt.subplots(figsize=(6, 6))
    ax.plot([0, 1], [0, 1], "k--", label="perfectly calibrated")
    for key in keys:
        frac, mean = calibration_curve(y, preds[key], n_bins=10, strategy="quantile")
        selected = key == SELECTED_MODEL
        ax.plot(mean, frac, marker="o", linewidth=3 if selected else 1.5,
                label=f"{key} (selected)" if selected else key)
    ax.set_xlabel("Mean predicted probability")
    ax.set_ylabel("Observed non-adherence rate")
    ax.set_title("Calibration (out-of-fold)")
    ax.legend()
    path.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(path, dpi=150, bbox_inches="tight")
    plt.close(fig)


def main() -> None:
    config = CohortConfig()
    X, y = make_dataset(config)
    table, preds = benchmark(X, y, seed=config.seed)
    print(f"patients={len(y)}  positive_rate={y.mean():.3f}")
    print(table.round(4).to_string(index=False))
    plot_calibration(y, preds, Path("docs/figures/calibration.png"))
    print("\nNoise sweep (best model by Brier):")
    print(noise_sweep(config).round(4).to_string(index=False))


if __name__ == "__main__":
    main()
