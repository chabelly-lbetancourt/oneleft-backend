"""Hard rules of the contract (sections 4.3, 5 and 6.1), checked on the parsed files.

The rules read only the files (not the world in memory), so they also hold for what is on disk. Every error starts
with the name of its rule: ``"plans.overlap: …"``.
"""

import re
from collections import Counter

from . import catalog, ids
from .projections import SERVICES, ids_record
from .world import (CHAT_EDGE, CHECK_IN_CLOSES, CHECK_IN_OPENS, DAY, FUTURE_FIRST, FUTURE_LAST, HOUR, KUDOS_WINDOW,
                    MAX_ACTIVE_PLANS, MAX_HORIZON, MAX_PLANS_PER_DAY, MAX_WAITLIST, MIN_LEAD, MINUTE, PAST_FIRST,
                    PAST_LAST, PLAN_DURATION, local_day, reminded_at)
from .writer import FORMAT, GENERATOR, KEYCLOAK_FORMAT, VERSION, body_bytes, sha256, users_sha256, world_hash

HEADER_FIELDS = {"type", "format", "version", "service", "worldHash", "bodySha256", "counts", "generator"}
FIELDS = {
    "users": {"person": {"type", "userId", "displayName", "bio", "zone", "hobbies", "ageYears", "birthdayOffsetDays",
                         "gender", "createdAtSec"}},
    "plans": {
        "plan": {"type", "id", "organizerId", "organizerName", "activity", "activityOther", "title", "description",
                 "meetingPoint", "startsAtSec", "publishedAtSec", "spots", "level", "status", "remindedAtSec",
                 "minimum", "requiresApproval", "audience", "cost", "attendanceClosedAtSec", "participants",
                 "waitlist", "requests", "arrivals", "checkIns", "material"},
        "availability": {"type", "userId", "lat", "lon", "createdAtSec", "untilSec", "interests"}},
    "social": {
        "person": {"type", "userId", "name", "visibility", "feedAudience"},
        "follow": {"type", "followerId", "followeeId", "status", "requestedAtSec", "acceptedAtSec"},
        "hidden_plan": {"type", "userId", "planId", "hiddenAtSec"},
        "activity": {"type", "actorId", "kind", "planId", "planTitle", "planActivity", "startsAtSec", "occurredAtSec"}},
    "reputation": {
        "check_in": {"type", "seq", "planId", "title", "userId", "atSec"},
        "attendance": {"type", "seq", "planId", "title", "activity", "organizerId", "attendeeIds", "absenteeIds",
                       "full", "atSec"},
        "cancellation": {"type", "seq", "planId", "title", "organizerId", "startsAtSec", "byOrganizer", "atSec"},
        "kudos": {"type", "seq", "giverId", "giverName", "planId", "receiverId", "kind", "atSec"},
        "endorsement": {"type", "seq", "endorserId", "receiverId", "activity", "level", "atSec"}},
    "notifications": {
        "audience": {"type", "userId", "gender", "age", "updatedAtSec"},
        "preferences": {"type", "userId", "enabled", "lat", "lon", "radiusMeters", "activities", "quietHours",
                        "maxPerDay", "updatedAtSec"},
        "alert": {"type", "id", "userId", "name", "activities", "level", "lat", "lon", "radiusMeters", "days",
                  "timeFrom", "timeTo", "createdAtSec"}},
    "chat": {"message": {"type", "id", "planId", "authorId", "authorName", "text", "sentAtSec", "planEndsAtSec"}},
}
KEYCLOAK_USER_FIELDS = {"id", "username", "email", "firstName", "lastName", "enabled", "emailVerified", "realmRoles"}

PLAN_TOTALS = {"past": 458, "in_progress": 6, "future": 36}
STATUS_TOTALS = {"FINISHED": 423, "IN_PROGRESS": 6, "CANCELLED": 37}
AGE_BANDS = ("18–24", "25–34", "35–44", "45–54", "55–64", "65+")
LATE_MINUTES = (5, 10, 15, 30)
HOUR_OF_DAY = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")
ABSOLUTE_DATE = re.compile(r"\d{4}-\d{2}-\d{2}")
HEX_64 = re.compile(r"^[0-9a-f]{64}$")
MAX_ERRORS_PER_RULE = 5


class Report:
    def __init__(self) -> None:
        self.errors: list[str] = []
        self._per_rule: Counter = Counter()

    def check(self, ok: bool, rule: str, detail: str) -> bool:
        if not ok:
            self._per_rule[rule] += 1
            if self._per_rule[rule] <= MAX_ERRORS_PER_RULE:
                self.errors.append(f"{rule}: {detail}")
        return ok


def validate(files: dict[str, list[dict]], keycloak: dict) -> list[str]:
    """Every broken rule, as ``"<rule>: <detail>"``; an empty list if the world is valid."""
    report = Report()
    if not _structure(report, files, keycloak):
        return report.errors
    context = _Context(files, keycloak)
    before = len(report.errors)
    _fields(report, context)
    _no_absolute_dates(report, context)
    if len(report.errors) > before:
        # The rules below read the fields with their types: with a wrong shape they would only add noise
        return report.errors
    for check in (_keycloak, _users, _names, _notifications_people, _plans, _plan_tranches, _calendar,
                  _active_plans, _availability, _cancellations, _check_ins, _attendance, _reputation_order, _kudos,
                  _endorsements, _social, _feed, _preferences, _alerts, _chat):
        try:
            check(report, context)
        except (TypeError, KeyError, ValueError, AttributeError) as error:
            report.check(False, "shape", f"{check.__name__} could not read the files: {error!r}")
    return report.errors


def _is_int(value) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def _decimals_at_most(value, decimals: int) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool) and round(value, decimals) == value


def _records(files: dict[str, list[dict]], service: str, kind: str) -> list[dict]:
    return [record for record in files[service][2:] if record.get("type") == kind]


# --- Structure: headers, ids, world hash -------------------------------------------------------------------------

