"""The single world of the volume seed: people, plans with their chronology and everything that hangs from them.

Every file of every service is a projection of this world (``projections.py``), so no service invents data of its
own. Instants are integer seconds relative to the anchor A (negative = before A). The local time of day assumes A at
12:00 in Madrid (UTC+1, fixed for the generator; risk 1 of the contract).
"""

from dataclasses import dataclass, field

from . import catalog, ids
from .prng import SplitMix64, stream

MINUTE = 60
HOUR = 3600
DAY = 86400
LOCAL_OFFSET = 12 * HOUR

# Rules of the domain (plans, reputation, chat), copied from the Java code
PLAN_DURATION = 3 * HOUR
REMINDER_LEAD = 30 * MINUTE
MIN_LEAD = 5 * MINUTE
MAX_HORIZON = 48 * HOUR
CHECK_IN_OPENS = 15 * MINUTE
CHECK_IN_CLOSES = 30 * MINUTE
KUDOS_WINDOW = 7 * DAY
MAX_ACTIVE_PLANS = 5
MAX_PLANS_PER_DAY = 2
MAX_WAITLIST = 10
CHAT_EDGE = -23 * HOUR

# Tranches of section 4.3
PAST_FIRST = -60 * DAY
PAST_LAST = -3 * HOUR
FUTURE_FIRST = 20 * MINUTE
FUTURE_LAST = 47 * HOUR + 30 * MINUTE
FIRST_LOCAL_TIME = 8 * HOUR
LAST_LOCAL_TIME = 21 * HOUR + 30 * MINUTE
SLOT = 5 * MINUTE

# Kinds of plan, decided before building it
FINISHED = "finished"
CANCEL_ORG = "cancel_org"
CANCEL_ORG_LATE = "cancel_org_late"
CANCEL_MIN = "cancel_min"
IN_PROGRESS_CLOSED = "in_progress_closed"
IN_PROGRESS_OPEN = "in_progress_open"
OPEN = "open"
OPEN_MINIMUM = "open_minimum"
FULL_WAITLIST = "full_waitlist"
FUTURE_CANCEL = "future_cancel"

PAST_KINDS = {FINISHED: 423, CANCEL_ORG: 15, CANCEL_ORG_LATE: 5, CANCEL_MIN: 15}
IN_PROGRESS_KINDS = {IN_PROGRESS_CLOSED: 3, IN_PROGRESS_OPEN: 3}
FUTURE_KINDS = {OPEN: 25, OPEN_MINIMUM: 5, FULL_WAITLIST: 4, FUTURE_CANCEL: 2}
CANCELLED_KINDS = frozenset((CANCEL_ORG, CANCEL_ORG_LATE, CANCEL_MIN, FUTURE_CANCEL))

GENDER_COUNTS = (("WOMAN", 24), ("MAN", 23), ("NON_BINARY", 2), ("PREFER_NOT_TO_SAY", 1))
NEWCOMERS = 5
PRIVATE_PEOPLE = 15
NOBODY_PEOPLE = 5
SPOTS = ((1, 4), (2, 14), (3, 20), (4, 20), (5, 12), (6, 10), (8, 8), (10, 5), (12, 4), (15, 2), (20, 1))


class GenerationError(Exception):
    """The generator could not build a world that meets the hard rules."""


def local_day(sec: int) -> int:
    return (sec + LOCAL_OFFSET) // DAY


def local_time(sec: int) -> int:
    return (sec + LOCAL_OFFSET) % DAY


