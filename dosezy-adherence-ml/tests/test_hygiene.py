"""Repository hygiene checks requested in review."""

import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def test_adrs_have_no_placeholders():
    for adr in (ROOT / "docs" / "adr").glob("*.md"):
        text = adr.read_text(encoding="utf-8")
        assert "FILL IN" not in text and "TODO" not in text, adr.name


def test_joblib_is_declared_explicitly():
    lines = (ROOT / "requirements.txt").read_text().splitlines()
    assert any(line.strip().lower().startswith("joblib") for line in lines)


def test_no_duplicate_ci_workflow_copy():
    assert not (ROOT / "ci").exists()


def test_serving_modules_do_not_depend_on_pandas_or_features():
    code = (
        "import sys; sys.path.insert(0, 'src');"
        "import adherence.fast_features, adherence.tiers, adherence.schema;"
        "bad = [m for m in ('pandas', 'adherence.features', 'adherence.simulate')"
        " if m in sys.modules]; print(bad); sys.exit(1 if bad else 0)"
    )
    result = subprocess.run([sys.executable, "-c", code], cwd=ROOT,
                            capture_output=True, text=True)
    assert result.returncode == 0, result.stdout + result.stderr


def test_api_import_does_not_load_training_code():
    code = (
        "import sys; sys.path.insert(0, 'src'); import adherence.api;"
        "bad = [m for m in ('adherence.features', 'adherence.simulate',"
        " 'adherence.train') if m in sys.modules]; print(bad);"
        "sys.exit(1 if bad else 0)"
    )
    result = subprocess.run([sys.executable, "-c", code], cwd=ROOT,
                            capture_output=True, text=True)
    assert result.returncode == 0, result.stdout + result.stderr
