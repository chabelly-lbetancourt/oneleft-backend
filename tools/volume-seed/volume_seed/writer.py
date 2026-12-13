"""Bytes of the files: compact JSON lines with a header, the world hash and the Keycloak users file."""

import hashlib
import json
from collections import Counter
from dataclasses import dataclass

from .projections import SERVICES

FORMAT = "oneleft-volume-seed"
KEYCLOAK_FORMAT = "oneleft-volume-seed-keycloak"
VERSION = 1
GENERATOR = "tools/volume-seed"


def dumps(record) -> str:
    return json.dumps(record, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def body_bytes(records: list[dict]) -> bytes:
    return "".join(dumps(record) + "\n" for record in records).encode("utf-8")


def users_sha256(users: list[dict]) -> str:
    return sha256(dumps(users).encode("utf-8"))


def world_hash(body_shas: dict[str, str], keycloak_users_sha: str) -> str:
    text = "".join(f"{service}:{body_shas[service]}\n" for service in SERVICES) + f"keycloak:{keycloak_users_sha}\n"
    return sha256(text.encode("utf-8"))


@dataclass(frozen=True)
class Rendered:
    files: dict[str, bytes]
    keycloak: bytes
    world_hash: str


def render(records: dict[str, list[dict]], users: list[dict]) -> Rendered:
    bodies = {service: body_bytes(records[service]) for service in SERVICES}
    shas = {service: sha256(body) for service, body in bodies.items()}
    world = world_hash(shas, users_sha256(users))
    files = {}
    for service in SERVICES:
        counts = dict(sorted(Counter(record["type"] for record in records[service]).items()))
        header = {"type": "header", "format": FORMAT, "version": VERSION, "service": service, "worldHash": world,
                  "bodySha256": shas[service], "counts": counts, "generator": GENERATOR}
        files[service] = (dumps(header) + "\n").encode("utf-8") + bodies[service]
    keycloak = {"format": KEYCLOAK_FORMAT, "version": VERSION, "worldHash": world, "users": users}
    return Rendered(files=files, keycloak=(json.dumps(keycloak, ensure_ascii=False, indent=2) + "\n").encode("utf-8"),
                    world_hash=world)


def parse_jsonl(data: bytes) -> list[dict]:
    return [json.loads(line) for line in data.decode("utf-8").splitlines()]
