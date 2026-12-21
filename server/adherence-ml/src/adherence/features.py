"""Task 5.1: behavioural feature engineering from adherence logs (reference).

One row per patient. This pandas version is the reference used for training;
``fast_features.py`` computes the same features for one patient at serving time
and tests check that both agree.

Defensive by design: bad rows are dropped, missing history yields neutral
defaults (plus ``has_history``), missing columns raise a clear ValueError, and
nothing at or after ``as_of`` is ever used.
"""

from __future__ import annotations

import warnings

import numpy as np
import pandas as pd

from .schema import (
    FEATURE_COLUMNS,
    LOG_COLUMNS,
    LOW_STOCK_DAYS,
    MAX_STOCK_DAYS,
    MEDICINE_COLUMNS,
    NON_ADHERENT_STATUSES,
    TAKEN_STATUSES,
    VALID_STATUSES,
)

__all__ = ["FEATURE_COLUMNS", "build_features"]


def _require(df: pd.DataFrame, columns: list[str], name: str) -> None:
    missing = [c for c in columns if c not in df.columns]
    if missing:
        raise ValueError(f"{name} is missing required columns: {missing}")


def _strip_offset(value: object) -> pd.Timestamp:
    """Parse one value and keep its written wall-clock time (drop any offset)."""
    try:
        ts = pd.Timestamp(value)  # type: ignore[arg-type,call-overload]
    except (ValueError, TypeError):
        return pd.NaT  # type: ignore[return-value]
    if ts is pd.NaT:
        return pd.NaT  # type: ignore[return-value]
    return ts.tz_localize(None) if ts.tzinfo is not None else ts


def _to_naive(series: pd.Series) -> pd.Series:
    """Parse timestamps; keep local wall-clock time and drop any timezone.

    The app anchors reminders to the user's local routine, so a dose logged at
    08:00 local stays 08:00. Mixed offsets are handled value by value (never
    converted to UTC), which matches fast_features.py. Bad values become NaT.
    """
    parsed = None
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            parsed = pd.to_datetime(series, errors="coerce")
    except (ValueError, TypeError):
        pass
    if parsed is None or not pd.api.types.is_datetime64_any_dtype(parsed):
        parsed = pd.to_datetime(series.map(_strip_offset), errors="coerce")
    if getattr(parsed.dt, "tz", None) is not None:
        parsed = parsed.dt.tz_localize(None)
    return parsed


def _prepare_logs(logs: pd.DataFrame, as_of: pd.Timestamp) -> pd.DataFrame:
    _require(logs, LOG_COLUMNS, "logs")
    df = logs[LOG_COLUMNS].copy()
    df["scheduled_at"] = _to_naive(df["scheduled_at"])
    df["taken_at"] = _to_naive(df["taken_at"])
    df["status"] = df["status"].astype(str).str.strip().str.upper()
    df = df[df["status"].isin(VALID_STATUSES)]
    df = df[df["scheduled_at"].notna() & (df["scheduled_at"] < as_of)]
    df = df.drop_duplicates(
        subset=["patient_id", "medicine_id", "scheduled_at"], keep="last"
    )
    return df


def _ratio(resolved: pd.DataFrame, as_of: pd.Timestamp, days: int,
           flag: str) -> pd.Series:
    window = resolved[resolved["scheduled_at"] >= as_of - pd.Timedelta(days=days)]
    grouped = window.groupby("patient_id")[flag].agg(["sum", "count"])
    return grouped["sum"] / grouped["count"]


