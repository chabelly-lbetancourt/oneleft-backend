package es.upm.miw.oneleft.notifications.infrastructure.messaging;

import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** frontend#55: who is told what when someone joins or leaves a plan. */
class ParticipationMessagesTest {

    private static final UUID PLAN = UUID.randomUUID();
    private static final UUID ANA = UUID.randomUUID();
    private static final UUID DIEGO = UUID.randomUUID();
    private static final UUID LUCIA = UUID.randomUUID();
    private static final Instant STARTS_AT = Instant.parse("2026-11-16T17:20:00Z");

    @Test
    void theOrganizerIsToldWhoJoined() {
        var joined = new PlanJoinedMessage(PLAN, ANA, "Pádel", STARTS_AT, DIEGO, "Diego", 1, false, STARTS_AT);

        assertThat(joined.toNotices()).containsExactly(new ParticipationNotice(Kind.JOINED, ANA, PLAN, "Pádel",
                STARTS_AT, "Diego", null, 1));
    }

    @Test
    void anEventOfBeforeTheOrganizerWasSentTellsNobody() {
        assertThat(new PlanJoinedMessage(PLAN, null, null, null, DIEGO, null, 0, true, null).toNotices()).isEmpty();
        assertThat(new PlanJoinedMessage(PLAN, ANA, "Pádel", STARTS_AT, ANA, "Ana", 1, false, null).toNotices())
                .as("never about themselves").isEmpty();
    }

    @Test
    void whenSomeoneLeavesTheOrganizerIsToldAndWhoeverWasWaitingHasTheSpot() {
        var left = new PlanLeftMessage(PLAN, ANA, "Pádel", STARTS_AT, DIEGO, "Diego", LUCIA, "Lucía", 0);

        assertThat(left.toNotices()).containsExactly(
                new ParticipationNotice(Kind.LEFT, ANA, PLAN, "Pádel", STARTS_AT, "Diego", "Lucía", 0),
                new ParticipationNotice(Kind.SPOT_FREED, LUCIA, PLAN, "Pádel", STARTS_AT, null, null, 0));
    }

    @Test
    void withNobodyWaitingOnlyTheOrganizerIsTold() {
        var left = new PlanLeftMessage(PLAN, ANA, "Pádel", STARTS_AT, DIEGO, "Diego", null, null, 1);

        assertThat(left.toNotices()).extracting(ParticipationNotice::kind).containsExactly(Kind.LEFT);
        assertThat(new PlanLeftMessage(PLAN, ANA, "Pádel", null, DIEGO, "Diego", null, null, 1).toNotices())
                .as("an incomplete event").isEmpty();
    }
}