def _structure(report: Report, files: dict[str, list[dict]], keycloak: dict) -> bool:
    if not report.check(set(files) == set(SERVICES), "files", f"services {sorted(files)}"):
        return False
    shas = {}
    for service in SERVICES:
        lines = files[service]
        if not report.check(len(lines) >= 2 and lines[0].get("type") == "header" and lines[1].get("type") == "ids",
                            "header", f"{service}: the first lines must be the header and ids"):
            return False
        shas[service] = sha256(body_bytes(lines[1:]))
        _header(report, service, lines, shas[service])
        report.check(lines[1] == ids_record(), "ids", f"{service}: the ids record is not the one of the volume")
    users = keycloak.get("users")
    if not report.check(isinstance(users, list), "keycloak.users", "no users array"):
        return False
    expected = world_hash(shas, users_sha256(users))
    for service in SERVICES:
        report.check(files[service][0].get("worldHash") == expected, "world-hash", f"{service} has another worldHash")
    report.check(keycloak.get("worldHash") == expected, "world-hash", "the Keycloak file has another worldHash")
    report.check(keycloak.get("format") == KEYCLOAK_FORMAT and keycloak.get("version") == VERSION,
                 "keycloak.users", "format or version of the Keycloak file")
    return True


def _header(report: Report, service: str, lines: list[dict], body_sha: str) -> None:
    header = lines[0]
    report.check(set(header) == HEADER_FIELDS, "header", f"{service}: fields {sorted(header)}")
    report.check(header.get("format") == FORMAT and header.get("version") == VERSION
                 and header.get("service") == service and header.get("generator") == GENERATOR,
                 "header", f"{service}: format, version, service or generator")
    report.check(header.get("bodySha256") == body_sha, "header", f"{service}: bodySha256 does not match the body")
    report.check(header.get("counts") == dict(Counter(line.get("type") for line in lines[1:])), "header",
                 f"{service}: counts do not match the body")
    report.check(bool(HEX_64.match(str(header.get("worldHash")))), "header", f"{service}: worldHash is not 64 hex")


def _fields(report: Report, ctx: "_Context") -> None:
    for service in SERVICES:
        for record in ctx.files[service][2:]:
            allowed = FIELDS[service].get(record.get("type"))
            report.check(allowed is not None and set(record) == allowed, "fields",
                         f"{service}: record {record.get('type')} with fields {sorted(record)}")


def _no_absolute_dates(report: Report, ctx: "_Context") -> None:
    def walk(service: str, value, key: str = "") -> None:
        if isinstance(value, dict):
            for child_key, child in value.items():
                walk(service, child, child_key)
        elif isinstance(value, list):
            for child in value:
                walk(service, child, key)
        elif key.endswith("Sec"):
            report.check(value is None or _is_int(value), "absolute-dates", f"{service}: {key} = {value!r}")
        elif isinstance(value, str):
            report.check(not ABSOLUTE_DATE.search(value), "absolute-dates", f"{service}: {key} = {value!r}")
        report.check(not key.endswith(("At", "Date")), "absolute-dates", f"{service}: field {key} is not a *Sec")

    for service in SERVICES:
        for record in ctx.files[service]:
            walk(service, record)


# --- Context: indexes shared by the rules -------------------------------------------------------------------------

class _Context:
    def __init__(self, files: dict[str, list[dict]], keycloak: dict) -> None:
        self.files = files
        self.keycloak = keycloak
        self.person_ids = ids.all_person_ids()
        self.users = {r.get("userId"): r for r in _records(files, "users", "person")}
        self.kc_users = {u.get("id"): u for u in keycloak["users"] if isinstance(u, dict)}
        self.full_names = {uid: f"{u.get('firstName')} {u.get('lastName')}" for uid, u in self.kc_users.items()}
        self.plans = _records(files, "plans", "plan")
        self.plan_by_id = {p.get("id"): p for p in self.plans}
        self.cancellations = {r.get("planId"): r for r in _records(files, "reputation", "cancellation")}

    def created(self, user_id: str) -> int:
        return self.users.get(user_id, {}).get("createdAtSec", 0)

    def cancel_at(self, plan: dict) -> int | None:
        cancellation = self.cancellations.get(plan["id"])
        return None if cancellation is None else cancellation.get("atSec")

    def members(self, plan: dict) -> list[tuple[str, int]]:
        return [(plan["organizerId"], plan["publishedAtSec"])] + [
            (p["userId"], p["joinedAtSec"]) for p in plan["participants"]]

    def member_since(self, plan: dict, user_id: str) -> int | None:
        return next((at for uid, at in self.members(plan) if uid == user_id), None)


# --- People: Keycloak, users, names, notifications audience ------------------------------------------------------

def _keycloak(report: Report, ctx: _Context) -> None:
    users = ctx.keycloak["users"]
    report.check(len(users) == ids.PERSONS, "keycloak.users", f"{len(users)} users")
    for nn, user in enumerate(users, start=1):
        rule = "keycloak.users"
        report.check(isinstance(user, dict) and set(user) == KEYCLOAK_USER_FIELDS, rule, f"vol{nn:02d}: fields")
        if not isinstance(user, dict):
            continue
        report.check(user.get("id") == ids.person_id(nn), rule, f"vol{nn:02d}: id")
        report.check(user.get("username") == ids.email(nn) == user.get("email"), rule, f"vol{nn:02d}: username/email")
        report.check(user.get("enabled") is True and user.get("emailVerified") is True, rule, f"vol{nn:02d}: flags")
        report.check(user.get("realmRoles") == ["user"], rule, f"vol{nn:02d}: realmRoles")
        report.check(len(ctx.full_names.get(user.get("id"), "")) <= 50, rule, f"vol{nn:02d}: full name too long")


