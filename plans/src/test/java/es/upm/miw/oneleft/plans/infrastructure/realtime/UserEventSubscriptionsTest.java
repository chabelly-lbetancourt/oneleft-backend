package es.upm.miw.oneleft.plans.infrastructure.realtime;

import es.upm.miw.oneleft.plans.domain.model.Activity;
import es.upm.miw.oneleft.plans.domain.model.PlanJoined;
import es.upm.miw.oneleft.plans.domain.model.PlanLeftEvent;
import es.upm.miw.oneleft.plans.domain.model.ArrivalStatus;
import es.upm.miw.oneleft.plans.domain.model.PlanArrival;
import es.upm.miw.oneleft.plans.domain.model.PlanCancelled;
import es.upm.miw.oneleft.plans.domain.model.PlanCheckedIn;
import es.upm.miw.oneleft.plans.domain.model.PlanNeedsChanged;
import es.upm.miw.oneleft.plans.domain.model.PlanReminder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserEventSubscriptionsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final UserEventSubscriptions subscriptions = new UserEventSubscriptions(meters);

    @Test
    void countsTheConnectedUsersAndForgetsTheOnesThatAreGone() {
        var organizer = UUID.randomUUID();
        subscriptions.subscribe(organizer).complete();
        subscriptions.subscribe(UUID.randomUUID());
        assertThat(meters.get("oneleft.plans.user.subscriptions").gauge().value()).isEqualTo(2);

        subscriptions.dispatch(new PlanJoined(UUID.randomUUID(), organizer, "Padel", Activity.PADEL, Instant.now(),
                UUID.randomUUID(), "Lucía", 0, true, Instant.now()));

        assertThat(subscriptions.size()).isEqualTo(1);
    }

    @Test
    void theNoticeCarriesWhatTheOrganizerNeeds() {
        var event = new PlanJoined(UUID.randomUUID(), UUID.randomUUID(), "Padel", Activity.PADEL, Instant.now(),
                UUID.randomUUID(), "Lucía", 1, false, Instant.now());
        assertThat(PlanJoinedNotice.of(event))
                .isEqualTo(new PlanJoinedNotice(event.planId(), "Padel", "Lucía", 1, false));
    }

    @Test
    void aDepartureIsToldToTheOrganizerAndToWhoeverTookTheSpot() {
        var organizer = UUID.randomUUID();
        var promoted = UUID.randomUUID();
        subscriptions.subscribe(organizer);
        subscriptions.subscribe(UUID.randomUUID());
        // Whoever took the spot closed the app: the stream is found broken when writing to it and forgotten
        subscriptions.subscribe(promoted).complete();

        subscriptions.dispatch(new PlanLeftEvent(UUID.randomUUID(), organizer, "Padel", Activity.PADEL,
                Instant.now(), UUID.randomUUID(), "Lucía", promoted, "Diego", 0, true, Instant.now()));

        assertThat(subscriptions.size()).isEqualTo(2);
    }

    @Test
    void theDepartureNoticesCarryWhatEachPersonNeeds() {
        var event = new PlanLeftEvent(UUID.randomUUID(), UUID.randomUUID(), "Padel", Activity.PADEL,
                Instant.now(), UUID.randomUUID(), "Lucía", UUID.randomUUID(), "Diego", 0, true, Instant.now());
        assertThat(PlanLeftNotice.of(event))
                .isEqualTo(new PlanLeftNotice(event.planId(), "Padel", "Lucía", "Diego", 0, true));
        assertThat(SpotFreedNotice.of(event)).isEqualTo(new SpotFreedNotice(event.planId(), "Padel"));
    }

    @Test
    void aNearbyPlanIsToldOnlyToThePersonItIsFor() {
        var lucia = UUID.randomUUID();
        var other = UUID.randomUUID();
        subscriptions.subscribe(other);
        // Lucía closed the app: writing to her stream fails and it is forgotten; the other stream is untouched
        subscriptions.subscribe(lucia).complete();

        subscriptions.dispatch(new PlanNearbyNotice.Message(lucia, UUID.randomUUID(), "PADEL", "Pádel", "Pistas",
                Instant.now(), 1, 700));

        assertThat(subscriptions.size()).isEqualTo(1);
    }

    @Test
    void theNearbyNoticeCarriesWhatTheAppShows() {
        var message = new PlanNearbyNotice.Message(UUID.randomUUID(), UUID.randomUUID(), "PADEL", "Pádel", "Pistas",
                Instant.parse("2026-11-16T17:20:00Z"), 1, 700);
        assertThat(PlanNearbyNotice.of(message)).isEqualTo(new PlanNearbyNotice(message.planId(), "PADEL", "Pádel",
                "Pistas", message.startsAt(), 1, 700));
    }

    @Test
    void aReminderReachesEveryoneInThePlanAndNobodyElse() {
        var organizer = UUID.randomUUID();
        var lucia = UUID.randomUUID();
        // Streams found broken are forgotten when written to: only the recipients' streams are written
        subscriptions.subscribe(organizer).complete();
        subscriptions.subscribe(lucia).complete();
        subscriptions.subscribe(UUID.randomUUID()).complete();

        subscriptions.dispatch(new PlanReminder(UUID.randomUUID(), "Padel", "Courts",
                Instant.parse("2026-11-16T17:20:00Z"), List.of(organizer, lucia), Instant.now()));

        assertThat(subscriptions.size()).isEqualTo(1);
    }

    @Test
    void theReminderNoticeCarriesWhatTheAppShows() {
        var event = new PlanReminder(UUID.randomUUID(), "Padel", "Courts", Instant.parse("2026-11-16T17:20:00Z"),
                List.of(UUID.randomUUID()), Instant.now());
        assertThat(PlanReminderNotice.of(event))
                .isEqualTo(new PlanReminderNotice(event.planId(), "Padel", "Courts", event.startsAt()));
    }

    @Test
    void aCancellationReachesEveryoneInThePlanAndNobodyElse() {
        var organizer = UUID.randomUUID();
        var lucia = UUID.randomUUID();
        subscriptions.subscribe(organizer).complete();
        subscriptions.subscribe(lucia).complete();
        subscriptions.subscribe(UUID.randomUUID()).complete();

        subscriptions.dispatch(new PlanCancelled(UUID.randomUUID(), UUID.randomUUID(), "Padel", "Courts",
                Instant.parse("2026-11-16T17:20:00Z"), PlanCancelled.Reason.MINIMUM_NOT_REACHED,
                List.of(organizer, lucia), Instant.now()));

        assertThat(subscriptions.size()).isEqualTo(1);
    }

    @Test
    void theCancellationNoticeCarriesWhatTheAppShows() {
        var event = new PlanCancelled(UUID.randomUUID(), UUID.randomUUID(), "Padel", "Courts",
                Instant.parse("2026-11-16T17:20:00Z"),
                PlanCancelled.Reason.MINIMUM_NOT_REACHED, List.of(UUID.randomUUID()), Instant.now());
        assertThat(PlanCancelledNotice.of(event)).isEqualTo(new PlanCancelledNotice(event.planId(), "Padel",
                "Courts", event.startsAt(), PlanCancelled.Reason.MINIMUM_NOT_REACHED));
    }

    @Test
    void anArrivalReachesTheRestOfTheGroupAndNobodyElse() {
        var organizer = UUID.randomUUID();
        subscriptions.subscribe(organizer).complete();
        subscriptions.subscribe(UUID.randomUUID()).complete();

        subscriptions.dispatch(new PlanArrival(UUID.randomUUID(), "Padel", UUID.randomUUID(), "Lucía",
                ArrivalStatus.LATE, 10, List.of(organizer), Instant.now()));

        assertThat(subscriptions.size()).isEqualTo(1);
    }

    @Test
    void theArrivalNoticeCarriesWhatTheAppShows() {
        var event = new PlanArrival(UUID.randomUUID(), "Padel", UUID.randomUUID(), "Lucía", ArrivalStatus.LATE, 10,
                List.of(UUID.randomUUID()), Instant.now());
        assertThat(PlanArrivalNotice.of(event))
                .isEqualTo(new PlanArrivalNotice(event.planId(), "Padel", "Lucía", ArrivalStatus.LATE, 10));
    }

    @Test
    void aCheckInReachesTheRestOfTheGroupAndNobodyElse() {
        var organizer = UUID.randomUUID();
        subscriptions.subscribe(organizer).complete();
        subscriptions.subscribe(UUID.randomUUID()).complete();

        subscriptions.dispatch(new PlanCheckedIn(UUID.randomUUID(), "Padel", UUID.randomUUID(), "Lucía",
                List.of(organizer), Instant.now()));

        assertThat(subscriptions.size()).isEqualTo(1);
    }

    @Test
    void theCheckInNoticeCarriesWhatTheAppShows() {
        var event = new PlanCheckedIn(UUID.randomUUID(), "Padel", UUID.randomUUID(), "Lucía",
                List.of(UUID.randomUUID()), Instant.now());
        assertThat(PlanCheckInNotice.of(event)).isEqualTo(new PlanCheckInNotice(event.planId(), "Padel", "Lucía"));
    }

    @Test
    void aChangeOfTheNeedsReachesTheParticipantsAndNobodyElse() {
        var lucia = UUID.randomUUID();
        subscriptions.subscribe(lucia).complete();
        subscriptions.subscribe(UUID.randomUUID()).complete();

        subscriptions.dispatch(new PlanNeedsChanged(UUID.randomUUID(), "Padel", List.of(lucia), Instant.now()));

        assertThat(subscriptions.size()).isEqualTo(1);
    }

    @Test
    void theNeedsNoticeCarriesWhatTheAppShows() {
        var event = new PlanNeedsChanged(UUID.randomUUID(), "Padel", List.of(UUID.randomUUID()), Instant.now());
        assertThat(PlanNeedsNotice.of(event)).isEqualTo(new PlanNeedsNotice(event.planId(), "Padel"));
    }

    @Test
    void aBadgeIsToldOnlyToWhoEarnedIt() {
        var lucia = UUID.randomUUID();
        subscriptions.subscribe(UUID.randomUUID());
        subscriptions.subscribe(lucia).complete();
        var notice = new BadgeEarnedNotice.Message(lucia, "ALWAYS_PUNCTUAL", Instant.now());

        subscriptions.dispatch(notice);

        assertThat(subscriptions.size()).isEqualTo(1);
        assertThat(BadgeEarnedNotice.of(notice)).isEqualTo(new BadgeEarnedNotice("ALWAYS_PUNCTUAL",
                notice.earnedAt()));
    }

    @Test
    void newActivityIsToldOnlyToTheFollowerItIsFor() {
        var lucia = UUID.randomUUID();
        subscriptions.subscribe(UUID.randomUUID());
        subscriptions.subscribe(lucia).complete();
        var notice = new FeedActivityNotice.Message(lucia, UUID.randomUUID(), "Ana", "JOINED", UUID.randomUUID(),
                "Pádel 2 contra 2", Instant.now());

        subscriptions.dispatch(notice);

        assertThat(subscriptions.size()).isEqualTo(1);
        assertThat(FeedActivityNotice.of(notice)).isEqualTo(new FeedActivityNotice(notice.actorId(), "Ana", "JOINED",
                notice.planId(), "Pádel 2 contra 2", notice.occurredAt()));
    }

    @Test
    void aKudosIsToldOnlyToWhoeverReceivesIt() {
        var lucia = UUID.randomUUID();
        subscriptions.subscribe(UUID.randomUUID());
        subscriptions.subscribe(lucia).complete();
        var notice = new KudosNotice.Message(lucia, "Ana", "GOOD_VIBES", UUID.randomUUID(), Instant.now());

        subscriptions.dispatch(notice);

        assertThat(subscriptions.size()).isEqualTo(1);
        assertThat(KudosNotice.of(notice))
                .isEqualTo(new KudosNotice("Ana", "GOOD_VIBES", notice.planId(), notice.givenAt()));
    }
}
