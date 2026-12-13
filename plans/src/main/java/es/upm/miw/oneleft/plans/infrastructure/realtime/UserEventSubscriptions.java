package es.upm.miw.oneleft.plans.infrastructure.realtime;

import es.upm.miw.oneleft.plans.domain.model.PlanArrival;
import es.upm.miw.oneleft.plans.domain.model.PlanCancelled;
import es.upm.miw.oneleft.plans.domain.model.PlanCheckedIn;
import es.upm.miw.oneleft.plans.domain.model.JoinRequested;
import es.upm.miw.oneleft.plans.domain.model.RequestDecided;
import es.upm.miw.oneleft.plans.domain.model.PlanJoined;
import es.upm.miw.oneleft.plans.domain.model.PlanLeftEvent;
import es.upm.miw.oneleft.plans.domain.model.PlanNeedsChanged;
import es.upm.miw.oneleft.plans.domain.model.PlanReminder;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Set;
import java.util.UUID;

/**
 * Personal event stream of each signed-in user, open while the app is in use: the organizer learns at once that
 * someone has joined (HU-005) or left (HU-023) their plan, and the first person of a waiting list that a spot is now
 * theirs, anyone who asked for it that a plan they like has been published nearby (HU-006), and everyone in a plan
 * that it is about to start (HU-007) or that its cost or material changed (HU-041).
 */
@Component
public class UserEventSubscriptions extends SseSubscriptions<UUID> {

    static final String PLAN_JOINED = "plan-joined";
    static final String PLAN_LEFT = "plan-left";
    static final String JOIN_REQUEST = "join-request";
    static final String REQUEST_DECIDED = "request-decided";
    static final String SPOT_FREED = "plan-spot";
    static final String PLAN_NEARBY = "plan-nearby";
    static final String PLAN_REMINDER = "plan-reminder";
    static final String PLAN_CANCELLED = "plan-cancelled";
    static final String PLAN_ARRIVAL = "plan-arrival";
    static final String PLAN_CHECK_IN = "plan-check-in";
    static final String PLAN_NEEDS = "plan-needs";
    static final String BADGE_EARNED = "badge-earned";
    static final String FEED_ACTIVITY = "feed-activity";
    static final String KUDOS = "kudos";

    public UserEventSubscriptions(MeterRegistry meterRegistry) {
        super(meterRegistry, "oneleft.plans.user.subscriptions", "Users connected to their personal event stream");
    }

    public SseEmitter subscribe(UUID userId) {
        return register(userId);
    }

    public void dispatch(PlanJoined event) {
        forEach((userId, emitter) -> {
            if (userId.equals(event.organizerId())) {
                send(emitter, SseEmitter.event().name(PLAN_JOINED).id(event.planId() + ":" + event.participantId())
                        .data(PlanJoinedNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    /** The organizer sees a request for a spot in their plan (HU-069). */
    public void dispatch(JoinRequested event) {
        forEach((userId, emitter) -> {
            if (userId.equals(event.organizerId())) {
                send(emitter, SseEmitter.event().name(JOIN_REQUEST)
                        .id(event.planId() + ":" + event.requesterId() + ":" + event.occurredAt().toEpochMilli())
                        .data(JoinRequestNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    /** Who asked for a spot hears the decision (HU-069). */
    public void dispatch(RequestDecided event) {
        forEach((userId, emitter) -> {
            if (userId.equals(event.requesterId())) {
                send(emitter, SseEmitter.event().name(REQUEST_DECIDED)
                        .id(event.planId() + ":" + event.decision() + ":" + event.occurredAt().toEpochMilli())
                        .data(RequestDecidedNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(PlanLeftEvent event) {
        var id = event.planId() + ":" + event.participantId() + ":" + event.occurredAt().toEpochMilli();
        forEach((userId, emitter) -> {
            if (userId.equals(event.organizerId())) {
                send(emitter, SseEmitter.event().name(PLAN_LEFT).id(id)
                        .data(PlanLeftNotice.of(event), MediaType.APPLICATION_JSON));
            } else if (userId.equals(event.promotedId())) {
                send(emitter, SseEmitter.event().name(SPOT_FREED).id(id)
                        .data(SpotFreedNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(PlanNearbyNotice.Message notice) {
        forEach((userId, emitter) -> {
            if (userId.equals(notice.userId())) {
                send(emitter, SseEmitter.event().name(PLAN_NEARBY).id(notice.planId() + ":nearby")
                        .data(PlanNearbyNotice.of(notice), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(PlanReminder event) {
        var recipients = Set.copyOf(event.recipientIds());
        forEach((userId, emitter) -> {
            if (recipients.contains(userId)) {
                send(emitter, SseEmitter.event().name(PLAN_REMINDER).id(event.planId() + ":reminder")
                        .data(PlanReminderNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(PlanArrival event) {
        var recipients = Set.copyOf(event.recipientIds());
        forEach((userId, emitter) -> {
            if (recipients.contains(userId)) {
                send(emitter, SseEmitter.event().name(PLAN_ARRIVAL).id(event.planId() + ":arrival:" + event.userId())
                        .data(PlanArrivalNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(PlanCancelled event) {
        var recipients = Set.copyOf(event.recipientIds());
        forEach((userId, emitter) -> {
            if (recipients.contains(userId)) {
                send(emitter, SseEmitter.event().name(PLAN_CANCELLED).id(event.planId() + ":cancelled")
                        .data(PlanCancelledNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(PlanCheckedIn event) {
        var recipients = Set.copyOf(event.recipientIds());
        forEach((userId, emitter) -> {
            if (recipients.contains(userId)) {
                send(emitter, SseEmitter.event().name(PLAN_CHECK_IN).id(event.planId() + ":check-in:" + event.userId())
                        .data(PlanCheckInNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    /** The participants hear that the cost or the material of the plan changed (HU-041). */
    public void dispatch(PlanNeedsChanged event) {
        var recipients = Set.copyOf(event.recipientIds());
        forEach((userId, emitter) -> {
            if (recipients.contains(userId)) {
                send(emitter, SseEmitter.event().name(PLAN_NEEDS)
                        .id(event.planId() + ":needs:" + event.occurredAt().toEpochMilli())
                        .data(PlanNeedsNotice.of(event), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(BadgeEarnedNotice.Message notice) {
        forEach((userId, emitter) -> {
            if (userId.equals(notice.userId())) {
                send(emitter, SseEmitter.event().name(BADGE_EARNED).id(notice.badge() + ":" + notice.userId())
                        .data(BadgeEarnedNotice.of(notice), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(FeedActivityNotice.Message notice) {
        forEach((userId, emitter) -> {
            if (userId.equals(notice.userId())) {
                send(emitter, SseEmitter.event().name(FEED_ACTIVITY)
                        .id(notice.type() + ":" + notice.planId() + ":" + notice.actorId())
                        .data(FeedActivityNotice.of(notice), MediaType.APPLICATION_JSON));
            }
        });
    }

    public void dispatch(KudosNotice.Message notice) {
        forEach((userId, emitter) -> {
            if (userId.equals(notice.userId())) {
                send(emitter, SseEmitter.event().name(KUDOS).id("kudos:" + notice.planId() + ":" + notice.userId())
                        .data(KudosNotice.of(notice), MediaType.APPLICATION_JSON));
            }
        });
    }
}
