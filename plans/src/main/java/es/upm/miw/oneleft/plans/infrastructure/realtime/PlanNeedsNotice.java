package es.upm.miw.oneleft.plans.infrastructure.realtime;

import es.upm.miw.oneleft.plans.domain.model.PlanNeedsChanged;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/** Notice for the group of a plan: its organizer changed the cost per person or the material (HU-041). */
@Schema(description = "The organizer changed the cost per person or the material of a plan; read the plan again")
public record PlanNeedsNotice(UUID planId, @Schema(example = "Padel 2 vs 2") String title) {

    static PlanNeedsNotice of(PlanNeedsChanged event) {
        return new PlanNeedsNotice(event.planId(), event.title());
    }
}