def _users(report: Report, ctx: _Context) -> None:
    people = _records(ctx.files, "users", "person")
    report.check([p.get("userId") for p in people] == ctx.person_ids, "users.person", "50 people in order NN")
    created = Counter()
    for person in people:
        who = person.get("userId")
        report.check(1 <= len(person["displayName"]) <= 50, "users.person", f"{who}: displayName")
        report.check(person["bio"] is None or len(person["bio"]) <= 300, "users.person", f"{who}: bio")
        zone = person["zone"]
        report.check(zone is None or (len(zone["name"]) <= 60 and _decimals_at_most(zone["lat"], 2)
                                      and _decimals_at_most(zone["lon"], 2)), "users.person", f"{who}: zone")
        activities = [h["activity"] for h in person["hobbies"]]
        report.check(2 <= len(activities) <= 6 and len(set(activities)) == len(activities)
                     and all(a in catalog.ACTIVITIES for a in activities)
                     and all(h["level"] in catalog.LEVELS for h in person["hobbies"]),
                     "users.person", f"{who}: hobbies")
        report.check(18 <= person["ageYears"] <= 70 and 1 <= person["birthdayOffsetDays"] <= 360
                     and person["gender"] in catalog.GENDERS, "users.person", f"{who}: age or gender")
        at = person["createdAtSec"]
        if -90 * DAY <= at <= -60 * DAY:
            created["regular"] += 1
        else:
            created["newcomer" if -7 * DAY <= at <= -2 * DAY else "other"] += 1
    report.check(created == Counter(regular=45, newcomer=5), "users.created", f"sign-up dates {dict(created)}")


def _names(report: Report, ctx: _Context) -> None:
    firsts = [u.get("firstName") for u in ctx.keycloak["users"]]
    report.check(len(set(firsts)) == len(firsts), "users.names", "first names are not distinct")
    report.check(not set(firsts) & catalog.DEMO_FIRST_NAMES, "users.names", "a first name of the demo accounts")
    for uid, person in ctx.users.items():
        first = ctx.kc_users.get(uid, {}).get("firstName")
        report.check(person["displayName"] == first, "cross.display-name", f"{uid}: displayName != firstName")
        allowed = {"WOMAN": catalog.WOMEN_FIRST_NAMES, "MAN": catalog.MEN_FIRST_NAMES}.get(person["gender"])
        report.check(allowed is None or first in allowed, "users.names", f"{uid}: {first} for {person['gender']}")
    named = []
    for plan in ctx.plans:
        named.append((plan["organizerId"], plan["organizerName"]))
        for key in ("participants", "waitlist", "requests", "arrivals", "checkIns"):
            named += [(item["userId"], item["name"]) for item in plan[key]]
    named += [(r["userId"], r["name"]) for r in _records(ctx.files, "social", "person")]
    named += [(r["authorId"], r["authorName"]) for r in _records(ctx.files, "chat", "message")]
    named += [(r["giverId"], r["giverName"]) for r in _records(ctx.files, "reputation", "kudos")]
    for uid, name in named:
        report.check(ctx.full_names.get(uid) == name, "cross.names", f"{uid}: {name!r} is not the Keycloak name")


def _notifications_people(report: Report, ctx: _Context) -> None:
    audience = _records(ctx.files, "notifications", "audience")
    report.check([a["userId"] for a in audience] == ctx.person_ids, "cross.demographics", "audience of the 50")
    for record in audience:
        person = ctx.users.get(record["userId"], {})
        report.check(record["gender"] == person.get("gender") and record["age"] == person.get("ageYears")
                     and record["updatedAtSec"] == person.get("createdAtSec"), "cross.demographics",
                     f"{record['userId']}: gender, age or date differ from users")
    for pref in _records(ctx.files, "notifications", "preferences"):
        zone = ctx.users.get(pref["userId"], {}).get("zone") or {}
        report.check(pref["lat"] == zone.get("lat") and pref["lon"] == zone.get("lon"), "cross.zone",
                     f"{pref['userId']}: the zone of the notices is not the one of the profile")


# --- Plans -------------------------------------------------------------------------------------------------------

def _plans(report: Report, ctx: _Context) -> None:
    report.check([p["id"] for p in ctx.plans] == ids.all_plan_ids(), "plans.order", "500 plans in order NNN")
    keys = [(p["startsAtSec"], p["title"]) for p in ctx.plans]
    report.check(all(a < b for a, b in zip(keys, keys[1:], strict=False)), "plans.order",
                 "NNN does not follow startsAt (ties by title)")
    for nnn, plan in enumerate(ctx.plans, start=1):
        _plan_fields(report, ctx, plan)
        _plan_status(report, ctx, plan)
        _plan_minimum(report, ctx, plan)
        _participants(report, ctx, plan)
        _waitlist(report, ctx, plan)
        _requests(report, ctx, plan)
        _arrivals(report, ctx, plan)
        _plan_check_ins(report, ctx, plan)
        _material(report, ctx, plan, nnn)
        _audience(report, ctx, plan)


def _plan_fields(report: Report, ctx: _Context, plan: dict) -> None:
    pid = plan["id"]
    rule = "plans.fields"
    report.check(plan["organizerId"] in ctx.users, rule, f"{pid}: organizer outside the volume")
    report.check(plan["activity"] in catalog.PLAN_ACTIVITIES, rule, f"{pid}: activity")
    other = plan["activityOther"]
    report.check((plan["activity"] == catalog.OTHER) == (other is not None)
                 and (other is None or 1 <= len(other.strip()) <= 30), rule, f"{pid}: activityOther")
    report.check(3 <= len(plan["title"].strip()) <= 80, rule, f"{pid}: title")
    report.check(plan["description"] is None or len(plan["description"]) <= 280, rule, f"{pid}: description")
    point = plan["meetingPoint"]
    features = point["accessibility"]
    report.check(1 <= len(point["name"]) <= 100 and -90 <= point["lat"] <= 90 and -180 <= point["lon"] <= 180
                 and _decimals_at_most(point["lat"], 6) and _decimals_at_most(point["lon"], 6)
                 and all(f in catalog.ACCESSIBILITY for f in features)
                 and features == sorted(set(features), key=catalog.ACCESSIBILITY.index), rule, f"{pid}: meetingPoint")
    report.check(1 <= plan["spots"] <= 20 and len(plan["participants"]) <= plan["spots"], rule, f"{pid}: spots")
    report.check(plan["level"] is None or plan["level"] in catalog.LEVELS, rule, f"{pid}: level")
    cost = plan["cost"]
    report.check(cost is None or (_is_int(cost["amountCents"]) and 0 <= cost["amountCents"] <= 100_000
                                  and cost["currency"] == "EUR"), rule, f"{pid}: cost")
    audience = plan["audience"]
    ages = [age for age in (audience["minAge"], audience["maxAge"]) if age is not None]
    report.check(audience["gender"] in ("ALL", "WOMAN", "MAN") and all(18 <= age <= 120 for age in ages)
                 and (len(ages) < 2 or ages[0] <= ages[1]), rule, f"{pid}: audience")
    start, published = plan["startsAtSec"], plan["publishedAtSec"]
    report.check(start - MAX_HORIZON <= published <= start - MIN_LEAD and published <= 0
                 and published > ctx.created(plan["organizerId"]), "plans.published", f"{pid}: publishedAt")


