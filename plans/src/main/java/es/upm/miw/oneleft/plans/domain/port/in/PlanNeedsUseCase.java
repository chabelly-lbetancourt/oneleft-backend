package es.upm.miw.oneleft.plans.domain.port.in;

import es.upm.miw.oneleft.plans.domain.model.EstimatedCost;
import es.upm.miw.oneleft.plans.domain.model.Plan;

import java.util.UUID;

/**
 * The material and the cost per person of a plan (HU-041), until it starts: its organizer writes them and the group
 * says what each one brings. Information only: no money moves.
 */
public interface PlanNeedsUseCase {

    /** {@code cost} can be {@code null}: the organizer takes the cost back. */
    Plan estimateCost(UUID planId, UUID organizerId, EstimatedCost cost);

    Plan addMaterial(UUID planId, UUID organizerId, String name);

    Plan removeMaterial(UUID planId, UUID organizerId, UUID itemId);

    Plan bringMaterial(UUID planId, UUID userId, UUID itemId);

    Plan releaseMaterial(UUID planId, UUID userId, UUID itemId);
}
