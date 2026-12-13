"""The world is built once per test run: every test reads the same files."""

import copy
import functools
import json

from volume_seed import projections, rules, world, writer


@functools.cache
def rendered() -> writer.Rendered:
    built = world.build_world()
    return writer.render(projections.project(built), projections.keycloak_users(built))


@functools.cache
def built_world() -> world.World:
    return world.build_world()


def parsed() -> tuple[dict[str, list[dict]], dict]:
    """A fresh copy of the parsed files, safe to change in a test."""
    files = {service: writer.parse_jsonl(data) for service, data in rendered().files.items()}
    return copy.deepcopy(files), json.loads(rendered().keycloak.decode("utf-8"))


def records(files: dict[str, list[dict]], service: str, kind: str) -> list[dict]:
    return [record for record in files[service] if record.get("type") == kind]


def errors_after(change) -> list[str]:
    """The errors of the rules after ``change(files, keycloak)`` breaks something on a copy of the files."""
    files, keycloak = parsed()
    change(files, keycloak)
    return rules.validate(files, keycloak)
