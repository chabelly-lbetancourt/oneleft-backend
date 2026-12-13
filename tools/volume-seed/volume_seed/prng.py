"""Deterministic pseudo-random numbers: SplitMix64, one stream per entity.

The module ``random`` is not used on purpose: the algorithms behind its methods may change between Python versions,
and the files must be byte-identical on any Python 3.11+.
"""

import hashlib

SEED = 167

_MASK = (1 << 64) - 1
_GOLDEN_GAMMA = 0x9E3779B97F4A7C15
_MIX_1 = 0xBF58476D1CE4E5B9
_MIX_2 = 0x94D049BB133111EB


class SplitMix64:
    """SplitMix64 (Steele, Lea and Flood), with unbiased helpers built only on integers."""

    def __init__(self, seed: int) -> None:
        self._state = seed & _MASK

    def next_u64(self) -> int:
        self._state = (self._state + _GOLDEN_GAMMA) & _MASK
        z = self._state
        z = ((z ^ (z >> 30)) * _MIX_1) & _MASK
        z = ((z ^ (z >> 27)) * _MIX_2) & _MASK
        return z ^ (z >> 31)

    def below(self, bound: int) -> int:
        """An integer in [0, bound), without modulo bias (rejection sampling)."""
        if bound <= 0:
            raise ValueError(f"bound must be positive, got {bound}")
        limit = (1 << 64) - ((1 << 64) % bound)
        while True:
            value = self.next_u64()
            if value < limit:
                return value % bound

    def randint(self, low: int, high: int) -> int:
        """An integer in [low, high], both included."""
        if high < low:
            raise ValueError(f"empty range [{low}, {high}]")
        return low + self.below(high - low + 1)

    def chance(self, numerator: int, denominator: int) -> bool:
        return self.below(denominator) < numerator

    def choice(self, items):
        if not items:
            raise ValueError("choice from an empty sequence")
        return items[self.below(len(items))]

    def weighted(self, items, weights):
        """One item, with probability proportional to its integer weight."""
        total = sum(weights)
        if total <= 0:
            raise ValueError("weights must add up to a positive number")
        target = self.below(total)
        for item, weight in zip(items, weights, strict=True):
            if target < weight:
                return item
            target -= weight
        raise AssertionError("unreachable")

    def shuffled(self, items) -> list:
        """A shuffled copy (Fisher-Yates)."""
        result = list(items)
        for index in range(len(result) - 1, 0, -1):
            other = self.below(index + 1)
            result[index], result[other] = result[other], result[index]
        return result

    def sample(self, items, count: int) -> list:
        """``count`` distinct items, in random order."""
        if count > len(items):
            raise ValueError(f"cannot take {count} items from {len(items)}")
        return self.shuffled(items)[:count]


def stream(kind: str, index: int = 0) -> SplitMix64:
    """The stream of one entity: its seed is the first 8 bytes of SHA-256 of ``"{SEED}:{kind}:{index}"``."""
    digest = hashlib.sha256(f"{SEED}:{kind}:{index}".encode()).digest()
    return SplitMix64(int.from_bytes(digest[:8], "big"))
