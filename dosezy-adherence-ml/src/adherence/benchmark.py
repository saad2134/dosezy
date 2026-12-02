"""Latency benchmark for the scoring path (Task 5.4 evidence).

Run: python -m adherence.benchmark

Measures, for the same requests:
  1. score_request()      the scoring function only
  2. HTTP round trip      a real uvicorn server on localhost, keep-alive client
  3. pandas reference     build_features() per patient (why fast_features exists)

Writes docs/figures/latency.png from the same numbers it prints, so the plot and
the reported figures always match. Copy the printed block into the PR description.
"""

from __future__ import annotations

import socket
import threading
import time
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd

from .api import (DoseEvent, MedicineInfo, RefillEvent, ScoreRequest, create_app,
                  score_request)
from .features import build_features
from .model_store import ModelBundle, load_or_train
from .simulate import CohortConfig, simulate_cohort

LIMIT_MS = 20.0


def build_cases(n_patients: int = 100, seed: int = 11):
    """Return (requests, pandas_frames) built from the same simulated patients."""
    logs, meds, refills, _, as_of = simulate_cohort(
        CohortConfig(n_patients=n_patients, seed=seed))
    requests: list[ScoreRequest] = []
    frames: list[tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, pd.Timestamp]] = []
    for pid, grp in logs.groupby("patient_id"):
        m = meds[meds.patient_id == pid]
        r = refills[refills.patient_id == pid]
        frames.append((grp, m, r, as_of))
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
    return requests, frames


def _timed(fn, n: int) -> np.ndarray:
    times = []
    for i in range(n):
        start = time.perf_counter()
        fn(i)
        times.append((time.perf_counter() - start) * 1000)
    return np.asarray(times)


def measure_function(bundle: ModelBundle, requests: list[ScoreRequest],
                     iterations: int = 1000) -> np.ndarray:
    for req in requests[:20]:  # warm-up
        score_request(bundle, req)
    return _timed(lambda i: score_request(bundle, requests[i % len(requests)]),
                  iterations)


def measure_http(bundle: ModelBundle, requests: list[ScoreRequest],
                 iterations: int = 500) -> np.ndarray:
    """Full HTTP round trip to a real uvicorn server on localhost."""
    import httpx
    import uvicorn

    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    server = uvicorn.Server(uvicorn.Config(create_app(bundle), host="127.0.0.1",
                                           port=port, log_level="warning"))
    thread = threading.Thread(target=server.run, daemon=True)
    thread.start()
    deadline = time.time() + 15
    while not server.started and time.time() < deadline:
        time.sleep(0.05)
    if not server.started:
        raise RuntimeError("benchmark server did not start")
    bodies = [r.model_dump_json().encode() for r in requests]
    headers = {"Content-Type": "application/json"}
    try:
        with httpx.Client(base_url=f"http://127.0.0.1:{port}", timeout=10) as client:
            for body in bodies[:20]:  # warm-up
                client.post("/api/v1/adherence/score", content=body, headers=headers)

            def call(i: int) -> None:
                resp = client.post("/api/v1/adherence/score",
                                   content=bodies[i % len(bodies)], headers=headers)
                resp.raise_for_status()

            return _timed(call, iterations)
    finally:
        server.should_exit = True
        thread.join(timeout=10)


def measure_pandas(frames, iterations: int = 200) -> np.ndarray:
    for logs, meds, refills, as_of in frames[:5]:
        build_features(logs, meds, refills, as_of)
    return _timed(lambda i: build_features(*frames[i % len(frames)]), iterations)


def summary(times: np.ndarray) -> dict[str, float]:
    return {"p50": float(np.percentile(times, 50)),
            "p95": float(np.percentile(times, 95)),
            "p99": float(np.percentile(times, 99)),
            "max": float(times.max())}


def plot(func: np.ndarray, http: np.ndarray, path: Path) -> None:
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    f, h = summary(func), summary(http)
    fig, ax = plt.subplots(figsize=(8, 4.5))
    top = max(float(np.percentile(func, 99.5)), float(np.percentile(http, 99.5)),
              LIMIT_MS * 1.2)
    bins = [float(b) for b in np.linspace(0, top, 60)]
    ax.hist(func, bins=bins, alpha=0.6,
            label=f"score_request() p50 {f['p50']:.1f} / p95 {f['p95']:.1f} ms")
    ax.hist(http, bins=bins, alpha=0.6,
            label=f"HTTP round trip p50 {h['p50']:.1f} / p95 {h['p95']:.1f} ms")
    ax.axvline(LIMIT_MS, color="red", linestyle="--", label=f"{LIMIT_MS:.0f} ms limit")
    ax.set_xlabel("Latency (ms); values above the axis are clipped from view")
    ax.set_ylabel("Requests")
    ax.set_title(f"Scoring latency (n={len(func)} function, {len(http)} HTTP)")
    ax.legend()
    path.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(path, dpi=150, bbox_inches="tight")
    plt.close(fig)


def _line(name: str, s: dict[str, float]) -> str:
    return (f"{name:<22} p50={s['p50']:6.2f}  p95={s['p95']:6.2f}  "
            f"p99={s['p99']:6.2f}  max={s['max']:6.2f}  (ms)")


def main() -> None:
    bundle = load_or_train()
    requests, frames = build_cases()
    sizes = [len(r.events) for r in requests]
    func = measure_function(bundle, requests)
    http = measure_http(bundle, requests)
    pandas_times = measure_pandas(frames)
    stats: dict[str, Any] = {"function": summary(func), "http": summary(http),
                             "pandas": summary(pandas_times)}
    print(f"requests: median {int(np.median(sizes))} events (max {max(sizes)})")
    print(_line("score_request()", stats["function"]))
    print(_line("HTTP round trip", stats["http"]))
    print(_line("pandas build_features", stats["pandas"]))
    plot(func, http, Path("docs/figures/latency.png"))
    for name in ("function", "http"):
        verdict = "PASS" if stats[name]["p95"] < LIMIT_MS else "FAIL"
        print(f"{verdict}: {name} p95 < {LIMIT_MS:.0f} ms")
    over = int((http > LIMIT_MS).sum()), int((func > LIMIT_MS).sum())
    print(f"requests above {LIMIT_MS:.0f} ms: HTTP {over[0]}/{len(http)}, "
          f"function {over[1]}/{len(func)}")


if __name__ == "__main__":
    main()
