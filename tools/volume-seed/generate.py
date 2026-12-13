#!/usr/bin/env python3
"""Generates the volume seed of OneLeft (backend#167): one JSONL file per service and the Keycloak users.

    python3 tools/volume-seed/generate.py [--check] [--keycloak-out PATH]

Without --check it writes <svc>/src/main/resources/seed-volume/<svc>.jsonl for the 6 services and, with
--keycloak-out, the Keycloak users file. With --check it builds everything in memory, validates the rules of the
contract and compares byte by byte with the files on disk (and with PATH if given). Exit codes: 0 when everything
matches, 1 on differences or broken rules, 2 on wrong usage.
"""

import argparse
import json
import os
import sys
import tempfile
from pathlib import Path

from volume_seed import projections, rules, world, writer

BACKEND = Path(__file__).resolve().parents[2]
EXIT_OK = 0
EXIT_FAILED = 1
FILE_MODE = 0o644  # mkstemp creates 0600; the files are part of the repository


def service_file(service: str) -> Path:
    return BACKEND / service / "src" / "main" / "resources" / "seed-volume" / f"{service}.jsonl"


def build() -> writer.Rendered:
    """Builds the world and its files; fails if the world breaks any rule of the contract."""
    built = world.build_world()
    rendered = writer.render(projections.project(built), projections.keycloak_users(built))
    errors = validate(rendered.files, rendered.keycloak)
    if errors:
        raise world.GenerationError("the generated world breaks the contract:\n" + "\n".join(errors))
    return rendered


def validate(files: dict[str, bytes], keycloak: bytes) -> list[str]:
    parsed = {service: writer.parse_jsonl(data) for service, data in files.items()}
    return rules.validate(parsed, json.loads(keycloak.decode("utf-8")))


def write_atomically(path: Path, data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    handle, temporary = tempfile.mkstemp(dir=path.parent, prefix=f".{path.name}.")
    try:
        with os.fdopen(handle, "wb") as file:
            file.write(data)
        os.chmod(temporary, FILE_MODE)
        os.replace(temporary, path)
    except BaseException:
        Path(temporary).unlink(missing_ok=True)
        raise


def first_difference(expected: bytes, actual: bytes) -> str:
    wanted, found = expected.decode("utf-8").splitlines(), actual.decode("utf-8", "replace").splitlines()
    for number, (one, other) in enumerate(zip(wanted, found, strict=False), start=1):
        if one != other:
            return f"line {number} differs"
    return f"{len(wanted)} lines expected, {len(found)} found"


def check(rendered: writer.Rendered, keycloak_out: Path | None) -> int:
    targets = [(service_file(service), data) for service, data in rendered.files.items()]
    if keycloak_out is not None:
        targets.append((keycloak_out, rendered.keycloak))
    failed = False
    for path, expected in targets:
        if not path.exists():
            print(f"MISSING {path}", file=sys.stderr)
            failed = True
        elif path.read_bytes() != expected:
            print(f"DIFFERS {path}: {first_difference(expected, path.read_bytes())}", file=sys.stderr)
            failed = True
    if failed:
        print("Regenerate with: python3 tools/volume-seed/generate.py", file=sys.stderr)
        return EXIT_FAILED
    print(f"Volume seed up to date: {len(targets)} files, worldHash {rendered.world_hash[:8]}")
    return EXIT_OK


def write(rendered: writer.Rendered, keycloak_out: Path | None) -> int:
    for service, data in rendered.files.items():
        write_atomically(service_file(service), data)
    if keycloak_out is not None:
        write_atomically(keycloak_out, rendered.keycloak)
    written = len(rendered.files) + (keycloak_out is not None)
    print(f"Volume seed written: {written} files, worldHash {rendered.world_hash[:8]}")
    return EXIT_OK


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generates the volume seed (50 people, 500 plans) of OneLeft.")
    parser.add_argument("--check", action="store_true",
                        help="do not write: validate the rules and compare with the files on disk")
    parser.add_argument("--keycloak-out", type=Path, metavar="PATH",
                        help="the Keycloak users file (oneleft-infra/docker/keycloak/oneleft-volume-users.json)")
    arguments = parser.parse_args(argv)
    try:
        rendered = build()
    except world.GenerationError as error:
        print(f"ERROR {error}", file=sys.stderr)
        return EXIT_FAILED
    return check(rendered, arguments.keycloak_out) if arguments.check else write(rendered, arguments.keycloak_out)


if __name__ == "__main__":
    sys.exit(main())
