package es.upm.miw.oneleft.notifications.infrastructure.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The {@code plan.joined} event as the plans service sends it; only the fields the notices need are read. */
@JsonIgnoreProperties(ignoreUnknown = true)
record PlanJoinedMessage(UUID planId, UUID organizerId, String title, Instant startsAt, UUID participantId,
                         String participantName, int freeSpots, boolean full, Instant occurredAt) {

    /** The organizer is told who joined (frontend#55); never about themselves. */
    List<ParticipationNotice> toNotices() {
        if (organizerId == null || startsAt == null || organizerId.equals(participantId)) {
            return List.of();
        }
        return List.of(new ParticipationNotice(ParticipationNotice.Kind.JOINED, organizerId, planId, title, startsAt,
                participantName, null, freeSpots));
    }
}
