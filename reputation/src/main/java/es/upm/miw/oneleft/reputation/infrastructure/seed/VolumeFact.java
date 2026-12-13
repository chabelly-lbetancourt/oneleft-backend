package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.model.AttendanceFact;
import es.upm.miw.oneleft.reputation.domain.model.CancellationFact;
import es.upm.miw.oneleft.reputation.domain.model.CheckInFact;
import es.upm.miw.oneleft.reputation.domain.model.Endorsement;
import es.upm.miw.oneleft.reputation.domain.model.Kudos;
import es.upm.miw.oneleft.reputation.domain.model.KudosKind;
import es.upm.miw.oneleft.reputation.domain.model.SkillLevel;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A fact of {@code seed-volume/reputation.jsonl} (contract, section 5.5), in the order the file gives them. Its time
 * is in seconds relative to the anchor; each one becomes the fact or the object the services of reputation take.
 */
sealed interface VolumeFact {

    /** The longest title the ledger keeps (reputation_entry.plan_title) */
    int MAX_TITLE_LENGTH = 80;

    int seq();

    long atSec();

    default Instant at(Instant anchor) {
        return anchor.plusSeconds(atSec());
    }

    private static String title(String title) {
        if (title == null || title.isBlank() || title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("a title must have 1 to " + MAX_TITLE_LENGTH + " characters");
        }
        return title;
    }

    record CheckInRecord(int seq, long atSec, UUID planId, String title, UUID userId) implements VolumeFact {

        public CheckInRecord {
            title = VolumeFact.title(title);
        }

        CheckInFact fact(Instant anchor) {
            return new CheckInFact(this.planId, this.title, this.userId, at(anchor));
        }
    }

    /** The group is the organizer and the participants: who checked in arrived, the rest did not. */
    record AttendanceRecord(int seq, long atSec, UUID planId, String title, String activity, UUID organizerId,
                            List<UUID> attendeeIds, List<UUID> absenteeIds, boolean full) implements VolumeFact {

        public AttendanceRecord {
            title = VolumeFact.title(title);
            if (activity == null || activity.isBlank() || activity.length() > Endorsement.MAX_ACTIVITY_LENGTH) {
                throw new IllegalArgumentException("not an activity: " + activity);
            }
            attendeeIds = List.copyOf(attendeeIds);
            absenteeIds = List.copyOf(absenteeIds);
            if (attendeeIds.stream().anyMatch(absenteeIds::contains)) {
                throw new IllegalArgumentException("someone both arrived and did not");
            }
            if (!attendeeIds.contains(organizerId) && !absenteeIds.contains(organizerId)) {
                throw new IllegalArgumentException("the organizer is not in the group");
            }
        }

        boolean arrived(UUID userId) {
            return this.attendeeIds.contains(userId);
        }

        AttendanceFact fact(Instant anchor) {
            return new AttendanceFact(this.planId, this.title, this.activity, this.organizerId, this.attendeeIds,
                    this.absenteeIds, this.full, at(anchor));
        }
    }

    record CancellationRecord(int seq, long atSec, UUID planId, String title, UUID organizerId, long startsAtSec,
                              boolean byOrganizer) implements VolumeFact {

        public CancellationRecord {
            title = VolumeFact.title(title);
        }

        CancellationFact fact(Instant anchor) {
            return new CancellationFact(this.planId, this.title, this.organizerId, anchor.plusSeconds(this.startsAtSec),
                    this.byOrganizer, at(anchor));
        }
    }

    record KudosRecord(int seq, long atSec, UUID giverId, String giverName, UUID planId, UUID receiverId,
                       KudosKind kind) implements VolumeFact {

        public KudosRecord {
            if (giverName == null || giverName.isBlank()) {
                throw new IllegalArgumentException("the giver has no name");
            }
        }

        Kudos kudos(Instant anchor) {
            return new Kudos(this.giverId, this.receiverId, this.planId, this.kind, at(anchor));
        }
    }

    record EndorsementRecord(int seq, long atSec, UUID endorserId, UUID receiverId, String activity,
                             SkillLevel level) implements VolumeFact {

        Endorsement endorsement(Instant anchor) {
            return new Endorsement(this.endorserId, this.receiverId, this.activity, this.level, at(anchor));
        }
    }
}
