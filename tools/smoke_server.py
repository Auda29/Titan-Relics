"""Run an isolated, local Fabric server (26.2 by default; optional 1.21.1).

No downloads or profile edits. --accept-eula explicitly accepts Minecraft's EULA
for this test server: https://aka.ms/MinecraftEULA . Each run gets a fresh world.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import io
import json
import math
from pathlib import Path
import re
import shutil
import socket
import struct
import subprocess
import threading
import time
import zipfile
import zlib
import uuid

from relic_catalog import ASSETS, FAMILIES

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CACHE = Path("E:/Roaming/ModrinthApp")
DEFAULT_JAVA = DEFAULT_CACHE / "meta/java_versions/zulu25.36.205-ca-jre25.0.4.1-win_x64/bin/java.exe"
DEFAULT_SERVER = Path.home() / ".gradle/caches/fabric-loom/26.2/minecraft-server.jar"
BASE_MODS = ["fabric-api-0.161.0+26.2.jar", "lithostitched-1.8.0-fabric-26.2.jar"]
INTEGRATION_MODS = ["tectonic-3.0.26-fabric-26.2.jar", "Terralith_26.2_v2.6.4.jar",
                    "BiomesOPlenty-fabric-26.2-26.2.0.0.28.jar", "dungeons-and-taverns-5.3.2.jar",
                    "GlitchCore-fabric-26.2-26.2.0.0.0.jar", "TerraBlender-fabric-26.2-26.2.0.0.2.jar"]


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read_candidate_sites(path, selected, seed):
    """Candidate coordinates are nominations, not a substitute for saved natural starts."""
    data = json.loads(path.read_text(encoding='utf-8'))
    if data.get('seed') != seed or not set(selected) <= set(data.get('candidates', {})):
        raise ValueError('Natural candidates must match the seed and cover every selected template')
    candidates = data['candidates']
    for name in selected:
        sites = candidates[name]
        if not isinstance(sites, list) or not sites:
            raise ValueError('Each selected template needs candidate start chunks')
        for site in sites:
            if any(type(site.get(axis)) is not int or site[axis] % 16 for axis in ('x', 'z')):
                raise ValueError('Candidate coordinates must be integer chunk origins')
    return candidates


def read_nbt(data: bytes) -> dict:
    """Read standard big-endian NBT including chunk long arrays."""
    stream = io.BytesIO(data)

    def take(count):
        result = stream.read(count)
        if len(result) != count:
            raise ValueError("Truncated NBT")
        return result

    def number(fmt):
        return struct.unpack(">" + fmt, take(struct.calcsize(">" + fmt)))[0]

    def string():
        return take(number("H")).decode("utf-8", errors="replace")

    def value(tag):
        if tag in (1, 2, 3, 4, 5, 6):
            return number({1: "b", 2: "h", 3: "i", 4: "q", 5: "f", 6: "d"}[tag])
        if tag == 8:
            return string()
        if tag == 9:
            child, count = number("B"), number("i")
            if count < 0:
                raise ValueError("Negative NBT length")
            return [value(child) for _ in range(count)]
        if tag == 10:
            result = {}
            while (child := number("B")) != 0:
                name = string()
                result[name] = value(child)
            return result
        if tag in (7, 11, 12):
            count = number("i")
            if count < 0:
                raise ValueError("Negative NBT length")
            if tag == 7:
                return take(count)
            return [number("i" if tag == 11 else "q") for _ in range(count)]
        raise ValueError(f"Unknown NBT tag {tag}")

    if number("B") != 10:
        raise ValueError("Expected compound NBT root")
    string()
    return value(10)


def inspect_world(world: Path) -> dict:
    """Read saved chunks. Structure starts prove natural generation, not /place."""
    starts, chunks, errors = [], 0, []
    region_directory = world / "dimensions/minecraft/overworld/region"
    if not region_directory.exists():
        region_directory = world / "region"
    for region in sorted(region_directory.glob("*.mca")):
        data = region.read_bytes()
        for index in range(1024):
            offset = int.from_bytes(data[index * 4:index * 4 + 3], "big") * 4096
            if not offset:
                continue
            try:
                length = int.from_bytes(data[offset:offset + 4], "big")
                compression = data[offset + 4]
                payload = data[offset + 5:offset + 4 + length]
                if compression == 1:
                    payload = gzip.decompress(payload)
                elif compression == 2:
                    payload = zlib.decompress(payload)
                elif compression != 3:
                    raise ValueError(f"Unsupported region compression {compression}")
                chunk = read_nbt(payload)
                chunks += 1
                for key, start in chunk.get("structures", {}).get("starts", {}).items():
                    if key.startswith("titan_relics:") and start.get("id") != "INVALID":
                        children = start.get("Children", [])
                        starts.append({"structure": key, "chunk": [chunk.get("xPos"), chunk.get("zPos")],
                                       "status": chunk.get("Status"), "pieces": len(children),
                                       "bounding_boxes": [c.get("BB") for c in children]})
            except Exception as exc:
                errors.append({"region": region.name, "slot": index, "error": str(exc)})
    return {"saved_chunks": chunks, "natural_structure_starts": starts, "read_errors": errors}


def prepare_classpath(cache: Path, bundler: Path, destination: Path,
                      minecraft_version: str = '26.2', loader_version: str = '0.19.5') -> list[Path]:
    destination.mkdir(parents=True, exist_ok=True)
    classpath = []
    with zipfile.ZipFile(bundler) as archive:
        for kind in ("versions", "libraries"):
            for line in archive.read(f"META-INF/{kind}.list").decode().splitlines():
                expected, _, relative = line.split("\t")
                path = (destination / kind / relative).resolve()
                if not path.is_relative_to(destination.resolve()):
                    raise ValueError(f"Bundled library path escapes runtime directory: {relative}")
                path.parent.mkdir(parents=True, exist_ok=True)
                content = archive.read(f"META-INF/{kind}/{relative}")
                if hashlib.sha256(content).hexdigest() != expected:
                    raise ValueError(f"Bundled library hash mismatch: {relative}")
                if not path.exists() or sha256(path) != expected:
                    path.write_bytes(content)
                classpath.append(path)
    version_id = f'{minecraft_version}-{loader_version}'
    version = json.loads((cache / 'meta/versions' / version_id / (version_id + '.json')).read_text())
    for library in version["libraries"]:
        if library["name"].startswith(("net.fabricmc:", "org.ow2.asm:")):
            group, artifact, version_number = library["name"].split(":")[:3]
            path = cache / "meta/libraries" / group.replace(".", "/") / artifact / version_number / f"{artifact}-{version_number}.jar"
            if not path.is_file():
                raise FileNotFoundError(path)
            classpath.append(path)
    return classpath


class Console:
    def __init__(self, process, log_path, echo=True):
        self.process = process
        self.lines = []
        self.condition = threading.Condition()
        self.log_path = log_path
        self.echo = echo
        self.thread = threading.Thread(target=self._read, daemon=True)
        self.thread.start()

    def _read(self):
        with self.log_path.open("w", encoding="utf-8") as output:
            for line in self.process.stdout:
                output.write(line)
                output.flush()
                with self.condition:
                    self.lines.append(line.rstrip())
                    self.condition.notify_all()
                if self.echo:
                    print(line.rstrip(), flush=True)

    def wait(self, pattern, start=0, timeout=120):
        deadline = time.monotonic() + timeout
        with self.condition:
            while True:
                for line in self.lines[start:]:
                    if re.search(pattern, line):
                        return line
                if self.process.poll() is not None:
                    raise RuntimeError(f"Server exited {self.process.returncode}; see {self.log_path}")
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise TimeoutError(f"No response matching {pattern!r} after {timeout}s")
                self.condition.wait(min(remaining, 1))

    def command(self, command, pattern=None, timeout=120):
        start = len(self.lines)
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()
        if pattern:
            return self.wait(pattern, start, timeout)
        return None


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--accept-eula", action="store_true")
    parser.add_argument('--minecraft-version', choices=('26.2', '1.21.1'), default='26.2')
    parser.add_argument("--artifact", type=Path)
    parser.add_argument("--java", type=Path, default=DEFAULT_JAVA)
    parser.add_argument("--cache", type=Path, default=DEFAULT_CACHE)
    parser.add_argument("--server-bundler", type=Path)
    parser.add_argument("--mods-source", type=Path,
                        help="Dependency directory; default: Relic Test (base), TerraVista (--integration)")
    parser.add_argument("--integration", action="store_true")
    parser.add_argument("--showcase", action="store_true", help="Build a flat creative preview world; validate manual placements instead of natural starts")
    parser.add_argument("--settings-pack", type=Path, help="Copy an already generated settings ZIP into the fresh world's datapacks")
    parser.add_argument("--disabled-structure", action="append", choices=FAMILIES, default=[],
                         help="Expect locate to find no natural instance of this disabled structure; manual templates still run")
    parser.add_argument("--structure", action="append", choices=tuple(ASSETS),
                        help="Limit runtime inspection to named structures (default: every selected template/variant)")
    parser.add_argument("--seed", type=int, default=731204)
    parser.add_argument("--locate-from", nargs=2, type=int, metavar=("X", "Z"),
                        help="Explicit console locator origin; recorded in evidence, without manually placing natural relics")
    parser.add_argument("--quiet", action="store_true", help="Keep detailed server output in console.log, not the terminal")
    parser.add_argument("--natural-area", nargs=4, type=int, action="append", metavar=("X1", "Z1", "X2", "Z2"),
                        help="Generate additional regression-site chunks naturally, never with /place")
    parser.add_argument("--skip-locate", action="store_true", help="Inspect saved natural starts from explicit regression areas instead of locators")
    parser.add_argument("--natural-candidates", type=Path,
                        help="Seed-matched candidate chunks to generate naturally, without global /locate or /place structure")
    parser.add_argument("--debug-terrain-at", nargs=2, type=int, metavar=("X", "Z"),
                        help="Log the first failed terrain sample in one regression-site start chunk")
    parser.add_argument("--startup-timeout", type=int, default=180)
    parser.add_argument("--command-timeout", type=int, default=180)
    parser.add_argument("--max-tick-time", type=int, default=60000,
                        help="Server watchdog in milliseconds; default is Minecraft's normal 60 seconds")
    parser.add_argument("--prepare-only", action="store_true", help="Extract cached server libraries, without starting Java")
    args = parser.parse_args()
    if args.server_bundler is None:
        args.server_bundler = (DEFAULT_SERVER if args.minecraft_version == '26.2' else
                              Path.home() / '.gradle/caches/fabric-loom' / args.minecraft_version / 'minecraft-server.jar')
    if args.minecraft_version == '1.21.1' and args.integration:
        parser.error('The existing terrain-mod pack belongs to 26.2; use base dependencies for this 1.21.1 check')
    if args.natural_candidates and (args.showcase or args.skip_locate or args.disabled_structure):
        parser.error('--natural-candidates requires enabled natural structures, without --showcase/--skip-locate')
    if args.mods_source is None:
        args.mods_source = (ROOT / 'build/compat-mc1.21.1/dependencies' if args.minecraft_version == '1.21.1' else
                           DEFAULT_CACHE / ("profiles/TerraVista/mods" if args.integration else "profiles/Relic Test/mods"))
    smoke = ROOT / 'build' / ('smoke' if args.minecraft_version == '26.2' else 'smoke-mc1.21.1')
    smoke.mkdir(parents=True, exist_ok=True)
    classpath = prepare_classpath(args.cache, args.server_bundler, smoke / "runtime", args.minecraft_version)
    if args.prepare_only:
        print(f"Prepared {len(classpath)} cached classpath entries in {smoke / 'runtime'}")
        return 0
    if not args.accept_eula:
        parser.error("Read https://aka.ms/MinecraftEULA and pass --accept-eula to accept it for this isolated test server")
    current_version = json.loads((ROOT / "src/main/resources/fabric.mod.json").read_text(encoding="utf-8"))["version"]
    artifact = args.artifact or ROOT / "dist" / f"titan-relics-{current_version}+mc{args.minecraft_version}.jar"
    if artifact is None or not artifact.is_file():
        parser.error("Build the alpha first or pass --artifact")
    run = smoke / (time.strftime("run-%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:12])
    (run / "mods").mkdir(parents=True)
    if args.settings_pack:
        packs = run / "world/datapacks"
        packs.mkdir(parents=True, exist_ok=True)
        shutil.copy2(args.settings_pack, packs / args.settings_pack.name)
    base_mods = (['fabric-api-0.116.17+1.21.1.jar', 'lithostitched-1.8.0-fabric-21.1.jar']
                 if args.minecraft_version == '1.21.1' else BASE_MODS)
    files = [artifact] + [args.mods_source / name for name in base_mods + (INTEGRATION_MODS if args.integration else [])]
    evidence = {"seed": args.seed, "run_directory": str(run), "integration": args.integration, "showcase": args.showcase,
                 'minecraft_version': args.minecraft_version,
                 "max_tick_time_ms": args.max_tick_time,
                 "eula_accepted_explicitly": True, "artifacts": [], "commands": [], "passed": False}
    if args.locate_from:
        evidence["locate_origin"] = args.locate_from
    if args.natural_area:
        evidence["natural_regression_areas"] = args.natural_area
    if args.settings_pack:
        settings_snapshot = run / "world/datapacks" / args.settings_pack.name
        with zipfile.ZipFile(settings_snapshot) as archive:
            overrides = {name: json.loads(archive.read(f"data/titan_relics/worldgen/structure_set/{name}.json"))
                         for name in FAMILIES}
        evidence["settings_pack"] = {"file": args.settings_pack.name, "sha256": sha256(settings_snapshot),
                                     "structure_set_overrides": overrides}
    for source in files:
        shutil.copy2(source, run / "mods" / source.name)
        evidence["artifacts"].append({"file": source.name, "sha256": sha256(run / "mods" / source.name)})
    # The world must be verified against the exact JAR loaded for this run,
    # even if another developer rebuilds dist/ while the server is running.
    artifact = run / "mods" / artifact.name
    with zipfile.ZipFile(artifact) as archive:
        selection = json.loads(archive.read("titan_relics.integration.json"))
    selected = {a["id"]: a for a in selection["structures"]
                if not args.structure or a["id"] in args.structure}
    if not selected or (args.structure and set(args.structure) - set(selected)):
        raise ValueError("Requested structure is not present in the launched artifact's selection")
    disabled = {a["id"] for a in selection["structures"] if a["family"] in args.disabled_structure}
    expected_structures = {"titan_relics:" + name for name in selected if name not in disabled}
    if args.showcase:
        expected_structures = set()
    evidence["asset_selection"] = selection
    evidence["selected_templates"] = sorted(selected)
    evidence["expected_manual_count"] = len(selected)
    evidence["expected_natural_structures"] = sorted(expected_structures)
    natural_candidates = None
    if args.natural_candidates:
        natural_candidates = read_candidate_sites(args.natural_candidates, selected, args.seed)
        evidence['natural_candidate_search'] = {'file': args.natural_candidates.name,
            'sha256': sha256(args.natural_candidates), 'seed': args.seed,
            'scope': 'Nominated start chunks; each must produce a saved natural start under the unchanged artifact rules'}
    with socket.socket() as candidate:
        candidate.bind(("127.0.0.1", 0))
        port = candidate.getsockname()[1]
    (run / "eula.txt").write_text("# Explicitly accepted by the caller for this isolated test\neula=true\n")
    properties = {"server-ip": "127.0.0.1", "server-port": port, "online-mode": "true", "white-list": "true",
                  "enforce-whitelist": "true", "max-players": 1, "enable-query": "false", "enable-rcon": "false",
                  "level-name": "world", "level-seed": args.seed, "level-type": "minecraft:normal",
                  "generate-structures": "true", "gamemode": "creative", "difficulty": "peaceful",
                  "view-distance": 2, "simulation-distance": 2, "pause-when-empty-seconds": 0,
                  "max-tick-time": args.max_tick_time, "spawn-protection": 0, "initial-disabled-packs": ""}
    if args.showcase:
        properties.update({"level-type": "minecraft:flat", "generator-settings": json.dumps({
            "biome": "minecraft:plains", "lakes": False, "features": False,
            "layers": [{"block": "minecraft:bedrock", "height": 1},
                       {"block": "minecraft:stone", "height": 124},
                       {"block": "minecraft:dirt", "height": 2},
                       {"block": "minecraft:grass_block", "height": 1}],
            "structure_overrides": []})})
    (run / "server.properties").write_text("".join(f"{key}={value}\n" for key, value in properties.items()))
    arguments = ["-Xms512M", "-Xmx4G", "-Djava.awt.headless=true", "-cp", ";".join(map(str, classpath)),
                 "net.fabricmc.loader.impl.launch.knot.KnotServer", "nogui"]
    if args.debug_terrain_at:
        chunk = [v // 16 for v in args.debug_terrain_at]
        arguments.insert(0, f"-Dtitan_relics.debugTerrainChunk={chunk[0]},{chunk[1]}")
        evidence["debug_terrain_chunk"] = chunk
    # A Java argument file avoids Windows' process command-line length limit.
    argfile = run / "java-args.txt"
    argfile.write_text("\n".join('"' + arg.replace("\\", "/").replace('"', '\\"') + '"' for arg in arguments), encoding="utf-8")
    process = subprocess.Popen([str(args.java), "@" + str(argfile)], cwd=run, stdin=subprocess.PIPE,
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                               encoding="utf-8", errors="replace", bufsize=1,
                               creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    console = Console(process, run / "console.log", echo=not args.quiet)

    def command(text, pattern, timeout=None):
        started = time.monotonic()
        # Crash stack frames such as "Unknown Source" are never command replies.
        response = console.command(text, r'\[Server thread/INFO\]: .*?(?:' + pattern + ')',
                                   timeout or args.command_timeout)
        evidence["commands"].append({"command": text, "response": response,
                                     "elapsed_seconds": round(time.monotonic() - started, 4)})
        return response

    def load_area(x1, z1, x2, z2):
        # Split by chunk columns: /forceload permits at most 256 chunks per command.
        rows = z2 // 16 - z1 // 16 + 1
        columns = min(8, 256 // rows)
        if columns < 1:
            raise ValueError("Area exceeds the supported /forceload row count")
        for cx in range(x1 // 16, x2 // 16 + 1, columns):
            end_x = min((cx + columns) * 16 - 1, x2)
            command(f"forceload add {cx * 16} {z1} {end_x} {z2}",
                    r"Marked|force loaded|force-loaded|No chunks")
        for check_x in range(x1 // 16 * 16, x2 // 16 * 16 + 1, 16):
            for check_z in range(z1 // 16 * 16, z2 // 16 * 16 + 1, 16):
                deadline = time.monotonic() + args.command_timeout
                while True:
                    loaded = command(f"execute if loaded {check_x} 80 {check_z}", r"Test passed|Test failed")
                    if "Test passed" in loaded:
                        break
                    if time.monotonic() > deadline:
                        raise TimeoutError(f"Chunk {check_x}, {check_z} did not finish generating")
                    time.sleep(1)

    try:
        evidence["startup"] = console.wait(r'Done \(', timeout=args.startup_timeout)
        if args.minecraft_version == '1.21.1':
            command('gamerule doMobSpawning false', r'Gamerule|Unknown|Incorrect')
            command('gamerule randomTickSpeed 0', r'Gamerule|Unknown|Incorrect')
        else:
            command("gamerule minecraft:spawn_mobs false", r"Gamerule|Unknown|Incorrect")
            command("gamerule minecraft:random_tick_speed 0", r"Gamerule|Unknown|Incorrect")
        if args.settings_pack:
            response = command("datapack list enabled", r"data pack")
            evidence["settings_pack"]["enabled_response"] = response
            if args.settings_pack.name not in response:
                raise RuntimeError("Expected settings datapack is not in the server's enabled list")
        # Manual command placements and natural starts are recorded separately.
        for index, (name, contract) in enumerate(selected.items()):
            x, y = index * 384, 64 - contract["ground_y"]
            sx, _, sz = contract["size"]
            load_area(x, 0, x + sx - 1, sz - 1)
            response = command(f"place template titan_relics:{name} {x} {y} 0", r"Loaded template|Failed|Could not|Unknown|Incorrect")
            evidence.setdefault("manual_placements", []).append({"structure": f"titan_relics:{name}",
                      "requested_position": [x, y, 0], "method": "place template",
                      "success": "Loaded template" in response, "response": response})
            command("forceload remove all", r"Unmarked|Removed|No chunks|force.loaded")
        command("setworldspawn 90 64 -48", r"Set the world spawn")
        for area in args.natural_area or []:
            load_area(*area)
            command("save-all flush", r"Saved the game", timeout=240)
            command("forceload remove all", r"Unmarked|Removed|No chunks|force.loaded")
        if natural_candidates:
            for name in selected:
                accepted = False
                for site in natural_candidates[name]:
                    x, z = site['x'], site['z']
                    load_area(x, z, x + 15, z + 15)
                    command('save-all flush', r'Saved the game', timeout=240)
                    starts = inspect_world(run / 'world')['natural_structure_starts']
                    start = next((s for s in starts if s['structure'] == f'titan_relics:{name}'
                                  and s['chunk'] == [x // 16, z // 16]), None)
                    attempt = {'structure': f'titan_relics:{name}', 'position': [x, z],
                               'method': 'natural candidate chunk generation; no manual natural placement',
                               'natural_start_found': bool(start and start['bounding_boxes'])}
                    evidence.setdefault('natural_candidate_attempts', []).append(attempt)
                    if start and start['bounding_boxes']:
                        boxes = start['bounding_boxes']
                        load_area(min(b[0] for b in boxes), min(b[2] for b in boxes),
                                  max(b[3] for b in boxes), max(b[5] for b in boxes))
                        attempt['bounding_boxes'] = boxes
                        command('save-all flush', r'Saved the game', timeout=240)
                        accepted = True
                    command('forceload remove all', r'Unmarked|Removed|No chunks|force.loaded')
                    if accepted:
                        break
                if not accepted:
                    raise RuntimeError(f'No saved natural {name} start at the nominated candidate chunks')
        for name in (() if args.showcase or args.skip_locate or natural_candidates else selected):
            locate_command = f"locate structure titan_relics:{name}"
            if args.locate_from:
                locate_command = f"execute positioned {args.locate_from[0]} 80 {args.locate_from[1]} run {locate_command}"
            if name in disabled:
                response = command(locate_command, r"nearest|Could not find|Unknown|Incorrect", timeout=60)
                evidence.setdefault("disabled_locate_results", []).append({"structure": f"titan_relics:{name}",
                              "response": response, "passed": "Could not find a structure" in response,
                              "elapsed_seconds": evidence["commands"][-1]["elapsed_seconds"]})
                continue
            response = command(locate_command, r"nearest|Could not find|Unknown|Incorrect")
            match = re.search(r"\[(-?\d+),\s*(?:~|-?\d+),\s*(-?\d+)\]", response)
            located = {"structure": f"titan_relics:{name}", "response": response}
            if match:
                x, z = map(int, match.groups())
                located["position"] = [x, z]
                # /locate reports the start anchor, not the rotated footprint center.
                # Generate and save that start, then force its actual full bounding box.
                load_area(x, z, x + 15, z + 15)
                command("save-all flush", r"Saved the game", timeout=240)
                starts = inspect_world(run / "world")["natural_structure_starts"]
                start = next((s for s in starts if s["structure"] == f"titan_relics:{name}" and
                              s["chunk"] == [x // 16, z // 16]), None)
                if not start or not start["bounding_boxes"]:
                    raise RuntimeError(f"No saved natural start at the located {name} anchor")
                boxes = start["bounding_boxes"]
                load_area(min(b[0] for b in boxes), min(b[2] for b in boxes),
                          max(b[3] for b in boxes), max(b[5] for b in boxes))
                located["bounding_boxes"] = boxes
                command("save-all flush", r"Saved the game", timeout=240)
                command("forceload remove all", r"Unmarked|Removed|No chunks|force.loaded")
            evidence.setdefault("locate_results", []).append(located)
            if not match:
                raise RuntimeError(f'No natural {name} found within the locator search area')
        command("save-all flush", r"Saved the game", timeout=240)
    except Exception as exc:
        evidence["failure"] = f"{type(exc).__name__}: {exc}"
    finally:
        if process.poll() is None:
            try:
                console.command("stop")
                process.wait(timeout=90)
            except Exception as exc:
                evidence["shutdown_failure"] = str(exc)
                process.terminate()
                try:
                    process.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=15)
        console.thread.join(timeout=5)
        evidence["exit_code"] = process.returncode
        try:
            evidence["world"] = inspect_world(run / "world")
            from verify_world import verify_world
            evidence["world_blocks"] = verify_world(run / "world", artifact, expected_structures=expected_structures)
            if args.showcase:
                from verify_world import AnvilWorld, verify_piece
                world = AnvilWorld(run / "world")
                checks = []
                with zipfile.ZipFile(artifact) as archive:
                    for placement in evidence.get("manual_placements", []):
                        name = placement["structure"].split(":")[1]
                        template = read_nbt(gzip.decompress(archive.read(f"data/titan_relics/structure/{name}.nbt")))
                        x, y, z = placement["requested_position"]
                        size = template["size"]
                        child = {"rotation": "NONE", "PosX": x, "PosY": y, "PosZ": z,
                                 "BB": [x, y, z, x + size[0] - 1, y + size[1] - 1, z + size[2] - 1]}
                        checks.append(verify_piece(world, placement["structure"], child, template, skip_nature=False))
                evidence["showcase_blocks"] = {"instances": checks, "read_errors": world.read_errors,
                                                "passed": len(checks) == len(selected) and all(c["passed"] for c in checks) and not world.read_errors}
        except Exception as exc:
            evidence["world"] = {"natural_structure_starts": [], "read_errors": [str(exc)]}
            evidence["world_blocks"] = {"fully_verified_structures": [], "read_errors": [str(exc)],
                                        "verification_errors": [], "passed": False}
        evidence["log_errors"] = [line for line in console.lines if re.search(r"/ERROR\]|Exception|Failed to parse|Failed to load", line)]
        found = {start["structure"] for start in evidence["world"]["natural_structure_starts"]}
        perflib_present = any("Unable to locate English counter names in registry Perflib 009" in line
                              for line in evidence["log_errors"])
        evidence["environment_diagnostics"] = [line for line in evidence["log_errors"]
            if "Unable to locate English counter names in registry Perflib 009" in line
            or (perflib_present and line == "com.sun.jna.platform.win32.Win32Exception: Falscher Parameter.")]
        evidence["blocking_log_errors"] = [line for line in evidence["log_errors"]
                                           if line not in evidence["environment_diagnostics"]]
        evidence["clean_log"] = not evidence["log_errors"]
        evidence["passed"] = (not evidence.get("failure") and not evidence.get("shutdown_failure") and
                              process.returncode == 0 and not evidence["blocking_log_errors"] and
                                len(evidence.get("manual_placements", [])) == len(selected) and
                              all(p["success"] for p in evidence.get("manual_placements", [])) and
                               len(evidence.get("disabled_locate_results", [])) == len(set(selected) & disabled) and
                              all(p["passed"] for p in evidence.get("disabled_locate_results", [])) and
                              expected_structures <= found and
                               not ({"titan_relics:" + name for name in disabled} & found) and
                              not evidence["world"]["read_errors"] and
                              expected_structures <= set(evidence["world_blocks"]["fully_verified_structures"]) and
                              evidence["world_blocks"].get("complete_instance_failures", 0) == 0 and
                               not evidence["world_blocks"]["read_errors"] and
                                not evidence["world_blocks"]["verification_errors"] and
                                not evidence["world_blocks"].get("overlaps"))
        if args.showcase:
            evidence["passed"] = (not evidence.get("failure") and not evidence.get("shutdown_failure") and
                                  process.returncode == 0 and not evidence["blocking_log_errors"] and
                                   len(evidence.get("manual_placements", [])) == len(selected) and
                                  all(p["success"] for p in evidence["manual_placements"]) and
                                  evidence.get("showcase_blocks", {}).get("passed", False))
        payload = json.dumps(evidence, indent=2, ensure_ascii=False) + "\n"
        (run / "report.json").write_text(payload, encoding="utf-8")
        (smoke / "report.json").write_text(payload, encoding="utf-8")
    print(f"Smoke passed={evidence['passed']}; report={run / 'report.json'}")
    return 0 if evidence["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
