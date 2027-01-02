"""Deployment safety checks (need the repository's docker-compose.yml)."""

from pathlib import Path

import pytest

yaml = pytest.importorskip("yaml")

ROOT = Path(__file__).resolve().parents[1]
COMPOSE = ROOT.parents[1] / "docker-compose.yml"


@pytest.fixture(scope="module")
def compose():
    if not COMPOSE.exists():
        pytest.skip("docker-compose.yml not found")
    return yaml.safe_load(COMPOSE.read_text(encoding="utf-8-sig"))


def test_service_is_not_published_to_the_host(compose):
    service = compose["services"]["dosezy-adherence-ml"]
    assert "ports" not in service
    assert service["expose"] == ["8000"]


def test_service_is_only_on_an_internal_network(compose):
    service = compose["services"]["dosezy-adherence-ml"]
    assert service["networks"] == ["adherence-internal"]
    assert compose["networks"]["adherence-internal"]["internal"] is True


def test_server_can_reach_the_service_but_it_is_opt_in(compose):
    assert "adherence-internal" in compose["services"]["dosezy-server"]["networks"]
    assert compose["services"]["dosezy-adherence-ml"]["profiles"] == ["adherence"]


def test_container_is_locked_down(compose):
    service = compose["services"]["dosezy-adherence-ml"]
    assert service["read_only"] is True
    assert service["cap_drop"] == ["ALL"]
    assert "no-new-privileges:true" in service["security_opt"]


def test_no_secret_is_hardcoded_in_compose(compose):
    text = COMPOSE.read_text(encoding="utf-8-sig")
    for line in text.splitlines():
        if "ADHERENCE_SERVICE_TOKEN=" in line or "ADHERENCE_ML_TOKEN=" in line:
            assert "${" in line, line


def test_dockerfile_runs_as_non_root_and_ships_no_pickles():
    text = (ROOT / "Dockerfile").read_text()
    assert "USER app" in text
    assert "requirements-serve.txt" in text and "requirements.txt " not in text


def test_dockerfile_copies_stock_forecast_weights_and_healthcheck():
    text = (ROOT / "Dockerfile").read_text()
    assert "stock_forecast_weights.json" in text
    assert "stock_forecast_weights.json.sha256" in text
    assert "HEALTHCHECK" in text and "/health" in text


def test_compose_wires_stock_forecast_env_without_hardcoding(compose):
    server_env = compose["services"]["dosezy-server"]["environment"]
    assert any(
        isinstance(item, str) and item.startswith("ADHERENCE_STOCK_FORECAST_ENABLED=${")
        for item in server_env
    )
    ml_env = compose["services"]["dosezy-adherence-ml"]["environment"]
    assert any(
        isinstance(item, str) and item.startswith("STOCK_FORECAST_WEIGHTS_SHA256=${")
        for item in ml_env
    )
    assert "healthcheck" in compose["services"]["dosezy-server"]
