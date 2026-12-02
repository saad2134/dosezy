"""Final model: logistic regression with Platt (sigmoid) calibration.

Chosen for latency and simplicity; see docs/adr/0002-model-selection-and-
calibration.md. The model is fitted on numpy arrays (no feature-name overhead).
"""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path
from typing import TYPE_CHECKING, Any

import joblib
import numpy as np
from sklearn.calibration import CalibratedClassifierCV
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

from .schema import FEATURE_COLUMNS

if TYPE_CHECKING:
    from .simulate import CohortConfig

DEFAULT_MODEL_PATH = Path(os.environ.get("ADHERENCE_MODEL_PATH",
                                         "artifacts/model.joblib"))
MODEL_VERSION = "0.1.0-logistic-platt"


@dataclass
class ModelBundle:
    model: Any
    feature_columns: list[str]
    version: str
    n_train: int


def train_model(config: CohortConfig | None = None) -> ModelBundle:
    # Imported here so that serving a saved model never imports pandas.
    from .simulate import CohortConfig as Config
    from .train import make_dataset

    config = config or Config()
    X, y = make_dataset(config)
    base = make_pipeline(StandardScaler(),
                         LogisticRegression(max_iter=1000, random_state=config.seed))
    model = CalibratedClassifierCV(base, method="sigmoid", cv=5)
    model.fit(X.to_numpy(), y.to_numpy())
    return ModelBundle(model, list(FEATURE_COLUMNS), MODEL_VERSION, len(y))


def predict_probability(bundle: ModelBundle, vector: list[float]) -> float:
    if len(vector) != len(bundle.feature_columns):
        raise ValueError("feature vector has the wrong length")
    return float(bundle.model.predict_proba(np.asarray([vector]))[0, 1])


def save_model(bundle: ModelBundle, path: Path = DEFAULT_MODEL_PATH) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    joblib.dump(bundle, path)


def load_or_train(path: Path = DEFAULT_MODEL_PATH) -> ModelBundle:
    """Load a saved model; if none exists (or it is unreadable), train one."""
    if path.exists():
        try:
            bundle = joblib.load(path)
            if isinstance(bundle, ModelBundle):
                return bundle
        except Exception:  # noqa: BLE001 - corrupt or version-mismatched pickle
            pass
    bundle = train_model()
    try:
        save_model(bundle, path)
    except OSError:
        pass
    return bundle
