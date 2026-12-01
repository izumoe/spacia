import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import sys
import tempfile
import threading
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from neoforge_client import client_command, library_entries, prepare_libraries


class NeoForgeClientTest(unittest.TestCase):
    def test_library_rules_select_host_and_child_versions_without_dropping_classifiers(self):
        parent = {"libraries": [{"name": "g:shared:1"},
                                {"name": "g:native:1:mac", "rules": [{"action": "allow", "os": {"name": "osx"}}]},
                                {"name": "g:native:1:linux", "rules": [{"action": "allow", "os": {"name": "linux"}}]}]}
        child = {"libraries": [{"name": "g:shared:2"}]}
        self.assertEqual(["g:shared:2", "g:native:1:mac"], [x["name"] for x in library_entries(parent, child, "osx")])
        self.assertEqual(["g:shared:2", "g:native:1:linux"], [x["name"] for x in library_entries(parent, child, "linux")])
        parent["libraries"][0]["rules"] = [{"action": "allow"}, {"action": "disallow", "os": {"name": "windows"}}]
        self.assertEqual([], library_entries(parent, {"libraries": []}, "windows"))

    def test_downloads_declared_library_bytes_and_rejects_corruption(self):
        body = b"declared jar contents"
        requests = []

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                requests.append(self.path)
                self.send_response(200)
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):
                pass

        http = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        worker = threading.Thread(target=http.serve_forever)
        worker.start()
        try:
            with tempfile.TemporaryDirectory() as temporary:
                root = Path(temporary)
                artifact = {"path": "g/lib/1/lib-1.jar", "url": f"http://127.0.0.1:{http.server_port}/lib.jar",
                            "sha1": hashlib.sha1(body).hexdigest()}
                parent = {"libraries": [{"name": "g:lib:1", "downloads": {"artifact": artifact}}]}
                paths = prepare_libraries(root, parent, {"libraries": []}, [], "linux")
                self.assertEqual(body, paths[0].read_bytes())
                self.assertEqual(paths, prepare_libraries(root, parent, {"libraries": []}, [], "linux"))
                self.assertEqual(["/lib.jar"], requests)
                paths[0].write_bytes(b"corrupted cached jar")
                with self.assertRaisesRegex(ValueError, "checksum"):
                    prepare_libraries(root, parent, {"libraries": []}, [], "linux")
                artifact["path"] = "../escape.jar"
                with self.assertRaisesRegex(ValueError, "path"):
                    prepare_libraries(root, parent, {"libraries": []}, [], "linux")
        finally:
            http.shutdown()
            http.server_close()
            worker.join()

    def test_launches_declared_neoforge_main_with_packaged_mod_directory_and_quickplay(self):
        profile = {"id": "neoforge-26.1.2.130", "mainClass": "net.neoforged.fml.startup.Client",
                   "arguments": {"jvm": ["-Djava.net.preferIPv6Addresses=system", "-DlibraryDirectory=${library_directory}", "--add-opens", "java.base/java.lang.invoke=ALL-UNNAMED"],
                                 "game": ["--fml.neoForgeVersion", "26.1.2.130", "--fml.mcVersion", "26.1.2", "--fml.neoFormVersion", "1"]}}
        args = client_command(Path("/jdk/bin/java"), {"assets": "/assets", "assetIndex": "idx"}, Path("/game"), Path("/install"),
                              profile, [Path("/libs/loader.jar"), Path("/libs/client.jar")], 25565, ["--enable-native-access=ALL-UNNAMED"])
        self.assertIn("net.neoforged.fml.startup.Client", args)
        self.assertIn(f"-DlibraryDirectory={Path('/install') / 'libraries'}", args)
        self.assertIn("-Djava.net.preferIPv6Addresses=system", args)
        self.assertEqual(str(Path("/game")), args[args.index("--gameDir") + 1])
        self.assertEqual("127.0.0.1:25565", args[args.index("--quickPlayMultiplayer") + 1])
        self.assertEqual("26.1.2.130", args[args.index("--fml.neoForgeVersion") + 1])
        self.assertNotIn("net.fabricmc.loader.impl.launch.knot.KnotClient", args)
        self.assertFalse(any("MOD_CLASSES" in value for value in args))
        profile["arguments"]["jvm"] = ["-Dunexpected=${unknown}"]
        with self.assertRaisesRegex(ValueError, "placeholder"):
            client_command(Path("/jdk/bin/java"), {"assets": "/assets", "assetIndex": "idx"}, Path("/game"), Path("/install"),
                           profile, [], 25565, [])


if __name__ == "__main__":
    unittest.main()
