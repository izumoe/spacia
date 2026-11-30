"""Generate head-style rotations from the unrotated speaker models."""
from copy import deepcopy
import json
from pathlib import Path


assets = Path(__file__).resolve().parents[1] / "common/src/main/resources/assets/spatial_radio"
models = assets / "models/block"
angles = {1: ("22_5", -22.5), 2: ("45", -45), 3: ("minus22_5", 22.5)}


def write_model(path, parent, elements):
    lines = ["{", f'  "parent": "{parent}",', '  "elements": [']
    for index, element in enumerate(elements):
        lines.append('    {"from": ' + json.dumps(element["from"]) + ', "to": ' + json.dumps(element["to"]) + ",")
        lines.append('     "rotation": ' + json.dumps(element["rotation"]) + ",")
        lines.append('     "faces": {')
        faces = list(element["faces"].items())
        for offset in range(0, len(faces), 2):
            pair = ", ".join(json.dumps(key) + ": " + json.dumps(value) for key, value in faces[offset:offset + 2])
            lines.append("       " + pair + ("," if offset + 2 < len(faces) else ""))
        lines.append("     }}" + ("," if index + 1 < len(elements) else ""))
    path.write_text("\n".join([*lines, "  ]", "}"]) + "\n")


for name in ("radio", "multiroom_speaker", "bookshelf_speaker", "floorstanding_speaker", "wall_speaker"):
    base = json.loads((models / f"{name}.json").read_text())
    on_textures = json.loads((models / f"{name}_on.json").read_text())["textures"]
    for suffix, angle in angles.values():
        elements = deepcopy(base["elements"])
        for element in elements:
            if "rotation" in element:
                raise ValueError(f"{name} already contains an element rotation")
            element["rotation"] = {"origin": [8, 8, 8], "axis": "y", "angle": angle}
        rotated = f"{name}_{suffix}"
        write_model(models / f"{rotated}.json", f"spatial_radio:block/{name}", elements)
        (models / f"{rotated}_on.json").write_text(json.dumps({
            "parent": f"spatial_radio:block/{rotated}", "textures": on_textures
        }, indent=2) + "\n")

    wall = name == "wall_speaker"
    lines = ["{", '  "multipart": [' if wall else '  "variants": {']
    if wall:
        for facing, angle in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
            lines.append("    " + json.dumps({"when": {"facing": facing}, "apply": {
                "model": "spatial_radio:block/wall_speaker_bracket", "y": angle
            }}) + ",")
    for rotation in range(16):
        remainder = rotation % 4
        quadrant = (rotation // 4 + (1 if remainder == 3 else 0)) % 4
        model = name if remainder == 0 else f"{name}_{angles[remainder][0]}"
        for lit in (False, True):
            variant = {"model": f"spatial_radio:block/{model}" + ("_on" if lit else "")}
            if quadrant:
                variant["y"] = quadrant * 90
            if wall:
                entry = json.dumps({"when": {"lit": str(lit).lower(), "rotation": str(rotation)}, "apply": variant})
            else:
                key = f"lit={str(lit).lower()},rotation={rotation}"
                entry = json.dumps(key) + ": " + json.dumps(variant)
            lines.append("    " + entry + ("," if rotation < 15 or not lit else ""))
    (assets / "blockstates" / f"{name}.json").write_text("\n".join([*lines, "  ]" if wall else "  }", "}"]) + "\n")
