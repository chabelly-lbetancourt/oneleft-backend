import contextlib
import io
import json
import re
import tempfile
import unittest
from datetime import date, timedelta
from pathlib import Path
from unittest import mock

import generate
from tests import support
from volume_seed import projections, rules, world, writer


class DeterminismTest(unittest.TestCase):

    def test_two_runs_give_the_same_bytes(self):
        first = support.rendered()
        built = world.build_world()
        second = writer.render(projections.project(built), projections.keycloak_users(built))
        self.assertEqual(first.files, second.files)
        self.assertEqual(first.keycloak, second.keycloak)

    def test_the_generated_world_meets_every_rule(self):
        files, keycloak = support.parsed()
        self.assertEqual([], rules.validate(files, keycloak))


class FormatTest(unittest.TestCase):

    def test_lines_are_compact_sorted_json_ending_in_newline(self):
        for service, data in support.rendered().files.items():
            text = data.decode("utf-8")
            self.assertTrue(text.endswith("\n"), service)
            for line in text.splitlines():
                self.assertEqual(writer.dumps(json.loads(line)), line)

    def test_body_sha_counts_and_world_hash(self):
        files, keycloak = support.parsed()
        shas = {}
        for service, data in support.rendered().files.items():
            header_line, body = data.split(b"\n", 1)
            header = json.loads(header_line)
            shas[service] = writer.sha256(body)
            self.assertEqual(shas[service], header["bodySha256"])
            self.assertEqual(service, header["service"])
            self.assertEqual(1, header["counts"]["ids"])
        expected = writer.world_hash(shas, writer.users_sha256(keycloak["users"]))
        self.assertEqual(expected, keycloak["worldHash"])
        self.assertTrue(all(lines[0]["worldHash"] == expected for lines in files.values()))

    def test_keycloak_file_has_no_credentials(self):
        text = support.rendered().keycloak.decode("utf-8")
        self.assertNotIn("credentials", text)
        self.assertNotIn("requiredActions", text)
        self.assertNotIn("password", text.lower())
        self.assertTrue(text.endswith("\n"))
        self.assertEqual(50, len(json.loads(text)["users"]))

    def test_no_absolute_dates_anywhere(self):
        for service, data in support.rendered().files.items():
            self.assertIsNone(re.search(rb"\d{4}-\d{2}-\d{2}", data), service)


class PeopleTest(unittest.TestCase):

    def test_fifty_people_and_newcomers(self):
        people = support.built_world().people
        self.assertEqual(50, len(people))
        self.assertEqual(5, sum(1 for p in people if p.created >= -7 * world.DAY))
        self.assertTrue(all(len(p.full_name) <= 50 for p in people))

    def test_age_at_the_date_of_the_anchor_is_age_years(self):
        # The seeder computes birth_date = date(A).minusYears(ageYears).minusDays(offset), as Java's LocalDate
        for anchor in (date(2026, 12, 13), date(2028, 2, 29), date(2027, 3, 1), date(2027, 12, 31)):
            for person in support.built_world().people:
                birth = _minus_years(anchor, person.age) - timedelta(days=person.birthday_offset)
                age = anchor.year - birth.year - ((anchor.month, anchor.day) < (birth.month, birth.day))
                self.assertEqual(person.age, age, f"{person.nn} on {anchor}")

    def test_age_bands(self):
        self.assertEqual("18–24", world.age_band(18))
        self.assertEqual("35–44", world.age_band(44))
        self.assertEqual("65+", world.age_band(70))


def _minus_years(day: date, years: int) -> date:
    """``LocalDate.minusYears``: 29 February becomes 28 February when the year is not a leap year."""
    try:
        return day.replace(year=day.year - years)
    except ValueError:
        return day.replace(year=day.year - years, day=28)


