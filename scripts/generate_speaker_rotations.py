"""Generate head-style rotations from the unrotated speaker models."""
from copy import deepcopy
import json
import math
from pathlib import Path


assets = Path(__file__).resolve().parents[1] / "common/src/main/resources/assets/spatial_radio"
models = assets / "models/block"
angles = {1: ("22_5", -22.5), 2: ("45", -45), 3: ("minus22_5", 22.5)}


def write_model(path, parent, elements):
    data = {"parent": parent, "elements": elements}
    if path.exists() and json.loads(path.read_text()) == data:
        return
    lines = ["{", f'  "parent": "{parent}",', '  "elements": [']
    for index, element in enumerate(elements):
        lines.append("    " + json.dumps(element, separators=(",", ":")) + ("," if index + 1 < len(elements) else ""))
    path.write_text("\n".join([*lines, "  ]", "}"]) + "\n")


def rotation_matrix(rotation):
    angles = {rotation["axis"]: rotation["angle"]} if "axis" in rotation else rotation
    x, y, z = (math.radians(angles.get(axis, 0)) for axis in "xyz")
    cx, cy, cz = math.cos(x), math.cos(y), math.cos(z)
    sx, sy, sz = math.sin(x), math.sin(y), math.sin(z)
    return ((cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx),
            (sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx),
            (-sy, cy * sx, cy * cx))


def rotate_elements(elements, yaw, tilt):
    result = deepcopy(elements)
    cabinet = rotation_matrix({"x": tilt * 22.5, "y": yaw})
    for element in result:
        intrinsic = element.get("rotation", {})
        if not intrinsic and tilt == 0:
            element["rotation"] = {"origin": [8, 8, 8], "axis": "y", "angle": yaw}
            continue
        local = rotation_matrix(intrinsic)
        origin = intrinsic.get("origin", [8, 8, 8])
        # Keep each driver's own hinge in place while rotating the complete cabinet.
        offset = [8 - origin[i] + sum(local[j][i] * (origin[j] - 8) for j in range(3)) for i in range(3)]
        for key in ("from", "to"):
            element[key] = [round(value + shift, 8) for value, shift in zip(element[key], offset)]
        combined = [[sum(cabinet[i][k] * local[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
        y = math.asin(max(-1, min(1, -combined[2][0])))
        if abs(math.cos(y)) > 1e-8:
            x = math.atan2(combined[2][1], combined[2][2])
            z = math.atan2(combined[1][0], combined[0][0])
        else:
            x = math.atan2(-combined[1][2], combined[1][1])
            z = 0
        element["rotation"] = {"origin": [8, 8, 8], **{axis: round(math.degrees(value), 8) for axis, value in zip("xyz", (x, y, z))}}
    return result


def model_name(name, remainder, tilt):
    if tilt:
        name += f"_{'up' if tilt > 0 else 'down'}_{abs(tilt)}"
    return name if remainder == 0 else f"{name}_{angles[remainder][0]}"


for name in ("radio", "multiroom_speaker", "bookshelf_speaker", "floorstanding_speaker", "wall_speaker", "hifi_speaker"):
    base = json.loads((models / f"{name}.json").read_text())
    grille = json.loads((models / f"{name}_grille.json").read_text())
    on_textures = json.loads((models / f"{name}_on.json").read_text())["textures"]
    wall = name == "wall_speaker"
    tilts = range(-2, 3) if wall else [0]
    for tilt in tilts:
        for remainder in range(4):
            if not tilt and not remainder:
                continue
            angle = 0 if remainder == 0 else angles[remainder][1]
            rotated = model_name(name, remainder, tilt)
            write_model(models / f"{rotated}.json", f"spatial_radio:block/{name}", rotate_elements(base["elements"], angle, tilt))
            (models / f"{rotated}_on.json").write_text(json.dumps({"parent": f"spatial_radio:block/{rotated}", "textures": on_textures}, indent=2) + "\n")
            write_model(models / f"{model_name(name + '_grille', remainder, tilt)}.json", f"spatial_radio:block/{name}_grille", rotate_elements(grille["elements"], angle, tilt))

    lines = ["{", '  "multipart": [']
    parts = []
    if wall:
        for facing, angle in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
            parts.append({"when": {"facing": facing}, "apply": {
                "model": "spatial_radio:block/wall_speaker_bracket", "y": angle
            }})
    for tilt in tilts:
        for rotation in range(16):
            remainder = rotation % 4
            quadrant = (rotation // 4 + (1 if remainder == 3 else 0)) % 4
            condition = {"rotation": str(rotation)}
            if wall:
                condition["tilt"] = str(tilt + 2)
            for lit in (False, True):
                variant = {"model": f"spatial_radio:block/{model_name(name, remainder, tilt)}" + ("_on" if lit else "")}
                if quadrant:
                    variant["y"] = quadrant * 90
                parts.append({"when": {**condition, "lit": str(lit).lower()}, "apply": variant})
            variant = {"model": f"spatial_radio:block/{model_name(name + '_grille', remainder, tilt)}"}
            if quadrant:
                variant["y"] = quadrant * 90
            parts.append({"when": {**condition, "covered": "true"}, "apply": variant})
    lines.extend("    " + json.dumps(part) + ("," if i + 1 < len(parts) else "") for i, part in enumerate(parts))
    (assets / "blockstates" / f"{name}.json").write_text("\n".join([*lines, "  ]", "}"]) + "\n")
