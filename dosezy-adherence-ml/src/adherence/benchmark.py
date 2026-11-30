"""Latency benchmark for the scoring path (Task 5.4 evidence).

Run: python -m adherence.benchmark
Writes docs/figures/latency.png and prints p50/p95/p99 in milliseconds.
"""

from __future__ import annotations

import time
from pathlib import Path

import numpy as np

from .api import DoseEvent, MedicineInfo, RefillEvent, ScoreRequest, score_request
from .model_store import ModelBundle, load_or_train
from .simulate import CohortConfig, simulate_cohort

LIMIT_MS = 20.0


def build_requests(n_patients: int = 100, seed: int = 11) -> list[ScoreRequest]:
    logs, meds, refills, _, as_of = simulate_cohort(
        CohortConfig(n_patients=n_patients, seed=seed))
    requests = []
    for pid, grp in logs.groupby("patient_id"):
        m = meds[meds.patient_id == pid]
        r = refills[refills.patient_id == pid]
        requests.append(ScoreRequest(
            patient_id=str(pid), as_of=as_of.to_pydatetime(warn=False),
            events=[DoseEvent(
                medicine_id=row.medicine_id,
                scheduled_at=row.scheduled_at.to_pydatetime(warn=False),
                status=row.status,
                taken_at=None if row.taken_at != row.taken_at
                else row.taken_at.to_pydatetime(warn=False),
            ) for row in grp.itertuples()],
            medicines=[MedicineInfo(medicine_id=x.medicine_id,
                                    doses_per_day=x.doses_per_day,
                                    initial_stock=x.initial_stock)
                       for x in m.itertuples()],
            refills=[RefillEvent(medicine_id=x.medicine_id,
                                 refill_at=x.refill_at.to_pydatetime(warn=False),
                                 quantity=x.quantity) for x in r.itertuples()],
        ))
    return requests


def measure(bundle: ModelBundle, requests: list[ScoreRequest],
            iterations: int = 1000) -> np.ndarray:
    for req in requests[:20]:  # warm-up
        score_request(bundle, req)
    times = []
    for i in range(iterations):
        req = requests[i % len(requests)]
        start = time.perf_counter()
        score_request(bundle, req)
        times.append((time.perf_counter() - start) * 1000)
    return np.asarray(times)


def plot(times: np.ndarray, path: Path) -> None:
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    fig, ax = plt.subplots(figsize=(7, 4))
    ax.hist(times, bins=40)
    ax.axvline(LIMIT_MS, color="red", linestyle="--", label=f"{LIMIT_MS:.0f} ms limit")
    ax.axvline(np.percentile(times, 95), color="black", linestyle=":", label="p95")
    ax.set_xlabel("Scoring latency (ms)")
    ax.set_ylabel("Requests")
    ax.set_title("Single-request scoring latency")
    ax.legend()
    path.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(path, dpi=150, bbox_inches="tight")
    plt.close(fig)


def main() -> None:
    bundle = load_or_train()
    requests = build_requests()
    sizes = [len(r.events) for r in requests]
    times = measure(bundle, requests)
    p50, p95, p99 = (float(np.percentile(times, q)) for q in (50, 95, 99))
    print(f"requests: median {int(np.median(sizes))} events (max {max(sizes)})")
    print(f"latency ms  p50={p50:.2f}  p95={p95:.2f}  p99={p99:.2f}  "
          f"max={times.max():.2f}")
    plot(times, Path("docs/figures/latency.png"))
    print("PASS" if p95 < LIMIT_MS else "FAIL", f"(p95 < {LIMIT_MS:.0f} ms)")


if __name__ == "__main__":
    main()
