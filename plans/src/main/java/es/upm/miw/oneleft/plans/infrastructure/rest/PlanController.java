package es.upm.miw.oneleft.plans.infrastructure.rest;

import es.upm.miw.oneleft.plans.domain.model.AccessibilityFeature;
import es.upm.miw.oneleft.plans.domain.model.Activity;
import es.upm.miw.oneleft.plans.domain.model.Audience;
import es.upm.miw.oneleft.plans.domain.model.ActivityCategory;
import es.upm.miw.oneleft.plans.domain.model.AudienceMember;
import es.upm.miw.oneleft.plans.domain.model.NearbySearch;
import es.upm.miw.oneleft.plans.domain.model.NearbySort;
import es.upm.miw.oneleft.plans.domain.model.Organizer;
import es.upm.miw.oneleft.plans.domain.port.in.AudienceQueryUseCase;
import es.upm.miw.oneleft.plans.domain.port.in.CancelPlanUseCase;
import es.upm.miw.oneleft.plans.domain.port.in.CompatibilityUseCase;
import es.upm.miw.oneleft.plans.domain.port.in.JoinPlanUseCase;
import es.upm.miw.oneleft.plans.domain.port.in.ParticipationUseCase;
import es.upm.miw.oneleft.plans.domain.port.in.PublishPlanCommand;
import es.upm.miw.oneleft.plans.domain.port.in.PublishPlanUseCase;
import es.upm.miw.oneleft.plans.domain.port.in.QueryPlansUseCase;
import es.upm.miw.oneleft.plans.infrastructure.realtime.NearbyPlanEvent;
import es.upm.miw.oneleft.plans.infrastructure.realtime.NearbyPlanSubscriptions;
import es.upm.miw.oneleft.plans.infrastructure.realtime.PlanJoinedNotice;
import es.upm.miw.oneleft.plans.infrastructure.realtime.UserEventSubscriptions;
import es.upm.miw.oneleft.plans.infrastructure.rest.PlanDtos.NearbyPlanResponse;
import es.upm.miw.oneleft.plans.infrastructure.rest.PlanDtos.PlanResponse;
import es.upm.miw.oneleft.plans.infrastructure.rest.PlanDtos.PublishPlanRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Duration;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(PlanController.PLANS)
@Tag(name = "Plans", description = "Plans for the next few hours with free spots")
public class PlanController {

    public static final String PLANS = "/api/v1/plans";
    public static final String PLAN = "/{planId}";
    public static final String MINE = "/mine";
    public static final String NEARBY = "/nearby";
    public static final String NEARBY_STREAM = NEARBY + "/stream";
    public static final String PARTICIPANTS = PLAN + "/participants";
    public static final String ME = "/me";
    public static final String WAITLIST = PLAN + "/waitlist";
    public static final String EVENTS_STREAM = "/events/stream";

    private final AudienceQueryUseCase audiences;
    private final CompatibilityUseCase compatibilities;
    private final PublishPlanUseCase publishPlan;
    private final QueryPlansUseCase queryPlans;
    private final JoinPlanUseCase joinPlan;
    private final ParticipationUseCase participation;
    private final CancelPlanUseCase cancelPlan;
    private final NearbyPlanSubscriptions nearbySubscriptions;
    private final UserEventSubscriptions userEvents;

    @SuppressWarnings("java:S107")
    public PlanController(PublishPlanUseCase publishPlan, QueryPlansUseCase queryPlans, JoinPlanUseCase joinPlan,
                          ParticipationUseCase participation, CancelPlanUseCase cancelPlan,
                          NearbyPlanSubscriptions nearbySubscriptions, UserEventSubscriptions userEvents,
                          AudienceQueryUseCase audiences, CompatibilityUseCase compatibilities) {
        this.audiences = audiences;
        this.compatibilities = compatibilities;
        this.publishPlan = publishPlan;
        this.queryPlans = queryPlans;
        this.joinPlan = joinPlan;
        this.participation = participation;
        this.cancelPlan = cancelPlan;
        this.nearbySubscriptions = nearbySubscriptions;
        this.userEvents = userEvents;
    }

