"""Each rule of the contract detects the fault it is written for: break one thing on a copy and look for its error."""

import unittest
from collections import defaultdict

from tests.support import errors_after, records
from volume_seed import ids, world


def plans(files):
    return records(files, "plans", "plan")


def first(items, condition):
    return next(item for item in items if condition(item))


def overlapping_pair(files):
    ordered = plans(files)
    return first(zip(ordered, ordered[1:], strict=False),
                 lambda pair: pair[1]["startsAtSec"] - pair[0]["startsAtSec"] < world.PLAN_DURATION)


class RuleTestCase(unittest.TestCase):

    def assertBreaks(self, rule, change):
        errors = errors_after(change)
        self.assertTrue(any(error.startswith(f"{rule}:") for error in errors), f"{rule} not in {errors[:8]}")


class StructureRulesTest(RuleTestCase):

    def test_header_body_sha(self):
        self.assertBreaks("header", lambda f, k: f["users"][2].update(bio="Otra biografía"))

    def test_header_counts(self):
        self.assertBreaks("header", lambda f, k: f["chat"][0]["counts"].update(message=1))

    def test_world_hash(self):
        self.assertBreaks("world-hash", lambda f, k: k.update(worldHash="0" * 64))

    def test_ids_record(self):
        self.assertBreaks("ids", lambda f, k: f["social"][1]["plans"].reverse())

    def test_missing_lines_stop_the_checks(self):
        errors = errors_after(lambda f, k: f["chat"].clear())
        self.assertEqual(["header: chat: the first lines must be the header and ids"], errors)

    def test_unknown_field(self):
        self.assertBreaks("fields", lambda f, k: f["chat"][2].update(edited=True))

    def test_absolute_dates(self):
        self.assertBreaks("absolute-dates",
                          lambda f, k: plans(f)[0].update(description="Quedamos el 2026-12-13 a las 18:00"))

    def test_a_field_of_the_wrong_type_is_reported_not_raised(self):
        self.assertBreaks("shape", lambda f, k: plans(f)[0].update(spots="3"))

    def test_instant_that_is_not_an_integer(self):
        self.assertBreaks("absolute-dates", lambda f, k: plans(f)[0].update(startsAtSec="-100"))


class PeopleRulesTest(RuleTestCase):

    def test_keycloak_credentials(self):
        self.assertBreaks("keycloak.users", lambda f, k: k["users"][0].update(credentials=[{"value": "x"}]))

    def test_keycloak_username(self):
        self.assertBreaks("keycloak.users", lambda f, k: k["users"][3].update(username="someone@oneleft.dev"))

    def test_repeated_first_name(self):
        def change(f, k):
            k["users"][1]["firstName"] = k["users"][0]["firstName"]
        self.assertBreaks("users.names", change)

    def test_demo_first_name(self):
        self.assertBreaks("users.names", lambda f, k: k["users"][0].update(firstName="Lucía"))

    def test_sign_up_dates(self):
        self.assertBreaks("users.created", lambda f, k: records(f, "users", "person")[0].update(
            createdAtSec=-30 * world.DAY))

    def test_hobbies(self):
        self.assertBreaks("users.person", lambda f, k: records(f, "users", "person")[0]["hobbies"].append(
            {"activity": "OTHER", "level": "BEGINNER"}))

    def test_display_name(self):
        self.assertBreaks("cross.display-name", lambda f, k: records(f, "users", "person")[0].update(displayName="X"))

    def test_full_names(self):
        self.assertBreaks("cross.names", lambda f, k: plans(f)[10].update(organizerName="Nadie Nunca"))

    def test_demographics(self):
        self.assertBreaks("cross.demographics",
                          lambda f, k: records(f, "notifications", "audience")[4].update(age=99))

    def test_zone_of_the_notices(self):
        self.assertBreaks("cross.zone", lambda f, k: records(f, "notifications", "preferences")[0].update(lat=41.0))


