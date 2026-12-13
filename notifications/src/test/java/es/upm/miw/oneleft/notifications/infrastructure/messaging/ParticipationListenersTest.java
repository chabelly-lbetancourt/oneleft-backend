package es.upm.miw.oneleft.notifications.infrastructure.messaging;

import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice.Kind;
import es.upm.miw.oneleft.notifications.domain.port.in.TrackAcceptanceUseCase;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** frontend#55: the events of the plans service become notices for the Android devices. */
class ParticipationListenersTest {

    private static final UUID PLAN = UUID.randomUUID();
    private static final UUID ANA = UUID.randomUUID();
    private static final UUID DIEGO = UUID.randomUUID();
    private static final UUID LUCIA = UUID.randomUUID();
    private static final Instant STARTS_AT = Instant.parse("2026-11-16T17:20:00Z");

    private final List<ParticipationNotice> notified = new ArrayList<>();
    private final List<String> tracked = new ArrayList<>();

    private final TrackAcceptanceUseCase tracker = new TrackAcceptanceUseCase() {
        @Override
        public void joined(UUID planId, UUID userId, boolean full, Instant at) {
            tracked.add("joined:" + userId + ":" + full);
        }

        @Override
        public void closed(UUID planId) {
            tracked.add("closed");
        }
    };

    @Test
    void aJoinIsStillTrackedAndTheOrganizerIsNotified() {
        var listener = new PlanJoinedListener(tracker, notice -> {
            notified.add(notice);
            return 1;
        });

        listener.onPlanJoined(new PlanJoinedMessage(PLAN, ANA, "Pádel", STARTS_AT, DIEGO, "Diego", 0, true, null));

        assertThat(tracked).containsExactly("joined:" + DIEGO + ":true");
        assertThat(notified).extracting(ParticipationNotice::kind, ParticipationNotice::recipientId)
                .containsExactly(tuple(Kind.JOINED, ANA));
    }

    @Test
    void aDepartureNotifiesTheOrganizerAndWhoeverHasTheSpot() {
        var listener = new PlanLeftListener(notice -> {
            notified.add(notice);
            return 1;
        });

        listener.onPlanLeft(new PlanLeftMessage(PLAN, ANA, "Pádel", STARTS_AT, DIEGO, "Diego", LUCIA, "Lucía", 0));

        assertThat(notified).extracting(ParticipationNotice::recipientId).containsExactly(ANA, LUCIA);
    }
}
