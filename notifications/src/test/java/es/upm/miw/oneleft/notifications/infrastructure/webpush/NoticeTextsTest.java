package es.upm.miw.oneleft.notifications.infrastructure.webpush;

import es.upm.miw.oneleft.notifications.domain.model.Activity;
import es.upm.miw.oneleft.notifications.domain.model.NearbyPlanNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice.Kind;
import es.upm.miw.oneleft.notifications.domain.model.PlanCancellation;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HU-068: a system notification can name every activity of the catalog, in both languages. */
class NoticeTextsTest {

    @Test
    void everyActivityHasANameInSpanishAndEnglish() {
        for (var activity : Activity.values()) {
            var notice = new NearbyPlanNotice(UUID.randomUUID(), UUID.randomUUID(), activity, "Plan", "Pistas",
                    Instant.parse("2026-11-16T17:00:00Z"), 1, 700);

            var spanish = NoticeTexts.body(notice, "es", ZoneId.of("Europe/Madrid"));
            var english = NoticeTexts.body(notice, "en", ZoneId.of("Europe/Madrid"));

            assertThat(spanish).as(activity.name()).doesNotContain("null");
            assertThat(english).as(activity.name()).doesNotContain("null");
        }
        assertThat(Arrays.stream(Activity.values())).hasSize(29);
    }

    @Test
    void theNewActivitiesAreNamedInTheLanguageOfTheSubscription() {
        var notice = new NearbyPlanNotice(UUID.randomUUID(), UUID.randomUUID(), Activity.MUSEUMS_EXHIBITIONS, "Visita",
                "Prado", Instant.parse("2026-11-16T17:00:00Z"), 2, 1500);

        assertThat(NoticeTexts.body(notice, "es", ZoneId.of("Europe/Madrid"))).startsWith("Museos y exposiciones a las");
        assertThat(NoticeTexts.body(notice, "en", ZoneId.of("Europe/Madrid"))).startsWith("Museums and exhibitions at");
    }

    @Test
    void aCancellationSaysWhetherTheOrganizerDecidedItOrTheMinimumWasNotReached() {
        var zone = ZoneId.of("Europe/Madrid");
        var byOrganizer = new PlanCancellation(UUID.randomUUID(), "Pádel", "Pistas",
                Instant.parse("2026-11-16T17:00:00Z"), List.of(), true);
        var forTheMinimum = new PlanCancellation(UUID.randomUUID(), "Pádel", "Pistas",
                Instant.parse("2026-11-16T17:00:00Z"), List.of());

        assertThat(NoticeTexts.body(byOrganizer, "es", zone))
                .isEqualTo("Quien lo organizaba lo ha cancelado. Era a las 18:00 · Pistas.");
        assertThat(NoticeTexts.body(byOrganizer, "en", zone))
                .isEqualTo("Its organizer cancelled it. It was at 18:00 · Pistas.");
        assertThat(NoticeTexts.body(forTheMinimum, "es", zone)).startsWith("No se llegó al mínimo");
        assertThat(NoticeTexts.body(forTheMinimum, "en", zone)).startsWith("Not enough people joined");
    }

    @Test
    void theOrganizerIsToldWhoJoinedAndHowManySpotsAreLeft() {
        var zone = ZoneId.of("Europe/Madrid");

        assertThat(NoticeTexts.title(participation(Kind.JOINED, "Diego", null, 2), "es"))
                .isEqualTo("Nueva persona en tu plan: Pádel");
        assertThat(NoticeTexts.body(participation(Kind.JOINED, "Diego", null, 2), "es", zone))
                .isEqualTo("Diego se ha apuntado. Faltan 2.");
        assertThat(NoticeTexts.body(participation(Kind.JOINED, "Diego", null, 1), "es", zone))
                .isEqualTo("Diego se ha apuntado. Falta 1.");
        assertThat(NoticeTexts.title(participation(Kind.JOINED, "Diego", null, 0), "en"))
                .isEqualTo("Someone joined: Pádel");
        assertThat(NoticeTexts.body(participation(Kind.JOINED, "Diego", null, 0), "en", zone))
                .isEqualTo("Diego joined. The plan is full.");
        assertThat(NoticeTexts.body(participation(Kind.JOINED, null, null, 3), "en", zone))
                .isEqualTo("Someone joined. 3 spots left.");
    }

    @Test
    void theOrganizerIsToldWhoLeftAndWhoCameInFromTheWaitingList() {
        var zone = ZoneId.of("Europe/Madrid");

        assertThat(NoticeTexts.title(participation(Kind.LEFT, "Diego", "Lucía", 0), "es"))
                .isEqualTo("Alguien ha salido: Pádel");
        assertThat(NoticeTexts.body(participation(Kind.LEFT, "Diego", "Lucía", 0), "es", zone))
                .isEqualTo("Diego ha salido y Lucía entra desde la lista de espera.");
        assertThat(NoticeTexts.body(participation(Kind.LEFT, "Diego", "Lucía", 0), "en", zone))
                .isEqualTo("Diego left and Lucía came in from the waiting list.");
        assertThat(NoticeTexts.title(participation(Kind.LEFT, "Diego", null, 1), "en"))
                .isEqualTo("Someone left: Pádel");
        assertThat(NoticeTexts.body(participation(Kind.LEFT, "", null, 1), "es", zone))
                .isEqualTo("Alguien ha salido. Falta 1.");
        assertThat(NoticeTexts.body(participation(Kind.LEFT, "Diego", null, 1), "en", zone))
                .isEqualTo("Diego left. 1 spot left.");
    }

    @Test
    void whoeverWasWaitingIsToldThatTheSpotIsTheirs() {
        var zone = ZoneId.of("Europe/Madrid");

        assertThat(NoticeTexts.title(participation(Kind.SPOT_FREED, null, null, 0), "es"))
                .isEqualTo("Tienes plaza: Pádel");
        assertThat(NoticeTexts.body(participation(Kind.SPOT_FREED, null, null, 0), "es", zone))
                .isEqualTo("Se ha liberado una plaza y es tuya. Empieza a las 18:00.");
        assertThat(NoticeTexts.title(participation(Kind.SPOT_FREED, null, null, 0), "en"))
                .isEqualTo("You have a spot: Pádel");
        assertThat(NoticeTexts.body(participation(Kind.SPOT_FREED, null, null, 0), "en", zone))
                .isEqualTo("A spot was freed and it is yours. It starts at 18:00.");
    }

    private static ParticipationNotice participation(Kind kind, String person, String promoted, int freeSpots) {
        return new ParticipationNotice(kind, UUID.randomUUID(), UUID.randomUUID(), "Pádel",
                Instant.parse("2026-11-16T17:00:00Z"), person, promoted, freeSpots);
    }
}
