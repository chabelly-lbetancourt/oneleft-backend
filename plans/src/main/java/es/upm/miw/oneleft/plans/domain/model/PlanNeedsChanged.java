package es.upm.miw.oneleft.plans.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Domain event: the organizer changed the cost per person or the material of their plan (HU-041), so whoever joined
 * does not find out at the meeting point. The group is told in real time and reads the plan again to see what changed.
 *
 * @param recipientIds the participants: everyone in the group but the organizer, who made the change
 */
public record PlanNeedsChanged(UUID planId, String title, List<UUID> recipientIds, Instant occurredAt) {

    public PlanNeedsChanged {
        recipientIds = List.copyOf(recipientIds);
    }
}
