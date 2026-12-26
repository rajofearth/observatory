#!/usr/bin/env python3
"""Analyze Android dumpsys gfxinfo framestats offline, without collecting app data.

This is a device/real-emulator diagnostic, not a Robolectric benchmark. It emits
only numeric sample counts and latency percentiles; no raw timestamps.
"""
from __future__ import annotations
import argparse, csv, json, math
from pathlib import Path

def percentiles(samples: list[float], p: float) -> float | None:
    if not samples:
        return None
    ordered = sorted(samples)
    return round(ordered[max(0, math.ceil(len(ordered)*p)-1)], 3)

def parse(data: str, refresh_hz: float) -> dict:
    if not math.isfinite(refresh_hz) or not 1 <= refresh_hz <= 1000:
        raise ValueError("invalid display refresh rate")
    valid, invalid, skipped = [], 0, 0
    section = False
    columns = None
    for raw in data.splitlines():
        line = raw.strip()
        if line == "---PROFILEDATA---":
            section = not section
            columns = None
            continue
        if not section or not line:
            continue
        row = next(csv.reader([line]))
        if row[0] == "Flags":
            columns = {key: i for i,key in enumerate(row)}
            continue
        if not columns or not {"Flags","IntendedVsync","FrameCompleted"}.issubset(columns):
            continue
        try:
            if int(row[columns["Flags"]]) != 0:
                skipped += 1
                continue
            start = int(row[columns["IntendedVsync"]])
            end = int(row[columns["FrameCompleted"]])
            if start <= 0 or end <= start or end >= 2**63-1:
                invalid += 1
                continue
            valid.append((end-start)/1_000_000)
        except (ValueError, IndexError):
            invalid += 1
    budget = 1000/refresh_hz
    return {"valid_frames":len(valid),"excluded_flagged":skipped,
            "invalid_samples":invalid,"refresh_hz":refresh_hz,
            "nominal_budget_ms":round(budget,3),
            "duration_ms":{"p50":percentiles(valid,.50),"p95":percentiles(valid,.95),
                           "p99":percentiles(valid,.99),"max":round(max(valid),3) if valid else None},
            "over_nominal_budget":sum(v>budget for v in valid),
            "note":"Nominal vsync budget comparison only; gfxinfo ring buffer and flags limit coverage. No FPS or physical-display jank conclusion."}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("framestats",type=Path)
    p.add_argument("--refresh-hz",type=float,required=True)
    args=p.parse_args()
    print(json.dumps(parse(args.framestats.read_text(errors="replace"),args.refresh_hz),indent=2))
if __name__=="__main__":
    main()
