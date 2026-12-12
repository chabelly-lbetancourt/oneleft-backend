package es.upm.miw.oneleft.plans.application;

import es.upm.miw.oneleft.plans.domain.model.EstimatedCost;
import es.upm.miw.oneleft.plans.domain.model.Plan;
import es.upm.miw.oneleft.plans.domain.port.in.PlanNeedsUseCase;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

/**
 * The material and the cost per person of a plan (HU-041), saved with optimistic locking like the rest of the changes
 * of a plan: two people who say at once that they bring the same thing do not both get it.
 */
@Service
public class PlanNeedsService implements PlanNeedsUseCase {

    private final OptimisticPlanUpdates updates;
    private final Clock clock;

    public PlanNeedsService(OptimisticPlanUpdates updates, Clock clock) {
        this.updates = updates;
        this.clock = clock;
    }

    @Override
    public Plan estimateCost(UUID planId, UUID organizerId, EstimatedCost cost) {
        return updates.update(planId, plan -> plan.estimateCost(organizerId, cost, clock));
    }

    @Override
    public Plan addMaterial(UUID planId, UUID organizerId, String name) {
        return updates.update(planId, plan -> plan.addMaterial(organizerId, name, clock));
    }

    @Override
    public Plan removeMaterial(UUID planId, UUID organizerId, UUID itemId) {
        return updates.update(planId, plan -> plan.removeMaterial(organizerId, itemId, clock));
    }

    @Override
    public Plan bringMaterial(UUID planId, UUID userId, UUID itemId) {
        return updates.update(planId, plan -> plan.bringMaterial(userId, itemId, clock));
    }

    @Override
    public Plan releaseMaterial(UUID planId, UUID userId, UUID itemId) {
        return updates.update(planId, plan -> plan.releaseMaterial(userId, itemId, clock));
    }
}