class PlanRulesTest(RuleTestCase):

    def test_order_of_nnn(self):
        def change(f, k):
            ordered = plans(f)
            ordered[0]["startsAtSec"], ordered[1]["startsAtSec"] = ordered[1]["startsAtSec"], ordered[0]["startsAtSec"]
        self.assertBreaks("plans.order", change)

    def test_future_plan_after_48_hours(self):
        self.assertBreaks("plans.horizon", lambda f, k: plans(f)[-1].update(startsAtSec=48 * world.HOUR + 300))

    def test_future_plan_before_the_minimum(self):
        self.assertBreaks("plans.horizon", lambda f, k: first(plans(f), lambda p: p["startsAtSec"] > 0).update(
            startsAtSec=10 * world.MINUTE))

    def test_tranches_and_statuses(self):
        self.assertBreaks("plans.statuses", lambda f, k: first(plans(f), lambda p: p["status"] == "FINISHED").update(
            status="OPEN"))

    def test_published_too_early(self):
        def change(f, k):
            plan = plans(f)[200]
            plan["publishedAtSec"] = plan["startsAtSec"] - world.MAX_HORIZON - 60
        self.assertBreaks("plans.published", change)

    def test_status_rule(self):
        self.assertBreaks("plans.status-rule",
                          lambda f, k: first(plans(f), lambda p: p["status"] == "OPEN").update(status="FULL"))

    def test_reminded_at(self):
        self.assertBreaks("plans.reminded", lambda f, k: first(plans(f), lambda p: p["remindedAtSec"] is not None
                                                                 ).update(remindedAtSec=None))

    def test_attendance_closed_at(self):
        self.assertBreaks("plans.attendance-closed",
                          lambda f, k: first(plans(f), lambda p: p["status"] == "FINISHED").update(
                              attendanceClosedAtSec=None))

    def test_minimum_cancelled_but_confirmed(self):
        def change(f, k):
            plan = first(plans(f), lambda p: p["status"] == "CANCELLED" and p["minimum"] is not None)
            plan["minimum"]["confirmedAtSec"] = plan["minimum"]["deadlineSec"]
        self.assertBreaks("plans.minimum", change)

    def test_participants_with_tied_join_times(self):
        def change(f, k):
            plan = first(plans(f), lambda p: len(p["participants"]) >= 2)
            plan["participants"][1]["joinedAtSec"] = plan["participants"][0]["joinedAtSec"]
        self.assertBreaks("plans.participants", change)

    def test_organizer_as_participant(self):
        def change(f, k):
            plan = first(plans(f), lambda p: p["participants"] and not p["requiresApproval"])
            plan["participants"][0]["userId"] = plan["organizerId"]
        self.assertBreaks("plans.participants", change)

    def test_waitlist_order(self):
        def change(f, k):
            plan = first(plans(f), lambda p: p["waitlist"])
            plan["waitlist"][0]["priority"] = 9
        self.assertBreaks("plans.waitlist", change)

    def test_waitlist_in_an_open_plan(self):
        def change(f, k):
            full = first(plans(f), lambda p: p["waitlist"])
            first(plans(f), lambda p: p["status"] == "OPEN")["waitlist"] = full["waitlist"]
        self.assertBreaks("plans.waitlist", change)

    def test_requests_without_approval(self):
        self.assertBreaks("plans.requests", lambda f, k: first(plans(f), lambda p: p["requests"]).update(
            requiresApproval=False))

    def test_pending_request_with_a_decision(self):
        def change(f, k):
            plan = first(plans(f), lambda p: any(r["status"] == "REJECTED" for r in p["requests"]))
            first(plan["requests"], lambda r: r["status"] == "REJECTED")["status"] = "PENDING"
        self.assertBreaks("plans.requests", change)

    def test_pending_request_in_a_full_plan(self):
        def change(f, k):
            plan = first(plans(f), lambda p: p["requests"] and len(p["participants"]) == p["spots"]
                         and any(r["status"] != "ACCEPTED" for r in p["requests"]))
            request = first(plan["requests"], lambda r: r["status"] != "ACCEPTED")
            request.update(status="PENDING", decidedAtSec=None)
        self.assertBreaks("plans.requests", change)

    def test_arrival_out_of_its_window(self):
        def change(f, k):
            first(plans(f), lambda p: p["arrivals"])["arrivals"][0]["announcedAtSec"] = -2 * world.HOUR
        self.assertBreaks("plans.arrivals", change)

    def test_check_in_before_it_opens(self):
        def change(f, k):
            plan = first(plans(f), lambda p: p["checkIns"])
            plan["checkIns"][0]["checkedInAtSec"] = plan["startsAtSec"] - 20 * world.MINUTE
        self.assertBreaks("plans.check-ins", change)

    def test_material_brought_by_a_stranger(self):
        def change(f, k):
            first(plans(f), lambda p: p["material"])["material"][0]["broughtBy"] = ids.name_uuid("stranger")
        self.assertBreaks("plans.material", change)

    def test_audience_that_leaves_out_a_member(self):
        def change(f, k):
            men = {r["userId"] for r in records(f, "users", "person") if r["gender"] == "MAN"}
            first(plans(f), lambda p: p["organizerId"] in men)["audience"]["gender"] = "WOMAN"
        self.assertBreaks("plans.audience", change)

    def test_overlap(self):
        def change(f, k):
            one, other = overlapping_pair(f)
            other["organizerId"] = one["organizerId"]
        self.assertBreaks("plans.overlap", change)

    def test_more_than_two_plans_a_local_day(self):
        def change(f, k):
            by_day = defaultdict(list)
            for plan in plans(f):
                by_day[world.local_day(plan["startsAtSec"])].append(plan)
            day = first(by_day.values(), lambda ps: len(_spread(ps)) >= 3)
            for plan in _spread(day)[:3]:
                plan["organizerId"] = day[0]["organizerId"]
        self.assertBreaks("plans.per-day", change)

    def test_more_than_five_active_plans(self):
        def change(f, k):
            future = [p for p in plans(f) if p["startsAtSec"] > 0 and p["status"] != "CANCELLED"][:6]
            for plan in future:
                plan["organizerId"] = future[0]["organizerId"]
        self.assertBreaks("plans.active-limit", change)

    def test_free_mode_of_someone_in_a_plan_in_progress(self):
        def change(f, k):
            busy = first(plans(f), lambda p: p["status"] == "IN_PROGRESS")["organizerId"]
            records(f, "plans", "availability")[0]["userId"] = busy
        self.assertBreaks("plans.availability", change)

    def test_free_mode_still_on_after_joining_a_plan(self):
        def change(f, k):
            free = {r["userId"]: r["createdAtSec"] for r in records(f, "plans", "availability")}
            joined = first((p for plan in plans(f) for p in plan["participants"]), lambda p: p["userId"] in free)
            joined["joinedAtSec"] = free[joined["userId"]]
        errors = errors_after(change)
        self.assertTrue(any(e.startswith("plans.availability:") and "joined a plan" in e for e in errors), errors[:8])

    def test_free_mode_kept_after_joining_a_waitlist(self):
        def change(f, k):
            free = {r["userId"]: r["createdAtSec"] for r in records(f, "plans", "availability")}
            waiting = next(w for plan in plans(f) for w in plan["waitlist"])
            waiting["userId"] = next(iter(free))
            waiting["joinedAtSec"] = free[waiting["userId"]] + 1
        self.assertFalse(any("joined a plan" in e for e in errors_after(change)))