def _plan_status(report: Report, ctx: _Context, plan: dict) -> None:
    pid, start = plan["id"], plan["startsAtSec"]
    cancel = ctx.cancel_at(plan)
    occupied = len(plan["participants"])
    if cancel is not None and cancel <= 0:
        expected = "CANCELLED"
    elif start + PLAN_DURATION <= 0:
        expected = "FINISHED"
    elif start <= 0:
        expected = "IN_PROGRESS"
    else:
        expected = "FULL" if occupied == plan["spots"] else "OPEN"
    report.check(plan["status"] == expected, "plans.status-rule", f"{pid}: {plan['status']} instead of {expected}")
    minimum = plan["minimum"]
    as_tuple = None if minimum is None else (minimum["participants"], minimum["deadlineSec"], minimum["confirmedAtSec"])
    expected_reminder = reminded_at(start, plan["publishedAtSec"], as_tuple, cancel)
    report.check(plan["remindedAtSec"] == expected_reminder, "plans.reminded",
                 f"{pid}: remindedAt {plan['remindedAtSec']} instead of {expected_reminder}")
    closes = start + CHECK_IN_CLOSES
    expected_closed = closes if cancel is None and closes <= 0 else None
    report.check(plan["attendanceClosedAtSec"] == expected_closed, "plans.attendance-closed",
                 f"{pid}: attendanceClosedAt {plan['attendanceClosedAtSec']} instead of {expected_closed}")


def _plan_minimum(report: Report, ctx: _Context, plan: dict) -> None:
    minimum = plan["minimum"]
    if minimum is None:
        return
    pid, start = plan["id"], plan["startsAtSec"]
    deadline, confirmed = minimum["deadlineSec"], minimum["confirmedAtSec"]
    rule = "plans.minimum"
    report.check(1 <= minimum["participants"] <= plan["spots"], rule, f"{pid}: participants of the minimum")
    report.check(plan["publishedAtSec"] + MIN_LEAD <= deadline <= start, rule, f"{pid}: deadline out of range")
    cancel = ctx.cancel_at(plan)
    if deadline > 0:
        report.check(confirmed is None and deadline >= FUTURE_FIRST, rule, f"{pid}: pending minimum")
    elif cancel is not None and cancel < deadline:
        report.check(confirmed is None, rule, f"{pid}: cancelled before its deadline but confirmed")
    elif confirmed is not None:
        joined = sum(1 for p in plan["participants"] if p["joinedAtSec"] < deadline)
        report.check(confirmed == deadline and joined >= minimum["participants"], rule, f"{pid}: wrongly confirmed")
    else:
        joined = sum(1 for p in plan["participants"] if p["joinedAtSec"] < deadline)
        report.check(plan["status"] == "CANCELLED" and cancel == deadline and deadline < start
                     and joined < minimum["participants"], rule, f"{pid}: not cancelled for the minimum as it should")


def _participants(report: Report, ctx: _Context, plan: dict) -> None:
    pid, start = plan["id"], plan["startsAtSec"]
    cancel = ctx.cancel_at(plan)
    end = min(start, 0) if cancel is None else min(start, 0, cancel)
    users = [p["userId"] for p in plan["participants"]]
    times = [p["joinedAtSec"] for p in plan["participants"]]
    rule = "plans.participants"
    report.check(plan["organizerId"] not in users and len(set(users)) == len(users), rule, f"{pid}: repeated member")
    report.check(all(a < b for a, b in zip(times, times[1:], strict=False)), rule, f"{pid}: order or ties of joinedAt")
    accepted = {r["userId"]: r["decidedAtSec"] for r in plan["requests"] if r["status"] == "ACCEPTED"}
    for participant in plan["participants"]:
        uid, at = participant["userId"], participant["joinedAtSec"]
        report.check(uid in ctx.users and plan["publishedAtSec"] <= at < end and at > ctx.created(uid), rule,
                     f"{pid}: {uid} joined at {at}")
        report.check(not plan["requiresApproval"] or accepted.get(uid) == at, rule,
                     f"{pid}: {uid} joined a plan with approval without an accepted request")


def _waitlist(report: Report, ctx: _Context, plan: dict) -> None:
    waitlist = plan["waitlist"]
    if not waitlist:
        return
    pid = plan["id"]
    rule = "plans.waitlist"
    report.check(plan["status"] == "FULL" and not plan["requiresApproval"] and len(waitlist) <= MAX_WAITLIST, rule,
                 f"{pid}: waiting list in a plan that cannot have it")
    members = {uid for uid, _ in ctx.members(plan)}
    users = [w["userId"] for w in waitlist]
    report.check(not members & set(users) and len(set(users)) == len(users), rule, f"{pid}: members waiting")
    keys = [(-w["priority"], w["joinedAtSec"]) for w in waitlist]
    report.check(all(a < b for a, b in zip(keys, keys[1:], strict=False)), rule, f"{pid}: order (priority, joinedAt)")
    filled = max((p["joinedAtSec"] for p in plan["participants"]), default=0)
    for entry in waitlist:
        report.check(0 <= entry["priority"] <= 3 and filled < entry["joinedAtSec"] < 0
                     and entry["joinedAtSec"] > ctx.created(entry["userId"]), rule, f"{pid}: {entry['userId']}")


