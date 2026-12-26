#!/usr/bin/env python3
"""Cross-platform validator for Space Industry Minecraft 1.21.1 assets.

Checks all blockstates, block/item models, texture references, MC 1.21.1 model
geometry constraints (coords in [-16, 32], angles in {-45, -22.5, 0, 22.5, 45},
UV in [0, 16]), and client PartialModel references.
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
MAIN_DIR = REPO_ROOT / "spaceindustry-neoforge" / "src" / "main"
ASSETS = MAIN_DIR / "resources" / "assets" / "spaceindustry"
JAVA_CLIENT = MAIN_DIR / "java" / "com" / "spaceindustry" / "neoforge" / "client"

ALLOWED_ANGLES = {-45.0, -22.5, 0.0, 22.5, 45.0}


def resolve_textures(path: Path, seen: set[Path] | None = None) -> dict[str, str]:
    if seen is None:
        seen = set()
    if path in seen or not path.is_file():
        return {}
    seen.add(path)
    data = json.loads(path.read_text(encoding="utf-8"))
    merged: dict[str, str] = {}
    parent = data.get("parent", "")
    if isinstance(parent, str) and parent.startswith("spaceindustry:"):
        rel = parent.split(":", 1)[1]
        merged.update(resolve_textures(ASSETS / "models" / f"{rel}.json", seen))
    merged.update(data.get("textures", {}))
    return merged


def main() -> int:
    errors: list[str] = []
    checked_models = 0
    checked_blockstates = 0
    checked_partials = 0

    for model_path in sorted((ASSETS / "models").rglob("*.json")):
        checked_models += 1
        rel_name = model_path.relative_to(ASSETS).as_posix()
        try:
            data = json.loads(model_path.read_text(encoding="utf-8"))
        except Exception as exc:
            errors.append(f"{rel_name}: invalid JSON ({exc})")
            continue

        textures = resolve_textures(model_path)
        for key, val in textures.items():
            if not isinstance(val, str):
                errors.append(f"{rel_name}: non-string texture value for {key}")
            elif val.startswith("#"):
                if val[1:] not in textures:
                    errors.append(f"{rel_name}: unresolved texture ref {val}")
            elif val.startswith("spaceindustry:"):
                rel = val.split(":", 1)[1]
                png = ASSETS / "textures" / f"{rel}.png"
                if not png.is_file():
                    errors.append(f"{rel_name}: missing texture {png.relative_to(REPO_ROOT).as_posix()}")

        for idx, el in enumerate(data.get("elements", [])):
            frm = el.get("from", [])
            to = el.get("to", [])
            if len(frm) != 3 or len(to) != 3:
                errors.append(f"{rel_name}[{idx}]: invalid from/to length")
                continue
            for axis in range(3):
                if not (-16.0 <= float(frm[axis]) <= 32.0 and -16.0 <= float(to[axis]) <= 32.0):
                    errors.append(f"{rel_name}[{idx}]: coord out of [-16,32]: {frm}..{to}")
                if float(frm[axis]) > float(to[axis]):
                    errors.append(f"{rel_name}[{idx}]: from > to on axis {axis}: {frm}..{to}")
            rot = el.get("rotation")
            if rot is not None:
                ang = float(rot.get("angle", 0.0))
                if ang not in ALLOWED_ANGLES:
                    errors.append(f"{rel_name}[{idx}]: illegal MC rotation angle {ang}")
                if rot.get("axis") not in ("x", "y", "z"):
                    errors.append(f"{rel_name}[{idx}]: illegal rotation axis {rot.get('axis')}")
            for face_name, face in el.get("faces", {}).items():
                tex = face.get("texture", "")
                if isinstance(tex, str) and tex.startswith("#") and tex[1:] not in textures:
                    errors.append(f"{rel_name}[{idx}].{face_name}: unknown texture key {tex}")
                uv = face.get("uv")
                if uv is not None:
                    if len(uv) != 4 or any(not (0.0 <= float(c) <= 16.0) for c in uv):
                        errors.append(f"{rel_name}[{idx}].{face_name}: UV out of [0,16]: {uv}")

    for bs_path in sorted((ASSETS / "blockstates").glob("*.json")):
        checked_blockstates += 1
        rel_name = bs_path.relative_to(ASSETS).as_posix()
        try:
            data = json.loads(bs_path.read_text(encoding="utf-8"))
        except Exception as exc:
            errors.append(f"{rel_name}: invalid JSON ({exc})")
            continue
        for var_key, var_val in data.get("variants", {}).items():
            entries = var_val if isinstance(var_val, list) else [var_val]
            for entry in entries:
                model_ref = entry.get("model", "")
                if isinstance(model_ref, str) and model_ref.startswith("spaceindustry:"):
                    rel = model_ref.split(":", 1)[1]
                    mp = ASSETS / "models" / f"{rel}.json"
                    if not mp.is_file():
                        errors.append(f"{rel_name} ({var_key}): missing model {mp.relative_to(REPO_ROOT).as_posix()}")

    partial_pattern = re.compile(
        r'PartialModel\.of\(\s*ResourceLocation\.fromNamespaceAndPath\([^,]+,\s*"([^"]+)"'
    )
    for java_file in sorted(JAVA_CLIENT.glob("*.java")):
        txt = java_file.read_text(encoding="utf-8")
        for match in partial_pattern.finditer(txt):
            checked_partials += 1
            rel = match.group(1)
            mp = ASSETS / "models" / f"{rel}.json"
            if not mp.is_file():
                errors.append(
                    f"{java_file.name}: missing PartialModel {mp.relative_to(REPO_ROOT).as_posix()}"
                )

    print(
        f"CHECKED_MODELS={checked_models} CHECKED_BLOCKSTATES={checked_blockstates} "
        f"CHECKED_PARTIALS={checked_partials} ERRORS={len(errors)}"
    )
    for err in errors:
        print(f"ERROR: {err}", file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
