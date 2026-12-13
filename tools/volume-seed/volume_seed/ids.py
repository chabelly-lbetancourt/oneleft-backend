"""Stable identifiers, equal to Java's ``UUID.nameUUIDFromBytes(name.getBytes(UTF_8))``.

That is MD5 of the bytes of the name, version 3, IETF variant and no namespace. ``uuid.uuid3(namespace, name)`` is
not the same: it puts the 16 bytes of the namespace before the name.
"""

import hashlib
import uuid

PERSONS = 50
PLANS = 500


def name_uuid(name: str) -> str:
    return str(uuid.UUID(bytes=hashlib.md5(name.encode("utf-8")).digest(), version=3))  # noqa: S324 (not security)


def person_id(nn: int) -> str:
    return name_uuid(f"oneleft:volume:person:{nn:02d}")


def plan_id(nnn: int) -> str:
    return name_uuid(f"oneleft:volume:plan:{nnn:03d}")


def material_id(nnn: int, k: int) -> str:
    return name_uuid(f"oneleft:volume:plan:{nnn:03d}:material:{k}")


def message_id(nnn: int, k: int) -> str:
    return name_uuid(f"oneleft:volume:plan:{nnn:03d}:message:{k}")


def alert_id(nn: int, k: int) -> str:
    return name_uuid(f"oneleft:volume:person:{nn:02d}:alert:{k}")


def email(nn: int) -> str:
    return f"vol{nn:02d}@oneleft.test"


def all_person_ids() -> list[str]:
    return [person_id(nn) for nn in range(1, PERSONS + 1)]


def all_plan_ids() -> list[str]:
    return [plan_id(nnn) for nnn in range(1, PLANS + 1)]
