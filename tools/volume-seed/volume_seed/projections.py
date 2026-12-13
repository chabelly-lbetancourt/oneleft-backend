"""What each service sees of the world: the records of its JSONL (after the header) and the Keycloak users.

Coordinates come from integers (hundredths or millionths of a degree) so their decimals never depend on float
arithmetic.
"""

from . import catalog, ids
from .world import World

SERVICES = ("users", "plans", "social", "reputation", "notifications", "chat")


def centi(value: int) -> float:
    return round(value / 100, 2)


def micro(value: int) -> float:
    return round(value / 1_000_000, 6)


def ids_record() -> dict:
    return {"type": "ids", "persons": ids.all_person_ids(), "plans": ids.all_plan_ids()}


def project(world: World) -> dict[str, list[dict]]:
    """The records of every service, ``ids`` first, in the order of section 5."""
    return {
        "users": [ids_record(), *(_user(p) for p in world.people)],
        "plans": [ids_record(), *(_plan(plan) for plan in world.plans),
                  *(_availability(a) for a in world.availability)],
        "social": [ids_record(), *_social(world)],
        "reputation": [ids_record(), *_reputation(world)],
        "notifications": [ids_record(), *_notifications(world)],
        "chat": [ids_record(), *_chat(world)],
    }


def keycloak_users(world: World) -> list[dict]:
    return [{"id": p.id, "username": ids.email(p.nn), "email": ids.email(p.nn), "firstName": p.first,
             "lastName": p.last, "enabled": True, "emailVerified": True, "realmRoles": ["user"]}
            for p in world.people]


# --- users --------------------------------------------------------------------------------------------------------

def _user(p) -> dict:
    name, lat, lon = p.zone
    return {"type": "person", "userId": p.id, "displayName": p.first, "bio": p.bio,
            "zone": {"name": name, "lat": centi(lat), "lon": centi(lon)},
            "hobbies": [{"activity": activity, "level": level} for activity, level in p.hobbies],
            "ageYears": p.age, "birthdayOffsetDays": p.birthday_offset, "gender": p.gender, "createdAtSec": p.created}


# --- plans --------------------------------------------------------------------------------------------------------

def _plan(plan) -> dict:
    name, lat, lon, accessibility = catalog.PLACES[plan.place]
    gender, min_age, max_age = plan.audience
    minimum = None
    if plan.minimum is not None:
        participants, deadline, confirmed = plan.minimum
        minimum = {"participants": participants, "deadlineSec": deadline, "confirmedAtSec": confirmed}
    return {
        "type": "plan", "id": plan.id, "organizerId": plan.organizer.id, "organizerName": plan.organizer.full_name,
        "activity": plan.activity, "activityOther": plan.activity_other, "title": plan.title,
        "description": plan.description,
        "meetingPoint": {"name": name, "lat": micro(lat), "lon": micro(lon),
                         "accessibility": sorted(accessibility, key=catalog.ACCESSIBILITY.index)},
        "startsAtSec": plan.start, "publishedAtSec": plan.published, "spots": plan.spots, "level": plan.level,
        "status": plan.status(), "remindedAtSec": plan.reminded_at(), "minimum": minimum,
        "requiresApproval": plan.requires_approval,
        "audience": {"gender": gender, "minAge": min_age, "maxAge": max_age},
        "cost": None if plan.cost is None else {"amountCents": plan.cost, "currency": "EUR"},
        "attendanceClosedAtSec": plan.attendance_closed_at(),
        "participants": [{"userId": p.id, "name": p.full_name, "joinedAtSec": at} for p, at in plan.participants],
        "waitlist": [{"userId": p.id, "name": p.full_name, "joinedAtSec": at, "priority": priority}
                     for p, at, priority in plan.waitlist],
        "requests": [_request(r) for r in sorted(plan.requests, key=lambda r: r["requested"])],
        "arrivals": [{"userId": p.id, "name": p.full_name, "status": status, "minutesLate": minutes,
                      "announcedAtSec": at} for p, status, minutes, at in plan.arrivals],
        "checkIns": [{"userId": p.id, "name": p.full_name, "checkedInAtSec": at} for p, at in plan.check_ins],
        "material": [{"id": ids.material_id(plan.nnn, order + 1), "name": item,
                      "broughtBy": None if brought is None else brought.id, "order": order}
                     for order, (item, brought) in enumerate(plan.material)],
    }


def _request(request: dict) -> dict:
    person = request["person"]
    return {"userId": person.id, "name": person.full_name, "message": request["message"],
            "status": request["status"], "requestedAtSec": request["requested"], "decidedAtSec": request["decided"],
            "ageBand": request["age_band"], "level": request["level"]}


def _availability(availability: dict) -> dict:
    return {"type": "availability", "userId": availability["person"].id, "lat": micro(availability["lat"]),
            "lon": micro(availability["lon"]), "createdAtSec": availability["created"],
            "untilSec": availability["until"],
            "interests": [{"activity": activity, "level": level} for activity, level in availability["interests"]]}


# --- social -------------------------------------------------------------------------------------------------------

def _social(world: World) -> list[dict]:
    people = [{"type": "person", "userId": p.id, "name": p.full_name, "visibility": p.visibility,
               "feedAudience": p.feed_audience} for p in world.people]
    follows = sorted(({"type": "follow", "followerId": f["follower"].id, "followeeId": f["followee"].id,
                       "status": f["status"], "requestedAtSec": f["requested"], "acceptedAtSec": f["accepted"]}
                      for f in world.follows), key=lambda r: (r["followerId"], r["followeeId"]))
    hidden = sorted(({"type": "hidden_plan", "userId": h["person"].id, "planId": h["plan"].id,
                      "hiddenAtSec": h["at"]} for h in world.hidden), key=lambda r: (r["userId"], r["planId"]))
    return [*people, *follows, *hidden, *feed_activity(world)]


