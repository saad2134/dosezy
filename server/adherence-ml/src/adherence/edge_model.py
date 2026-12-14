"""Pure-weight scorer: logistic regression + Platt scaling as plain numbers.

No pickle and no scikit-learn at serving time. The weights file is plain JSON
with an integrity check, and the same arithmetic is implemented in Kotlin
(edge/kotlin) so the phone and the server give identical risk scores.

Model (per ensemble member k, averaged at the end):
    z_k = sum_i coef_ki * (x_i - mean_ki) / scale_ki + intercept_k
    p_k = 1 / (1 + exp(a_k * z_k + b_k))        # sklearn's Platt calibrator
    p   = mean_k p_k
"""

from __future__ import annotations

import hashlib
import hmac
import json
import math
from dataclasses import dataclass
from pathlib import Path
from typing import Any

FORMAT_VERSION = 1


class ModelIntegrityError(Exception):
    """The weights file is missing, altered, or not a valid model."""


@dataclass(frozen=True)
class Member:
    mean: list[float]
    scale: list[float]
    coef: list[float]
    intercept: float
    platt_a: float
    platt_b: float


@dataclass(frozen=True)
class EdgeModel:
    feature_columns: list[str]
    members: list[Member]
    version: str

    def probability(self, vector: list[float]) -> float:
        if len(vector) != len(self.feature_columns):
            raise ValueError("feature vector has the wrong length")
        total = 0.0
        for m in self.members:
            z = m.intercept
            for i, x in enumerate(vector):
                z += m.coef[i] * ((x - m.mean[i]) / m.scale[i])
            total += _sigmoid(-(m.platt_a * z + m.platt_b))
        return total / len(self.members)


def _sigmoid(x: float) -> float:
    """Numerically stable logistic function (same formula in Kotlin)."""
    if x >= 0:
        return 1.0 / (1.0 + math.exp(-x))
    e = math.exp(x)
    return e / (1.0 + e)


def to_payload(model: EdgeModel) -> dict[str, Any]:
    return {
        "format_version": FORMAT_VERSION,
        "version": model.version,
        "feature_columns": model.feature_columns,
        "members": [
            {"mean": m.mean, "scale": m.scale, "coef": m.coef,
             "intercept": m.intercept, "platt_a": m.platt_a, "platt_b": m.platt_b}
            for m in model.members
        ],
    }


def serialize(model: EdgeModel) -> bytes:
    """Canonical JSON bytes: the same model always gives the same hash."""
    text = json.dumps(to_payload(model), sort_keys=True, separators=(",", ":"))
    return text.encode("utf-8")


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def save(model: EdgeModel, path: Path) -> str:
    """Write weights and a .sha256 sidecar; return the hash."""
    path.parent.mkdir(parents=True, exist_ok=True)
    data = serialize(model)
    digest = sha256_hex(data)
    path.write_bytes(data)
    Path(str(path) + ".sha256").write_text(digest + "\n", encoding="utf-8")
    return digest


def _finite_list(values: Any, length: int, name: str) -> list[float]:
    if not isinstance(values, list) or len(values) != length:
        raise ModelIntegrityError(f"{name} must be a list of {length} numbers")
    out = []
    for v in values:
        if isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v):
            raise ModelIntegrityError(f"{name} contains a non-finite or non-numeric value")
        out.append(float(v))
    return out


def _finite(value: Any, name: str) -> float:
    return _finite_list([value], 1, name)[0]


def parse(data: bytes) -> EdgeModel:
    try:
        payload = json.loads(data.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ModelIntegrityError("weights file is not valid JSON") from exc
    if not isinstance(payload, dict) or payload.get("format_version") != FORMAT_VERSION:
        raise ModelIntegrityError("unsupported weights format")
    columns = payload.get("feature_columns")
    members_raw = payload.get("members")
    if (not isinstance(columns, list) or not columns
            or not all(isinstance(c, str) for c in columns)):
        raise ModelIntegrityError("feature_columns is invalid")
    if not isinstance(members_raw, list) or not members_raw:
        raise ModelIntegrityError("members is invalid")
    n = len(columns)
    members = []
    for raw in members_raw:
        if not isinstance(raw, dict):
            raise ModelIntegrityError("member is invalid")
        scale = _finite_list(raw.get("scale"), n, "scale")
        if any(s == 0 for s in scale):
            raise ModelIntegrityError("scale must not contain zero")
        members.append(Member(
            mean=_finite_list(raw.get("mean"), n, "mean"), scale=scale,
            coef=_finite_list(raw.get("coef"), n, "coef"),
            intercept=_finite(raw.get("intercept"), "intercept"),
            platt_a=_finite(raw.get("platt_a"), "platt_a"),
            platt_b=_finite(raw.get("platt_b"), "platt_b")))
    return EdgeModel(list(columns), members, str(payload.get("version", "unknown")))


def load(path: Path, expected_sha256: str | None = None) -> EdgeModel:
    """Load weights after verifying integrity.

    The hash must match the .sha256 sidecar. If ``expected_sha256`` is given
    (for example pinned in deployment config), it must match that too. The
    sidecar alone only catches accidental damage; the pinned value is what
    protects against someone editing both files.
    """
    try:
        data = path.read_bytes()
        sidecar = Path(str(path) + ".sha256").read_text(encoding="utf-8").strip()
    except OSError as exc:
        raise ModelIntegrityError(f"cannot read weights or hash file: {exc}") from exc
    actual = sha256_hex(data)
    if not hmac.compare_digest(actual, sidecar.lower()):
        raise ModelIntegrityError("weights do not match their .sha256 file")
    if expected_sha256 and not hmac.compare_digest(actual, expected_sha256.strip().lower()):
        raise ModelIntegrityError("weights do not match the pinned SHA-256")
    return parse(data)
