package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.application.EndorsementService;
import es.upm.miw.oneleft.reputation.application.KudosService;
import es.upm.miw.oneleft.reputation.application.ReputationService;
import es.upm.miw.oneleft.reputation.domain.model.CheckInFact;
import es.upm.miw.oneleft.reputation.domain.port.in.EndorsementsUseCase;
import es.upm.miw.oneleft.reputation.domain.port.in.KudosUseCase;
import es.upm.miw.oneleft.reputation.domain.port.in.RecordReputationUseCase;
import es.upm.miw.oneleft.reputation.domain.port.out.BadgeNotices;
import es.upm.miw.oneleft.reputation.domain.port.out.Badges;
import es.upm.miw.oneleft.reputation.domain.port.out.EndorsementStore;
import es.upm.miw.oneleft.reputation.domain.port.out.KudosNotices;
import es.upm.miw.oneleft.reputation.domain.port.out.KudosStore;
import es.upm.miw.oneleft.reputation.domain.port.out.Ledger;
import es.upm.miw.oneleft.reputation.domain.port.out.PerkNotices;
import es.upm.miw.oneleft.reputation.domain.port.out.Scores;
import es.upm.miw.oneleft.reputation.domain.port.out.TrackRecords;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Replays the facts of the volume with the real rules of reputation (contract, section 7): the services are built
 * with {@code new} over the real adapters, so the daily caps, streaks, badges and anti-cheating rules give what the app
 * would give, with a clock that says the moment of each fact and with notices that tell nobody (the past is not news).
 * Without a proxy, {@code @Transactional} does not apply: the caller runs it inside its own transaction.
 */
@Component
@Profile(VolumeReputationSeeder.PROFILE)
class VolumeReputationReplay {

    private static final BadgeNotices NO_BADGE_NOTICES = (userId, badge, at) -> {
    };
    private static final KudosNotices NO_KUDOS_NOTICES = (kudos, giverName) -> {
    };

    private final SeedClock clock = new SeedClock();
    private final RecordReputationUseCase reputation;
    private final KudosUseCase kudos;
    private final EndorsementsUseCase endorsements;

    VolumeReputationReplay(Ledger ledger, Scores scores, TrackRecords trackRecords, Badges badges,
                           KudosStore kudosStore, EndorsementStore endorsementStore) {
        this.reputation = new ReputationService(ledger, scores, trackRecords, badges, NO_BADGE_NOTICES,
                PerkNotices.NONE, this.clock);
        this.kudos = new KudosService(kudosStore, trackRecords, ledger, scores, NO_KUDOS_NOTICES, badges,
                NO_BADGE_NOTICES, PerkNotices.NONE, this.clock);
        this.endorsements = new EndorsementService(endorsementStore, trackRecords, ledger, scores, PerkNotices.NONE,
                this.clock);
    }

    /** Replays the facts in the order of the file, each one at the anchor plus its seconds */
    void replay(List<VolumeFact> facts, Instant anchor) {
        facts.forEach(fact -> replay(fact, anchor));
    }

    /** Records again the first check-in of each week without a bonus: only the bonus is new */
    void addStreaks(List<CheckInFact> firstCheckIns) {
        firstCheckIns.forEach(checkIn -> {
            this.clock.set(checkIn.occurredAt());
            this.reputation.record(checkIn);
        });
    }

    private void replay(VolumeFact fact, Instant anchor) {
        this.clock.set(fact.at(anchor));
        try {
            switch (fact) {
                case VolumeFact.CheckInRecord checkIn -> this.reputation.record(checkIn.fact(anchor));
                case VolumeFact.AttendanceRecord attendance -> this.reputation.record(attendance.fact(anchor));
                case VolumeFact.CancellationRecord cancellation -> this.reputation.record(cancellation.fact(anchor));
                case VolumeFact.KudosRecord given -> this.kudos.give(given.giverId(), given.giverName(),
                        given.planId(), given.receiverId(), given.kind());
                case VolumeFact.EndorsementRecord given -> this.endorsements.endorse(given.endorserId(),
                        given.receiverId(), given.activity(), given.level());
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException("%s seq %d: %s".formatted(VolumeReputationSeeder.RESOURCE, fact.seq(),
                    e.getMessage()), e);
        }
    }
}
