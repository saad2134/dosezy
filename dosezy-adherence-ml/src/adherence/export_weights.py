"""Train the final model once and export it as pure weights.

Run: python -m adherence.export_weights

Writes (relative to the project folder):
  models/adherence_weights.json          the model, plain numbers
  models/adherence_weights.json.sha256   integrity hash
  models/parity_vectors.json             feature vectors with expected scores
  edge/kotlin/AdherenceEdgeWeights.kt    same weights as Kotlin constants
  edge/kotlin/ParityVectors.kt           same vectors as Kotlin constants

Python (scikit-learn), the Python edge scorer and the Kotlin scorer must all
agree on these vectors; tests and CI check it.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import numpy as np
from sklearn.calibration import CalibratedClassifierCV
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

from . import edge_model
from .edge_model import EdgeModel, Member
from .schema import FEATURE_COLUMNS
from .simulate import CohortConfig
from .tiers import HIGH_MIN, LOW_MAX, risk_tier
from .train import make_dataset

MODEL_VERSION = "0.2.0-logistic-platt"
ROOT = Path(__file__).resolve().parents[2]
TIER_PROBES = [0.0, 0.1, 0.2999999, LOW_MAX, 0.3000001, 0.5, 0.6999999, HIGH_MIN,
               0.7000001, 0.9, 1.0]


def fit_final_model(config: CohortConfig | None = None):
    """The model chosen in ADR 0002: logistic regression + Platt scaling."""
    config = config or CohortConfig()
    X, y = make_dataset(config)
    base = make_pipeline(StandardScaler(),
                         LogisticRegression(max_iter=1000, random_state=config.seed))
    model = CalibratedClassifierCV(base, method="sigmoid", cv=5)
    model.fit(X.to_numpy(), y.to_numpy())
    return model, X


def to_edge_model(model: CalibratedClassifierCV, version: str = MODEL_VERSION) -> EdgeModel:
    members = []
    for fitted in model.calibrated_classifiers_:
        scaler, logistic = fitted.estimator.steps[0][1], fitted.estimator.steps[1][1]
        calibrator = fitted.calibrators[0]
        members.append(Member(
            mean=[float(v) for v in scaler.mean_],
            scale=[float(v) for v in scaler.scale_],
            coef=[float(v) for v in logistic.coef_[0]],
            intercept=float(logistic.intercept_[0]),
            platt_a=float(calibrator.a_), platt_b=float(calibrator.b_)))
    return EdgeModel(list(FEATURE_COLUMNS), members, version)


def _find_vector(edge: EdgeModel, base: list[float], index: int, target: float,
                 low: float, high: float) -> list[float]:
    """Bisection on one feature so the probability lands on ``target``."""
    def prob(x: float) -> float:
        v = list(base)
        v[index] = x
        return edge.probability(v)

    increasing = prob(high) > prob(low)
    if not (min(prob(low), prob(high)) < target < max(prob(low), prob(high))):
        raise ValueError(f"target {target} is not reachable with feature {index}")
    for _ in range(200):
        mid = (low + high) / 2
        if (prob(mid) < target) == increasing:
            low = mid
        else:
            high = mid
    v = list(base)
    v[index] = (low + high) / 2
    return v


def build_vectors(model: CalibratedClassifierCV, edge: EdgeModel,
                  X, n_random: int = 120) -> list[dict[str, Any]]:
    rng = np.random.default_rng(0)
    rows = [list(map(float, row)) for row in
            X.iloc[rng.choice(len(X), n_random, replace=False)].to_numpy()]
    cases: list[tuple[str, list[float]]] = [(f"random_{i}", r) for i, r in enumerate(rows)]
    median = [float(v) for v in np.median(X.to_numpy(), axis=0)]
    cases.append(("all_zero", [0.0] * len(FEATURE_COLUMNS)))
    cases.append(("all_one", [1.0] * len(FEATURE_COLUMNS)))
    cases.append(("extreme_high", [1.0, 1.0, 500.0, 50.0, 0.0, 1.0, 1.0, 1.0]))
    cases.append(("extreme_low", [0.0, 0.0, 0.0, 0.0, 365.0, 0.0, 0.0, 1.0]))
    skip30 = FEATURE_COLUMNS.index("skip_ratio_30d")
    for label, target in (("low_edge", LOW_MAX), ("high_edge", HIGH_MIN)):
        for sign, delta in (("below", -1e-6), ("above", 1e-6)):
            for name, base in (("median", median), ("patient0", rows[0])):
                cases.append((f"{label}_{sign}_{name}",
                              _find_vector(edge, base, skip30, target + delta, -5.0, 6.0)))
    vectors = []
    for name, vec in cases:
        expected = float(model.predict_proba(np.asarray([vec]))[0, 1])
        vectors.append({"name": name, "features": vec,
                        "expected_probability": expected,
                        "expected_tier": risk_tier(expected)})
    return vectors


def _kt_doubles(values: list[float]) -> str:
    return "doubleArrayOf(" + ", ".join(repr(float(v)) for v in values) + ")"


def kotlin_weights(edge: EdgeModel) -> str:
    members = ",\n".join(
        f"        EdgeMember(\n"
        f"            mean = {_kt_doubles(m.mean)},\n"
        f"            scale = {_kt_doubles(m.scale)},\n"
        f"            coef = {_kt_doubles(m.coef)},\n"
        f"            intercept = {m.intercept!r},\n"
        f"            plattA = {m.platt_a!r},\n"
        f"            plattB = {m.platt_b!r}\n"
        f"        )" for m in edge.members)
    columns = ", ".join(f'"{c}"' for c in edge.feature_columns)
    return (
        "// GENERATED by `python -m adherence.export_weights`. Do not edit by hand.\n"
        "package dosezy.adherence.edge\n\n"
        "object AdherenceEdgeWeights {\n"
        f'    const val VERSION = "{edge.version}"\n'
        f"    val FEATURE_COLUMNS = listOf({columns})\n"
        "    val MEMBERS = listOf(\n"
        f"{members}\n"
        "    )\n"
        "}\n")


def kotlin_vectors(vectors: list[dict[str, Any]]) -> str:
    cases = ",\n".join(
        f'        ParityCase("{v["name"]}", {_kt_doubles(v["features"])}, '
        f'{v["expected_probability"]!r}, "{v["expected_tier"]}")' for v in vectors)
    probes = ",\n".join(f'        Pair({p!r}, "{risk_tier(p)}")' for p in TIER_PROBES)
    return (
        "// GENERATED by `python -m adherence.export_weights`. Do not edit by hand.\n"
        "package dosezy.adherence.edge\n\n"
        "class ParityCase(\n"
        "    val name: String,\n"
        "    val features: DoubleArray,\n"
        "    val expectedProbability: Double,\n"
        "    val expectedTier: String\n"
        ")\n\n"
        "object ParityVectors {\n"
        "    val CASES = listOf(\n"
        f"{cases}\n"
        "    )\n\n"
        "    val TIER_PROBES = listOf(\n"
        f"{probes}\n"
        "    )\n"
        "}\n")


def main(root: Path = ROOT) -> None:
    model, X = fit_final_model()
    edge = to_edge_model(model)
    digest = edge_model.save(edge, root / "models" / "adherence_weights.json")
    vectors = build_vectors(model, edge, X)
    (root / "models" / "parity_vectors.json").write_text(
        json.dumps({"vectors": vectors,
                    "tier_probes": [{"probability": p, "tier": risk_tier(p)}
                                    for p in TIER_PROBES]}, indent=1) + "\n",
        encoding="utf-8")
    kt = root / "edge" / "kotlin"
    kt.mkdir(parents=True, exist_ok=True)
    (kt / "AdherenceEdgeWeights.kt").write_text(kotlin_weights(edge), encoding="utf-8")
    (kt / "ParityVectors.kt").write_text(kotlin_vectors(vectors), encoding="utf-8")
    worst = max(abs(edge.probability(v["features"]) - v["expected_probability"])
                for v in vectors)
    print(f"members={len(edge.members)} vectors={len(vectors)} sha256={digest}")
    print(f"max |python edge - sklearn| = {worst:.3e}")


if __name__ == "__main__":
    main()
