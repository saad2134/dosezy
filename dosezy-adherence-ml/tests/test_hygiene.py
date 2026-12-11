"""Repository hygiene and security checks."""

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def test_adrs_have_no_placeholders():
    for adr in (ROOT / "docs" / "adr").glob("*.md"):
        text = adr.read_text(encoding="utf-8")
        assert "FILL IN" not in text and "TODO" not in text, adr.name


def test_no_pickle_or_joblib_anywhere_in_the_package():
    imports = re.compile(r"^\s*(import|from)\s+(pickle|joblib|dill|cloudpickle)\b", re.M)
    calls = re.compile(r"\b(pickle|joblib|dill|cloudpickle)\.(load|loads|dump|dumps)\b")
    for path in (ROOT / "src" / "adherence").glob("*.py"):
        text = path.read_text(encoding="utf-8")
        assert not imports.search(text) and not calls.search(text), path.name


def test_no_model_pickles_are_committed():
    suffixes = {".pkl", ".pickle", ".joblib"}
    found = [p for p in ROOT.rglob("*") if p.suffix in suffixes and ".venv" not in p.parts]
    assert not found, found


def test_no_duplicate_ci_workflow_copy():
    assert not (ROOT / "ci").exists()


def test_serving_requirements_stay_lean():
    lines = (ROOT / "requirements-serve.txt").read_text().lower().splitlines()
    names = {re.split(r"[\[<>=! ]", ln)[0] for ln in lines if ln.strip()}
    assert names.isdisjoint({"pandas", "numpy", "scikit-learn", "lightgbm", "joblib"})


def test_serving_path_imports_no_data_science_libraries():
    code = (
        "import sys; sys.path.insert(0, 'src'); import adherence.api;"
        "bad = [m for m in ('pandas', 'numpy', 'sklearn', 'scipy', 'joblib',"
        " 'adherence.features', 'adherence.simulate', 'adherence.train')"
        " if m in sys.modules]; print(bad); sys.exit(1 if bad else 0)"
    )
    result = subprocess.run([sys.executable, "-c", code], cwd=ROOT,
                            capture_output=True, text=True)
    assert result.returncode == 0, result.stdout + result.stderr


def test_weights_are_protected_from_line_ending_conversion():
    attributes = (ROOT / ".gitattributes").read_text()
    assert "models/** -text" in attributes


def test_weights_file_has_no_carriage_returns():
    for name in ("adherence_weights.json", "adherence_weights.json.sha256"):
        assert b"\r" not in (ROOT / "models" / name).read_bytes(), name
