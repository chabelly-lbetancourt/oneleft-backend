package es.upm.miw.oneleft.plans.application;

import es.upm.miw.oneleft.plans.domain.model.EstimatedCost;
import es.upm.miw.oneleft.plans.domain.model.Plan;
import es.upm.miw.oneleft.plans.domain.port.in.PlanNeedsUseCase;
import es.upm.miw.oneleft.plans.domain.port.out.PlanEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * The material and the cost per person of a plan (HU-041), saved with optimistic locking like the rest of the changes
 * of a plan: two people who say at once that they bring the same thing do not both get it. When the organizer
 * changes them, the participants are told once the change is saved, so nobody finds out at the meeting point.
 */
@Service
public class PlanNeedsService implements PlanNeedsUseCase {

    private final OptimisticPlanUpdates updates;
    private final PlanEventPublisher events;
    private final Clock clock;

    public PlanNeedsService(OptimisticPlanUpdates updates, PlanEventPublisher events, Clock clock) {
        this.updates = updates;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public Plan estimateCost(UUID planId, UUID organizerId, EstimatedCost cost) {
        return changeAndTell(planId, plan -> plan.estimateCost(organizerId, cost, clock));
    }

    @Override
    public Plan addMaterial(UUID planId, UUID organizerId, String name) {
        return changeAndTell(planId, plan -> plan.addMaterial(organizerId, name, clock));
    }

    @Override
    public Plan removeMaterial(UUID planId, UUID organizerId, UUID itemId) {
        return changeAndTell(planId, plan -> plan.removeMaterial(organizerId, itemId, clock));
    }

    @Override
    public Plan bringMaterial(UUID planId, UUID userId, UUID itemId) {
        return updates.update(planId, plan -> plan.bringMaterial(userId, itemId, clock));
    }

    @Override
    public Plan releaseMaterial(UUID planId, UUID userId, UUID itemId) {
        return updates.update(planId, plan -> plan.releaseMaterial(userId, itemId, clock));
    }

    /** A change of the organizer: the group is told only if something really changed. */
    private Plan changeAndTell(UUID planId, UnaryOperator<Plan> change) {
        var result = updates.update(planId, plan -> {
            var changed = change.apply(plan);
            return new NeedsChange(changed, !changed.needs().equals(plan.needs()));
        }, NeedsChange::plan);
        if (result.changed()) {
            events.publish(result.plan().needsChanged(clock));
        }
        return result.plan();
    }

    private record NeedsChange(Plan plan, boolean changed) {
    }
}