def minute_between(rng: SplitMix64, low: int, high: int) -> int:
    """A whole minute in [low, high]; both ends are whole minutes."""
    if high < low:
        raise GenerationError(f"empty window [{low}, {high}]")
    return low + MINUTE * rng.randint(0, (high - low) // MINUTE)


def distinct_minutes(rng: SplitMix64, low: int, high: int, count: int) -> list[int]:
    """Up to ``count`` distinct whole minutes in [low, high), sorted."""
    available = max(0, (high - low + MINUTE - 1) // MINUTE)
    chosen = rng.sample(range(available), min(count, available))
    return sorted(low + MINUTE * index for index in chosen)


def age_band(age: int) -> str:
    bands = ((18, 24), (25, 34), (35, 44), (45, 54), (55, 64))
    for low, high in bands:
        if low <= age <= high:
            return f"{low}–{high}"
    return "65+"


@dataclass
class Person:
    nn: int
    first: str
    last: str
    gender: str
    age: int
    birthday_offset: int
    created: int
    zone: tuple[str, int, int]
    hobbies: list[tuple[str, str]]
    bio: str | None
    weight: int
    visibility: str = "PUBLIC"
    feed_audience: str = "FOLLOWERS"

    @property
    def id(self) -> str:
        return ids.person_id(self.nn)

    @property
    def full_name(self) -> str:
        return f"{self.first} {self.last}"

    def level_in(self, activity: str) -> str | None:
        return next((level for hobby, level in self.hobbies if hobby == activity), None)

    def age_at(self, sec: int) -> int:
        """Age at an instant: they turned ``age`` ``birthday_offset`` days before the date of A."""
        return self.age - 1 if -local_day(sec) > self.birthday_offset else self.age


@dataclass
class Plan:
    kind: str
    start: int
    published: int
    organizer: Person | None = None
    activity: str = ""
    activity_other: str | None = None
    title: str = ""
    description: str | None = None
    place: str = ""
    spots: int = 1
    level: str | None = None
    cost: int | None = None
    audience: tuple[str, int | None, int | None] = ("ALL", None, None)
    requires_approval: bool = False
    cancel_at: int | None = None
    minimum: tuple[int, int, int | None] | None = None
    participants: list[tuple[Person, int]] = field(default_factory=list)
    waitlist: list[tuple[Person, int, int]] = field(default_factory=list)
    requests: list[dict] = field(default_factory=list)
    arrivals: list[tuple[Person, str, int | None, int]] = field(default_factory=list)
    check_ins: list[tuple[Person, int]] = field(default_factory=list)
    material: list[tuple[str, Person | None]] = field(default_factory=list)
    nnn: int = 0

    @property
    def id(self) -> str:
        return ids.plan_id(self.nnn)

    @property
    def by_organizer(self) -> bool:
        return self.kind in (CANCEL_ORG, CANCEL_ORG_LATE, FUTURE_CANCEL)

    def members(self) -> list[tuple[Person, int]]:
        """The group with the instant each one is in it: the organizer since publishing, then the participants."""
        return [(self.organizer, self.published), *self.participants]

    def involved_ids(self) -> set[str]:
        people = [self.organizer] + [p for p, _ in self.participants] + [p for p, _, _ in self.waitlist]
        return {p.id for p in people if p is not None} | {r["person"].id for r in self.requests}

    def status(self) -> str:
        if self.cancel_at is not None:
            return "CANCELLED"
        if self.start + PLAN_DURATION <= 0:
            return "FINISHED"
        if self.start <= 0:
            return "IN_PROGRESS"
        return "FULL" if len(self.participants) == self.spots else "OPEN"

    def attendance_closed_at(self) -> int | None:
        closes = self.start + CHECK_IN_CLOSES
        return closes if self.cancel_at is None and closes <= 0 else None

    def reminded_at(self) -> int | None:
        return reminded_at(self.start, self.published, self.minimum, self.cancel_at)

    def attendees(self) -> list[Person]:
        arrived = {p.id for p, _ in self.check_ins}
        return [p for p, _ in self.members() if p.id in arrived]


def reminded_at(start: int, published: int, minimum, cancel_at: int | None) -> int | None:
    """``remindedAt`` in A, in the order of ``Plan.publish`` and ``Plan.needsReminder`` (section 5.3)."""
    if start - REMINDER_LEAD <= published:
        return published
    if minimum is not None:
        _, deadline, confirmed = minimum
        if deadline > 0 or confirmed is None:
            return None
        due = max(start - REMINDER_LEAD, confirmed)
    else:
        due = start - REMINDER_LEAD
    limit = 0 if cancel_at is None else min(0, cancel_at)
    return due if due <= limit and due < start else None


class Calendar:
    """Where each person is: nobody in two plans that overlap, nor in more than 2 plans a local day."""

    def __init__(self) -> None:
        self._starts: dict[str, list[int]] = {}

    def free(self, person_id: str, start: int) -> bool:
        starts = self._starts.get(person_id, [])
        if any(abs(other - start) < PLAN_DURATION for other in starts):
            return False
        return sum(1 for other in starts if local_day(other) == local_day(start)) < MAX_PLANS_PER_DAY

    def add(self, person_id: str, start: int) -> None:
        self._starts.setdefault(person_id, []).append(start)

    def remove(self, person_id: str, start: int) -> None:
        self._starts[person_id].remove(start)


@dataclass
class World:
    people: list[Person]
    plans: list[Plan]
    availability: list[dict]
    follows: list[dict]
    hidden: list[dict]
    kudos: list[dict]
    endorsements: list[dict]
    preferences: list[dict]
    alerts: list[dict]
    messages: list[dict]

    def person(self, person_id: str) -> Person:
        return next(p for p in self.people if p.id == person_id)


def build_world() -> World:
    people = _people()
    plans = _PlanBuilder(people).build()
    return World(people=people, plans=plans, availability=_availability(people, plans),
                 follows=_follows(people, plans), hidden=_hidden(plans), kudos=_kudos(plans),
                 endorsements=_endorsements(plans), preferences=_preferences(people), alerts=_alerts(people),
                 messages=_messages(plans))


# --- People -------------------------------------------------------------------------------------------------------

def _people() -> list[Person]:
    rng = stream("people")
    genders = rng.shuffled([gender for gender, count in GENDER_COUNTS for _ in range(count)])
    pools = {"WOMAN": rng.shuffled(catalog.WOMEN_FIRST_NAMES), "MAN": rng.shuffled(catalog.MEN_FIRST_NAMES)}
    neutral = rng.shuffled(catalog.NEUTRAL_FIRST_NAMES)
    numbers = list(range(1, ids.PERSONS + 1))
    newcomers = set(rng.sample(numbers, NEWCOMERS))
    private = set(rng.sample(numbers, PRIVATE_PEOPLE))
    nobody = set(rng.sample(numbers, NOBODY_PEOPLE))
    people = []
    for nn in numbers:
        gender = genders[nn - 1]
        first = pools.get(gender, neutral).pop(0)
        person = _person(nn, first, gender, nn in newcomers)
        person.visibility = "PRIVATE" if nn in private else "PUBLIC"
        person.feed_audience = "NOBODY" if nn in nobody else "FOLLOWERS"
        people.append(person)
    return people


def _person(nn: int, first: str, gender: str, newcomer: bool) -> Person:
    rng = stream("person", nn)
    last = rng.choice(catalog.LAST_NAMES)
    if rng.chance(40, 100):
        last = f"{last} {rng.choice([name for name in catalog.LAST_NAMES if name != last])}"
    age = rng.randint(22, 45) if rng.chance(75, 100) else rng.randint(18, 70)
    created = minute_between(rng, -7 * DAY, -2 * DAY) if newcomer else minute_between(rng, -90 * DAY, -60 * DAY)
    activities = rng.sample(catalog.ACTIVITIES, rng.randint(2, 6))
    hobbies = sorted(((a, rng.choice(catalog.LEVELS)) for a in activities),
                     key=lambda h: catalog.ACTIVITIES.index(h[0]))
    return Person(nn=nn, first=first, last=last, gender=gender, age=age, birthday_offset=rng.randint(1, 360),
                  created=created, zone=rng.choice(catalog.NEIGHBOURHOODS), hobbies=hobbies,
                  bio=rng.choice(catalog.BIOS) if rng.chance(70, 100) else None,
                  weight=rng.randint(1, 2) if newcomer else rng.randint(1, 5))


def fits(audience: tuple[str, int | None, int | None], person: Person) -> bool:
    """Whether the person fits the audience whenever they join: their age then is ``age`` or ``age - 1``."""
    gender, min_age, max_age = audience
    return ((gender == "ALL" or gender == person.gender) and (min_age is None or min_age <= person.age - 1)
            and (max_age is None or person.age <= max_age))


# --- Plans --------------------------------------------------------------------------------------------------------

def _slots(first: int, last: int) -> list[int]:
    begin = -(-first // SLOT) * SLOT
    return [t for t in range(begin, last + 1, SLOT) if FIRST_LOCAL_TIME <= local_time(t) <= LAST_LOCAL_TIME]


def _kinds(rng: SplitMix64, counts: dict[str, int]) -> list[str]:
    return rng.shuffled([kind for kind, count in counts.items() for _ in range(count)])


def plan_starts() -> list[tuple[int, str]]:
    """The start and the kind of the 500 plans, in chronological order."""
    rng = stream("plan-starts")
    past = sorted(rng.sample(_slots(PAST_FIRST, PAST_LAST), sum(PAST_KINDS.values())))
    closed = sorted(rng.sample(_slots(PAST_LAST + SLOT, -CHECK_IN_CLOSES), IN_PROGRESS_KINDS[IN_PROGRESS_CLOSED]))
    open_ = sorted(rng.sample(_slots(-CHECK_IN_CLOSES + SLOT, -MIN_LEAD), IN_PROGRESS_KINDS[IN_PROGRESS_OPEN]))
    future = sorted(rng.sample(_slots(FUTURE_FIRST, FUTURE_LAST), sum(FUTURE_KINDS.values())))
    starts = list(zip(past, _kinds(rng, PAST_KINDS), strict=True))
    starts += [(t, IN_PROGRESS_CLOSED) for t in closed] + [(t, IN_PROGRESS_OPEN) for t in open_]
    starts += _future_kinds(rng, future)
    return starts


def _future_kinds(rng: SplitMix64, future: list[int]) -> list[tuple[int, str]]:
    # Full plans with a waiting list and cancelled ones need time before A to be published: not the farthest ones
    early = [t for t in future if t <= 40 * HOUR]
    special = rng.sample(early, FUTURE_KINDS[FULL_WAITLIST] + FUTURE_KINDS[FUTURE_CANCEL])
    kinds = {t: FULL_WAITLIST for t in special[:FUTURE_KINDS[FULL_WAITLIST]]}
    kinds |= {t: FUTURE_CANCEL for t in special[FUTURE_KINDS[FULL_WAITLIST]:]}
    rest = [t for t in future if t not in kinds]
    kinds |= {t: OPEN_MINIMUM for t in rng.sample(rest, FUTURE_KINDS[OPEN_MINIMUM])}
    return [(t, kinds.get(t, OPEN)) for t in future]


class _PlanBuilder:
    """Builds the plans in chronological order, keeping the calendar of every person."""

    def __init__(self, people: list[Person]) -> None:
        self.people = people
        self.calendar = Calendar()
        self.organized: dict[str, list[Plan]] = {}

    def build(self) -> list[Plan]:
        plans = [self._plan(index + 1, start, kind) for index, (start, kind) in enumerate(plan_starts())]
        plans.sort(key=lambda plan: (plan.start, plan.title))
        for nnn, plan in enumerate(plans, start=1):
            plan.nnn = nnn
        return plans

    def _plan(self, index: int, start: int, kind: str) -> Plan:
        rng = stream("plan", index)
        plan = Plan(kind=kind, start=start, published=_published(rng, start, kind))
        _cancellation(rng, plan)
        plan.organizer = self._organizer(rng, plan)
        self.calendar.add(plan.organizer.id, start)
        self.organized.setdefault(plan.organizer.id, []).append(plan)
        _describe(rng, plan)
        self._fill(rng, plan)
        _confirmed_minimum(rng, plan)
        if kind == FULL_WAITLIST:
            self._waitlist(rng, plan)
        _check_ins(rng, plan)
        _arrivals(rng, plan)
        _material(rng, plan)
        return plan

    def _organizer(self, rng: SplitMix64, plan: Plan) -> Person:
        candidates = [p for p in self.people if p.created <= plan.published - HOUR
                      and self.calendar.free(p.id, plan.start) and self._active_ok(p, plan)]
        if not candidates:
            raise GenerationError(f"no organizer for the plan starting at {plan.start}")
        return rng.weighted(candidates, [p.weight for p in candidates])

    def _active_ok(self, person: Person, new: Plan) -> bool:
        """Nobody publishes with 5 plans of theirs already published, not started and not cancelled."""
        mine = [*self.organized.get(person.id, []), new]
        return all(sum(1 for other in mine if other is not plan and _active_at(other, plan.published))
                   < MAX_ACTIVE_PLANS for plan in mine)

    def _fill(self, rng: SplitMix64, plan: Plan) -> None:
        end = plan.cancel_at if plan.cancel_at is not None else min(plan.start, 0)
        wanted = _wanted_participants(rng, plan)
        if plan.requires_approval:
            self._requests(rng, plan, wanted, end)
        else:
            for at in distinct_minutes(rng, plan.published + MINUTE, end, wanted):
                person = self._candidate(rng, plan, at)
                if person is not None:
                    plan.participants.append((person, at))
                    self.calendar.add(person.id, plan.start)
        if plan.kind == FULL_WAITLIST and plan.participants:
            plan.spots = len(plan.participants)
        if plan.kind == FULL_WAITLIST and not plan.participants:
            raise GenerationError(f"the full plan starting at {plan.start} got nobody")

    def _candidate(self, rng: SplitMix64, plan: Plan, at: int) -> Person | None:
        taken = plan.involved_ids()
        candidates = [p for p in self.people if p.id not in taken and p.created < at
                      and self.calendar.free(p.id, plan.start) and fits(plan.audience, p)]
        if not candidates:
            return None
        weights = [p.weight * (3 if p.level_in(plan.activity) else 1) for p in candidates]
        return rng.weighted(candidates, weights)

    def _requests(self, rng: SplitMix64, plan: Plan, accepted: int, end: int) -> None:
        times = distinct_minutes(rng, plan.published + MINUTE, end - 2 * MINUTE, accepted + rng.randint(0, 2))
        accepted_at = set(rng.sample(times, min(accepted, len(times))))
        joined = set()
        for at in times:
            person = self._candidate(rng, plan, at)
            if person is None:
                continue
            wait = min(360, (end - at) // MINUTE - 1)
            status = "ACCEPTED" if at in accepted_at else rng.weighted(("REJECTED", "WITHDRAWN", "PENDING"), (4, 2, 4))
            decided = None if status == "PENDING" else at + MINUTE * rng.randint(1, wait)
            if status == "ACCEPTED" and decided in joined:
                status, decided = "PENDING", None
            if status == "ACCEPTED":
                joined.add(decided)
                plan.participants.append((person, decided))
            plan.requests.append({
                "person": person, "status": status, "requested": at, "decided": decided,
                "message": rng.choice(catalog.REQUEST_MESSAGES) if rng.chance(50, 100) else None,
                "age_band": age_band(person.age_at(at)), "level": person.level_in(plan.activity)})
            self.calendar.add(person.id, plan.start)
        plan.participants.sort(key=lambda item: item[1])
        if len(plan.participants) == plan.spots:
            self._close_requests(plan)

    def _close_requests(self, plan: Plan) -> None:
        """Filling the plan rejects the pending requests at that instant (``Plan.accept``); none comes later."""
        filled = plan.participants[-1][1]
        kept = []
        for request in plan.requests:
            if request["requested"] > filled:
                self.calendar.remove(request["person"].id, plan.start)
                continue
            if request["status"] != "ACCEPTED" and (request["decided"] is None or request["decided"] > filled):
                request["status"], request["decided"] = "REJECTED", filled
            kept.append(request)
        plan.requests = kept

    def _waitlist(self, rng: SplitMix64, plan: Plan) -> None:
        filled = plan.participants[-1][1]
        waiting = []
        for at in distinct_minutes(rng, filled + MINUTE, 0, rng.randint(1, 3)):
            person = self._candidate(rng, plan, at)
            if person is not None:
                plan.waitlist.append((person, at, rng.randint(0, 3)))
                self.calendar.add(person.id, plan.start)
                waiting.append(person)
        if not waiting:
            raise GenerationError(f"the full plan starting at {plan.start} has no waiting list")
        plan.waitlist.sort(key=lambda item: (-item[2], item[1]))


def _active_at(plan: Plan, at: int) -> bool:
    return plan.published <= at < plan.start and (plan.cancel_at is None or plan.cancel_at > at)


def _published(rng: SplitMix64, start: int, kind: str) -> int:
    if start > 0:
        latest = {FULL_WAITLIST: -2 * HOUR, FUTURE_CANCEL: -HOUR}.get(kind, -MINUTE)
        return minute_between(rng, max(start - MAX_HORIZON, -DAY), latest)
    shortest = {CANCEL_ORG: 2 * HOUR, CANCEL_ORG_LATE: 2 * HOUR, CANCEL_MIN: 30 * MINUTE}.get(kind, MIN_LEAD)
    band = rng.weighted(((MIN_LEAD, 30 * MINUTE), (31 * MINUTE, 6 * HOUR), (6 * HOUR, 47 * HOUR)), (15, 45, 40))
    low = max(band[0], shortest)
    return start - minute_between(rng, low, max(band[1], low))


def _cancellation(rng: SplitMix64, plan: Plan) -> None:
    if plan.kind == CANCEL_ORG:
        plan.cancel_at = minute_between(rng, plan.published + MINUTE, plan.start - HOUR - MINUTE)
    elif plan.kind == CANCEL_ORG_LATE:
        plan.cancel_at = minute_between(rng, plan.start - HOUR + MINUTE, plan.start - MINUTE)
    elif plan.kind == FUTURE_CANCEL:
        plan.cancel_at = minute_between(rng, plan.published + MINUTE, -MINUTE)
    elif plan.kind == CANCEL_MIN:
        plan.cancel_at = minute_between(rng, plan.published + MIN_LEAD, plan.start - MINUTE)


def _describe(rng: SplitMix64, plan: Plan) -> None:
    organizer = plan.organizer
    if rng.chance(3, 100):
        plan.activity, plan.activity_other = catalog.OTHER, rng.choice(catalog.OTHER_ACTIVITY_NAMES)
    else:
        plan.activity = rng.choice([activity for activity, _ in organizer.hobbies])
    plan.title = rng.choice(catalog.TITLES[plan.activity])
    plan.description = rng.choice(catalog.DESCRIPTIONS) if rng.chance(80, 100) else None
    plan.place = rng.choice(catalog.ACTIVITY_PLACES[plan.activity])
    plan.spots = _spots(rng, plan.kind)
    if plan.activity in catalog.LEVELLED and rng.chance(50, 100):
        plan.level = organizer.level_in(plan.activity)
    if plan.activity in catalog.COSTS and rng.chance(70, 100):
        low, high = catalog.COSTS[plan.activity]
        plan.cost = low + 50 * rng.randint(0, (high - low) // 50)
    plan.audience = _audience(rng, organizer)
    plan.requires_approval = plan.kind in (FINISHED, IN_PROGRESS_CLOSED, IN_PROGRESS_OPEN, OPEN) and rng.chance(10, 100)
    if plan.kind == CANCEL_MIN:
        plan.minimum = (rng.randint(2, plan.spots), plan.cancel_at, None)
    elif plan.kind == OPEN_MINIMUM:
        deadline = minute_between(rng, max(FUTURE_FIRST, plan.published + MIN_LEAD), plan.start)
        plan.minimum = (rng.randint(1, plan.spots), deadline, None)


def _spots(rng: SplitMix64, kind: str) -> int:
    if kind == FULL_WAITLIST:
        return rng.randint(2, 4)
    if kind == CANCEL_MIN:
        return rng.randint(3, 8)
    return rng.weighted([spots for spots, _ in SPOTS], [weight for _, weight in SPOTS])


def _audience(rng: SplitMix64, organizer: Person) -> tuple[str, int | None, int | None]:
    roll = rng.below(100)
    if roll < 7 and organizer.gender == "WOMAN":
        return "WOMAN", None, None
    if roll < 10 and organizer.gender == "MAN":
        return "MAN", None, None
    if 90 <= roll < 96 and organizer.age >= 22:
        return "ALL", max(18, organizer.age - 1 - rng.randint(2, 9)), min(120, organizer.age + rng.randint(3, 12))
    return "ALL", None, None


def _wanted_participants(rng: SplitMix64, plan: Plan) -> int:
    spots = plan.spots
    if plan.kind == FULL_WAITLIST:
        return spots
    if plan.kind == CANCEL_MIN:
        return rng.randint(0, plan.minimum[0] - 1)
    if plan.kind in (OPEN, OPEN_MINIMUM):
        return min(spots - 1, (spots * rng.randint(0, 70) + 50) // 100)
    if plan.kind in (CANCEL_ORG, CANCEL_ORG_LATE, FUTURE_CANCEL):
        return (spots * rng.randint(0, 80) + 50) // 100
    return (spots * rng.randint(25, 90) + 50) // 100


def _confirmed_minimum(rng: SplitMix64, plan: Plan) -> None:
    """Some plans that took place had a minimum, confirmed at its deadline with the people already in."""
    if plan.kind not in (FINISHED, IN_PROGRESS_CLOSED, IN_PROGRESS_OPEN) or plan.requires_approval:
        return
    if not rng.chance(10, 100):
        return
    deadline = minute_between(rng, plan.published + MIN_LEAD, plan.start)
    joined_before = sum(1 for _, at in plan.participants if at < deadline)
    if joined_before:
        plan.minimum = (rng.randint(1, joined_before), deadline, deadline)


def _check_ins(rng: SplitMix64, plan: Plan) -> None:
    if plan.cancel_at is not None or plan.start - CHECK_IN_OPENS > 0:
        return
    for person, joined in plan.members():
        if not rng.chance(88, 100):
            continue
        low = max(plan.start - CHECK_IN_OPENS, joined)
        high = min(plan.start + CHECK_IN_CLOSES, 0)
        if low <= high:
            plan.check_ins.append((person, minute_between(rng, low, high)))


def _arrivals(rng: SplitMix64, plan: Plan) -> None:
    if plan.status() not in ("OPEN", "FULL") or plan.start > 4 * HOUR:
        return
    for person, joined in plan.members():
        if not rng.chance(60, 100):
            continue
        at = minute_between(rng, max(-CHECK_IN_CLOSES, joined), 0)
        if rng.chance(40, 100):
            plan.arrivals.append((person, "LATE", rng.choice((5, 10, 15, 30)), at))
        else:
            plan.arrivals.append((person, "ON_THE_WAY", None, at))


def _material(rng: SplitMix64, plan: Plan) -> None:
    names = catalog.MATERIAL.get(plan.activity, ())
    count = min(len(names), rng.weighted((0, 1, 2, 3), (40, 30, 20, 10)))
    members = [person for person, _ in plan.members()]
    for name in rng.sample(names, count):
        plan.material.append((name, rng.choice(members) if rng.chance(50, 100) else None))


# --- Free mode, social, reputation, notifications and chat -------------------------------------------------------

def _availability(people: list[Person], plans: list[Plan]) -> list[dict]:
    rng = stream("availability")
    busy = {p.id for plan in plans if plan.status() == "IN_PROGRESS" for p, _ in plan.members()}
    furthest = {p.id: _furthest_free_minutes(p, plans) for p in people}
    candidates = [p for p in people if p.id not in busy and furthest[p.id] >= 1]
    chosen = sorted(rng.sample(candidates, 6), key=lambda p: p.nn)
    result = []
    for person in chosen:
        created = -MINUTE * rng.randint(1, furthest[person.id])
        hours = rng.choice([h for h in (1, 2, 3) if created + h * HOUR >= 45 * MINUTE])
        _, lat, lon = person.zone
        hobbies = [activity for activity, _ in person.hobbies]
        interests = rng.sample(hobbies, rng.randint(1, min(3, len(hobbies))))
        result.append({
            "person": person, "created": created, "until": created + hours * HOUR,
            "lat": lat * 10_000 + rng.randint(-3000, 3000), "lon": lon * 10_000 + rng.randint(-3000, 3000),
            "interests": [(a, person.level_in(a) if rng.chance(50, 100) else None)
                          for a in sorted(interests, key=catalog.ACTIVITIES.index)]})
    return result


def _furthest_free_minutes(person: Person, plans: list[Plan]) -> int:
    """How many minutes ago (at most 60) free mode can have been turned on: joining a plan turns it off (HU-035).

    The waitlist does not count, since joining it keeps free mode on. Accepted requests join at their decision.
    """
    joins = [at for plan in plans for p, at in plan.participants if p.id == person.id]
    if not joins:
        return 60
    return min(60, -(max(joins) // MINUTE) - 1)


def _shared_plans(plans: list[Plan]) -> dict[tuple[str, str], int]:
    shared: dict[tuple[str, str], int] = {}
    for plan in plans:
        group = [p.id for p, _ in plan.members()]
        for one in group:
            for other in group:
                if one != other:
                    shared[(one, other)] = shared.get((one, other), 0) + 1
    return shared


def _follows(people: list[Person], plans: list[Plan]) -> list[dict]:
    shared = _shared_plans(plans)
    follows = []
    for follower in people:
        rng = stream("follow", follower.nn)
        others = [p for p in people if p.id != follower.id]
        weights = [1 + 3 * shared.get((follower.id, p.id), 0) for p in others]
        chosen: list[Person] = []
        for _ in range(rng.randint(5, 14)):
            pick = rng.weighted(others, weights)
            if pick not in chosen:
                chosen.append(pick)
        for followee in chosen:
            requested = minute_between(rng, max(follower.created, followee.created) + HOUR, -HOUR)
            if followee.visibility == "PUBLIC":
                status, accepted = "ACCEPTED", requested
            elif rng.chance(75, 100):
                status, accepted = "ACCEPTED", minute_between(rng, requested + MINUTE, min(requested + 3 * DAY, 0))
            else:
                status, accepted = "PENDING", None
            follows.append({"follower": follower, "followee": followee, "status": status, "requested": requested,
                            "accepted": accepted})
    return follows


def _hidden(plans: list[Plan]) -> list[dict]:
    rng = stream("hidden")
    candidates = [(plan, person, joined) for plan in plans if plan.cancel_at is None
                  for person, joined in plan.members() if joined <= -HOUR]
    hidden = []
    for plan, person, joined in rng.sample(candidates, 20):
        at = joined + MINUTE * rng.randint(1, min(20 * DAY, -joined) // MINUTE)
        hidden.append({"person": person, "plan": plan, "at": at})
    return hidden


def _kudos(plans: list[Plan]) -> list[dict]:
    kudos = []
    for plan in plans:
        closed = plan.attendance_closed_at()
        if closed is None or -closed < MINUTE:
            continue
        rng = stream("kudos", plan.nnn)
        attendees = plan.attendees()
        latest = min(KUDOS_WINDOW - MINUTE, -closed) // MINUTE
        for giver in attendees:
            for receiver in attendees:
                if giver.id == receiver.id or not rng.chance(14, 100):
                    continue
                kinds = list(catalog.KUDOS_KINDS) if receiver.id == plan.organizer.id else list(catalog.KUDOS_KINDS[:3])
                kudos.append({"plan": plan, "giver": giver, "receiver": receiver, "kind": rng.choice(kinds),
                              "at": closed + MINUTE * rng.randint(1, latest)})
    return kudos


def _endorsements(plans: list[Plan]) -> list[dict]:
    rng = stream("endorsements")
    given: set[tuple[str, str, str]] = set()
    endorsements = []
    for plan in plans:
        closed = plan.attendance_closed_at()
        if closed is None or -closed < MINUTE or plan.activity == catalog.OTHER:
            continue
        for endorser in plan.attendees():
            for receiver in plan.attendees():
                key = (endorser.id, receiver.id, plan.activity)
                if endorser.id == receiver.id or key in given or not rng.chance(3, 100):
                    continue
                given.add(key)
                level = receiver.level_in(plan.activity) or rng.choice(catalog.LEVELS)
                at = closed + MINUTE * rng.randint(1, min(14 * DAY, -closed) // MINUTE)
                endorsements.append({"endorser": endorser, "receiver": receiver, "activity": plan.activity,
                                     "level": level, "at": at})
    return endorsements


def _preferences(people: list[Person]) -> list[dict]:
    rng = stream("preferences")
    chosen = sorted(rng.sample(people, 35), key=lambda p: p.nn)
    result = []
    for person in chosen:
        hobbies = [activity for activity, _ in person.hobbies]
        activities = [] if rng.chance(30, 100) else rng.sample(hobbies, rng.randint(1, min(3, len(hobbies))))
        quiet = rng.choice(catalog.QUIET_HOURS) if rng.chance(80, 100) else None
        result.append({
            "person": person, "enabled": rng.chance(80, 100),
            "radius": rng.choice((1000, 2000, 3000, 5000, 10000)),
            "activities": sorted(activities, key=catalog.ACTIVITIES.index), "quiet": quiet,
            "max_per_day": rng.choice((3, 5, 8, 10)), "updated": minute_between(rng, person.created, 0)})
    return result


def _alerts(people: list[Person]) -> list[dict]:
    rng = stream("alerts")
    alerts = []
    for person in sorted(rng.sample(people, 22), key=lambda p: p.nn):
        for k in range(1, rng.randint(1, 3) + 1):
            hobbies = [activity for activity, _ in person.hobbies]
            activities = sorted(rng.sample(hobbies, rng.randint(1, min(2, len(hobbies)))), key=catalog.ACTIVITIES.index)
            label = catalog.ACTIVITY_LABELS[activities[0]]
            name = rng.choice(catalog.ALERT_NAMES).format(label=label)
            _, lat, lon = rng.choice(catalog.NEIGHBOURHOODS) if rng.chance(30, 100) else person.zone
            days = sorted(rng.sample(catalog.DAYS, rng.randint(1, 7)), key=catalog.DAYS.index)
            hours = rng.choice(catalog.ALERT_HOURS) if rng.chance(60, 100) else (None, None)
            alerts.append({
                "person": person, "k": k, "name": name[0].upper() + name[1:], "activities": activities,
                "level": person.level_in(activities[0]) if rng.chance(50, 100) else None, "lat": lat, "lon": lon,
                "radius": rng.choice((1000, 2000, 5000, 10000)), "days": days, "from": hours[0], "to": hours[1],
                "created": minute_between(rng, person.created, 0)})
    return alerts


def _messages(plans: list[Plan]) -> list[dict]:
    messages = []
    for plan in plans:
        if plan.cancel_at is not None or plan.start + PLAN_DURATION <= CHAT_EDGE:
            continue
        rng = stream("chat", plan.nnn)
        end = min(plan.start + PLAN_DURATION, 0)
        times = distinct_minutes(rng, plan.published, end, rng.randint(3, 16))
        k = 0
        for at in times:
            authors = [person for person, joined in plan.members() if joined <= at]
            k += 1
            messages.append({"plan": plan, "k": k, "author": rng.choice(authors), "at": at,
                             "text": rng.choice(catalog.CHAT_LINES)})
    return messages
