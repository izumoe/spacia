import copy
import json
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from analyze_codec_jfr import summarize_events


class CodecJfrTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Actual JDK 25 G1 events from a 96 MiB allocation workload with explicit GC.
        cls.recording = json.loads((Path(__file__).parent / "fixtures/codec_gc_events.json").read_text())

    def test_counts_pauses_without_counting_concurrent_gc_as_stalls(self):
        result = summarize_events(self.recording, 1796072559860, 0.1)
        self.assertEqual(2, result["pauseCount"])
        self.assertEqual(3, result["collectionEventCount"])
        self.assertAlmostEqual(9.091708, result["totalPauseMillis"])
        self.assertAlmostEqual(9.091708, result["inWindowPauseMillis"])
        self.assertAlmostEqual(5.0265, result["maxPauseMillis"])
        self.assertAlmostEqual(5.0265, result["p95PauseMillis"])

    def test_clips_pause_time_at_window_boundary_without_hiding_whole_pause(self):
        result = summarize_events(self.recording, 1796072559867, 0.001)
        self.assertEqual(1, result["pauseCount"])
        self.assertAlmostEqual(1.0, result["inWindowPauseMillis"])
        self.assertAlmostEqual(4.065208, result["totalPauseMillis"])
        self.assertAlmostEqual(4.065208, result["maxPauseMillis"])
        self.assertAlmostEqual(1.0, result["pauses"][0]["inWindowMillis"])

    def test_window_excludes_startup_and_reports_zero_when_no_pauses_occur(self):
        result = summarize_events(self.recording, 1796072560000, 1)
        self.assertEqual(0, result["pauseCount"])
        for key in ("totalPauseMillis", "inWindowPauseMillis", "maxPauseMillis", "p95PauseMillis"):
            self.assertEqual(0, result[key])

    def test_half_open_window_does_not_count_touching_events(self):
        recording = copy.deepcopy(self.recording)
        recording["recording"]["events"] = [{"type": "jdk.GCPhasePause", "values": {
            "startTime": "2026-11-30T21:02:39.800Z", "duration": "PT0.06S", "gcId": 1}},
            {"type": "jdk.GCPhasePause", "values": {
                "startTime": "2026-11-30T21:02:39.960Z", "duration": "PT0.01S", "gcId": 2}}]
        self.assertEqual(0, summarize_events(recording, 1796072559860, 0.1)["pauseCount"])

    def test_handles_nanosecond_edges_and_long_durations(self):
        recording = {"recording": {"events": [{"type": "jdk.GCPhasePause", "values": {
            "startTime": "2026-11-30T21:02:39.859999999Z", "duration": "PT0.000000002S", "gcId": 1}},
            {"type": "jdk.GarbageCollection", "values": {
                "startTime": "2026-11-30T21:00:00Z", "duration": "PT1H2M3.5S", "gcId": 2}}]}}
        result = summarize_events(recording, 1796072559860, 0.1)
        self.assertEqual(1, result["pauseCount"])
        self.assertEqual(1, result["collectionEventCount"])
        self.assertAlmostEqual(0.000001, result["inWindowPauseMillis"])
        self.assertAlmostEqual(0.000002, result["totalPauseMillis"])

    def test_rejects_invalid_windows_timestamps_and_durations(self):
        for start, duration in ((float("nan"), 1), (0, float("inf")), (0, 0), (0, -1)):
            with self.subTest(start=start, duration=duration), self.assertRaises(ValueError):
                summarize_events(self.recording, start, duration)
        for field, value in (("duration", "PT-1S"), ("duration", "invalid"),
                             ("startTime", "2026-11-30T21:02:39"), ("startTime", "invalid")):
            recording = copy.deepcopy(self.recording)
            recording["recording"]["events"][0]["values"][field] = value
            with self.subTest(field=field, value=value), self.assertRaises(ValueError):
                summarize_events(recording, 1796072559860, 1)


if __name__ == "__main__":
    unittest.main()