def _requests(report: Report, ctx: _Context, plan: dict) -> None:
    requests = plan["requests"]
    if not requests:
        return
    pid = plan["id"]
    rule = "plans.requests"
    report.check(plan["requiresApproval"], rule, f"{pid}: requests in a plan joined directly")
    times = [r["requestedAtSec"] for r in requests]
    report.check(all(a < b for a, b in zip(times, times[1:], strict=False)), rule, f"{pid}: order of requestedAt")
    participants = {p["userId"] for p in plan["participants"]}
    full = len(participants) == plan["spots"]
    filled = max((p["joinedAtSec"] for p in plan["participants"]), default=None)
    for request in requests:
        _request(report, ctx, plan, request, participants)
        if full:
            report.check(request["status"] != "PENDING" and request["requestedAtSec"] <= filled
                         and (request["status"] == "ACCEPTED" or request["decidedAtSec"] <= filled), rule,
                         f"{pid}: {request['userId']} still open after the plan filled")


def _request(report: Report, ctx: _Context, plan: dict, request: dict, participants: set) -> None:
    pid, uid = plan["id"], request["userId"]
    rule = "plans.requests"
    status, requested, decided = request["status"], request["requestedAtSec"], request["decidedAtSec"]
    report.check(status in ("PENDING", "ACCEPTED", "REJECTED", "WITHDRAWN"), rule, f"{pid}: status {status}")
    report.check((status == "ACCEPTED") == (uid in participants), rule, f"{pid}: {uid} accepted but not in it")
    report.check(uid != plan["organizerId"] and uid in ctx.users and requested > ctx.created(uid), rule,
                 f"{pid}: {uid} cannot ask")
    report.check(plan["publishedAtSec"] <= requested < min(plan["startsAtSec"], 0), rule, f"{pid}: requestedAt")
    report.check((status == "PENDING") == (decided is None)
                 and (decided is None or requested <= decided < min(plan["startsAtSec"], 0)), rule,
                 f"{pid}: {uid} decidedAt")
    report.check(request["message"] is None or len(request["message"]) <= 140, rule, f"{pid}: message")
    report.check(request["ageBand"] is None or request["ageBand"] in AGE_BANDS, rule, f"{pid}: ageBand")
    level = next((h["level"] for h in ctx.users.get(uid, {}).get("hobbies", []) if h["activity"] == plan["activity"]),
                 None)
    report.check(request["level"] == level, rule, f"{pid}: {uid} level is not the one of their hobby")


def _arrivals(report: Report, ctx: _Context, plan: dict) -> None:
    pid = plan["id"]
    rule = "plans.arrivals"
    users = [a["userId"] for a in plan["arrivals"]]
    report.check(len(set(users)) == len(users), rule, f"{pid}: two arrivals of one person")
    for arrival in plan["arrivals"]:
        since = ctx.member_since(plan, arrival["userId"])
        at = arrival["announcedAtSec"]
        report.check(plan["status"] in ("OPEN", "FULL") and since is not None and -CHECK_IN_CLOSES <= at <= 0
                     and at >= since, rule, f"{pid}: arrival of {arrival['userId']} at {at}")
        late = arrival["status"] == "LATE"
        report.check(arrival["status"] in ("ON_THE_WAY", "LATE")
                     and (arrival["minutesLate"] in LATE_MINUTES if late else arrival["minutesLate"] is None),
                     rule, f"{pid}: status and minutesLate")


def _plan_check_ins(report: Report, ctx: _Context, plan: dict) -> None:
    pid, start = plan["id"], plan["startsAtSec"]
    rule = "plans.check-ins"
    users = [c["userId"] for c in plan["checkIns"]]
    report.check(len(set(users)) == len(users), rule, f"{pid}: two check-ins of one person")
    for check_in in plan["checkIns"]:
        since = ctx.member_since(plan, check_in["userId"])
        at = check_in["checkedInAtSec"]
        report.check(plan["status"] != "CANCELLED" and since is not None and at >= since and at <= 0
                     and start - CHECK_IN_OPENS <= at <= start + CHECK_IN_CLOSES, rule,
                     f"{pid}: check-in of {check_in['userId']} at {at}")


def _material(report: Report, ctx: _Context, plan: dict, nnn: int) -> None:
    pid = plan["id"]
    material = plan["material"]
    members = {uid for uid, _ in ctx.members(plan)}
    names = [m["name"] for m in material]
    report.check(len(material) <= 20 and len(set(names)) == len(names), "plans.material", f"{pid}: list")
    for order, item in enumerate(material):
        report.check(item["order"] == order and item["id"] == ids.material_id(nnn, order + 1)
                     and 1 <= len(item["name"]) <= 60 and (item["broughtBy"] is None or item["broughtBy"] in members),
                     "plans.material", f"{pid}: item {order}")


def _audience(report: Report, ctx: _Context, plan: dict) -> None:
    audience = plan["audience"]
    for uid, _ in ctx.members(plan):
        person = ctx.users.get(uid, {})
        age = person.get("ageYears", 0)
        fits = ((audience["gender"] == "ALL" or audience["gender"] == person.get("gender"))
                and (audience["minAge"] is None or audience["minAge"] <= age - 1)
                and (audience["maxAge"] is None or age <= audience["maxAge"]))
        report.check(fits, "plans.audience", f"{plan['id']}: {uid} does not fit the audience")


