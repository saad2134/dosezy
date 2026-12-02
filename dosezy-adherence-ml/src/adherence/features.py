"""Task 5.1: behavioural feature engineering from adherence logs.

One row per patient. The extractor is defensive: bad rows are dropped,
missing history yields neutral defaults (plus a ``has_history`` flag), and
required columns missing raises a clear ValueError. It never uses data from
at or after ``as_of`` so features cannot leak the label window.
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
    REFILL_COLUMNS,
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
        ts = pd.Timestamp(value)  # type: ignore[arg-type]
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


def _refill_delay(refills: pd.DataFrame, medicines: pd.DataFrame,
                  as_of: pd.Timestamp) -> pd.Series:
    """Mean days a refill arrived after the previous supply should have run out."""
    _require(refills, REFILL_COLUMNS, "refills")
    r = refills[REFILL_COLUMNS].copy()
    r["refill_at"] = _to_naive(r["refill_at"])
    r["quantity"] = pd.to_numeric(r["quantity"], errors="coerce")
    r = r.dropna(subset=["refill_at", "quantity"])
    r = r[r["refill_at"] < as_of].sort_values("refill_at")
    keys = ["patient_id", "medicine_id"]
    meds = medicines[keys + ["doses_per_day"]].drop_duplicates(keys, keep="last")
    r = r.merge(meds, on=keys, how="inner")
    r = r[r["doses_per_day"] > 0]
    if r.empty:
        return pd.Series(dtype=float)
    per_medicine = r.groupby(keys)  # never mix refill timelines across patients
    r["gap_days"] = per_medicine["refill_at"].diff().dt.total_seconds() / 86400
    r["prev_supply_days"] = per_medicine["quantity"].shift() / r["doses_per_day"]
    r["delay"] = (r["gap_days"] - r["prev_supply_days"]).clip(lower=0)
    return r.dropna(subset=["delay"]).groupby("patient_id")["delay"].mean()


def _stock_days_left(taken_30d: pd.Series, taken_all: pd.Series,
                     medicines: pd.DataFrame, refills: pd.DataFrame,
                     as_of: pd.Timestamp) -> pd.DataFrame:
    """Estimated days of stock left per patient, assuming 1 pill per dose."""
    med = medicines[MEDICINE_COLUMNS].copy()
    med["initial_stock"] = pd.to_numeric(med["initial_stock"], errors="coerce").fillna(0)
    stock = med.groupby("patient_id")["initial_stock"].sum()

    rf = refills[REFILL_COLUMNS].copy()
    rf["refill_at"] = _to_naive(rf["refill_at"])
    rf["quantity"] = pd.to_numeric(rf["quantity"], errors="coerce")
    rf = rf[rf["refill_at"] < as_of].dropna(subset=["quantity"])
    stock = stock.add(rf.groupby("patient_id")["quantity"].sum(), fill_value=0)
    stock = stock.sub(taken_all, fill_value=0).clip(lower=0)

    rate = taken_30d / 30.0
    days_left = (stock / rate.reindex(stock.index).replace(0, np.nan))
    days_left = days_left.fillna(MAX_STOCK_DAYS).clip(upper=MAX_STOCK_DAYS)
    return pd.DataFrame({"days_of_stock_left": days_left})


def build_features(logs: pd.DataFrame, medicines: pd.DataFrame,
                   refills: pd.DataFrame, as_of: pd.Timestamp) -> pd.DataFrame:
    """Build one feature row per patient as of ``as_of``."""
    _require(medicines, MEDICINE_COLUMNS, "medicines")
    _require(refills, REFILL_COLUMNS, "refills")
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

    weekend = w30["scheduled_at"].dt.dayofweek >= 5
    wk = w30[~weekend].groupby("patient_id")["taken"].mean()
    we = w30[weekend].groupby("patient_id")["taken"].mean()
    out["weekday_weekend_delta"] = (wk - we)

    taken_30 = w30.groupby("patient_id")["taken"].sum()
    out["depletion_rate_per_day"] = taken_30 / 30.0
    taken_all = resolved.groupby("patient_id")["taken"].sum()
    stock = _stock_days_left(taken_30, taken_all, medicines, refills, as_of)
    out["days_of_stock_left"] = stock["days_of_stock_left"]
    out["refill_delay_days"] = _refill_delay(refills, medicines, as_of)
    out["has_history"] = out.index.isin(resolved["patient_id"]).astype(int)

    out["days_of_stock_left"] = out["days_of_stock_left"].fillna(MAX_STOCK_DAYS)
    out["stock_risk_flag"] = (out["days_of_stock_left"] < LOW_STOCK_DAYS).astype(int)
    fill_zero = [c for c in FEATURE_COLUMNS if c not in ("days_of_stock_left",)]
    out[fill_zero] = out[fill_zero].fillna(0.0)
    return out[FEATURE_COLUMNS]