def _stock_features(w30: pd.DataFrame, medicines: pd.DataFrame) -> pd.DataFrame:
    """Per-medicine stock estimate from currentStock, then the worst medicine.

    Assumes one unit is used per taken dose. A medicine with unknown stock is
    ignored. Out of stock counts as 0 days left; no recent doses means no
    depletion (cap). The flag is raised if any medicine has under
    LOW_STOCK_DAYS left or is at or below its refill threshold.
    """
    keys = ["patient_id", "medicine_id"]
    med = medicines[MEDICINE_COLUMNS].copy()
    med = med.drop_duplicates(keys, keep="last")
    med["current_stock"] = pd.to_numeric(med["current_stock"], errors="coerce")
    med["refill_threshold"] = pd.to_numeric(med["refill_threshold"], errors="coerce")
    taken = (w30[w30["taken"] == 1].groupby(keys).size()
             .rename("taken_30").reset_index())
    med = med.merge(taken, on=keys, how="left")
    med["taken_30"] = med["taken_30"].fillna(0.0)
    med = med[med["current_stock"].notna()].copy()
    stock = med["current_stock"].clip(lower=0)
    rate = med["taken_30"] / 30.0
    with np.errstate(divide="ignore", invalid="ignore"):
        days = np.where(stock <= 0, 0.0,
                        np.where(rate <= 0, MAX_STOCK_DAYS,
                                 np.minimum(stock / rate, MAX_STOCK_DAYS)))
    med["days_left"] = days
    med["at_threshold"] = (med["refill_threshold"].notna()
                           & (stock <= med["refill_threshold"]))
    med["risky"] = (med["days_left"] < LOW_STOCK_DAYS) | med["at_threshold"]
    grouped = med.groupby("patient_id")
    return pd.DataFrame({
        "days_of_stock_left": grouped["days_left"].min(),
        "stock_risk_flag": grouped["risky"].max().astype(float),
    })


def build_features(logs: pd.DataFrame, medicines: pd.DataFrame,
                   as_of: pd.Timestamp) -> pd.DataFrame:
    """Build one feature row per patient as of ``as_of``."""
    _require(medicines, MEDICINE_COLUMNS, "medicines")
    as_of = pd.Timestamp(as_of)
    if as_of.tzinfo is not None:
        as_of = as_of.tz_localize(None)

    df = _prepare_logs(logs, as_of)
    patients = pd.Index(
        sorted(set(df["patient_id"]) | set(medicines["patient_id"])),
        name="patient_id",
    )
    if len(patients) == 0:
        return pd.DataFrame(columns=FEATURE_COLUMNS,
                            index=pd.Index([], name="patient_id"))

    resolved = df[df["status"] != "PENDING"].copy()
    resolved["bad"] = resolved["status"].isin(NON_ADHERENT_STATUSES).astype(float)
    resolved["taken"] = resolved["status"].isin(TAKEN_STATUSES).astype(float)

    out = pd.DataFrame(index=patients)
    out["skip_ratio_7d"] = _ratio(resolved, as_of, 7, "bad")
    out["skip_ratio_30d"] = _ratio(resolved, as_of, 30, "bad")

    w30 = resolved[resolved["scheduled_at"] >= as_of - pd.Timedelta(days=30)]
    taken = w30[(w30["taken"] == 1) & w30["taken_at"].notna()].copy()
    taken["delta_min"] = (taken["taken_at"] - taken["scheduled_at"]).dt.total_seconds() / 60
    out["dose_time_std_min"] = taken.groupby("patient_id")["delta_min"].std()

    weekend = w30["scheduled_at"].dt.day_of_week >= 5
    wk = w30[~weekend].groupby("patient_id")["taken"].mean()
    we = w30[weekend].groupby("patient_id")["taken"].mean()
    out["weekday_weekend_delta"] = wk - we

    out["depletion_rate_per_day"] = w30.groupby("patient_id")["taken"].sum() / 30.0
    stock = _stock_features(w30, medicines)
    out["days_of_stock_left"] = stock["days_of_stock_left"]
    out["stock_risk_flag"] = stock["stock_risk_flag"]
    out["has_history"] = out.index.isin(resolved["patient_id"]).astype(int)

    out["days_of_stock_left"] = out["days_of_stock_left"].fillna(MAX_STOCK_DAYS)
    fill_zero = [c for c in FEATURE_COLUMNS if c != "days_of_stock_left"]
    out[fill_zero] = out[fill_zero].fillna(0.0)
    return out[FEATURE_COLUMNS]
