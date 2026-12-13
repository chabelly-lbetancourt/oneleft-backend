package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.port.in.RebuildScoresUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * The volume seeder of reputation without a database (contract, sections 1.3, 2, 3.2 and 9): its profile, the guard,
 * the anchor, the decision table and the rebuild of the scores after the commit, only on the virtual host of the
 * volume.
 */
@ExtendWith(OutputCaptureExtension.class)
class VolumeReputationSeederTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private static final String WORLD_HASH = VolumeReputationFile.read(VolumeTestFile.committed()).worldHash();

    private final VolumeReputationStore store = mock(VolumeReputationStore.class);
    private final VolumeReputationReplay replay = mock(VolumeReputationReplay.class);
    private final RebuildScoresUseCase scores = mock(RebuildScoresUseCase.class);
    private final UUID outsider = UUID.randomUUID();

    private VolumeReputationSeeder seeder(VolumeReputationStore store, String anchor, String virtualHost,
                                          Instant now) {
        return new VolumeReputationSeeder(store, this.replay, TransactionOperations.withoutTransaction(),
                new VolumeSeedProperties(anchor, null, null), this.scores, virtualHost,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private VolumeReputationSeeder volumeSeeder(Instant applied, Instant now) {
        when(this.store.databaseName()).thenReturn("reputation_volume");
        when(this.store.lockState()).thenReturn(Optional.ofNullable(applied)
                .map(anchor -> new VolumeReputationStore.AppliedSeed(anchor, WORLD_HASH)));
        when(this.store.delete(any())).thenReturn(new VolumeReputationStore.Deletion(12, 3, 1, Set.of(this.outsider)));
        when(this.store.rows()).thenReturn(100L, 3100L);
        when(this.store.checkInsAndStreaksOf(anyCollection())).thenReturn(List.of());
        return seeder(this.store, ANCHOR.toString(), "volume", now);
    }

    private void verifyNothingChanged() {
        verify(this.store, never()).delete(any());
        verify(this.store, never()).saveState(any(), any());
        verifyNoInteractions(this.replay, this.scores);
    }

    @Test
    void theProfileIsItsOwnAndNeverWithProduction() {
        var profile = Profiles.of(VolumeReputationSeeder.PROFILE);

        assertThat(profile.matches(Set.of("seed-volume")::contains)).isTrue();
        assertThat(profile.matches(Set.of("seed-volume", "pro")::contains)).isFalse();
        assertThat(profile.matches(Set.of("seed")::contains)).isFalse();
        assertThat(profile.matches(Set.<String>of()::contains)).isFalse();
    }

    @Test
    void aDatabaseThatIsNotAVolumeOneIsNeverTouched(CapturedOutput output) {
        var jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject("SELECT current_database()", String.class)).thenReturn("reputation");

        seeder(new VolumeReputationStore(jdbc), "not an instant", "volume", ANCHOR).run(null);

        verify(jdbc).queryForObject("SELECT current_database()", String.class);
        verifyNoMoreInteractions(jdbc);
        verifyNoInteractions(this.replay, this.scores);
        assertThat(output).contains("ERROR").contains("Volume seed refused: database 'reputation' is not a "
                + "*_volume database; nothing was changed");
    }

    @Test
    void theGuardComparesTheEndOfTheNameExactly() {
        when(this.store.databaseName()).thenReturn("reputation_VOLUME");

        seeder(this.store, ANCHOR.toString(), "volume", ANCHOR).run(null);

        verify(this.store, never()).lockState();
        verifyNothingChanged();
    }

    @Test
    void aMissingOrMalformedAnchorOnAVolumeDatabaseStopsTheService() {
        when(this.store.databaseName()).thenReturn("reputation_volume");
        var withoutAnchor = seeder(this.store, " ", "volume", ANCHOR);
        var malformed = seeder(this.store, "2026-12-13 11:00", "volume", ANCHOR);

        assertThatThrownBy(() -> withoutAnchor.run(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("oneleft.seed.volume.anchor");
        assertThatThrownBy(() -> malformed.run(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("is not an ISO-8601 instant");
        verify(this.store, never()).lockState();
    }

    @Test
    void theSameAnchorKeepsTheData(CapturedOutput output) {
        volumeSeeder(ANCHOR, ANCHOR.plus(Duration.ofDays(2))).run(null);

        verifyNothingChanged();
        assertThat(output).contains("INFO").contains("Volume seed reputation: anchor 2026-12-13T11:00:00Z already "
                + "applied, keeping the data").doesNotContain("applied with another worldHash");
    }

    @Test
    void theSameAnchorOfAnotherWorldWarns(CapturedOutput output) {
        var seeder = volumeSeeder(ANCHOR, ANCHOR);
        when(this.store.lockState()).thenReturn(Optional.of(new VolumeReputationStore.AppliedSeed(ANCHOR, "b")));

        seeder.run(null);

        verifyNothingChanged();
        assertThat(output).contains("WARN").contains("Volume seed reputation: anchor 2026-12-13T11:00:00Z applied "
                + "with another worldHash; run volume/run-volume.sh to regenerate");
    }

    @Test
    void anAnchorOlderThanTheAppliedOneChangesNothing(CapturedOutput output) {
        volumeSeeder(ANCHOR.plusSeconds(60), ANCHOR).run(null);

        verifyNothingChanged();
        assertThat(output).contains("ERROR").contains("Volume seed reputation: anchor 2026-12-13T11:00:00Z is older "
                + "than the applied one 2026-12-13T11:01:00Z; nothing was changed");
    }

    @Test
    void aStaleAnchorThatWasNeverAppliedChangesNothing(CapturedOutput output) {
        volumeSeeder(null, ANCHOR.plus(Duration.ofMinutes(16))).run(null);

        verifyNothingChanged();
        assertThat(output).contains("ERROR").contains("Volume seed reputation: anchor 2026-12-13T11:00:00Z is stale")
                .contains("and was never applied here; nothing was changed, run volume/run-volume.sh again");
    }

    @Test
    void anAnchorInTheFutureChangesNothing(CapturedOutput output) {
        volumeSeeder(null, ANCHOR.minus(Duration.ofMinutes(3))).run(null);

        verifyNothingChanged();
        assertThat(output).contains("ERROR").contains("Volume seed reputation: anchor 2026-12-13T11:00:00Z is in the "
                + "future; nothing was changed");
    }

    @Test
    void aNewAnchorRegeneratesAndRebuildsTheScoresAfterwards(CapturedOutput output) {
        when(this.scores.rebuildScores()).thenReturn(55);

        volumeSeeder(ANCHOR.minus(Duration.ofDays(1)), ANCHOR.plusSeconds(30)).run(null);

        verify(this.store).delete(argThat(volume -> volume.facts().size() > 2000));
        verify(this.replay).replay(anyList(), eq(ANCHOR));
        verify(this.store).checkInsAndStreaksOf(argThat(people -> people.size() == 51
                && people.contains(this.outsider)));
        verify(this.replay).addStreaks(List.of());
        verify(this.store).saveState(ANCHOR, WORLD_HASH);
        verify(this.scores).rebuildScores();
        assertThat(output).contains("Volume seed reputation: 3 rows of 1 people outside the volume were removed with "
                + "the volume plans").contains("Volume seed reputation: anchor 2026-12-13T11:00:00Z, worldHash "
                + WORLD_HASH.substring(0, 8) + ", 12 rows deleted (3 of people outside the volume), 3000 inserted in")
                .contains("scores of 55 people rebuilt");
    }

    @Test
    void theFirstRunRegenerates() {
        volumeSeeder(null, ANCHOR).run(null);

        verify(this.store).saveState(ANCHOR, WORLD_HASH);
        verify(this.scores).rebuildScores();
    }

    @Test
    void onAnotherVirtualHostTheScoresAreNeitherRebuiltNorAnnounced(CapturedOutput output) {
        volumeSeeder(null, ANCHOR);
        var seeder = seeder(this.store, ANCHOR.toString(), "/", ANCHOR);

        seeder.run(null);

        verify(this.store).saveState(ANCHOR, WORLD_HASH);
        verifyNoInteractions(this.scores);
        assertThat(output).contains("ERROR").contains("Volume seed reputation: virtual host '/' is not 'volume'; "
                + "scores were not rebuilt nor announced");
    }

    @Test
    void aFailedRebuildLeavesTheSeedApplied(CapturedOutput output) {
        when(this.scores.rebuildScores()).thenThrow(new IllegalStateException("broker down"));

        volumeSeeder(null, ANCHOR).run(null);

        verify(this.store).saveState(ANCHOR, WORLD_HASH);
        assertThat(output).contains("ERROR").contains("scores could not be rebuilt nor announced; the seed is applied");
    }

    @Test
    void aFailedReplayKeepsThePreviousRunAndStopsTheService() {
        var seeder = volumeSeeder(null, ANCHOR);
        doThrow(new IllegalStateException("seq 9: kudos closed")).when(this.replay).replay(anyList(), any());

        assertThatThrownBy(() -> seeder.run(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("could not be applied; the data of the previous run is kept")
                .hasRootCauseMessage("seq 9: kudos closed");
        verify(this.store, never()).saveState(any(), any());
        verifyNoInteractions(this.scores);
    }
}
