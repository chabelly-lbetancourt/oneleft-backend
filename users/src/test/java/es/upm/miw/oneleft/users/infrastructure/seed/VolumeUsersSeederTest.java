package es.upm.miw.oneleft.users.infrastructure.seed;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.DefaultApplicationArguments;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Profile, database guard, anchor and the decision table of the contract, without Spring nor a database. */
class VolumeUsersSeederTest {

    private static final Instant A = Instant.parse("2026-12-13T11:00:00Z");
    private static final VolumeUsersFileReader READER = new VolumeUsersFileReader();
    private static final String WORLD_HASH = READER.load().worldHash();

    private final FakeStore store = new FakeStore();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(VolumeUsersSeeder.class);

    @BeforeEach
    void captureLogs() {
        this.logs.start();
        this.logger.addAppender(this.logs);
    }

    @AfterEach
    void releaseLogs() {
        this.logger.detachAppender(this.logs);
    }

    @Test
    void theSeedOnlyRunsWithItsOwnProfileAndNeverInProduction() {
        var expression = Profiles.of(VolumeUsersSeeder.PROFILE);
        assertThat(expression.matches(Set.of("seed-volume")::contains)).isTrue();
        assertThat(expression.matches(Set.of("seed-volume", "pro")::contains)).isFalse();
        assertThat(expression.matches(Set.of("seed")::contains)).isFalse();
        assertThat(expression.matches(Set.<String>of()::contains)).isFalse();
    }

    @Test
    void refusesADatabaseThatIsNotAVolumeOneEvenWithAMalformedAnchor() {
        this.store.database = "users";

        seeder("not an instant", A).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase");
        assertLog(Level.ERROR, "Volume seed refused: database 'users' is not a *_volume database; nothing was changed");
    }

    @Test
    void theSuffixMustMatchExactly() {
        this.store.database = "users_VOLUME";

        seeder(A.toString(), A).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase");
    }

    @Test
    void aMissingAnchorStopsTheServiceAgainstAVolumeDatabase() {
        assertThatThrownBy(() -> seeder(null, A).run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ONELEFT_SEED_VOLUME_ANCHOR");
        assertThatThrownBy(() -> seeder("2026-12-13 11:00", A).run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("is not an ISO-8601 instant");
        assertThat(this.store.calls).containsOnly("currentDatabase");
    }

    @Test
    void aNewAnchorDeletesTheVolumeAndGeneratesItAgain() {
        this.store.applied = Optional.of(new AppliedVolume(A.minus(Duration.ofHours(5)), "old"));

        seeder(A.toString(), A.plus(Duration.ofMinutes(3))).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase", "lockApplied", "deletePeople",
                "insertPeople", "saveApplied");
        assertThat(this.store.deleted).containsExactlyElementsOf(READER.load().persons());
        assertThat(this.store.insertedAt).isEqualTo(A);
        assertThat(this.store.applied).contains(new AppliedVolume(A, WORLD_HASH));
        assertThat(this.logs.list).singleElement().satisfies(event -> assertThat(event.getFormattedMessage())
                .startsWith("Volume seed users: anchor " + A + ", worldHash " + WORLD_HASH.substring(0, 8)
                        + ", 7 rows deleted (0 of people outside the volume), 358 inserted in "));
    }

    @Test
    void theFirstRunRegenerates() {
        seeder(A.toString(), A).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).contains("deletePeople", "insertPeople", "saveApplied");
    }

    @Test
    void aRestartWithTheSameAnchorTouchesNothing() {
        this.store.applied = Optional.of(new AppliedVolume(A, WORLD_HASH));

        seeder(A.toString(), A.plus(Duration.ofDays(2))).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase", "lockApplied");
        assertLog(Level.INFO, "Volume seed users: anchor " + A + " already applied, keeping the data");
    }

    @Test
    void warnsWhenTheAppliedAnchorHasAnotherWorld() {
        this.store.applied = Optional.of(new AppliedVolume(A, "another"));

        seeder(A.toString(), A).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase", "lockApplied");
        assertThat(this.logs.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.INFO, Level.WARN);
        assertThat(this.logs.list.getLast().getFormattedMessage()).isEqualTo("Volume seed users: anchor " + A
                + " applied with another worldHash; run volume/run-volume.sh to regenerate");
    }

    @Test
    void refusesAnAnchorOlderThanTheAppliedOne() {
        var applied = A.plusSeconds(60);
        this.store.applied = Optional.of(new AppliedVolume(applied, WORLD_HASH));

        seeder(A.toString(), A).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase", "lockApplied");
        assertLog(Level.ERROR, "Volume seed users: anchor " + A + " is older than the applied one " + applied
                + "; nothing was changed");
    }

    @Test
    void refusesAStaleAnchor() {
        seeder(A.toString(), A.plus(Duration.ofMinutes(16))).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase", "lockApplied");
        assertLog(Level.ERROR, "Volume seed users: anchor " + A + " is stale (PT16M old, more than PT15M) and was "
                + "never applied here; nothing was changed, run volume/run-volume.sh again");
    }

    @Test
    void refusesAnAnchorInTheFuture() {
        seeder(A.toString(), A.minus(Duration.ofMinutes(3))).run(new DefaultApplicationArguments());

        assertThat(this.store.calls).containsExactly("currentDatabase", "lockApplied");
        assertLog(Level.ERROR, "Volume seed users: anchor " + A + " is in the future; nothing was changed");
    }

    @Test
    void aFailedSeedStopsTheServiceWithItsContext() {
        this.store.failOnInsert = true;

        assertThatThrownBy(() -> seeder(A.toString(), A).run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("anchor " + A + " was not applied and the data of the previous run is kept");
    }

    private VolumeUsersSeeder seeder(String anchor, Instant now) {
        var properties = new VolumeSeedProperties(anchor, Duration.ofMinutes(15), Duration.ofMinutes(2));
        return new VolumeUsersSeeder(this.store, TransactionOperations.withoutTransaction(), properties,
                Clock.fixed(now, ZoneOffset.UTC), READER);
    }

    private void assertLog(Level level, String message) {
        assertThat(this.logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(level);
            assertThat(event.getFormattedMessage()).isEqualTo(message);
        });
    }

    /** Records what the seeder asks for; the SQL itself is covered by the integration test. */
    private static final class FakeStore implements VolumeUsersStore {

        private final List<String> calls = new ArrayList<>();
        private String database = "users_volume";
        private Optional<AppliedVolume> applied = Optional.empty();
        private List<UUID> deleted = List.of();
        private Instant insertedAt;
        private boolean failOnInsert;

        @Override
        public String currentDatabase() {
            this.calls.add("currentDatabase");
            return this.database;
        }

        @Override
        public Optional<AppliedVolume> lockApplied() {
            this.calls.add("lockApplied");
            return this.applied;
        }

        @Override
        public int deletePeople(List<UUID> persons) {
            this.calls.add("deletePeople");
            this.deleted = persons;
            return 7;
        }

        @Override
        public int insertPeople(List<VolumePerson> people, Instant anchor) {
            this.calls.add("insertPeople");
            if (this.failOnInsert) {
                throw new IllegalStateException("duplicate key");
            }
            this.insertedAt = anchor;
            return people.size() * 3 + people.stream().mapToInt(person -> person.profile().hobbies().size()).sum();
        }

        @Override
        public void saveApplied(AppliedVolume newApplied) {
            this.calls.add("saveApplied");
            this.applied = Optional.of(newApplied);
        }
    }
}
