package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.InMemoryReputation;
import es.upm.miw.oneleft.reputation.domain.model.AttendanceFact;
import es.upm.miw.oneleft.reputation.domain.model.CancellationFact;
import es.upm.miw.oneleft.reputation.domain.model.CheckInFact;
import es.upm.miw.oneleft.reputation.domain.model.KudosKind;
import es.upm.miw.oneleft.reputation.domain.model.LedgerEntry;
import es.upm.miw.oneleft.reputation.domain.model.Level;
import es.upm.miw.oneleft.reputation.domain.model.Reason;
import es.upm.miw.oneleft.reputation.domain.model.SkillLevel;
import es.upm.miw.oneleft.reputation.infrastructure.seed.MissingStreaks.LedgerLine;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The committed reputation file against the rules of reputation (contract, sections 5.5 and 9): its order, what each
 * kudos and endorsement needs before it, how each record becomes the fact of the domain, and its replay with the real
 * services over the ports in memory.
 */
class VolumeReputationRecordsTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private static final ReputationVolume VOLUME = VolumeReputationFile.read(VolumeTestFile.committed());

    private static <T extends VolumeFact> List<T> factsOf(Class<T> type) {
        return VOLUME.facts().stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static InMemoryReputation replayed() {
        var memory = new InMemoryReputation();
        new VolumeReputationReplay(memory, memory, memory, memory, memory, memory).replay(VOLUME.facts(), ANCHOR);
        return memory;
    }

    @Test
    void theFactsGoInOrderOfTimeAndSequenceUpToTheAnchor() {
        assertThat(VOLUME.facts()).isSortedAccordingTo(Comparator.comparingLong(VolumeFact::atSec)
                .thenComparingInt(VolumeFact::seq));
        assertThat(VOLUME.facts()).allMatch(fact -> fact.atSec() <= 0);
        assertThat(VOLUME.facts().getLast().seq()).isEqualTo(VOLUME.facts().size());
    }

    @Test
    void eachKudosAndEndorsementHasAnEarlierAttendanceWhereBothArrived() {
        var closed = new HashMap<UUID, VolumeFact.AttendanceRecord>();
        for (var fact : VOLUME.facts()) {
            switch (fact) {
                case VolumeFact.AttendanceRecord attendance -> closed.put(attendance.planId(), attendance);
                case VolumeFact.KudosRecord kudos -> assertThat(closed.get(kudos.planId()))
                        .as("seq %d", kudos.seq()).isNotNull()
                        .matches(attendance -> attendance.arrived(kudos.giverId())
                                && attendance.arrived(kudos.receiverId()));
                case VolumeFact.EndorsementRecord endorsement -> assertThat(closed.values())
                        .as("seq %d", endorsement.seq())
                        .anyMatch(attendance -> attendance.activity().equals(endorsement.activity())
                                && attendance.arrived(endorsement.endorserId())
                                && attendance.arrived(endorsement.receiverId()));
                default -> {
                    // check-ins and cancellations need nothing before them
                }
            }
        }
    }

    @Test
    void eachRecordBecomesItsFactAtTheAnchorPlusItsSeconds() {
        var plan = UUID.randomUUID();
        var ana = UUID.randomUUID();
        var lucia = UUID.randomUUID();
        var attendance = new VolumeFact.AttendanceRecord(2, -60, plan, "Pádel", "PADEL", ana, List.of(ana),
                List.of(lucia), false);

        assertThat(new VolumeFact.CheckInRecord(1, -120, plan, "Pádel", lucia).fact(ANCHOR))
                .isEqualTo(new CheckInFact(plan, "Pádel", lucia, ANCHOR.minusSeconds(120)));
        assertThat(attendance.fact(ANCHOR)).isEqualTo(new AttendanceFact(plan, "Pádel", "PADEL", ana, List.of(ana),
                List.of(lucia), false, ANCHOR.minusSeconds(60)));
        assertThat(new VolumeFact.CancellationRecord(3, -30, plan, "Pádel", ana, 1200, true).fact(ANCHOR))
                .isEqualTo(new CancellationFact(plan, "Pádel", ana, ANCHOR.plusSeconds(1200), true,
                        ANCHOR.minusSeconds(30)));
        assertThat(new VolumeFact.KudosRecord(4, -20, ana, "Ana", plan, lucia, KudosKind.PUNCTUAL).kudos(ANCHOR)
                .givenAt()).isEqualTo(ANCHOR.minusSeconds(20));
        assertThat(new VolumeFact.EndorsementRecord(5, -10, ana, lucia, "PADEL", SkillLevel.BEGINNER)
                .endorsement(ANCHOR).givenAt()).isEqualTo(ANCHOR.minusSeconds(10));
    }

    @Test
    void anAttendanceWithoutItsOrganizerOrWithSomeoneTwiceIsRejected() {
        var plan = UUID.randomUUID();
        var ana = UUID.randomUUID();
        var lucia = UUID.randomUUID();
        var nobody = List.<UUID>of();

        assertThatThrownBy(() -> new VolumeFact.AttendanceRecord(1, -1, plan, "Pádel", "PADEL", ana, List.of(lucia),
                nobody, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VolumeFact.AttendanceRecord(1, -1, plan, "Pádel", "PADEL", ana, List.of(ana),
                List.of(ana), false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VolumeFact.AttendanceRecord(1, -1, plan, "Pádel", " ", ana, List.of(ana),
                nobody, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theReplayWithTheRealRulesGivesEveryKindOfReputation() {
        var memory = replayed();

        assertThat(memory.kudos).hasSize(factsOf(VolumeFact.KudosRecord.class).size());
        assertThat(memory.endorsements).hasSize(VOLUME.endorsements().size());
        assertThat(memory.lines).hasSize(factsOf(VolumeFact.AttendanceRecord.class).stream()
                .mapToInt(attendance -> attendance.attendeeIds().size() + attendance.absenteeIds().size()).sum());
        assertThat(memory.entries).extracting(LedgerEntry::reason).as("reports are out of the volume")
                .contains(Reason.ATTENDED, Reason.ORGANIZED_HELD, Reason.NO_SHOW, Reason.LATE_CANCELLATION,
                        Reason.KUDOS, Reason.ENDORSEMENT, Reason.WEEKLY_STREAK)
                .doesNotContain(Reason.CONFIRMED_REPORT);
        assertThat(memory.entries).anyMatch(entry -> entry.limitedBy() != null);
        assertThat(memory.badges).isNotEmpty();
        assertThat(memory.scores.keySet()).isSubsetOf(VOLUME.persons());
        assertThat(memory.scores.values().stream().map(Level::of).distinct()).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void afterTheReplayNoWeekWithACheckInLacksItsStreak() {
        var memory = replayed();
        var lines = memory.entries.stream().map(entry -> new LedgerLine(entry.userId(), entry.reason(),
                entry.sourceId(), entry.planTitle(), entry.occurredAt())).toList();

        assertThat(MissingStreaks.of(lines)).isEmpty();
    }

    @Test
    void theReplayIsTheSameEveryTime() {
        assertThat(replayed().entries).containsExactlyElementsOf(replayed().entries);
    }

    @Test
    void theStreaksThatLackAreAddedOnlyAsBonuses() {
        var memory = new InMemoryReputation();
        var replay = new VolumeReputationReplay(memory, memory, memory, memory, memory, memory);
        var outsider = UUID.randomUUID();
        var handMade = new CheckInFact(UUID.randomUUID(), "Paseo", outsider, ANCHOR.minusSeconds(3600));
        memory.entries.add(LedgerEntry.of(outsider, Reason.ATTENDED, handMade.planId(), "Paseo",
                handMade.occurredAt()));

        replay.addStreaks(List.of(handMade));

        assertThat(memory.entries).extracting(LedgerEntry::reason)
                .containsExactly(Reason.ATTENDED, Reason.WEEKLY_STREAK);
        assertThat(memory.entries.getLast().sourceId())
                .isEqualTo(MissingStreaks.streakSourceOf(outsider, handMade.occurredAt()));
    }

    @Test
    void aFactTheRulesRejectStopsTheReplayNamingItsSequence() {
        var memory = new InMemoryReputation();
        var replay = new VolumeReputationReplay(memory, memory, memory, memory, memory, memory);
        var kudos = new VolumeFact.KudosRecord(7, -10, UUID.randomUUID(), "Ana", UUID.randomUUID(), UUID.randomUUID(),
                KudosKind.PUNCTUAL);
        var facts = List.<VolumeFact>of(kudos);

        assertThatThrownBy(() -> replay.replay(facts, ANCHOR))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("seq 7");
    }
}