    @PostMapping
    @Operation(summary = "Publish a plan (HU-003)",
            description = "Publishes a plan that starts between 5 minutes and 12 hours from now, with the free spots "
                    + "still to fill and, optionally, a minimum of participants with its deadline (HU-039): if fewer "
                    + "people have joined by then, the plan is cancelled. The organizer can say what makes the "
                    + "place accessible in `meetingPoint.accessibility` (HU-046), and what the plan needs and costs "
                    + "each person in `material` and `costPerPerson` (HU-041). Emits the PlanPublished event.")
    @ApiResponse(responseCode = "201", description = "Plan published")
    @ApiResponse(responseCode = "400", description = "Invalid data; plan.accessibility when a feature of the "
            + "place is not in the list; plan.cost.amount, plan.cost.currency, plan.material.name or "
            + "plan.material.limit for the needs of the plan (HU-041)", content = @Content)
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.tooManyActive: the organizer already has as many plans "
            + "that have not started as their reputation allows (HU-063): 5, or up to 10 with the level; the "
            + "problem carries the limit in max", content = @Content)
    public ResponseEntity<PlanResponse> publish(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                @Valid @RequestBody PublishPlanRequest request) {
        var organizer = new Organizer(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("name"));
        var plan = publishPlan.publish(new PublishPlanCommand(organizer, request.activity(), request.title(),
                request.description(), request.meetingPoint().toDomain(), request.startsAt(), request.spots(),
                request.level(), request.minParticipants(), request.minimumDeadline(), request.activityOther(),
                Boolean.TRUE.equals(request.chooseCompanion()),
                request.audience() == null ? Audience.EVERYONE : request.audience().toDomain(), request.needs()));
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path(PLAN).buildAndExpand(plan.id()).toUri();
        return ResponseEntity.created(location).body(PlanResponse.of(plan));
    }

    @GetMapping(PLAN)
    @Operation(summary = "Plan detail",
            description = "With how well the plan fits me in `compatibility` (HU-031): a score from 0 to 100 and its "
                    + "reasons, from the activity and the level of the plan and the hobbies of my profile. It is "
                    + "null if the plan is mine or my profile is not known.")
    @ApiResponse(responseCode = "200", description = "Plan")
    @ApiResponse(responseCode = "404", description = "The plan does not exist", content = @Content)
    public PlanResponse plan(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        var me = UUID.fromString(jwt.getSubject());
        var plan = queryPlans.plan(planId, me);
        return PlanResponse.of(plan, me, compatibilities.compatibility(plan, me).orElse(null));
    }

    @DeleteMapping(PLAN)
    @Operation(summary = "Cancel my plan",
            description = "The organizer cancels their plan before it starts. Everyone who had joined or was "
                    + "waiting is told (`plan-cancelled` in their stream and a notification), the chat of the plan "
                    + "closes and the plan no longer counts for the limit of plans at once (HU-063). Cancelling less "
                    + "than an hour before the start costs reputation (HU-009). Cancelling a plan that is already "
                    + "cancelled does nothing. Emits the PlanCancelled event with the reason ORGANIZER.")
    @ApiResponse(responseCode = "204", description = "Plan cancelled, now or before")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content)
    @ApiResponse(responseCode = "403", description = "plan.notOrganizer: only the organizer cancels the plan",
            content = @Content)
    @ApiResponse(responseCode = "404", description = "plan.notFound: the plan does not exist", content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.started: the plan has already started or finished; or "
            + "plan.busy", content = @Content)
    public ResponseEntity<Void> cancel(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                       @PathVariable UUID planId) {
        cancelPlan.cancel(planId, UUID.fromString(jwt.getSubject()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping(PARTICIPANTS)
    @Operation(summary = "Join a plan (HU-005)",
            description = "Takes a free spot. If two people ask for the last spot at the same time, only one gets it; "
                    + "the plan becomes FULL when the last spot is taken and the organizer is notified.")
    @ApiResponse(responseCode = "200", description = "Spot taken; the plan with its participants")
    @ApiResponse(responseCode = "404", description = "The plan does not exist", content = @Content)
    @ApiResponse(responseCode = "409", description = "No spot can be taken: plan.full, plan.started, "
            + "plan.alreadyJoined, plan.ownPlan, plan.notOpen or plan.busy", content = @Content)
    public PlanResponse join(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(joinPlan.join(planId, userId, jwt.getClaimAsString("name")), userId);
    }

    @DeleteMapping(PARTICIPANTS + ME)
    @Operation(summary = "Leave a plan (HU-023)",
            description = "Gives the spot back before the plan starts. The first person of the waiting list takes it; "
                    + "if nobody is waiting, the spot becomes free and a full plan reopens. The organizer (and whoever "
                    + "came in) are notified.")
    @ApiResponse(responseCode = "200", description = "Spot given back; the plan as it is now")
    @ApiResponse(responseCode = "404", description = "The plan does not exist", content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.notParticipant, plan.started or plan.busy",
            content = @Content)
    public PlanResponse leave(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable UUID planId) {
        var userId = UUID.fromString(jwt.getSubject());
        return PlanResponse.of(participation.leave(planId, userId), userId);
    }

    @PostMapping(WAITLIST)
    @Operation(summary = "Join the waiting list of a full plan (HU-023)",
            description = "When someone leaves, the first person of the list takes the spot automatically. "
                    + "Whoever has more reputation waits ahead of whoever has less (HU-063); among equals, in "
                    + "order of arrival.")
    @ApiResponse(responseCode = "200", description = "On the waiting list; the plan with its list")
    @ApiResponse(responseCode = "404", description = "The plan does not exist", content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.notFull, plan.alreadyWaiting, plan.alreadyJoined, "
            + "plan.ownPlan, plan.started, plan.notOpen, plan.waitlistFull or plan.busy", content = @Content)
    public PlanResponse joinWaitlist(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                     @PathVariable UUID planId) {
        return PlanResponse.of(participation.joinWaitlist(planId, UUID.fromString(jwt.getSubject()),
                jwt.getClaimAsString("name")));
    }

    @DeleteMapping(WAITLIST + ME)
    @Operation(summary = "Leave the waiting list (HU-023)")
    @ApiResponse(responseCode = "200", description = "Off the waiting list; the plan as it is now")
    @ApiResponse(responseCode = "404", description = "The plan does not exist", content = @Content)
    @ApiResponse(responseCode = "409", description = "plan.notWaiting or plan.busy", content = @Content)
    public PlanResponse leaveWaitlist(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                      @PathVariable UUID planId) {
        return PlanResponse.of(participation.leaveWaitlist(planId, UUID.fromString(jwt.getSubject())));
    }

    @GetMapping(path = EVENTS_STREAM, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "My events in real time (HU-005, HU-006, HU-007, HU-023, HU-039, HU-040, HU-041)",
            description = "Server-Sent Events for the signed-in user. Emits `ready` on connection; `plan-joined` "
                    + "(PlanJoinedNotice) and `plan-left` (PlanLeftNotice) when someone joins or leaves one of their "
                    + "plans; `plan-spot` (SpotFreedNotice) when a spot is freed for them from a waiting list; "
                    + "`plan-nearby` (PlanNearbyNotice) when a plan they asked for is published nearby; and "
                    + "`plan-reminder` (PlanReminderNotice) when a plan they are in is about to start; and "
                    + "`plan-cancelled` (PlanCancelledNotice) when a plan they are in or waiting for is cancelled, "
                    + "because it did not reach its minimum of participants or by its organizer (`reason`); and "
                    + "`plan-arrival` (PlanArrivalNotice) when someone of the group of a plan is on the way or running "
                    + "late (HU-040); "
                    + "and `plan-needs` (PlanNeedsNotice) when the organizer of a plan they joined changes its cost "
                    + "per person or its material (HU-041).")
    @ApiResponse(responseCode = "200", description = "Event stream",
            content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                    schema = @Schema(implementation = PlanJoinedNotice.class)))
    public SseEmitter events(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return userEvents.subscribe(UUID.fromString(jwt.getSubject()));
    }

    @GetMapping(MINE)
    @Operation(summary = "My upcoming plans",
            description = "Plans I organize that have not started yet and have not been cancelled.")
    public List<PlanResponse> mine(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        return queryPlans.upcomingPlansOrganizedBy(UUID.fromString(jwt.getSubject())).stream()
                .map(plan -> PlanResponse.of(plan, UUID.fromString(jwt.getSubject()))).toList();
    }

    @GetMapping(NEARBY)
    @Operation(summary = "Nearby plans (HU-004)",
            description = "Open plans with free spots less than `radius` metres away, from the nearest to the "
                    + "farthest. Own plans are not included. At most 50. Each one says how well it fits me in "
                    + "`plan.compatibility` (HU-031), null if my profile is not known. `sort=COMPATIBILITY` orders "
                    + "those same plans, the 50 nearest, from the most compatible to the least and, among equals, "
                    + "from the nearest; without a known profile the order stays by distance. `accessibility` "
                    + "keeps only the plans whose place has every feature asked for (HU-046), as its organizer "
                    + "declared it.")
    @ApiResponse(responseCode = "200", description = "Nearby plans")
    @ApiResponse(responseCode = "400", description = "Parameters out of range; or plan.accessibility: a feature "
            + "that is not in the list", content = @Content)
    @SuppressWarnings("java:S107")
    public List<NearbyPlanResponse> nearby(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                           @Parameter(example = "40.391") @RequestParam double latitude,
                                           @Parameter(example = "-3.629") @RequestParam double longitude,
                                           @Parameter(description = "Radius in metres (500 to 25,000)")
                                           @RequestParam(defaultValue = "5000") int radius,
                                           @Parameter(description = "Activities; all of them if omitted")
                                           @RequestParam(name = "activity", required = false) List<Activity> activities,
                                           @Parameter(description = "Categories of activities (HU-068), added to the "
                                                   + "activities; all of them if neither is given")
                                           @RequestParam(name = "category", required = false)
                                           List<ActivityCategory> categories,
                                           @Parameter(description = "Starting within the next hours (1 to 12)")
                                           @RequestParam(defaultValue = "12") int withinHours,
                                           @Parameter(description = "Order: by distance or by compatibility (HU-031)")
                                           @RequestParam(defaultValue = "DISTANCE") NearbySort sort,
                                           @Parameter(description = "Only the plans whose place has all of these "
                                                   + "(HU-046); any place if omitted", array = @ArraySchema(
                                                   schema = @Schema(implementation = AccessibilityFeature.class)))
                                           @RequestParam(required = false) List<String> accessibility) {
        var viewer = audiences.viewer(UUID.fromString(jwt.getSubject())).orElse(null);
        var search = seenBy(viewer, search(jwt, latitude, longitude, radius, activities, categories, withinHours))
                .withAccessibility(AccessibilityFeature.of(accessibility));
        return queryPlans.nearbyPlans(search, viewer, sort).stream().map(NearbyPlanResponse::of).toList();
    }

    @GetMapping(path = NEARBY_STREAM, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Nearby plans in real time (HU-004)",
            description = "Server-Sent Events with the same filters as `/nearby`. Emits `ready` on connection and "
                    + "`plan-published` with a NearbyPlanEvent every time a matching plan is published.")
    @ApiResponse(responseCode = "200", description = "Event stream",
            content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                    schema = @Schema(implementation = NearbyPlanEvent.class)))
    @SuppressWarnings("java:S107")
    public SseEmitter nearbyStream(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                   @RequestParam double latitude, @RequestParam double longitude,
                                   @RequestParam(defaultValue = "5000") int radius,
                                   @RequestParam(name = "activity", required = false) List<Activity> activities,
                                   @RequestParam(name = "category", required = false)
                                   List<ActivityCategory> categories,
                                   @RequestParam(defaultValue = "12") int withinHours,
                                   @Parameter(array = @ArraySchema(
                                           schema = @Schema(implementation = AccessibilityFeature.class)))
                                   @RequestParam(required = false) List<String> accessibility) {
        var viewer = audiences.viewer(UUID.fromString(jwt.getSubject())).orElse(null);
        return nearbySubscriptions.subscribe(
                seenBy(viewer, search(jwt, latitude, longitude, radius, activities, categories, withinHours))
                        .withAccessibility(AccessibilityFeature.of(accessibility)));
    }

    /** The activities asked for, plus every activity of the categories asked for (HU-068); none means all. */
    @SuppressWarnings("java:S107")
    private static NearbySearch search(Jwt jwt, double latitude, double longitude, int radius,
                                       List<Activity> activities, List<ActivityCategory> categories,
                                       int withinHours) {
        var wanted = new HashSet<Activity>();
        if (activities != null) {
            wanted.addAll(activities);
        }
        if (categories != null) {
            wanted.addAll(ActivityCategory.activitiesOf(categories));
        }
        return new NearbySearch(latitude, longitude, radius, wanted, Duration.ofHours(withinHours),
                UUID.fromString(jwt.getSubject()));
    }

    /** The plans that are not for the person are left out (HU-070); if they cannot be known, only those for everyone. */
    private static NearbySearch seenBy(AudienceMember viewer, NearbySearch search) {
        return viewer == null ? search : search.forViewer(viewer);
    }
}
