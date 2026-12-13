package es.upm.miw.oneleft.notifications.infrastructure.seed;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The volume seeder with doubles of the database (contract, sections 1.3, 2 and 9): the profile, the guard, the anchor
 * and the whole decision table, with the exact log lines. Without Spring nor a database.
 */
class VolumeNotificationsSeederTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private static final String WORLD_HASH = committedWorldHash();

    private final JdbcOperations jdbc = mock(JdbcOperations.class);
    private final VolumeNotificationsStore store = mock(VolumeNotificationsStore.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(VolumeNotificationsSeeder.class);

    @BeforeEach
    void captureTheLog() {
        this.logs.start();
        this.logger.addAppender(this.logs);
        when(this.jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn("notifications_volume");
        when(this.store.delete(any())).thenReturn(new VolumeNotificationsStore.Deletion(12, 3, 2));
        when(this.store.insert(any(), any())).thenReturn(40);
    }

    @AfterEach
    void releaseTheLog() {
        this.logger.detachAppender(this.logs);
    }

    private static String committedWorldHash() {
        try {
            return VolumeNotificationsFile.read(new ClassPathResource(VolumeNotificationsSeeder.RESOURCE)
                    .getContentAsByteArray()).worldHash();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void run(String anchor, Instant now) {
        var properties = new VolumeSeedProperties(anchor, null, null);
        new VolumeNotificationsSeeder(this.jdbc, this.store, TransactionOperations.withoutTransaction(), properties,
                Clock.fixed(now, ZoneOffset.UTC)).run(null);
    }

    private void applied(Instant anchor, String worldHash) {
        when(this.store.lockState()).thenReturn(Optional.of(new VolumeNotificationsStore.AppliedSeed(anchor,
                worldHash)));
    }

    private void assertLogged(Level level, String message) {
        assertThat(this.logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(level);
            assertThat(event.getFormattedMessage()).isEqualTo(message);
        });
    }

    private void assertNothingWritten() {
        verify(this.store, never()).delete(any());
        verify(this.store, never()).insert(any(), any());
        verify(this.store, never()).saveState(any(), any());
    }

    @Test
    void profileIsItsOwnAndNeverWithProduction() {
        var profile = Profiles.of(VolumeNotificationsSeeder.PROFILE);

        assertThat(profile.matches(Set.of("seed-volume")::contains)).isTrue();
        assertThat(profile.matches(Set.of("seed-volume", "pro")::contains)).isFalse();
        assertThat(profile.matches(Set.of("seed")::contains)).isFalse();
        assertThat(profile.matches(Set.<String>of()::contains)).isFalse();
    }

    @Test
    void theGuardRefusesADatabaseThatIsNotAVolumeOne() {
        when(this.jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn("notifications");

        run("not an instant", ANCHOR);

        verifyNoInteractions(this.store);
        assertLogged(Level.ERROR, "Volume seed refused: database 'notifications' is not a *_volume database; "
                + "nothing was changed");
    }

    @Test
    void theGuardIsCaseSensitiveAndExact() {
        when(this.jdbc.queryForObject("SELECT current_database()", String.class))
                .thenReturn("notifications_VOLUME", "notifications_volume_old", null);

        run(ANCHOR.toString(), ANCHOR);
        run(ANCHOR.toString(), ANCHOR);
        run(ANCHOR.toString(), ANCHOR);

        verifyNoInteractions(this.store);
    }

    @Test
    void aMissingOrMalformedAnchorStopsTheService() {
        assertThatIllegalStateException().isThrownBy(() -> run(null, ANCHOR))
                .withMessageContaining("oneleft.seed.volume.anchor");
        assertThatIllegalStateException().isThrownBy(() -> run(" ", ANCHOR))
                .withMessageContaining("is required");
        assertThatIllegalStateException().isThrownBy(() -> run("2026-12-13 11:00", ANCHOR))
                .withMessageContaining("anchor '2026-12-13 11:00' is not an ISO-8601 instant");
        verifyNoInteractions(this.store);
    }

    @Test
    void aNewAnchorRegeneratesInOrderAndLogsIt() {
        when(this.store.lockState()).thenReturn(Optional.empty());

        run(ANCHOR.toString(), ANCHOR.plusSeconds(30));

        var order = inOrder(this.store);
        order.verify(this.store).lockState();
        order.verify(this.store).delete(any());
        order.verify(this.store).insert(any(), eq(ANCHOR));
        order.verify(this.store).saveState(ANCHOR, WORLD_HASH);
        assertLogged(Level.INFO, "Volume seed notifications: 3 rows of 2 people outside the volume were removed "
                + "with the volume plans");
        assertLogged(Level.INFO, "Volume seed notifications: anchor %s, worldHash %s, 12 rows deleted (3 of people "
                .formatted(ANCHOR, WORLD_HASH.substring(0, 8)) + "outside the volume), 40 inserted in 0 ms");
    }

    @Test
    void aLaterAnchorThanTheAppliedOneRegenerates() {
        applied(ANCHOR.minus(Duration.ofHours(5)), WORLD_HASH);

        run(ANCHOR.toString(), ANCHOR.minusSeconds(60));

        verify(this.store).saveState(ANCHOR, WORLD_HASH);
    }

    @Test
    void theSameAnchorKeepsTheData() {
        applied(ANCHOR, WORLD_HASH);

        run(ANCHOR.toString(), ANCHOR.plus(Duration.ofDays(2)));

        assertNothingWritten();
        assertLogged(Level.INFO, "Volume seed notifications: anchor %s already applied, keeping the data"
                .formatted(ANCHOR));
        assertThat(this.logs.list).noneMatch(event -> event.getLevel() == Level.WARN);
    }

    @Test
    void theSameAnchorWithAnotherWorldWarns() {
        applied(ANCHOR, "0".repeat(64));

        run(ANCHOR.toString(), ANCHOR);

        assertNothingWritten();
        assertLogged(Level.WARN, "Volume seed notifications: anchor %s applied with another worldHash; run "
                .formatted(ANCHOR) + "volume/run-volume.sh to regenerate");
    }

    @Test
    void anAnchorOlderThanTheAppliedOneChangesNothing() {
        var later = ANCHOR.plusSeconds(60);
        applied(later, WORLD_HASH);

        run(ANCHOR.toString(), ANCHOR);

        assertNothingWritten();
        assertLogged(Level.ERROR, "Volume seed notifications: anchor %s is older than the applied one %s; nothing "
                .formatted(ANCHOR, later) + "was changed");
    }

    @Test
    void aStaleAnchorNeverAppliedChangesNothing() {
        when(this.store.lockState()).thenReturn(Optional.empty());

        run(ANCHOR.toString(), ANCHOR.plus(Duration.ofMinutes(16)));

        assertNothingWritten();
        assertThat(this.logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).startsWith("Volume seed notifications: anchor %s is stale ("
                    .formatted(ANCHOR)).endsWith(") and was never applied here; nothing was changed, run "
                    + "volume/run-volume.sh again");
        });
    }

    @Test
    void anAnchorInTheFutureChangesNothing() {
        when(this.store.lockState()).thenReturn(Optional.empty());

        run(ANCHOR.toString(), ANCHOR.minus(Duration.ofMinutes(3)));

        assertNothingWritten();
        assertLogged(Level.ERROR, "Volume seed notifications: anchor %s is in the future; nothing was changed"
                .formatted(ANCHOR));
    }

    @Test
    void aFailureWhileWritingStopsTheServiceWithItsContext() {
        when(this.store.lockState()).thenReturn(Optional.empty());
        when(this.store.insert(any(), any())).thenThrow(new IllegalArgumentException("broken row"));

        assertThatIllegalStateException().isThrownBy(() -> run(ANCHOR.toString(), ANCHOR))
                .withMessage("Volume seed notifications: anchor %s could not be applied; the data of the previous "
                        .formatted(ANCHOR) + "run is kept")
                .withCauseInstanceOf(IllegalArgumentException.class);
        verify(this.store, never()).saveState(any(), any());
    }
}
