"""Compile and run the zero-dependency Kotlin scorer against the same vectors.

Skipped when kotlinc/java are not installed; the CI workflow installs them.
"""

import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
KOTLINC = shutil.which("kotlinc")
JAVA = shutil.which("java")


@pytest.mark.skipif(not (KOTLINC and JAVA), reason="kotlinc/java not installed")
def test_kotlin_scorer_matches_python_on_every_vector(tmp_path):
    jar = tmp_path / "parity.jar"
    sources = sorted(str(p) for p in (ROOT / "edge" / "kotlin").glob("*.kt"))
    build = subprocess.run([KOTLINC, *sources, "-include-runtime", "-d", str(jar)],
                           capture_output=True, text=True, timeout=600)
    assert build.returncode == 0, build.stderr
    run = subprocess.run([JAVA, "-cp", str(jar), "dosezy.adherence.edge.ParityCheckKt"],
                         capture_output=True, text=True, timeout=120)
    assert run.returncode == 0, run.stdout + run.stderr
    assert "KOTLIN PARITY OK" in run.stdout


def test_generated_kotlin_matches_committed_weights():
    """The Kotlin constants must come from the same weights file."""
    from adherence import edge_model
    from adherence.export_weights import kotlin_weights

    model = edge_model.load(ROOT / "models" / "adherence_weights.json")
    committed = (ROOT / "edge" / "kotlin" / "AdherenceEdgeWeights.kt").read_text()
    assert committed.replace("\r\n", "\n") == kotlin_weights(model)
