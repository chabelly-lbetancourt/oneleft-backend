package es.upm.miw.oneleft.notifications.infrastructure.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice.Kind;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The {@code plan.left} event as the plans service sends it (HU-023): who left and, if somebody was waiting, who took
 * the spot ({@code promotedId}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record PlanLeftMessage(UUID planId, UUID organizerId, String title, Instant startsAt, UUID participantId,
                       String participantName, UUID promotedId, String promotedName, int freeSpots) {

    /** The organizer is told who left and who came in; whoever came in, that the spot is theirs (frontend#55). */
    List<ParticipationNotice> toNotices() {
        if (startsAt == null) {
            return List.of();
        }
        var notices = new ArrayList<ParticipationNotice>();
        if (organizerId != null && !organizerId.equals(participantId)) {
            notices.add(new ParticipationNotice(Kind.LEFT, organizerId, planId, title, startsAt, participantName,
                    promotedName, freeSpots));
        }
        if (promotedId != null) {
            notices.add(new ParticipationNotice(Kind.SPOT_FREED, promotedId, planId, title, startsAt, null, null,
                    freeSpots));
        }
        return notices;
    }
}
