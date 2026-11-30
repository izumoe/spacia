import copy
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from profile_codecs import load_result, scenario_order, validate_window


def results(codec="native", stations=4, seconds=45):
    common = {"label": "sample", "codec": codec, "pid": 42, "startedAtMillis": 100000,
              "elapsedSeconds": seconds, "timelineClears": 0,
              "heapStartBytes": 100000, "heapEndBytes": 110000, "heapPeakBytes": 150000,
              "gcCollections": 2, "gcMillis": 5, "encodeCalls": 0, "decodeCalls": 0,
              "managedEncodeCalls": 0, "managedDecodeCalls": 0}
    server, client = copy.deepcopy(common), copy.deepcopy(common)
    server["encodeCalls"] = client["decodeCalls"] = seconds * 50 * stations
    server["frames"] = {"count": 0, "invalidFrames": 0, "overflowFrames": 0}
    client["frames"] = {"count": seconds * 60, "p50Millis": 16.7, "p95Millis": 17.0,
                        "p99Millis": 18.0, "maxMillis": 60.0, "over16Millis": 500,
                        "over33Millis": 2, "over50Millis": 1, "over100Millis": 0,
                        "invalidFrames": 0, "overflowFrames": 0}
    if codec == "concentus":
        server["managedEncodeCalls"] = server["encodeCalls"]
        client["managedDecodeCalls"] = client["decodeCalls"]
    before = {"soundStarts": stations, "mediaConnections": stations, "nonsilentReads": 10,
              "pcmReads": 10, "activeVoices": stations,
              "playbackStatuses": {str(i): "PLAYING" for i in range(stations)}}
    after = {**before, "nonsilentReads": 1000, "pcmReads": 1000}
    return server, client, before, after


class CodecProfileTest(unittest.TestCase):
    def test_cli_rejects_out_of_range_windows_before_java_lookup(self):
        script = Path(__file__).resolve().parents[1] / "profile_codecs.py"
        with tempfile.TemporaryDirectory() as directory:
            environment = {**os.environ, "JAVA_HOME": str(Path(directory) / "missing-jdk")}
            for seconds in (4, 181):
                result = subprocess.run([sys.executable, str(script), "--seconds", str(seconds), "--skip-build"],
                                        env=environment, capture_output=True, text=True)
                with self.subTest(seconds=seconds):
                    self.assertEqual(2, result.returncode)
                    self.assertIn("Use seconds", result.stderr)
                    self.assertNotIn("Set JAVA_HOME", result.stderr)

    def test_alternates_codec_order_between_repeats(self):
        self.assertEqual([("native", 1, 1), ("native", 4, 1), ("concentus", 1, 1), ("concentus", 4, 1),
                          ("concentus", 1, 2), ("concentus", 4, 2), ("native", 1, 2), ("native", 4, 2)],
                         scenario_order(2))
        for invalid in (0, -1):
            with self.assertRaises(ValueError):
                scenario_order(invalid)

    def test_validates_real_serialized_native_and_managed_results(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "profile-result.json"
            for codec in ("native", "concentus"):
                server, client, before, after = results(codec)
                path.write_text(json.dumps(client))
                loaded = load_result(path, "sample")
                validate_window(server, loaded, before, after, codec, 4, 45)
                self.assertIsNone(load_result(path, "stale-label"))

    def test_propagates_profile_errors_and_rejects_invalid_json(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "profile-result.json"
            self.assertIsNone(load_result(path, "sample"))
            path.write_text('{"label":"sample","error":"sample capacity exceeded"}')
            with self.assertRaisesRegex(RuntimeError, "sample capacity exceeded"):
                load_result(path, "sample")
            path.write_text("{")
            with self.assertRaises(json.JSONDecodeError):
                load_result(path, "sample")

    def test_rejects_wrong_backend_missing_work_and_menus(self):
        cases = ((0, "codec", "concentus"), (0, "encodeCalls", 0), (1, "decodeCalls", 0),
                 (0, "managedEncodeCalls", 10), (1, "managedDecodeCalls", 10),
                 (0, "decodeCalls", 10), (1, "encodeCalls", 10),
                 (0, "timelineClears", 1), (1, "timelineClears", 1))
        for side, field, value in cases:
            with self.subTest(side=side, field=field):
                records = results()
                records[side][field] = value
                with self.assertRaises(ValueError):
                    validate_window(*records, "native", 4, 45)
        for field, value in (("count", 0), ("invalidFrames", 1), ("overflowFrames", 1)):
            with self.subTest(field=field):
                records = results()
                records[1]["frames"][field] = value
                with self.assertRaises(ValueError):
                    validate_window(*records, "native", 4, 45)

    def test_rejects_incomplete_managed_work_and_nonfinite_measurements(self):
        for side, field in ((0, "managedEncodeCalls"), (1, "managedDecodeCalls")):
            records = results("concentus")
            records[side][field] -= 1
            with self.assertRaises(ValueError):
                validate_window(*records, "concentus", 4, 45)
        for field in ("elapsedSeconds", "gcMillis", "heapEndBytes"):
            for value in (float("nan"), float("inf"), -1):
                records = results()
                records[1][field] = value
                with self.assertRaises(ValueError):
                    validate_window(*records, "native", 4, 45)

    def test_rejects_dropouts_reconnects_and_silent_reads(self):
        changes = (("activeVoices", 3), ("soundStarts", 5), ("mediaConnections", 5),
                   ("nonsilentReads", 10), ("pcmReads", 10),
                   ("playbackStatuses", {"0": "RECONNECTING"}))
        for field, value in changes:
            records = results()
            records[3][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                validate_window(*records, "native", 4, 45)

    def test_preserves_bad_frame_times_as_measurements(self):
        records = results()
        records[1]["frames"].update(p95Millis=100, p99Millis=500, maxMillis=1000)
        validate_window(*records, "native", 4, 45)

    def test_requires_aligned_complete_windows(self):
        for field, value in (("label", "other"), ("startedAtMillis", 102000), ("elapsedSeconds", 20)):
            records = results()
            records[1][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                validate_window(*records, "native", 4, 45)


if __name__ == "__main__":
    unittest.main()