class TimelineTest(unittest.TestCase):

    def test_tranches_and_statuses(self):
        plans = support.built_world().plans
        self.assertEqual(500, len(plans))
        past = [p for p in plans if p.start <= world.PAST_LAST]
        future = [p for p in plans if p.start > 0]
        self.assertEqual((458, 36), (len(past), len(future)))
        self.assertEqual(37, sum(1 for p in plans if p.status() == "CANCELLED"))
        self.assertEqual(423, sum(1 for p in plans if p.status() == "FINISHED"))

    def test_future_plans_start_between_the_minimum_and_48_hours_after_the_anchor(self):
        future = [p.start for p in support.built_world().plans if p.start > 0]
        self.assertGreaterEqual(min(future), 20 * world.MINUTE)
        self.assertLessEqual(max(future), 47 * world.HOUR + 30 * world.MINUTE)
        self.assertLess(max(future), 48 * world.HOUR)
        self.assertGreaterEqual(min(p.start for p in support.built_world().plans), -60 * world.DAY)

    def test_nobody_is_in_two_overlapping_plans_in_any_role(self):
        starts: dict[str, list[int]] = {}
        for plan in support.built_world().plans:
            for person_id in plan.involved_ids():
                starts.setdefault(person_id, []).append(plan.start)
        for person_id, mine in starts.items():
            mine.sort()
            for first, second in zip(mine, mine[1:], strict=False):
                self.assertGreaterEqual(second - first, world.PLAN_DURATION, person_id)

    def test_the_three_cases_of_reminded_at_appear(self):
        plans = support.built_world().plans
        at_publish = [p for p in plans if p.reminded_at() is not None and p.reminded_at() == p.published]
        pending = [p for p in plans if p.minimum is not None and p.minimum[1] > 0]
        confirmed = [p for p in plans if p.minimum is not None and p.minimum[2] is not None]
        self.assertTrue(at_publish and pending and confirmed)
        self.assertTrue(all(p.reminded_at() is None for p in pending if p.start - 1800 > p.published))
        self.assertTrue(all(p.reminded_at() == max(p.start - 1800, p.minimum[2]) for p in confirmed
                            if p.start - 1800 > p.published))

    def test_reminded_at_rules(self):
        self.assertEqual(-100, world.reminded_at(1000, -100, None, None))
        self.assertIsNone(world.reminded_at(7200, -3600, (1, 600, None), None))
        self.assertEqual(-1800, world.reminded_at(0, -7200, (1, -3600, -3600), None))
        self.assertIsNone(world.reminded_at(-600, -7200, (1, -600, -600), None))
        self.assertIsNone(world.reminded_at(7200, -3600, None, None))
        self.assertIsNone(world.reminded_at(-3600, -9000, None, -6000))


class CliTest(unittest.TestCase):

    def run_main(self, *argv):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err), \
                mock.patch.object(generate, "build", support.rendered):
            code = generate.main(list(argv))
        return code, out.getvalue(), err.getvalue()

    def test_write_then_check_then_detect_a_change(self):
        with tempfile.TemporaryDirectory() as folder, mock.patch.object(generate, "BACKEND", Path(folder)):
            keycloak = Path(folder) / "keycloak" / "users.json"
            self.assertEqual(0, self.run_main("--keycloak-out", str(keycloak))[0])
            self.assertTrue(generate.service_file("plans").is_file())
            self.assertEqual(0, self.run_main("--check", "--keycloak-out", str(keycloak))[0])
            plans = generate.service_file("plans")
            plans.write_bytes(plans.read_bytes().replace(b'"status":"OPEN"', b'"status":"FULL"', 1))
            code, _, err = self.run_main("--check", "--keycloak-out", str(keycloak))
            self.assertEqual(1, code)
            self.assertIn("DIFFERS", err)
            generate.service_file("chat").unlink()
            self.assertIn("MISSING", self.run_main("--check")[2])

    def test_wrong_usage_exits_with_2(self):
        with self.assertRaises(SystemExit) as stopped, contextlib.redirect_stderr(io.StringIO()):
            generate.main(["--unknown"])
        self.assertEqual(2, stopped.exception.code)

    def test_a_world_that_breaks_the_rules_is_not_written(self):
        with mock.patch.object(generate, "validate", return_value=["plans.overlap: x"]), \
                contextlib.redirect_stderr(io.StringIO()) as err:
            self.assertEqual(1, generate.main(["--check"]))
        self.assertIn("plans.overlap", err.getvalue())

    def test_first_difference(self):
        self.assertEqual("line 2 differs", generate.first_difference(b"a\nb\n", b"a\nc\n"))
        self.assertEqual("2 lines expected, 1 found", generate.first_difference(b"a\nb\n", b"a\n"))


if __name__ == "__main__":
    unittest.main()
