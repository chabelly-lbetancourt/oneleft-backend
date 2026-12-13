import unittest
import uuid

from volume_seed import ids, prng


class IdsTest(unittest.TestCase):

    def test_vectors_of_the_contract(self):
        vectors = {
            ids.person_id(1): "d4f205a6-0a9e-32bf-9f14-086be4acb135",
            ids.person_id(7): "407d37aa-31f7-38f1-93b1-47f38c2fead3",
            ids.plan_id(1): "95968502-6fad-3cd7-8bd1-b149d0362ce5",
            ids.plan_id(123): "831ccc1e-fcf2-3dee-b817-d4bb3751fdf1",
            ids.material_id(480, 1): "9cbba319-387b-35d7-8151-4dbc9e01f715",
            ids.message_id(480, 3): "984d9a63-bad1-3fd9-a4c0-72576894c08f",
            ids.alert_id(7, 1): "c95cacc5-1a5d-39bc-83e9-ff2797d22c35",
        }
        for actual, expected in vectors.items():
            self.assertEqual(expected, actual)

    def test_differs_from_uuid3_with_a_namespace(self):
        name = "oneleft:volume:person:01"
        self.assertNotEqual(str(uuid.uuid3(uuid.NAMESPACE_DNS, name)), ids.name_uuid(name))
        self.assertEqual(3, uuid.UUID(ids.name_uuid(name)).version)

    def test_lists_and_emails(self):
        self.assertEqual(50, len(set(ids.all_person_ids())))
        self.assertEqual(500, len(set(ids.all_plan_ids())))
        self.assertEqual("vol07@oneleft.test", ids.email(7))


class PrngTest(unittest.TestCase):

    def test_splitmix64_reference_value(self):
        # First output of SplitMix64 with seed 0 (reference implementation by Vigna)
        self.assertEqual(0xE220A8397B1DCDAF, prng.SplitMix64(0).next_u64())

    def test_streams_are_deterministic_and_independent(self):
        self.assertEqual([prng.stream("plan", 1).next_u64() for _ in range(3)],
                         [prng.stream("plan", 1).next_u64() for _ in range(3)])
        self.assertNotEqual(prng.stream("plan", 1).next_u64(), prng.stream("plan", 2).next_u64())

    def test_helpers_stay_in_range(self):
        rng = prng.SplitMix64(42)
        values = [rng.randint(3, 7) for _ in range(500)]
        self.assertEqual({3, 4, 5, 6, 7}, set(values))
        self.assertEqual(sorted(range(10)), sorted(rng.shuffled(range(10))))
        self.assertEqual(4, len(set(rng.sample(range(10), 4))))
        self.assertEqual("b", rng.weighted(("a", "b"), (0, 5)))
        self.assertIn(rng.choice(("x", "y")), ("x", "y"))
        self.assertFalse(rng.chance(0, 10))
        self.assertTrue(rng.chance(10, 10))

    def test_helpers_reject_wrong_arguments(self):
        rng = prng.SplitMix64(1)
        for call in (lambda: rng.below(0), lambda: rng.randint(2, 1), lambda: rng.choice(()),
                     lambda: rng.weighted(("a",), (0,)), lambda: rng.sample(range(2), 3)):
            with self.assertRaises(ValueError):
                call()


if __name__ == "__main__":
    unittest.main()
