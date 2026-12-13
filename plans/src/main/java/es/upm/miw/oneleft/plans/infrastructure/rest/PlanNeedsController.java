package es.upm.miw.oneleft.plans.infrastructure.rest;

import es.upm.miw.oneleft.plans.domain.port.in.PlanNeedsUseCase;
import es.upm.miw.oneleft.plans.infrastructure.rest.PlanDtos.CostDto;
import es.upm.miw.oneleft.plans.infrastructure.rest.PlanDtos.MaterialRequest;
import es.upm.miw.oneleft.plans.infrastructure.rest.PlanDtos.PlanResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The material and the cost per person of a plan (HU-041). Every answer is the plan as the caller sees it, with its
 * `material` and its `costPerPerson`. The bodies are checked in the domain, so each mistake has its own code. When the
 * organizer changes the cost or the material, the participants get `plan-needs` in their real-time stream.
 */
@RestController
@RequestMapping(PlanController.PLANS)
@Tag(name = "Plans", description = "Plans for the next few hours with free spots")
public class PlanNeedsController {

    public static final String COST = PlanController.PLAN + "/cost";
    public static final String MATERIAL = PlanController.PLAN + "/material";
    public static final String MATERIAL_ITEM = MATERIAL + "/{itemId}";
    public static final String BRINGER = MATERIAL_ITEM + "/bringer";

    private static final String NOT_ORGANIZER = "plan.notOrganizer: only the organizer writes the needs of the plan";
    private static final String NOT_FOUND = "plan.notFound: the plan does not exist";
    private static final String STARTED = "plan.started: the plan has started, finished or been cancelled; or "
            + "plan.busy";
    private static final String TOLD = " The participants get `plan-needs` in their real-time stream.";

    private final PlanNeedsUseCase needs;

    public PlanNeedsController(PlanNeedsUseCase needs) {
        this.needs = needs;
    }

    @PutMapping(COST)
    @Operation(summary = "Say what my plan costs each person (HU-041)",
            description = "Only the organizer, until the plan starts. An estimate in cents with its currency, for "
                    + "information: OneLeft moves no money. It replaces the previous one." + TOLD)
    @ApiResponse(responseCode = "200", description = "The plan with its cost per person")
    @ApiResponse(responseCode = "400", description = "plan.cost.amount (missing, negative or over 100000 cents) or "
            + "plan.cost.currency (anything but EUR)", content = @Content)
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ORGANIZER, content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "409", description = STARTED, content = @Content)
    public PlanResponse estimateCost(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                     @PathVariable UUID planId, @RequestBody CostDto cost) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(needs.estimateCost(planId, userId, cost.toDomain()), userId);
    }

    @DeleteMapping(COST)
    @Operation(summary = "Take back the cost per person of my plan (HU-041)",
            description = "Only the organizer, until the plan starts. Taking back a cost that was not there changes "
                    + "nothing and tells nobody." + TOLD)
    @ApiResponse(responseCode = "200", description = "The plan, with `costPerPerson` null")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ORGANIZER, content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "409", description = STARTED, content = @Content)
    public PlanResponse clearCost(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                  @PathVariable UUID planId) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(needs.estimateCost(planId, userId, null), userId);
    }

    @PostMapping(MATERIAL)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add something my plan needs (HU-041)",
            description = "Only the organizer, until the plan starts. It goes last in `material`, and nobody brings "
                    + "it yet. At most 20 things per plan, each one once (ignoring case): a retry of the same request "
                    + "gets plan.material.repeated instead of listing it twice." + TOLD)
    @ApiResponse(responseCode = "201", description = "The plan with the new material, last in the list")
    @ApiResponse(responseCode = "400", description = "plan.material.name (empty or over 60 characters) or "
            + "plan.material.limit (the plan already lists 20 things)", content = @Content)
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ORGANIZER, content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.material.repeated: the plan already lists it; or " + STARTED,
            content = @Content)
    public PlanResponse addMaterial(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                    @PathVariable UUID planId, @RequestBody MaterialRequest material) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(needs.addMaterial(planId, userId, material.name()), userId);
    }

    @DeleteMapping(MATERIAL_ITEM)
    @Operation(summary = "Take something off the material of my plan (HU-041)",
            description = "Only the organizer, until the plan starts, whoever was bringing it." + TOLD)
    @ApiResponse(responseCode = "200", description = "The plan without that material")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ORGANIZER, content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND + "; or plan.material.notFound", content = @Content)
    @ApiResponse(responseCode = "409", description = STARTED, content = @Content)
    public PlanResponse removeMaterial(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                       @PathVariable UUID planId, @PathVariable UUID itemId) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(needs.removeMaterial(planId, userId, itemId), userId);
    }

    @PutMapping(BRINGER)
    @Operation(summary = "I bring it (HU-041)",
            description = "Only the organizer and the participants, until the plan starts. Saying it twice changes "
                    + "nothing. Whoever leaves the plan stops bringing what they had said.")
    @ApiResponse(responseCode = "200", description = "The plan, with me in `broughtBy` of that material")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND + "; or plan.material.notFound", content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.notParticipant; plan.material.taken: someone else "
            + "already brings it; or " + STARTED, content = @Content)
    public PlanResponse bring(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId,
                              @PathVariable UUID itemId) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(needs.bringMaterial(planId, userId, itemId), userId);
    }

    @DeleteMapping(BRINGER)
    @Operation(summary = "I no longer bring it (HU-041)",
            description = "Only the organizer and the participants, until the plan starts. It only takes back what "
                    + "I said I bring: what someone else brings stays as it was.")
    @ApiResponse(responseCode = "200", description = "The plan, with that material missing again if it was mine")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND + "; or plan.material.notFound", content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.notParticipant; or " + STARTED, content = @Content)
    public PlanResponse release(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                @PathVariable UUID planId, @PathVariable UUID itemId) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(needs.releaseMaterial(planId, userId, itemId), userId);
    }
}
