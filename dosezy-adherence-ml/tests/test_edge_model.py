"""Pure-weight model: integrity, validation and parity with scikit-learn."""

import json
from pathlib import Path

import numpy as np
import pytest

from adherence import edge_model
from adherence.edge_model import EdgeModel, Member, ModelIntegrityError
from adherence.schema import FEATURE_COLUMNS
from adherence.tiers import HIGH_MIN, LOW_MAX, risk_tier

ROOT = Path(__file__).resolve().parents[1]
WEIGHTS = ROOT / "models" / "adherence_weights.json"
VECTORS = json.loads((ROOT / "models" / "parity_vectors.json").read_text())


def tiny_model() -> EdgeModel:
    n = len(FEATURE_COLUMNS)
    member = Member([0.0] * n, [1.0] * n, [0.5] * n, -1.0, -1.0, 0.0)
    return EdgeModel(list(FEATURE_COLUMNS), [member], "test")


@pytest.fixture()
def saved(tmp_path):
    path = tmp_path / "w.json"
    edge_model.save(tiny_model(), path)
    return path


# ---------------------------------------------------------------- positive

def test_committed_weights_load_and_match_their_hash():
    model = edge_model.load(WEIGHTS)
    assert model.feature_columns == FEATURE_COLUMNS
    assert len(model.members) >= 1


def test_python_edge_scorer_matches_sklearn_on_every_vector():
    model = edge_model.load(WEIGHTS)
    for case in VECTORS["vectors"]:
        p = model.probability(case["features"])
        assert p == pytest.approx(case["expected_probability"], abs=1e-9), case["name"]
        assert risk_tier(p) == case["expected_tier"], case["name"]


def test_tier_boundaries_are_identical_to_the_spec():
    for probe in VECTORS["tier_probes"]:
        assert risk_tier(probe["probability"]) == probe["tier"]
    assert (risk_tier(LOW_MAX), risk_tier(HIGH_MIN)) == ("Moderate", "Moderate")


def test_vectors_just_around_the_boundaries_land_on_the_right_tier():
    near = {c["name"]: c for c in VECTORS["vectors"] if "_edge_" in c["name"]}
    assert near, "boundary vectors are missing"
    for name, case in near.items():
        expected = {"low_edge_below": "Low", "low_edge_above": "Moderate",
                    "high_edge_below": "Moderate", "high_edge_above": "High"}
        key = "_".join(name.split("_")[:3])
        assert case["expected_tier"] == expected[key], name


def test_save_and_load_roundtrip_is_exact(saved):
    loaded = edge_model.load(saved)
    vector = [0.1] * len(FEATURE_COLUMNS)
    assert loaded.probability(vector) == tiny_model().probability(vector)


def test_serialisation_is_deterministic():
    assert edge_model.serialize(tiny_model()) == edge_model.serialize(tiny_model())


# ---------------------------------------------------------------- negative

@pytest.mark.negative
def test_tampered_weights_are_rejected(saved):
    data = json.loads(saved.read_text())
    data["members"][0]["intercept"] = 5.0
    saved.write_text(json.dumps(data))
    with pytest.raises(ModelIntegrityError, match="sha256"):
        edge_model.load(saved)


@pytest.mark.negative
def test_missing_hash_file_is_rejected(saved):
    Path(str(saved) + ".sha256").unlink()
    with pytest.raises(ModelIntegrityError):
        edge_model.load(saved)


@pytest.mark.negative
def test_missing_weights_file_is_rejected(tmp_path):
    with pytest.raises(ModelIntegrityError):
        edge_model.load(tmp_path / "nope.json")


@pytest.mark.negative
def test_wrong_pinned_hash_is_rejected(saved):
    with pytest.raises(ModelIntegrityError, match="pinned"):
        edge_model.load(saved, expected_sha256="0" * 64)


@pytest.mark.negative
def test_correct_pinned_hash_is_accepted(saved):
    digest = Path(str(saved) + ".sha256").read_text().strip()
    assert edge_model.load(saved, expected_sha256=digest.upper())


@pytest.mark.negative
def test_hash_and_weights_both_edited_is_caught_by_the_pin(saved):
    data = json.loads(saved.read_text())
    data["members"][0]["intercept"] = 5.0
    forged = json.dumps(data, sort_keys=True, separators=(",", ":")).encode()
    saved.write_bytes(forged)
    Path(str(saved) + ".sha256").write_text(edge_model.sha256_hex(forged))
    original = edge_model.sha256_hex(edge_model.serialize(tiny_model()))
    assert edge_model.load(saved)  # sidecar alone cannot detect this
    with pytest.raises(ModelIntegrityError, match="pinned"):
        edge_model.load(saved, expected_sha256=original)


@pytest.mark.negative
@pytest.mark.parametrize("mutate", [
    lambda d: d.update(format_version=99),
    lambda d: d.update(feature_columns=[]),
    lambda d: d.update(members=[]),
    lambda d: d["members"][0].update(scale=[0.0] * len(FEATURE_COLUMNS)),
    lambda d: d["members"][0].update(coef=[1.0]),
    lambda d: d["members"][0].update(intercept="x"),
    lambda d: d["members"][0].update(platt_a=None),
])
def test_structurally_invalid_models_are_rejected(mutate):
    payload = edge_model.to_payload(tiny_model())
    mutate(payload)
    with pytest.raises(ModelIntegrityError):
        edge_model.parse(json.dumps(payload).encode())


@pytest.mark.negative
def test_non_json_bytes_are_rejected():
    for blob in (b"\x80\x81", b"not json", b"[]"):
        with pytest.raises(ModelIntegrityError):
            edge_model.parse(blob)


@pytest.mark.negative
def test_wrong_vector_length_is_rejected():
    with pytest.raises(ValueError):
        tiny_model().probability([0.0])


@pytest.mark.negative
def test_extreme_inputs_give_valid_probabilities():
    model = edge_model.load(WEIGHTS)
    for value in (-1e6, 0.0, 1e6):
        p = model.probability([value] * len(FEATURE_COLUMNS))
        assert 0.0 <= p <= 1.0 and not np.isnan(p)
