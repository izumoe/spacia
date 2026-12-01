import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from package_release import package_release


class PackageReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.version = "0.1.0-beta.1"
        self.body = self.source_jar()
        self.requests = []
        owner = self

        class SourceHandler(BaseHTTPRequestHandler):
            def do_GET(self):
                owner.requests.append(self.path)
                self.send_response(200)
                self.end_headers()
                self.wfile.write(owner.body)

            def log_message(self, *args):
                pass

        self.http = ThreadingHTTPServer(("127.0.0.1", 0), SourceHandler)
        self.thread = threading.Thread(target=self.http.serve_forever)
        self.thread.start()
        self.addCleanup(self.close_server)
        (self.root / "release").mkdir()
        (self.root / ".gitignore").write_text("build/\nfabric/build/\nneoforge/build/\n")
        (self.root / "gradle.properties").write_text(f"version={self.version}\nminecraft_version=26.3\nmod_id=spatial_radio\n")
        (self.root / "LICENSE").write_text("European Union Public Licence v. 1.2\n")
        (self.root / "release/README.md").write_text("Sources and rebuild instructions.\n")
        notices = self.root / "common/src/main/resources/META-INF/licenses"
        notices.mkdir(parents=True)
        (notices / "dependency.txt").write_text("Dependency copyright and licence.\n")
        self.manifest = {
            "artifacts": {"dependency-1.jar": ["dependency-1-sources.jar"]},
            "sources": [{"file": "dependency-1-sources.jar",
                         "url": f"http://127.0.0.1:{self.http.server_port}/source.jar",
                         "sha256": hashlib.sha256(self.body).hexdigest()}],
        }
        self.save_manifest()
        self.git("init", "-q")
        self.git("config", "user.name", "Release test")
        self.git("config", "user.email", "release-test@example.invalid")
        self.commit()
        self.mods = {}
        for loader in ("fabric", "neoforge"):
            path = self.root / loader / "build/libs" / f"spatial_radio-{loader}-26.3-{self.version}.jar"
            path.parent.mkdir(parents=True)
            self.mods[loader] = path
            self.write_mod(loader)
        self.output = self.root / "build/release"

    def close_server(self):
        self.http.shutdown()
        self.http.server_close()
        self.thread.join()

    @staticmethod
    def source_jar():
        contents = io.BytesIO()
        with zipfile.ZipFile(contents, "w") as archive:
            archive.writestr("Dependency.java", "class Dependency {}")
        return contents.getvalue()

    def git(self, *args):
        return subprocess.check_output(["git", *args], cwd=self.root, stderr=subprocess.STDOUT)

    def commit(self):
        self.git("add", ".")
        self.git("commit", "-qm", "Release fixture")

    def save_manifest(self):
        (self.root / "release/dependencies.json").write_text(json.dumps(self.manifest))

    def write_mod(self, loader, *, version=None, dependency="dependency-1.jar"):
        with zipfile.ZipFile(self.mods[loader], "w") as archive:
            archive.writestr("META-INF/jars/" + dependency, self.source_jar())
            if loader == "fabric":
                archive.writestr("fabric.mod.json", json.dumps({"version": version or self.version,
                                                               "jars": [{"file": "META-INF/jars/" + dependency}]}))
            else:
                archive.writestr("META-INF/neoforge.mods.toml", f'[[mods]]\nversion="{version or self.version}"\n')
                archive.writestr("META-INF/jarjar/metadata.json", json.dumps({"jars": [{"path": "META-INF/jars/" + dependency}]}))

    def test_packages_both_mods_exact_project_sources_notices_and_checksummed_dependencies(self):
        package_release(self.root, self.output)
        bundle = self.output / f"spatial-radio-{self.version}-sources.zip"
        self.assertEqual({p.name for p in self.mods.values()} | {bundle.name, "SHA256SUMS"},
                         {p.name for p in self.output.iterdir()})
        for path in self.mods.values():
            self.assertEqual(path.read_bytes(), (self.output / path.name).read_bytes())
        with zipfile.ZipFile(bundle) as archive:
            self.assertTrue(all(entry.date_time == (1980, 1, 1, 0, 0, 0) for entry in archive.infolist()))
            self.assertEqual(self.body, archive.read("dependencies/dependency-1-sources.jar"))
            self.assertEqual(self.manifest, json.loads(archive.read("dependencies.json")))
            self.assertIn(b"copyright", archive.read("notices/dependency.txt"))
            self.assertIn(b"rebuild", archive.read("README.md"))
            project = io.BytesIO(archive.read(f"spatial-radio-{self.version}-project.zip"))
            with zipfile.ZipFile(project) as sources:
                self.assertIn(f"spatial-radio-{self.version}/LICENSE", sources.namelist())
                self.assertFalse(any("/.git/" in name or "/build/" in name for name in sources.namelist()))
        for line in (self.output / "SHA256SUMS").read_text().splitlines():
            digest, name = line.split("  ")
            self.assertEqual(digest, hashlib.sha256((self.output / name).read_bytes()).hexdigest())
        first = bundle.read_bytes()
        package_release(self.root, self.output)
        self.assertEqual(first, bundle.read_bytes())
        self.assertEqual(["/source.jar"], self.requests, "Verified cached sources should be reusable offline")

    def test_corrupt_download_fails_without_replacing_existing_release(self):
        self.output.mkdir(parents=True)
        (self.output / "keep.txt").write_text("Previous release")
        self.body = b"not the pinned source"
        with self.assertRaisesRegex(ValueError, "checksum"):
            package_release(self.root, self.output)
        self.assertEqual(["keep.txt"], [p.name for p in self.output.iterdir()])
        self.assertEqual([], list((self.root / "build/release-sources").iterdir()))

    def test_refuses_to_mix_old_assets_into_a_new_release(self):
        package_release(self.root, self.output)
        (self.output / "old-release.jar").write_bytes(b"previous version")
        with self.assertRaisesRegex(ValueError, "Unexpected release assets"):
            package_release(self.root, self.output)

    def test_accepts_source_archive_names_with_semver_build_metadata(self):
        name = "dependency-1.0+wasi-preview-sources.jar"
        self.manifest["sources"][0]["file"] = name
        self.manifest["artifacts"]["dependency-1.jar"] = [name]
        self.save_manifest()
        self.commit()
        package_release(self.root, self.output)
        with zipfile.ZipFile(self.output / f"spatial-radio-{self.version}-sources.zip") as archive:
            self.assertEqual(self.body, archive.read("dependencies/" + name))

    def test_rejects_corrupt_cached_sources(self):
        package_release(self.root, self.output)
        cached = next((self.root / "build/release-sources").glob("*"))
        cached.write_bytes(b"changed cached source")
        with self.assertRaisesRegex(ValueError, "checksum"):
            package_release(self.root, self.output)

    def test_missing_mod_mismatched_version_and_uncovered_dependencies_fail_before_download(self):
        for loader in ("fabric", "neoforge"):
            with self.subTest(loader=loader):
                original = self.mods[loader].read_bytes()
                self.mods[loader].unlink()
                with self.assertRaisesRegex(ValueError, "Missing.*jar"):
                    package_release(self.root, self.output)
                self.mods[loader].write_bytes(original)
                self.write_mod(loader, version="0.0.0")
                with self.assertRaisesRegex(ValueError, "version"):
                    package_release(self.root, self.output)
                self.write_mod(loader, dependency="uncovered.jar")
                with self.assertRaisesRegex(ValueError, "source coverage"):
                    package_release(self.root, self.output)
                self.write_mod(loader)
        self.assertEqual([], self.requests)

    def test_rejects_dirty_or_unlicensed_project_and_development_version(self):
        license_file = self.root / "LICENSE"
        license_file.write_text("uncommitted change")
        with self.assertRaisesRegex(ValueError, "clean") as failure:
            package_release(self.root, self.output)
        self.assertIn("LICENSE", str(failure.exception))
        license_file.unlink()
        self.commit()
        with self.assertRaisesRegex(ValueError, "LICENSE"):
            package_release(self.root, self.output)
        license_file.write_text("European Union Public Licence v. 1.2\n")
        (self.root / "gradle.properties").write_text("version=0.1.0-dev\nminecraft_version=26.3\nmod_id=spatial_radio\n")
        self.commit()
        with self.assertRaisesRegex(ValueError, "release version"):
            package_release(self.root, self.output)
        self.assertEqual([], self.requests)

    def test_rejects_unsafe_duplicate_or_incomplete_source_manifests(self):
        original = json.loads(json.dumps(self.manifest))
        mutations = [lambda m: m["sources"][0].update(file="../escape.zip"),
                     lambda m: m["sources"].append(dict(m["sources"][0])),
                     lambda m: m["sources"][0].update(sha256="invalid"),
                     lambda m: m["sources"].clear(),
                     lambda m: m["artifacts"].update({"dependency-1.jar": []})]
        for mutation in mutations:
            self.manifest = json.loads(json.dumps(original))
            mutation(self.manifest)
            self.save_manifest()
            self.commit()
            with self.assertRaises(ValueError):
                package_release(self.root, self.output)
        self.assertEqual([], self.requests)


if __name__ == "__main__":
    unittest.main()