def _plan_tranches(report: Report, ctx: _Context) -> None:
    tranches = Counter()
    for plan in ctx.plans:
        start = plan["startsAtSec"]
        if PAST_FIRST <= start <= PAST_LAST:
            tranches["past"] += 1
        elif PAST_LAST < start <= -MIN_LEAD:
            tranches["in_progress"] += 1
        elif FUTURE_FIRST <= start <= FUTURE_LAST:
            tranches["future"] += 1
        else:
            report.check(False, "plans.horizon", f"{plan['id']}: startsAt {start} outside every tranche")
    report.check(tranches == Counter(PLAN_TOTALS), "plans.tranches", f"tranches {dict(tranches)}")
    statuses = Counter(plan["status"] for plan in ctx.plans)
    report.check(all(statuses[s] == n for s, n in STATUS_TOTALS.items()), "plans.statuses", f"statuses {statuses}")
    closed = sum(1 for p in ctx.plans if p["status"] == "IN_PROGRESS" and p["attendanceClosedAtSec"] is not None)
    report.check(closed == 3, "plans.statuses", f"{closed} plans in progress with the attendance closed")
    full = sum(1 for p in ctx.plans if p["status"] == "FULL" and p["waitlist"])
    report.check(1 <= full <= 8, "plans.statuses", f"{full} full future plans with a waiting list")


def _calendar(report: Report, ctx: _Context) -> None:
    """Nobody is in two overlapping plans nor in more than 2 a local day (organizer, member, waiting or pending)."""
    starts: dict[str, list[tuple[int, str]]] = {}
    for plan in ctx.plans:
        people = [plan["organizerId"], *(p["userId"] for p in plan["participants"]),
                  *(w["userId"] for w in plan["waitlist"]),
                  *(r["userId"] for r in plan["requests"] if r["status"] == "PENDING")]
        for uid in people:
            starts.setdefault(uid, []).append((plan["startsAtSec"], plan["id"]))
    for uid, mine in starts.items():
        mine.sort()
        for (first, first_id), (second, second_id) in zip(mine, mine[1:], strict=False):
            report.check(second - first >= PLAN_DURATION, "plans.overlap", f"{uid}: {first_id} and {second_id}")
        per_day = Counter(local_day(start) for start, _ in mine)
        report.check(max(per_day.values()) <= MAX_PLANS_PER_DAY, "plans.per-day", f"{uid}: more than 2 plans a day")


def _active_plans(report: Report, ctx: _Context) -> None:
    by_organizer: dict[str, list[dict]] = {}
    for plan in ctx.plans:
        by_organizer.setdefault(plan["organizerId"], []).append(plan)

    def active(plan: dict, at: int) -> bool:
        cancel = ctx.cancel_at(plan)
        return plan["publishedAtSec"] <= at < plan["startsAtSec"] and (cancel is None or cancel > at)

    for uid, mine in by_organizer.items():
        for plan in mine:
            count = sum(1 for other in mine if other is not plan and active(other, plan["publishedAtSec"]))
            report.check(count < MAX_ACTIVE_PLANS, "plans.active-limit", f"{uid}: {count} active plans at {plan['id']}")


def _availability(report: Report, ctx: _Context) -> None:
    records = _records(ctx.files, "plans", "availability")
    busy = {uid for plan in ctx.plans if plan["status"] == "IN_PROGRESS" for uid, _ in ctx.members(plan)}
    # Joining a plan turns free mode off (HU-035); joining the waitlist does not.
    joins: dict[str, list[int]] = {}
    for plan in ctx.plans:
        for participant in plan["participants"]:
            joins.setdefault(participant["userId"], []).append(participant["joinedAtSec"])
    order = [ctx.person_ids.index(r["userId"]) if r["userId"] in ctx.person_ids else -1 for r in records]
    report.check(len(records) == 6 and order == sorted(set(order)) and -1 not in order, "plans.availability",
                 "6 people in order NN")
    for record in records:
        created, until = record["createdAtSec"], record["untilSec"]
        activities = [i["activity"] for i in record["interests"]]
        report.check(record["userId"] not in busy and -HOUR <= created <= -MINUTE
                     and until - created in (HOUR, 2 * HOUR, 3 * HOUR) and until >= 45 * MINUTE
                     and all(a in catalog.ACTIVITIES for a in activities) and len(set(activities)) == len(activities)
                     and all(i["level"] is None or i["level"] in catalog.LEVELS for i in record["interests"]),
                     "plans.availability", f"{record['userId']}: free mode")
        report.check(all(at < created for at in joins.get(record["userId"], ())), "plans.availability",
                     f"{record['userId']}: joined a plan after turning on free mode")


# --- Reputation ---------------------------------------------------------------------------------------------------

def _is_minimum_cancel(plan: dict) -> bool:
    minimum = plan["minimum"]
    return minimum is not None and minimum["confirmedAtSec"] is None and minimum["deadlineSec"] <= 0


def _cancellations(report: Report, ctx: _Context) -> None:
    cancelled = {p["id"] for p in ctx.plans if p["status"] == "CANCELLED"}
    rule = "cross.cancellations"
    report.check(set(ctx.cancellations) == cancelled, rule, "cancellations are not the cancelled plans")
    kinds = Counter()
    for pid, record in ctx.cancellations.items():
        plan = ctx.plan_by_id.get(pid)
        if plan is None:
            continue
        start, at = plan["startsAtSec"], record["atSec"]
        report.check(record["organizerId"] == plan["organizerId"] and record["title"] == plan["title"]
                     and record["startsAtSec"] == start and plan["publishedAtSec"] <= at < start and at <= 0, rule,
                     f"{pid}: cancellation does not match the plan")
        by_minimum = _is_minimum_cancel(plan)
        report.check(record["byOrganizer"] != by_minimum, rule, f"{pid}: byOrganizer")
        report.check(not by_minimum or at == plan["minimum"]["deadlineSec"], rule, f"{pid}: not at the deadline")
        tranche = "future" if start > 0 else "past"
        kinds[(tranche, "minimum" if by_minimum else "late" if start - at < HOUR else "organizer")] += 1
    expected = Counter({("past", "organizer"): 15, ("past", "late"): 5, ("past", "minimum"): 15})
    future = kinds[("future", "organizer")] + kinds[("future", "late")]
    report.check(+Counter({k: v for k, v in kinds.items() if k[0] == "past"}) == expected and future == 2, rule,
                 f"kinds of cancellation {dict(kinds)}")


