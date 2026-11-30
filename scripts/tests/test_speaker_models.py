import itertools
import json
import math
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


def matrix(x=0, y=0, z=0):
    x, y, z = map(math.radians, (x, y, z))
    cx, cy, cz = math.cos(x), math.cos(y), math.cos(z)
    sx, sy, sz = math.sin(x), math.sin(y), math.sin(z)
    return ((cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx),
            (sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx),
            (-sy, cy * sx, cy * cx))


def rotate(point, rotation):
    origin = rotation.get("origin", [8, 8, 8])
    angles = {rotation["axis"]: rotation["angle"]} if "axis" in rotation else {
        axis: rotation.get(axis, 0) for axis in "xyz"}
    m = matrix(**angles)
    return tuple(origin[i] + sum(m[i][j] * (point[j] - origin[j]) for j in range(3)) for i in range(3))


class SpeakerModelTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.directory = tempfile.TemporaryDirectory()
        root = Path(cls.directory.name)
        scripts = root / "scripts"
        scripts.mkdir()
        source = Path(__file__).resolve().parents[1] / "generate_speaker_rotations.py"
        shutil.copy2(source, scripts / source.name)
        cls.assets = root / "common/src/main/resources/assets/spatial_radio"
        cls.models = cls.assets / "models/block"
        cls.models.mkdir(parents=True)
        (cls.assets / "blockstates").mkdir()
        faces = {face: {"texture": "#front", "uv": [0, 0, 16, 16]} for face in ("north", "south", "east", "west", "up", "down")}
        cls.original = {}
        for name in ("radio", "multiroom_speaker", "bookshelf_speaker", "floorstanding_speaker", "wall_speaker", "hifi_speaker"):
            element = {"from": [3.5, 3.5, 3.5], "to": [12.5, 12.5, 12.5], "faces": faces}
            if name == "hifi_speaker":
                element = {"from": [6, 6, 6], "to": [10, 10, 10], "faces": faces,
                           "rotation": {"origin": [7, 9, 8], "x": 13, "y": 17, "z": 31}, "light_emission": 2}
            cls.original[name] = element
            elements = [element]
            if name == "hifi_speaker":
                cls.gimbal = {**element, "rotation": {"origin": [6, 8, 9], "axis": "y", "angle": -45}}
                elements.append(cls.gimbal)
            (cls.models / f"{name}.json").write_text(json.dumps({"parent": "minecraft:block/block", "textures": {"front": "minecraft:block/black_concrete"}, "elements": elements}))
            (cls.models / f"{name}_on.json").write_text(json.dumps({"parent": f"spatial_radio:block/{name}", "textures": {}}))
            grille = {"from": [4, 4, 3.25], "to": [12, 12, 3.5],
                      "faces": {"north": {"texture": "#cloth", "tintindex": 0}}}
            (cls.models / f"{name}_grille.json").write_text(json.dumps({"textures": {"cloth": "minecraft:block/white_wool"}, "elements": [grille]}))
        subprocess.run([sys.executable, str(scripts / source.name)], check=True, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        cls.directory.cleanup()

    def parts(self, name, **state):
        data = json.loads((self.assets / "blockstates" / f"{name}.json").read_text())
        self.assertIn("multipart", data, "Cabinet and removable grille must be separate model parts")
        state = {key: str(value).lower() for key, value in state.items()}
        return [part["apply"] for part in data["multipart"] if all(state[key] == str(value).lower() for key, value in part["when"].items())]

    def elements(self, model, models=None):
        models = self.models if models is None else models
        data = json.loads((models / (model.removeprefix("spatial_radio:block/") + ".json")).read_text())
        return data["elements"] if "elements" in data else self.elements(data["parent"], models)

    def test_every_state_selects_one_cabinet_and_only_covered_states_select_a_grille(self):
        for name in self.original:
            tilts = range(-2, 3) if name == "wall_speaker" else [0]
            facings = ("north", "east", "south", "west") if name == "wall_speaker" else ["north"]
            for rotation, tilt, facing, lit, covered in itertools.product(range(16), tilts, facings, (False, True), (False, True)):
                parts = self.parts(name, rotation=rotation, tilt=tilt + 2, facing=facing, lit=lit, covered=covered)
                grilles = [p for p in parts if "_grille" in p["model"]]
                cabinets = [p for p in parts if "_grille" not in p["model"] and "_bracket" not in p["model"]]
                self.assertEqual(1, len(cabinets), (name, rotation, tilt, lit, covered))
                self.assertEqual(int(covered), len(grilles))
                for part in grilles:
                    self.assertTrue(all(face["tintindex"] == 0 for element in self.elements(part["model"]) for face in element["faces"].values()))

    def test_generated_models_preserve_intrinsic_geometry_then_apply_yaw_and_tilt(self):
        for name in ("hifi_speaker", "wall_speaker"):
            original = self.original[name]
            for rotation, tilt in itertools.product(range(16), range(-2, 3) if name == "wall_speaker" else [0]):
                parts = self.parts(name, rotation=rotation, tilt=tilt + 2, facing="north", lit=False, covered=False)
                cabinet = next(p for p in parts if "_bracket" not in p["model"])
                element = self.elements(cabinet["model"])[0]
                if name == "hifi_speaker":
                    self.assertEqual(2, element["light_emission"])
                for corner in itertools.product((0, 1), repeat=3):
                    point = tuple(original["to" if c else "from"][i] for i, c in enumerate(corner))
                    if "rotation" in original:
                        point = rotate(point, original["rotation"])
                    expected = rotate(point, {"x": tilt * 22.5, "y": -rotation * 22.5})
                    actual = tuple(element["to" if c else "from"][i] for i, c in enumerate(corner))
                    if "rotation" in element:
                        actual = rotate(actual, element["rotation"])
                    actual = rotate(actual, {"y": -cabinet.get("y", 0)})
                    for a, e in zip(actual, expected):
                        self.assertAlmostEqual(a, e, places=5, msg=(name, rotation, tilt, corner))
                    if name == "wall_speaker":
                        self.assertTrue(all(0 <= v <= 16 for v in actual))

    def test_compound_rotations_remain_correct_at_a_ninety_degree_euler_singularity(self):
        for rotation in range(16):
            part = self.parts("hifi_speaker", rotation=rotation, lit=False, covered=False)[0]
            element = self.elements(part["model"])[1]
            for corner in itertools.product((0, 1), repeat=3):
                point = tuple(self.gimbal["to" if c else "from"][i] for i, c in enumerate(corner))
                expected = rotate(rotate(point, self.gimbal["rotation"]), {"y": -rotation * 22.5})
                actual = tuple(element["to" if c else "from"][i] for i, c in enumerate(corner))
                actual = rotate(rotate(actual, element["rotation"]), {"y": -part.get("y", 0)})
                for a, e in zip(actual, expected):
                    self.assertAlmostEqual(a, e, places=5)

    def test_shipped_cabinets_and_grilles_fit_inside_their_block_at_every_aiming_angle(self):
        assets = Path(__file__).resolve().parents[2] / "common/src/main/resources/assets/spatial_radio"
        for name in self.original:
            parts = json.loads((assets / "blockstates" / f"{name}.json").read_text())["multipart"]
            for rotation, tilt in itertools.product(range(16), range(5) if name == "wall_speaker" else [2]):
                state = {"rotation": str(rotation), "tilt": str(tilt), "lit": "false", "covered": "true", "facing": "north"}
                for part in parts:
                    if not all(state[key] == str(value) for key, value in part["when"].items()):
                        continue
                    apply = part["apply"]
                    for element in self.elements(apply["model"], assets / "models/block"):
                        for corner in itertools.product((0, 1), repeat=3):
                            point = tuple(element["to" if c else "from"][i] for i, c in enumerate(corner))
                            if "rotation" in element:
                                point = rotate(point, element["rotation"])
                            point = rotate(point, {"y": -apply.get("y", 0)})
                            self.assertTrue(all(-1e-5 <= value <= 16 + 1e-5 for value in point), (name, rotation, tilt, element.get("name"), point))


if __name__ == "__main__":
    unittest.main()
