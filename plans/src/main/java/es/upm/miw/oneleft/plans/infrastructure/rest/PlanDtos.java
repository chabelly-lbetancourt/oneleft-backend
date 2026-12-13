package es.upm.miw.oneleft.plans.infrastructure.rest;

import es.upm.miw.oneleft.plans.domain.model.AccessibilityFeature;
import es.upm.miw.oneleft.plans.domain.model.Activity;
import es.upm.miw.oneleft.plans.domain.model.Audience;
import es.upm.miw.oneleft.plans.domain.model.AudienceGender;
import es.upm.miw.oneleft.plans.domain.model.Arrival;
import es.upm.miw.oneleft.plans.domain.model.ArrivalStatus;
import es.upm.miw.oneleft.plans.domain.model.CheckIn;
import es.upm.miw.oneleft.plans.domain.model.Compatibility;
import es.upm.miw.oneleft.plans.domain.model.CompatibilityReason;
import es.upm.miw.oneleft.plans.domain.model.EstimatedCost;
import es.upm.miw.oneleft.plans.domain.model.DeviceLocation;
import es.upm.miw.oneleft.plans.domain.model.Level;
import es.upm.miw.oneleft.plans.domain.model.MaterialItem;
import es.upm.miw.oneleft.plans.domain.model.MeetingPoint;
import es.upm.miw.oneleft.plans.domain.model.Minimum;
import es.upm.miw.oneleft.plans.domain.model.NearbyPlan;
import es.upm.miw.oneleft.plans.domain.model.Participant;
import es.upm.miw.oneleft.plans.domain.model.Plan;
import es.upm.miw.oneleft.plans.domain.model.PlanNeeds;
import es.upm.miw.oneleft.plans.domain.model.PlanStatus;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PlanDtos {

    private PlanDtos() {
    }

    @Schema(description = "Meeting point")
    public record MeetingPointDto(
            @NotBlank @Size(max = MeetingPoint.MAX_NAME_LENGTH) @Schema(example = "Sports centre courts") String name,
            @NotNull @DecimalMin("-90") @DecimalMax("90") @Schema(example = "40.3912") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") @Schema(example = "-3.6287") Double longitude,
            @ArraySchema(arraySchema = @Schema(description = "What makes the place accessible, as the organizer "
                    + "declares it (HU-046): nothing if absent. Any other value is rejected with plan.accessibility"),
                    schema = @Schema(implementation = AccessibilityFeature.class), uniqueItems = true)
            List<String> accessibility) {

        static MeetingPointDto of(MeetingPoint point) {
            return new MeetingPointDto(point.name(), point.latitude(), point.longitude(), accessibilityOf(point));
        }

        /** The features of the place by name, in the order of the list. */
        static List<String> accessibilityOf(MeetingPoint point) {
            return point.accessibility().stream().map(Enum::name).toList();
        }

        MeetingPoint toDomain() {
            return new MeetingPoint(name, latitude, longitude, AccessibilityFeature.of(accessibility));
        }
    }

    @Schema(description = "For whom a plan is (HU-070): by gender and, optionally, by age")
    public record AudienceDto(@Schema(example = "ALL") AudienceGender gender,
                              @Min(Audience.MIN_AGE) @Max(Audience.MAX_AGE) @Schema(example = "25") Integer minAge,
                              @Min(Audience.MIN_AGE) @Max(Audience.MAX_AGE) @Schema(example = "40") Integer maxAge) {

        static AudienceDto of(Audience audience) {
            return new AudienceDto(audience.gender(), audience.minAge(), audience.maxAge());
        }

        Audience toDomain() {
            return new Audience(gender, minAge, maxAge);
        }
    }

    @Schema(description = "Plan to publish")
    public record PublishPlanRequest(
            @NotNull @Schema(example = "PADEL") Activity activity,
            @Size(max = Plan.MAX_ACTIVITY_OTHER_LENGTH)
            @Schema(description = "The name of the activity, only (and required) when it is OTHER (HU-068)",
                    example = "Taller de cerámica") String activityOther,
            @NotBlank @Size(min = Plan.MIN_TITLE_LENGTH, max = Plan.MAX_TITLE_LENGTH)
            @Schema(example = "Padel match, one player missing") String title,
            @Size(max = Plan.MAX_DESCRIPTION_LENGTH) @Schema(example = "Intermediate level, indoor court") String description,
            @NotNull @Valid MeetingPointDto meetingPoint,
            @NotNull @Schema(description = "Start time: between 5 minutes and 48 hours from now",
                    example = "2026-09-28T17:00:00Z") Instant startsAt,
            @Min(1) @Max(Plan.MAX_SPOTS) @Schema(description = "Free spots to fill", example = "1") int spots,
            @Schema(example = "INTERMEDIATE") Level level,
            @Min(1) @Max(Plan.MAX_SPOTS)
            @Schema(description = "Optional minimum of participants (HU-039), at most the spots", example = "2")
            Integer minParticipants,
            @Schema(description = "The organizer chooses who comes (HU-069): people ask for a spot and the organizer "
                    + "decides. False if absent") Boolean chooseCompanion,
            @Valid @Schema(description = "For whom the plan is (HU-070): everyone if absent") AudienceDto audience,
            @Schema(description = "Deadline of the minimum: at least 5 minutes from now and not after the start",
                    example = "2026-09-28T16:30:00Z") Instant minimumDeadline,
            @Schema(description = "What the plan is expected to cost each person (HU-041): unsaid if absent")
            CostDto costPerPerson,
            @ArraySchema(arraySchema = @Schema(description = "What the plan needs (HU-041), at most 20 things: "
                    + "nothing if absent. Nobody brings them yet"))
            List<MaterialRequest> material) {

        /** The needs of the plan (HU-041), checked in the domain so that each mistake gets its own code. */
        PlanNeeds needs() {
            var names = material == null ? List.<String>of()
                    : material.stream().map(item -> item == null ? null : item.name()).toList();
            return PlanNeeds.of(costPerPerson == null ? null : costPerPerson.toDomain(), names);
        }
    }

    @Schema(description = "What a plan is expected to cost each person (HU-041), as its organizer estimates it. "
            + "Information only: nobody pays anything in OneLeft")
    public record CostDto(
            @Schema(description = "Amount in cents, never a decimal number: 1250 is 12,50 €; 0 says it is free. "
                    + "Otherwise plan.cost.amount", minimum = "0", maximum = "100000", example = "1250",
                    type = "integer", format = "int32", requiredMode = Schema.RequiredMode.REQUIRED)
            Number amountCents,
            @Schema(description = "ISO 4217 code. Only EUR for now; otherwise plan.cost.currency", example = "EUR",
                    allowableValues = {EstimatedCost.EURO}, requiredMode = Schema.RequiredMode.REQUIRED)
            String currency) {

        static CostDto of(EstimatedCost cost) {
            return cost == null ? null : new CostDto(cost.amountCents(), cost.currency());
        }

        /** A number with decimals is not rounded: it is rejected like a missing amount. */
        EstimatedCost toDomain() {
            return EstimatedCost.of(amountCents instanceof Integer cents ? cents : null, currency);
        }
    }

    @Schema(description = "Something the plan needs (HU-041)")
    public record MaterialRequest(
            @Schema(description = "From 1 to 60 characters; otherwise plan.material.name", example = "Padel racket",
                    maxLength = MaterialItem.MAX_NAME_LENGTH, requiredMode = Schema.RequiredMode.REQUIRED)
            String name) {
    }

    @Schema(description = "Something the plan needs (HU-041) and whether someone brings it")
    public record MaterialItemDto(
            UUID id, @Schema(example = "Padel racket") String name,
            @Schema(description = "Someone brings it; false: someone is still missing with it") boolean covered,
            @Schema(description = "Who brings it. Only for the group of the plan: null for anyone else, and while "
                    + "nobody brings it") UUID broughtBy,
            @Schema(description = "Their name in the plan, with the same rule", example = "Lucía")
            String broughtByName) {

        /** As {@code viewer} sees it: who brings each thing is only for the group of the plan. */
        static MaterialItemDto of(MaterialItem item, Plan plan, UUID viewer) {
            var named = item.covered() && viewer != null && plan.isMember(viewer) && plan.isMember(item.broughtBy());
            return new MaterialItemDto(item.id(), item.name(), item.covered(), named ? item.broughtBy() : null,
                    named ? plan.memberName(item.broughtBy()) : null);
        }
    }

    @Schema(description = "Minimum of participants (HU-039): if it is not reached by the deadline, the plan is "
            + "cancelled")
    public record MinimumDto(@Schema(example = "2") int participants, Instant deadline,
                             @Schema(description = "Reached at the deadline: the plan goes ahead") boolean confirmed) {

        static MinimumDto of(Minimum minimum) {
            return minimum == null ? null
                    : new MinimumDto(minimum.participants(), minimum.deadline(), !minimum.pending());
        }
    }

    @Schema(description = "Person who has taken a spot")
    public record ParticipantDto(UUID userId, @Schema(example = "Lucía") String name, Instant joinedAt) {

        static ParticipantDto of(Participant participant) {
            return new ParticipantDto(participant.userId(), participant.name(), participant.joinedAt());
        }
    }

    @Schema(description = "«On my way» or «running late» of someone of the group (HU-040)")
    public record ArrivalDto(UUID userId, @Schema(example = "Lucía") String name, ArrivalStatus status,
                             @Schema(example = "10") Integer minutesLate, Instant at) {

        static ArrivalDto of(Arrival arrival) {
            return new ArrivalDto(arrival.userId(), arrival.name(), arrival.status(), arrival.minutesLate(),
                    arrival.at());
        }
    }

    @Schema(description = "My status of arrival (HU-040)")
    public record ArrivalRequest(@jakarta.validation.constraints.NotNull ArrivalStatus status,
                                 @Schema(description = "5, 10, 15 or 30, only when running late", example = "10")
                                 Integer minutesLate) {
    }

    @Schema(description = "Where the device is now, only to check that it is at the meeting point (HU-025). "
            + "It is not stored")
    public record CheckInRequest(
            @NotNull @DecimalMin("-90") @DecimalMax("90") @Schema(example = "40.3912") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") @Schema(example = "-3.6287") Double longitude) {

        DeviceLocation toDomain() {
            return new DeviceLocation(latitude, longitude);
        }
    }

    @Schema(description = "Someone of the group arrived at the meeting point (HU-025)")
    public record CheckInResponse(UUID userId, @Schema(example = "Lucía") String name, Instant at) {

        static CheckInResponse of(CheckIn checkIn) {
            return new CheckInResponse(checkIn.userId(), checkIn.name(), checkIn.at());
        }
    }

    @Schema(description = "Published plan")
    public record PlanResponse(UUID id, UUID organizerId, @Schema(example = "Ana") String organizerName,
                               Activity activity,
                               @Schema(description = "The name of the activity when it is OTHER (HU-068)")
                               String activityOther, String title, String description, MeetingPointDto meetingPoint,
                               Instant startsAt,
                               @Schema(description = "When it is over and its chat closes (HU-008)") Instant endsAt,
                               int spots, int occupied, int freeSpots, Level level, PlanStatus status, Instant publishedAt, List<ParticipantDto> participants,
                               @Schema(description = "People waiting for a spot, first to last (HU-023)")
                               List<ParticipantDto> waitlist,
                               @Schema(description = "Null when the plan goes ahead with anyone") MinimumDto minimum,
                               @Schema(description = "Only for the group of the plan, until it starts (HU-040)")
                               List<ArrivalDto> arrivals,
                               @Schema(description = "The organizer chooses who comes (HU-069)")
                               boolean requiresApproval,
                               @Schema(description = "My request for a spot, if I asked (HU-069)")
                               JoinRequestController.JoinRequestDto myRequest,
                               @Schema(description = "For whom the plan is (HU-070)") AudienceDto audience,
                               @Schema(description = "How well the plan fits me (HU-031): only in the detail of a "
                                       + "plan and in the nearby plans, and null if the plan is mine or my profile "
                                       + "is not known")
                               CompatibilityDto compatibility,
                               @Schema(description = "What the plan is expected to cost each person (HU-041): "
                                       + "information only, and null while its organizer has not said it")
                               CostDto costPerPerson,
                               @Schema(description = "What the plan needs (HU-041), in the order it was added; "
                                       + "empty if nothing")
                               List<MaterialItemDto> material) {

        /** The plan without the statuses of arrival: for anyone, such as in the nearby search. */
        static PlanResponse of(Plan plan) {
            return of(plan, null);
        }

        /** The plan as {@code viewer} sees it: the statuses of arrival only if they are in its group (HU-040). */
        static PlanResponse of(Plan plan, UUID viewer) {
            return of(plan, viewer, null);
        }

        /** The same, with how well the plan fits them (HU-031), which can be {@code null}. */
        static PlanResponse of(Plan plan, UUID viewer, Compatibility compatibility) {
            var arrivals = viewer != null && plan.isMember(viewer)
                    ? plan.arrivals().stream().map(ArrivalDto::of).toList() : List.<ArrivalDto>of();
            return new PlanResponse(plan.id(), plan.organizer().id(), plan.organizer().name(), plan.activity(),
                    plan.activityOther(), plan.title(), plan.description(), MeetingPointDto.of(plan.meetingPoint()), plan.startsAt(),
                    plan.endsAt(), plan.spots(), plan.occupied(), plan.freeSpots(), plan.level(), plan.status(), plan.publishedAt(),
                    plan.participants().stream().map(ParticipantDto::of).toList(),
                    plan.waitlist().stream().map(ParticipantDto::of).toList(), MinimumDto.of(plan.minimum()),
                    arrivals, plan.requiresApproval(),
                    viewer == null ? null : plan.requestOf(viewer)
                            .map(request -> JoinRequestController.JoinRequestDto.of(plan, request)).orElse(null),
                    AudienceDto.of(plan.audience()), CompatibilityDto.of(compatibility),
                    CostDto.of(plan.needs().costPerPerson()),
                    plan.needs().material().stream().map(item -> MaterialItemDto.of(item, plan, viewer)).toList());
        }
    }

    @Schema(description = "How well a plan fits me (HU-031): fixed rules over the activity and the level of the plan "
            + "and the hobbies of my profile")
    public record CompatibilityDto(
            @Schema(description = "From 0 to 100: up to 60 for the activity and up to 40 for the level",
                    minimum = "0", maximum = "100", example = "80") int score,
            @Schema(description = "Why: first the activity (SAME_ACTIVITY 60, SIMILAR_ACTIVITY 30 or NEW_ACTIVITY "
                    + "0) and then the level (SAME_LEVEL, ANY_LEVEL or BEGINNER_FRIENDLY 40, CLOSE_LEVEL 20, "
                    + "LEVEL_GAP 0, NEEDS_EXPERIENCE 20 or 0)", example = "[\"SAME_ACTIVITY\", \"CLOSE_LEVEL\"]")
            List<CompatibilityReason> reasons) {

        static CompatibilityDto of(Compatibility compatibility) {
            return compatibility == null ? null
                    : new CompatibilityDto(compatibility.score(), compatibility.reasons());
        }
    }

    /**
     * Public view of a plan (HU-024), for anyone with the link: no people (neither organizer nor participants) and the
     * meeting point rounded to about 100 m, like in the nearby search.
     */
    @Schema(description = "Plan as seen without a session, from a shared link")
    public record PublicPlanResponse(UUID id, Activity activity, String activityOther, String title, String description,
                                     MeetingPointDto meetingPoint, Instant startsAt, int spots, int occupied,
                                     int freeSpots, Level level, PlanStatus status, MinimumDto minimum) {

        /** 3 decimals: about 100 m */
        private static final double PRECISION = 1000;

        static PublicPlanResponse of(Plan plan) {
            var point = plan.meetingPoint();
            return new PublicPlanResponse(plan.id(), plan.activity(), plan.activityOther(), plan.title(),
                    plan.description(),
                    new MeetingPointDto(point.name(), Math.round(point.latitude() * PRECISION) / PRECISION,
                            Math.round(point.longitude() * PRECISION) / PRECISION,
                            MeetingPointDto.accessibilityOf(point)),
                    plan.startsAt(), plan.spots(), plan.occupied(), plan.freeSpots(), plan.level(), plan.status(),
                    MinimumDto.of(plan.minimum()));
        }
    }

    @Schema(description = "Nearby plan with the distance from the search position; how well it fits me goes in "
            + "plan.compatibility (HU-031)")
    public record NearbyPlanResponse(PlanResponse plan, @Schema(example = "850") long distanceMeters) {

        static NearbyPlanResponse of(NearbyPlan nearby) {
            return new NearbyPlanResponse(PlanResponse.of(nearby.plan(), null, nearby.compatibility()),
                    Math.round(nearby.distanceMeters()));
        }
    }
}