def _check_ins(report: Report, ctx: _Context) -> None:
    in_plans = Counter((p["id"], c["userId"], c["checkedInAtSec"], p["title"])
                       for p in ctx.plans for c in p["checkIns"])
    in_reputation = Counter((r["planId"], r["userId"], r["atSec"], r["title"])
                            for r in _records(ctx.files, "reputation", "check_in"))
    report.check(in_plans == in_reputation, "cross.check-ins",
                 f"{(in_plans - in_reputation).total()} missing, {(in_reputation - in_plans).total()} extra")


def _attendance(report: Report, ctx: _Context) -> None:
    records = {r["planId"]: r for r in _records(ctx.files, "reputation", "attendance")}
    closed = {p["id"] for p in ctx.plans if p["attendanceClosedAtSec"] is not None}
    report.check(set(records) == closed and len(records) == len(_records(ctx.files, "reputation", "attendance")),
                 "cross.attendance", "attendance facts are not the plans with the attendance closed")
    for pid, record in records.items():
        plan = ctx.plan_by_id.get(pid)
        if plan is None:
            continue
        group = [uid for uid, _ in ctx.members(plan)]
        arrived = {c["userId"] for c in plan["checkIns"]}
        expected = {"title": plan["title"], "activity": plan["activity"], "organizerId": plan["organizerId"],
                    "attendeeIds": [u for u in group if u in arrived],
                    "absenteeIds": [u for u in group if u not in arrived],
                    "full": len(plan["participants"]) == plan["spots"], "atSec": plan["attendanceClosedAtSec"]}
        report.check(all(record[key] == value for key, value in expected.items()), "cross.attendance",
                     f"{pid}: attendance does not match the plan")


def _reputation_order(report: Report, ctx: _Context) -> None:
    facts = ctx.files["reputation"][2:]
    report.check([f.get("seq") for f in facts] == list(range(1, len(facts) + 1)), "reputation.order",
                 "seq is not 1, 2, 3…")
    times = [f.get("atSec", 0) for f in facts]
    report.check(all(a <= b for a, b in zip(times, times[1:], strict=False)) and all(t <= 0 for t in times),
                 "reputation.order", "atSec does not grow or is after A")
    for fact in facts:
        if "planId" in fact:
            report.check(fact["planId"] in ctx.plan_by_id, "reputation.order", "fact of a plan outside the volume")


def _attendance_facts(facts: list[dict]) -> dict[str, dict]:
    return {f["planId"]: f for f in facts if f.get("type") == "attendance"}


def _kudos(report: Report, ctx: _Context) -> None:
    attendance = _attendance_facts(ctx.files["reputation"])
    seen = set()
    for kudos in _records(ctx.files, "reputation", "kudos"):
        key = (kudos["giverId"], kudos["receiverId"], kudos["planId"])
        fact = attendance.get(kudos["planId"])
        at = kudos["atSec"]
        ok = (fact is not None and fact["seq"] < kudos["seq"] and kudos["giverId"] in fact["attendeeIds"]
              and kudos["receiverId"] in fact["attendeeIds"] and kudos["giverId"] != kudos["receiverId"]
              and fact["atSec"] < at < fact["atSec"] + KUDOS_WINDOW and kudos["kind"] in catalog.KUDOS_KINDS
              and (kudos["kind"] != "GREAT_ORGANIZER" or kudos["receiverId"] == fact["organizerId"])
              and key not in seen)
        report.check(ok, "reputation.kudos", f"kudos {key}")
        seen.add(key)


def _endorsements(report: Report, ctx: _Context) -> None:
    facts = ctx.files["reputation"][2:]
    seen = set()
    for endorsement in _records(ctx.files, "reputation", "endorsement"):
        key = (endorsement["endorserId"], endorsement["receiverId"], endorsement["activity"])
        together = any(f.get("type") == "attendance" and f["activity"] == endorsement["activity"]
                       and f["seq"] < endorsement["seq"] and f["atSec"] < endorsement["atSec"]
                       and key[0] in f["attendeeIds"] and key[1] in f["attendeeIds"] for f in facts)
        report.check(together and key[0] != key[1] and endorsement["activity"] in catalog.ACTIVITIES
                     and endorsement["level"] in catalog.LEVELS and key not in seen, "reputation.endorsements",
                     f"endorsement {key}")
        seen.add(key)


# --- Social -------------------------------------------------------------------------------------------------------

def _social(report: Report, ctx: _Context) -> None:
    people = _records(ctx.files, "social", "person")
    report.check([p["userId"] for p in people] == ctx.person_ids, "social.person", "50 people in order NN")
    visibility = {p["userId"]: p["visibility"] for p in people}
    report.check(all(p["visibility"] in ("PUBLIC", "PRIVATE") and p["feedAudience"] in ("FOLLOWERS", "NOBODY")
                     for p in people), "social.person", "visibility or feedAudience")
    follows = _records(ctx.files, "social", "follow")
    pairs = [(f["followerId"], f["followeeId"]) for f in follows]
    report.check(pairs == sorted(set(pairs)), "social.follow", "follows repeated or out of order")
    for follow in follows:
        one, other = follow["followerId"], follow["followeeId"]
        requested, accepted = follow["requestedAtSec"], follow["acceptedAtSec"]
        ok = (one != other and one in ctx.users and other in ctx.users
              and requested > max(ctx.created(one), ctx.created(other))
              and (follow["status"] == "ACCEPTED") == (accepted is not None)
              and (follow["status"] in ("ACCEPTED", "PENDING"))
              and (accepted is None or requested <= accepted <= 0) and requested <= 0
              and (follow["status"] != "PENDING" or visibility.get(other) == "PRIVATE")
              and (visibility.get(other) != "PUBLIC" or accepted == requested))
        report.check(ok, "social.follow", f"follow {one} -> {other}")
    hidden = _records(ctx.files, "social", "hidden_plan")
    keys = [(h["userId"], h["planId"]) for h in hidden]
    report.check(keys == sorted(set(keys)), "social.hidden", "hidden plans repeated or out of order")
    for record in hidden:
        plan = ctx.plan_by_id.get(record["planId"])
        since = None if plan is None else ctx.member_since(plan, record["userId"])
        report.check(since is not None and since <= record["hiddenAtSec"] <= 0, "social.hidden",
                     f"{record['userId']} hid {record['planId']}")


