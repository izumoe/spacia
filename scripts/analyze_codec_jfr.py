#!/usr/bin/env python3
"""Extract GC pauses and frame presentation calls intersecting each measured window."""

import argparse
from datetime import datetime
from decimal import Decimal
import json
import math
from pathlib import Path
import re
import subprocess

from test_dedicated import JAVA, ROOT

TIMESTAMP = re.compile(r"(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.(\d{1,9}))?(Z|[+-]\d{2}:\d{2})")
DURATION = re.compile(r"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?")


def timestamp_nanos(value):
    match = TIMESTAMP.fullmatch(value)
    if not match:
        raise ValueError(f"Invalid JFR timestamp: {value}")
    base, fraction, zone = match.groups()
    seconds = int(datetime.fromisoformat(base + zone).timestamp())
    return seconds * 1_000_000_000 + int((fraction or "").ljust(9, "0"))


def duration_nanos(value):
    match = DURATION.fullmatch(value)
    if not match or not any(match.groups()):
        raise ValueError(f"Invalid JFR duration: {value}")
    hours, minutes, seconds = match.groups()
    return int((Decimal(hours or 0) * 3600 + Decimal(minutes or 0) * 60 + Decimal(seconds or 0)) * 1_000_000_000)


def percentile(sorted_values, fraction):
    return sorted_values[math.ceil(len(sorted_values) * fraction) - 1] if sorted_values else 0


def summarize_events(recording, started_at_millis, elapsed_seconds):
    start, elapsed = Decimal(str(started_at_millis)), Decimal(str(elapsed_seconds))
    if not start.is_finite() or not elapsed.is_finite() or start < 0 or elapsed <= 0:
        raise ValueError("Expected a finite positive measurement window")
    start_nanos = int(start * 1_000_000)
    end_nanos = start_nanos + int(elapsed * 1_000_000_000)
    pauses, collections, presentation = [], 0, []
    for event in recording["recording"]["events"]:
        if event["type"] not in ("jdk.GCPhasePause", "jdk.GarbageCollection", "radio.spacia.FramePresentation"):
            continue
        values = event["values"]
        event_start = timestamp_nanos(values["startTime"])
        duration = duration_nanos(values["duration"])
        overlap = min(end_nanos, event_start + duration) - max(start_nanos, event_start)
        if overlap <= 0:
            continue
        if event["type"] == "jdk.GarbageCollection":
            collections += 1
        elif event["type"] == "radio.spacia.FramePresentation":
            presentation.append((duration / 1_000_000, overlap / 1_000_000))
        else:
            pauses.append({"gcId": values["gcId"], "startedAt": values["startTime"],
                           "durationMillis": duration / 1_000_000, "inWindowMillis": overlap / 1_000_000})
    durations = sorted(pause["durationMillis"] for pause in pauses)
    presentation_durations = sorted(duration for duration, overlap in presentation)
    return {"windowStartMillis": float(start), "windowSeconds": float(elapsed),
            "pauseCount": len(pauses), "collectionEventCount": collections,
            "totalPauseMillis": sum(durations), "inWindowPauseMillis": sum(pause["inWindowMillis"] for pause in pauses),
            "maxPauseMillis": durations[-1] if durations else 0,
            "p95PauseMillis": percentile(durations, 0.95), "pauses": pauses,
            "presentation": {"count": len(presentation), "p50Millis": percentile(presentation_durations, 0.50),
                             "p95Millis": percentile(presentation_durations, 0.95),
                             "p99Millis": percentile(presentation_durations, 0.99),
                             "maxMillis": presentation_durations[-1] if presentation_durations else 0,
                             "totalMillis": sum(presentation_durations),
                             "inWindowMillis": sum(overlap for duration, overlap in presentation)}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path, help="Directory printed by profile_codecs.py")
    args = parser.parse_args()
    jfr = JAVA.parent / "jfr"
    if not jfr.is_file():
        jfr = ROOT / "build/tools/java25/bin/jfr"
    if not jfr.is_file():
        parser.error("Set JAVA_HOME to the Java 25 JDK used for the recording")
    measurements = sorted(args.run.glob("*/measurement.json"))
    if not measurements:
        parser.error("No measurement.json files found")
    summaries = []
    for path in measurements:
        measurement = json.loads(path.read_text())
        summary = {key: measurement[key] for key in ("label", "codec", "stations", "repeat")}
        for side, directory in (("server", path.parent / "server"), ("client", path.parent / "RadioTest1")):
            output = subprocess.run([str(jfr), "print", "--json", "--events",
                                     "jdk.GCPhasePause,jdk.GarbageCollection,radio.spacia.FramePresentation",
                                     str(directory / "measurement.jfr")], check=True, capture_output=True, text=True)
            (directory / "jfr-gc-events.json").write_text(output.stdout)
            window = measurement[side]
            summary[side] = summarize_events(json.loads(output.stdout), window["startedAtMillis"], window["elapsedSeconds"])
        summaries.append(summary)
        print(f"{summary['label']}: client max GC pause={summary['client']['maxPauseMillis']:.3f} ms; "
              f"server max GC pause={summary['server']['maxPauseMillis']:.3f} ms")
    destination = args.run / "gc-pauses.json"
    destination.write_text(json.dumps(summaries, indent=2) + "\n")
    print(f"GC pause results: {destination}")


if __name__ == "__main__":
    main()