def feed_activity(world: World) -> list[dict]:
    """What ``FeedService.record`` would have kept from the events of plans up to A."""
    hidden_at = {(h["person"].id, h["plan"].id): h["at"] for h in world.hidden}
    activity = []
    for plan in world.plans:
        if plan.cancel_at is not None:
            continue
        facts = [(plan.organizer, "PUBLISHED", plan.published)]
        facts += [(p, "JOINED", at) for p, at in plan.participants]
        closed = plan.attendance_closed_at()
        if closed is not None:
            facts += [(p, "COMPLETED", closed) for p in plan.attendees()]
        for person, kind, at in facts:
            hidden = hidden_at.get((person.id, plan.id))
            if person.feed_audience == "NOBODY" or (hidden is not None and hidden <= at):
                continue
            activity.append({"type": "activity", "actorId": person.id, "kind": kind, "planId": plan.id,
                             "planTitle": plan.title, "planActivity": plan.activity, "startsAtSec": plan.start,
                             "occurredAtSec": at})
    return sorted(activity, key=lambda r: (r["occurredAtSec"], r["actorId"], r["kind"], r["planId"]))


# --- reputation ---------------------------------------------------------------------------------------------------

_FACT_ORDER = {"check_in": 0, "attendance": 1, "cancellation": 2, "kudos": 3, "endorsement": 4}


def _reputation(world: World) -> list[dict]:
    facts = []
    for plan in world.plans:
        facts += [{"type": "check_in", "planId": plan.id, "title": plan.title, "userId": p.id, "atSec": at}
                  for p, at in plan.check_ins]
        closed = plan.attendance_closed_at()
        if closed is not None:
            arrived = {p.id for p in plan.attendees()}
            group = [p.id for p, _ in plan.members()]
            facts.append({"type": "attendance", "planId": plan.id, "title": plan.title, "activity": plan.activity,
                          "organizerId": plan.organizer.id, "attendeeIds": [u for u in group if u in arrived],
                          "absenteeIds": [u for u in group if u not in arrived],
                          "full": len(plan.participants) == plan.spots, "atSec": closed})
        if plan.cancel_at is not None:
            facts.append({"type": "cancellation", "planId": plan.id, "title": plan.title,
                          "organizerId": plan.organizer.id, "startsAtSec": plan.start,
                          "byOrganizer": plan.by_organizer, "atSec": plan.cancel_at})
    facts += [{"type": "kudos", "giverId": k["giver"].id, "giverName": k["giver"].full_name,
               "planId": k["plan"].id, "receiverId": k["receiver"].id, "kind": k["kind"], "atSec": k["at"]}
              for k in world.kudos]
    facts += [{"type": "endorsement", "endorserId": e["endorser"].id, "receiverId": e["receiver"].id,
               "activity": e["activity"], "level": e["level"], "atSec": e["at"]} for e in world.endorsements]
    facts.sort(key=_fact_key)
    for seq, fact in enumerate(facts, start=1):
        fact["seq"] = seq
    return facts


def _fact_key(fact: dict) -> tuple:
    who = fact.get("userId") or fact.get("giverId") or fact.get("endorserId") or ""
    whom = fact.get("receiverId", "")
    return fact["atSec"], _FACT_ORDER[fact["type"]], fact.get("planId", ""), who, whom, fact.get("activity", "")


# --- notifications ------------------------------------------------------------------------------------------------

def _notifications(world: World) -> list[dict]:
    audience = [{"type": "audience", "userId": p.id, "gender": p.gender, "age": p.age, "updatedAtSec": p.created}
                for p in world.people]
    preferences = []
    for pref in world.preferences:
        _, lat, lon = pref["person"].zone
        quiet = None if pref["quiet"] is None else {"start": pref["quiet"][0], "end": pref["quiet"][1]}
        preferences.append({"type": "preferences", "userId": pref["person"].id, "enabled": pref["enabled"],
                            "lat": centi(lat), "lon": centi(lon), "radiusMeters": pref["radius"],
                            "activities": pref["activities"], "quietHours": quiet, "maxPerDay": pref["max_per_day"],
                            "updatedAtSec": pref["updated"]})
    alerts = [{"type": "alert", "id": ids.alert_id(a["person"].nn, a["k"]), "userId": a["person"].id,
               "name": a["name"], "activities": a["activities"], "level": a["level"], "lat": centi(a["lat"]),
               "lon": centi(a["lon"]), "radiusMeters": a["radius"], "days": a["days"], "timeFrom": a["from"],
               "timeTo": a["to"], "createdAtSec": a["created"]} for a in world.alerts]
    return [*audience, *preferences, *alerts]


# --- chat ---------------------------------------------------------------------------------------------------------

def _chat(world: World) -> list[dict]:
    messages = [{"type": "message", "id": ids.message_id(m["plan"].nnn, m["k"]), "planId": m["plan"].id,
                 "authorId": m["author"].id, "authorName": m["author"].full_name, "text": m["text"],
                 "sentAtSec": m["at"], "planEndsAtSec": m["plan"].start + 10800} for m in world.messages]
    return sorted(messages, key=lambda r: (r["planId"], r["sentAtSec"]))