def _spread(day_plans):
    """Plans of one day that do not overlap each other."""
    chosen = []
    for plan in sorted(day_plans, key=lambda p: p["startsAtSec"]):
        if not chosen or plan["startsAtSec"] - chosen[-1]["startsAtSec"] >= world.PLAN_DURATION:
            chosen.append(plan)
    return chosen


class CrossServiceRulesTest(RuleTestCase):

    def test_check_in_missing_in_reputation(self):
        self.assertBreaks("cross.check-ins",
                          lambda f, k: f["reputation"].remove(records(f, "reputation", "check_in")[0]))

    def test_check_in_at_another_time(self):
        self.assertBreaks("cross.check-ins", lambda f, k: records(f, "reputation", "check_in")[0].update(atSec=-1))

    def test_attendance(self):
        def change(f, k):
            fact = records(f, "reputation", "attendance")[0]
            fact["full"] = not fact["full"]
        self.assertBreaks("cross.attendance", change)

    def test_cancellation_reason(self):
        def change(f, k):
            fact = records(f, "reputation", "cancellation")[0]
            fact["byOrganizer"] = not fact["byOrganizer"]
        self.assertBreaks("cross.cancellations", change)

    def test_kinds_of_cancellation(self):
        def change(f, k):
            for fact in records(f, "reputation", "cancellation"):
                if fact["byOrganizer"] and 0 < fact["startsAtSec"] - fact["atSec"] < world.HOUR:
                    fact["atSec"] = fact["startsAtSec"] - 2 * world.HOUR
                    return
        self.assertBreaks("cross.cancellations", change)

    def test_feed_misses_an_activity(self):
        self.assertBreaks("cross.feed", lambda f, k: f["social"].remove(records(f, "social", "activity")[0]))

    def test_feed_of_someone_who_shares_with_nobody(self):
        def change(f, k):
            nobody = first(records(f, "social", "person"), lambda p: p["feedAudience"] == "NOBODY")["userId"]
            records(f, "social", "activity")[0]["actorId"] = nobody
        self.assertBreaks("cross.feed", change)

    def test_chat_author_outside_the_plan(self):
        def change(f, k):
            message = records(f, "chat", "message")[0]
            plan = first(plans(f), lambda p: p["id"] == message["planId"])
            members = {plan["organizerId"], *(p["userId"] for p in plan["participants"])}
            message["authorId"] = first(ids.all_person_ids(), lambda uid: uid not in members)
        self.assertBreaks("cross.chat-authors", change)


