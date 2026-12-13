package es.upm.miw.oneleft.notifications.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Something changed in the people of a plan of the recipient (frontend#55): someone joined or left one of their plans,
 * or a spot was freed and it is now theirs because they were first on the waiting list.
 *
 * @param personName   who joined or left (the organizer's notices)
 * @param promotedName who came in from the waiting list when someone left; {@code null} if nobody was waiting
 * @param freeSpots    spots still free after the change
 */
public record ParticipationNotice(Kind kind, UUID recipientId, UUID planId, String title, Instant startsAt,
                                  String personName, String promotedName, int freeSpots) {

    public enum Kind { JOINED, LEFT, SPOT_FREED }

    public ParticipationNotice {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(recipientId, "recipientId");
        Objects.requireNonNull(planId, "planId");
        Objects.requireNonNull(startsAt, "startsAt");
        title = title == null ? "" : title;
    }
}
