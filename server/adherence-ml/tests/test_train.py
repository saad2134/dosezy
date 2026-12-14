"""Tests for Task 5.2 training, calibration and out-of-fold validation."""

import numpy as np
import pandas as pd
import pytest

from adherence.features import FEATURE_COLUMNS
from adherence.simulate import CohortConfig
from adherence.train import (
    benchmark,
    get_models,
    make_dataset,
    out_of_fold,
    plot_calibration,
    wrap,
)

SMALL = CohortConfig(n_patients=90, history_days=30, label_days=7, seed=7)


@pytest.fixture(scope="module")
def small_data():
    return make_dataset(SMALL)


# ---------------------------------------------------------------- positive

def test_dataset_is_aligned_and_complete(small_data):
    X, y = small_data
    assert list(X.columns) == FEATURE_COLUMNS
    assert X.index.equals(y.index)
    assert not X.isna().any().any()
    assert set(y.unique()) <= {0, 1}


def test_out_of_fold_probabilities_are_valid(small_data):
    X, y = small_data
    oof = out_of_fold(get_models(7)["logistic"], X, y, n_splits=3, seed=7)
    assert len(oof) == len(y)
    assert ((oof >= 0) & (oof <= 1)).all()


def test_benchmark_reports_every_model_and_calibration(small_data):
    X, y = small_data
    table, preds = benchmark(X, y, seed=7, n_splits=3)
    assert len(table) == 9
    assert set(table["calibration"]) == {"raw", "isotonic", "sigmoid"}
    assert table["roc_auc"].between(0, 1).all()
    assert table["brier"].between(0, 1).all()
    assert set(preds) == {f"{m}/{c}" for m in get_models() for c in
                          ("raw", "isotonic", "sigmoid")}


def test_calibration_plot_is_written(small_data, tmp_path):
    X, y = small_data
    oof = out_of_fold(wrap(get_models(7)["lightgbm"], "sigmoid"), X, y, 3, 7)
    selected = out_of_fold(wrap(get_models(7)["logistic"], "sigmoid"), X, y, 3, 7)
    out = tmp_path / "figs" / "cal.png"
    plot_calibration(y, {"lightgbm/sigmoid": oof, "logistic/sigmoid": selected}, out)
    assert out.exists() and out.stat().st_size > 0


# ---------------------------------------------------------------- negative

@pytest.mark.negative
def test_empty_cohort_raises_clear_error():
    with pytest.raises(ValueError, match="no patients"):
        make_dataset(CohortConfig(n_patients=0))


@pytest.mark.negative
def test_single_class_labels_raise():
    X = pd.DataFrame(np.random.default_rng(0).normal(size=(60, 3)),
                     columns=["a", "b", "c"])
    y = pd.Series(np.zeros(60, dtype=int))
    with pytest.raises(ValueError):
        out_of_fold(get_models(1)["logistic"], X, y, n_splits=3, seed=1)


@pytest.mark.negative
def test_too_few_samples_for_folds_raises():
    X = pd.DataFrame({"a": [0.1, 0.2, 0.3, 0.4]})
    y = pd.Series([0, 1, 0, 1])
    with pytest.raises(ValueError):
        out_of_fold(get_models(1)["logistic"], X, y, n_splits=5, seed=1)


@pytest.mark.negative
def test_unknown_calibration_method_is_rejected(small_data):
    X, y = small_data
    with pytest.raises(ValueError):
        wrap(get_models(7)["logistic"], "bogus").fit(X, y)  # type: ignore
