"""The OpenAPI document and the Pydantic models must describe the same contract.

Needs the repository's api/openapi.yaml (two folders above this project); skipped
when the project is used on its own.
"""

from pathlib import Path

import pytest

yaml = pytest.importorskip("yaml")
validator = pytest.importorskip("openapi_spec_validator")

from adherence.api import (  # noqa: E402
    CaregiverAlert,
    MedicineInput,
    ScheduleInput,
    ScoreRequest,
    ScoreResponse,
)

SPEC_PATH = Path(__file__).resolve().parents[3] / "api" / "openapi.yaml"
pytestmark = pytest.mark.skipif(not SPEC_PATH.exists(), reason="api/openapi.yaml not found")


@pytest.fixture(scope="module")
def spec():
    return yaml.safe_load(SPEC_PATH.read_text(encoding="utf-8"))


def schema(spec, name):
    return spec["components"]["schemas"][name]


def test_spec_is_valid_openapi(spec):
    validator.validate(spec)


def test_endpoint_is_documented_with_auth_and_errors(spec):
    op = spec["paths"]["/api/v1/adherence/score"]["post"]
    assert op["security"] == [{"AdherenceServiceToken": []}]
    assert {"200", "401", "422"} <= set(op["responses"])
    assert "AdherenceServiceToken" in spec["components"]["securitySchemes"]


@pytest.mark.parametrize("name, model", [
    ("AdherenceScheduleInput", ScheduleInput),
    ("AdherenceMedicineInput", MedicineInput),
    ("AdherenceScoreRequest", ScoreRequest),
    ("AdherenceCaregiverAlert", CaregiverAlert),
    ("AdherenceScoreResponse", ScoreResponse),
])
def test_properties_and_required_fields_match_the_models(spec, name, model):
    documented = schema(spec, name)
    generated = model.model_json_schema()
    assert set(documented["properties"]) == set(generated["properties"])
    assert set(documented.get("required", [])) == set(generated.get("required", []))


@pytest.mark.parametrize("name", ["AdherenceScheduleInput", "AdherenceMedicineInput",
                                  "AdherenceScoreRequest"])
def test_request_schemas_reject_unknown_fields(spec, name):
    assert schema(spec, name)["additionalProperties"] is False


def test_status_enum_is_the_shared_medication_status(spec):
    ref = schema(spec, "AdherenceScheduleInput")["properties"]["status"]["$ref"]
    assert ref.endswith("/MedicationStatus")
    documented = set(schema(spec, "MedicationStatus")["enum"])
    assert documented == set(ScheduleInput.model_json_schema()["properties"]["status"]["enum"])


def test_sensitive_fields_are_not_in_any_request_schema(spec):
    for name in ("AdherenceScheduleInput", "AdherenceMedicineInput",
                 "AdherenceScoreRequest"):
        props = set(schema(spec, name)["properties"])
        assert not props & {"medicationName", "doseNotes", "skipReason", "notes"}


def test_snooze_options_match(spec):
    documented = schema(spec, "AdherenceScoreRequest")["properties"]["currentSnoozeMin"]
    generated = ScoreRequest.model_json_schema()["properties"]["currentSnoozeMin"]
    assert documented["enum"] == generated["enum"]
