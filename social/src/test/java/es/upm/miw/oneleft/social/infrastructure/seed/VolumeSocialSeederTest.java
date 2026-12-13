package es.upm.miw.oneleft.social.infrastructure.seed;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Profiles;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The guard, the anchor and the decision table of the volume seed, with a store in memory and no Spring context. */
class VolumeSocialSeederTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private static final String WORLD_HASH = VolumeSocialFile.load().worldHash();

    private final RecordingStore store = new RecordingStore();

    private void run(String anchor, Instant now) {
        var properties = new VolumeSeedProperties(anchor, Duration.ofMinutes(15), Duration.ofMinutes(2));
        new VolumeSocialSeeder(store, TransactionOperations.withoutTransaction(), properties,
                Clock.fixed(now, ZoneOffset.UTC)).run(null);
    }

    @Test
    void theProfileIsAnExplicitOptInAndNeverWithProduction() {
        var profile = Profiles.of(VolumeSocialSeeder.PROFILE);

        assertThat(profile.matches(Set.of("seed-volume")::contains)).isTrue();
        assertThat(profile.matches(Set.of("seed-volume", "pro")::contains)).isFalse();
        assertThat(profile.matches(Set.of("seed")::contains)).isFalse();
        assertThat(profile.matches(Set.<String>of()::contains)).isFalse();
    }

    @Test
    void aDatabaseThatIsNotAVolumeOneIsLeftUntouched() {
        store.database = "social";

        run(ANCHOR.toString(), ANCHOR);

        assertThat(store.calls).containsExactly("currentDatabase");
    }

    @Test
    void theGuardComesBeforeTheAnchorSoThatAMalformedOneDoesNotStopTheService() {
        store.database = "social_volume_copy";

        run("not an instant", ANCHOR);

        assertThat(store.calls).containsExactly("currentDatabase");
    }

    @Test
    void theSuffixIsCaseSensitive() {
        store.database = "social_VOLUME";

        run(ANCHOR.toString(), ANCHOR);

        assertThat(store.calls).containsExactly("currentDatabase");
    }

    @Test
    void aMissingAnchorStopsTheServiceInAVolumeDatabase() {
        assertThatThrownBy(() -> run(null, ANCHOR)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("anchor is required");
        assertThatThrownBy(() -> run(" ", ANCHOR)).isInstanceOf(IllegalStateException.class);
        assertThat(store.writes()).isEmpty();
    }

    @Test
    void aMalformedAnchorStopsTheServiceInAVolumeDatabase() {
        assertThatThrownBy(() -> run("2026-12-13 11:00", ANCHOR)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("is not an ISO-8601 instant");
        assertThat(store.writes()).isEmpty();
    }

    @Test
    void theFirstRunWithinTheWindowWritesTheFileAndTheAnchor() {
        run(ANCHOR.toString(), ANCHOR.plusSeconds(60));

        assertThat(store.writes()).containsExactly("deleteVolumeRows", "insert", "saveAppliedAnchor");
        assertThat(store.inserted.size()).isEqualTo(50 + 444 + 20 + 2947);
        assertThat(store.inserted.follows()).allSatisfy(follow ->
                assertThat(follow.requestedAt()).isBeforeOrEqualTo(ANCHOR));
        assertThat(store.saved).isEqualTo(new VolumeSocialStore.AppliedAnchor(ANCHOR, WORLD_HASH));
    }

    @Test
    void aNewAnchorReplacesAnOlderOne() {
        store.applied = Optional.of(new VolumeSocialStore.AppliedAnchor(ANCHOR.minusSeconds(3600), WORLD_HASH));

        run(ANCHOR.toString(), ANCHOR);

        assertThat(store.writes()).containsExactly("deleteVolumeRows", "insert", "saveAppliedAnchor");
        assertThat(store.saved.anchor()).isEqualTo(ANCHOR);
    }

    @Test
    void theSameAnchorIsARestartAndChangesNothing() {
        store.applied = Optional.of(new VolumeSocialStore.AppliedAnchor(ANCHOR, WORLD_HASH));

        run(ANCHOR.toString(), ANCHOR.plus(Duration.ofDays(2)));

        assertThat(store.writes()).isEmpty();
    }

    @Test
    void theSameAnchorWithAnotherWorldChangesNothingEither() {
        store.applied = Optional.of(new VolumeSocialStore.AppliedAnchor(ANCHOR, "0".repeat(64)));

        run(ANCHOR.toString(), ANCHOR);

        assertThat(store.writes()).isEmpty();
    }

    @Test
    void anAnchorOlderThanTheAppliedOneChangesNothing() {
        store.applied = Optional.of(new VolumeSocialStore.AppliedAnchor(ANCHOR.plusSeconds(60), WORLD_HASH));

        run(ANCHOR.toString(), ANCHOR);

        assertThat(store.writes()).isEmpty();
    }

    @Test
    void aStaleAnchorNeverAppliedChangesNothing() {
        run(ANCHOR.toString(), ANCHOR.plus(Duration.ofMinutes(16)));

        assertThat(store.writes()).isEmpty();
    }

    @Test
    void anAnchorInTheFutureChangesNothing() {
        run(ANCHOR.toString(), ANCHOR.minus(Duration.ofMinutes(3)));

        assertThat(store.writes()).isEmpty();
    }

    @Test
    void aFailingWriteStopsTheServiceWithItsContext() {
        store.failOnInsert = true;

        assertThatThrownBy(() -> run(ANCHOR.toString(), ANCHOR)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("could not be applied").hasRootCauseMessage("duplicate key");
        assertThat(store.saved).isNull();
    }

    /** Records what the seeder asks for; the writes are the calls that change the database. */
    private static final class RecordingStore implements VolumeSocialStore {

        private static final Set<String> WRITES = Set.of("deleteVolumeRows", "insert", "saveAppliedAnchor");

        private final List<String> calls = new ArrayList<>();
        private String database = "social_volume";
        private Optional<AppliedAnchor> applied = Optional.empty();
        private VolumeSocialWorld inserted;
        private AppliedAnchor saved;
        private boolean failOnInsert;

        List<String> writes() {
            return calls.stream().filter(WRITES::contains).toList();
        }

        @Override
        public String currentDatabase() {
            calls.add("currentDatabase");
            return database;
        }

        @Override
        public Optional<AppliedAnchor> lockAppliedAnchor() {
            calls.add("lockAppliedAnchor");
            return applied;
        }

        @Override
        public Deletion deleteVolumeRows(VolumeSocialData data) {
            calls.add("deleteVolumeRows");
            return new Deletion(3, 1, 1);
        }

        @Override
        public int insert(VolumeSocialWorld world) {
            calls.add("insert");
            if (failOnInsert) {
                throw new IllegalArgumentException("duplicate key");
            }
            inserted = world;
            return world.size();
        }

        @Override
        public void saveAppliedAnchor(Instant anchor, String worldHash) {
            calls.add("saveAppliedAnchor");
            saved = new AppliedAnchor(anchor, worldHash);
        }
    }
}