def _feed(report: Report, ctx: _Context) -> None:
    nobody = {p["userId"] for p in _records(ctx.files, "social", "person") if p["feedAudience"] == "NOBODY"}
    hidden = {(h["userId"], h["planId"]): h["hiddenAtSec"] for h in _records(ctx.files, "social", "hidden_plan")}
    expected = []
    for plan in ctx.plans:
        if plan["status"] == "CANCELLED":
            continue
        facts = [(plan["organizerId"], "PUBLISHED", plan["publishedAtSec"])]
        facts += [(p["userId"], "JOINED", p["joinedAtSec"]) for p in plan["participants"]]
        closed = plan["attendanceClosedAtSec"]
        if closed is not None:
            arrived = {c["userId"] for c in plan["checkIns"]}
            facts += [(uid, "COMPLETED", closed) for uid, _ in ctx.members(plan) if uid in arrived]
        for uid, kind, at in facts:
            if uid in nobody or hidden.get((uid, plan["id"]), at + 1) <= at:
                continue
            expected.append({"type": "activity", "actorId": uid, "kind": kind, "planId": plan["id"],
                             "planTitle": plan["title"], "planActivity": plan["activity"],
                             "startsAtSec": plan["startsAtSec"], "occurredAtSec": at})
    expected.sort(key=lambda r: (r["occurredAtSec"], r["actorId"], r["kind"], r["planId"]))
    actual = _records(ctx.files, "social", "activity")
    report.check(actual == expected, "cross.feed",
                 f"{len(actual)} activity records instead of the {len(expected)} FeedService would keep")


# --- Notifications ------------------------------------------------------------------------------------------------

def _preferences(report: Report, ctx: _Context) -> None:
    preferences = _records(ctx.files, "notifications", "preferences")
    users = [p["userId"] for p in preferences]
    report.check(len(set(users)) == len(users), "notifications.preferences", "two preferences of one person")
    for pref in preferences:
        quiet = pref["quietHours"]
        ok = (pref["userId"] in ctx.users and (not pref["enabled"] or pref["lat"] is not None)
              and 500 <= pref["radiusMeters"] <= 20_000 and 1 <= pref["maxPerDay"] <= 20
              and all(a in catalog.ACTIVITIES for a in pref["activities"])
              and len(set(pref["activities"])) == len(pref["activities"])
              and (quiet is None or (HOUR_OF_DAY.match(quiet["start"]) and HOUR_OF_DAY.match(quiet["end"])
                                     and quiet["start"] != quiet["end"]))
              and ctx.created(pref["userId"]) <= pref["updatedAtSec"] <= 0)
        report.check(bool(ok), "notifications.preferences", f"{pref['userId']}")


def _alerts(report: Report, ctx: _Context) -> None:
    per_person = Counter()
    for alert in _records(ctx.files, "notifications", "alert"):
        uid = alert["userId"]
        per_person[uid] += 1
        nn = ctx.person_ids.index(uid) + 1 if uid in ctx.person_ids else 0
        hours = (alert["timeFrom"], alert["timeTo"])
        ok = (alert["id"] == ids.alert_id(nn, per_person[uid]) and 1 <= len(alert["name"].strip()) <= 40
              and all(a in catalog.ACTIVITIES for a in alert["activities"])
              and (alert["level"] is None or alert["level"] in catalog.LEVELS)
              and _decimals_at_most(alert["lat"], 2) and _decimals_at_most(alert["lon"], 2)
              and 500 <= alert["radiusMeters"] <= 20_000
              and alert["days"] == sorted(set(alert["days"]), key=catalog.DAYS.index)
              and all(d in catalog.DAYS for d in alert["days"])
              and (hours == (None, None) or (all(h is not None and HOUR_OF_DAY.match(h) for h in hours)
                                             and hours[0] < hours[1]))
              and ctx.created(uid) <= alert["createdAtSec"] <= 0)
        report.check(bool(ok), "notifications.alerts", f"alert {alert['id']}")
    report.check(all(n <= 5 for n in per_person.values()), "notifications.alerts", "more than 5 alerts a person")


# --- Chat ---------------------------------------------------------------------------------------------------------

def _chat(report: Report, ctx: _Context) -> None:
    messages = _records(ctx.files, "chat", "message")
    keys = [(m["planId"], m["sentAtSec"]) for m in messages]
    report.check(keys == sorted(set(keys)), "chat.messages", "messages repeated or out of order")
    per_plan = Counter()
    for message in messages:
        plan = ctx.plan_by_id.get(message["planId"])
        if not report.check(plan is not None, "chat.messages", f"{message['id']}: plan outside the volume"):
            continue
        per_plan[plan["id"]] += 1
        start, at = plan["startsAtSec"], message["sentAtSec"]
        nnn = ctx.plans.index(plan) + 1
        report.check(message["id"] == ids.message_id(nnn, per_plan[plan["id"]]) and 1 <= len(message["text"]) <= 500
                     and message["planEndsAtSec"] == start + PLAN_DURATION and plan["status"] != "CANCELLED"
                     and start + PLAN_DURATION > CHAT_EDGE
                     and plan["publishedAtSec"] <= at < min(start + PLAN_DURATION, 0),
                     "chat.messages", f"{message['id']}")
        since = ctx.member_since(plan, message["authorId"])
        report.check(since is not None and since <= at, "cross.chat-authors",
                     f"{message['id']}: the author was not in the plan when writing")