class ServiceRulesTest(RuleTestCase):

    def test_reputation_order(self):
        def change(f, k):
            facts = f["reputation"][2:]
            facts[0]["seq"], facts[1]["seq"] = facts[1]["seq"], facts[0]["seq"]
        self.assertBreaks("reputation.order", change)

    def test_kudos_after_a_week(self):
        def change(f, k):
            kudos = records(f, "reputation", "kudos")[0]
            closed = first(records(f, "reputation", "attendance"), lambda a: a["planId"] == kudos["planId"])["atSec"]
            kudos["atSec"] = closed + world.KUDOS_WINDOW
        self.assertBreaks("reputation.kudos", change)

    def test_great_organizer_to_a_participant(self):
        def change(f, k):
            organizers = {a["planId"]: a["organizerId"] for a in records(f, "reputation", "attendance")}
            first(records(f, "reputation", "kudos"),
                  lambda x: x["receiverId"] != organizers[x["planId"]])["kind"] = "GREAT_ORGANIZER"
        self.assertBreaks("reputation.kudos", change)

    def test_endorsement_without_playing_together(self):
        def change(f, k):
            endorsement = records(f, "reputation", "endorsement")[0]
            endorsement["activity"] = first(("PADEL", "CINEMA"), lambda a: a != endorsement["activity"])
            endorsement["endorserId"] = ids.person_id(50) if endorsement["receiverId"] != ids.person_id(50) \
                else ids.person_id(49)
        self.assertBreaks("reputation.endorsements", change)

    def test_pending_follow_to_a_public_profile(self):
        def change(f, k):
            public = {p["userId"] for p in records(f, "social", "person") if p["visibility"] == "PUBLIC"}
            first(records(f, "social", "follow"), lambda x: x["followeeId"] in public).update(
                status="PENDING", acceptedAtSec=None)
        self.assertBreaks("social.follow", change)

    def test_follow_to_a_public_profile_accepted_later(self):
        def change(f, k):
            public = {p["userId"] for p in records(f, "social", "person") if p["visibility"] == "PUBLIC"}
            follow = first(records(f, "social", "follow"), lambda x: x["followeeId"] in public)
            follow["acceptedAtSec"] = follow["requestedAtSec"] + 60
        self.assertBreaks("social.follow", change)

    def test_hidden_before_joining(self):
        self.assertBreaks("social.hidden", lambda f, k: records(f, "social", "hidden_plan")[0].update(
            hiddenAtSec=-200 * world.DAY))

    def test_preferences(self):
        self.assertBreaks("notifications.preferences",
                          lambda f, k: records(f, "notifications", "preferences")[0].update(maxPerDay=0))

    def test_alert_hours(self):
        self.assertBreaks("notifications.alerts", lambda f, k: records(f, "notifications", "alert")[0].update(
            timeFrom="22:00", timeTo="08:00"))

    def test_chat_out_of_the_retention(self):
        def change(f, k):
            message = records(f, "chat", "message")[0]
            old = first(plans(f), lambda p: p["status"] == "FINISHED")
            message["planId"] = old["id"]
        self.assertBreaks("chat.messages", change)

    def test_chat_after_the_anchor(self):
        self.assertBreaks("chat.messages", lambda f, k: records(f, "chat", "message")[0].update(sentAtSec=60))


if __name__ == "__main__":
    unittest.main()
