package es.upm.miw.oneleft.notifications.infrastructure.fcm;

import com.google.api.client.json.gson.GsonFactory;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import es.upm.miw.oneleft.notifications.domain.model.Activity;
import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.model.NearbyPlanNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice.Kind;
import es.upm.miw.oneleft.notifications.domain.model.PlanCancellation;
import es.upm.miw.oneleft.notifications.domain.model.PlanReminder;
import es.upm.miw.oneleft.notifications.domain.port.out.PushSender.Result;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** frontend#55: what an Android device gets through FCM, with the client of Firebase replaced (no call to Google). */
class FcmSenderTest {

    private static final Instant NOW = Instant.parse("2026-11-16T16:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("Europe/Madrid"));
    private static final String TOKEN = "dGVzdC1kZXZpY2U:APA91bExampleTokenForTheTestsOnly_0123456789";
    private static final UUID LUCIA = UUID.randomUUID();
    private static final UUID PLAN = UUID.randomUUID();
    private static final NearbyPlanNotice NOTICE = new NearbyPlanNotice(LUCIA, PLAN, Activity.PADEL,
            "Pádel 2 contra 2, falta uno", "Pistas de la Albufera", NOW.plus(Duration.ofMinutes(80)), 1, 700);

    private final List<Message> sent = new ArrayList<>();
    private final FcmSender sender = new FcmSender(sent::add, CLOCK);

    private static DeviceToken device(String language) {
        return new DeviceToken(LUCIA, TOKEN, language);
    }

    /** The message as FCM receives it (its JSON), since the SDK does not expose its fields. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> json(Message message) throws IOException {
        return JsonMapper.builder().build().readValue(GsonFactory.getDefaultInstance().toString(message), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> parent, String name) {
        return (Map<String, Object>) parent.get(name);
    }

    @Test
    void sendsTheNoticeWithThePlanToOpenInItsData() throws IOException {
        assertThat(sender.enabled()).isTrue();
        assertThat(sender.send(device("es"), NOTICE)).isEqualTo(Result.SENT);

        var message = json(sent.getFirst());
        assertThat(message).containsEntry("token", TOKEN);
        assertThat(child(message, "notification"))
                .containsEntry("title", "Plan cerca: Pádel 2 contra 2, falta uno")
                .containsEntry("body", "Pádel a las 18:20 · Pistas de la Albufera · a 0,7 km · Falta 1");
        assertThat(child(message, "data")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "type", "nearby-plan", "planId", PLAN.toString(), "url", "/plans/" + PLAN));
        var android = child(message, "android");
        assertThat(android).containsEntry("priority", "high").containsEntry("ttl", "4800s");
        assertThat(child(android, "notification")).containsEntry("tag", "plan-" + PLAN);
    }

    @Test
    void theReminderAndTheCancellationShareTheirTagInTheLanguageOfTheDevice() throws IOException {
        var startsAt = NOW.plus(Duration.ofMinutes(30));
        sender.send(device("en"), new PlanReminder(PLAN, "Pádel", "Pistas", startsAt, List.of(LUCIA)));
        sender.send(device("en"), new PlanCancellation(PLAN, "Pádel", "Pistas", startsAt, List.of(LUCIA), true));

        var reminder = json(sent.get(0));
        assertThat(child(reminder, "notification")).containsEntry("title", "Starting soon: Pádel");
        assertThat(child(reminder, "data")).containsEntry("type", "reminder");
        assertThat(child(child(reminder, "android"), "notification"))
                .containsEntry("tag", "plan-" + PLAN + "-reminder");
        var cancellation = json(sent.get(1));
        assertThat(child(cancellation, "notification")).containsEntry("title", "Plan cancelled: Pádel");
        assertThat(child(cancellation, "data")).containsEntry("type", "cancellation");
        assertThat(child(child(cancellation, "android"), "notification"))
                .containsEntry("tag", "plan-" + PLAN + "-reminder");
    }

    @Test
    void joinsAndDeparturesShareATagAndTheSpotOfTheWaitingListHasItsOwn() throws IOException {
        var startsAt = NOW.plus(Duration.ofHours(1));
        sender.send(device("es"), new ParticipationNotice(Kind.JOINED, LUCIA, PLAN, "Pádel", startsAt, "Diego",
                null, 1));
        sender.send(device("es"), new ParticipationNotice(Kind.LEFT, LUCIA, PLAN, "Pádel", startsAt, "Diego",
                "Ana", 0));
        sender.send(device("es"), new ParticipationNotice(Kind.SPOT_FREED, LUCIA, PLAN, "Pádel", startsAt, null,
                null, 0));

        var joined = json(sent.get(0));
        assertThat(child(joined, "notification")).containsEntry("title", "Nueva persona en tu plan: Pádel")
                .containsEntry("body", "Diego se ha apuntado. Falta 1.");
        assertThat(child(joined, "data")).containsEntry("type", "joined").containsEntry("planId", PLAN.toString());
        assertThat(child(child(joined, "android"), "notification")).containsEntry("tag", "plan-" + PLAN + "-people");
        var left = json(sent.get(1));
        assertThat(child(left, "data")).containsEntry("type", "left");
        assertThat(child(child(left, "android"), "notification")).containsEntry("tag", "plan-" + PLAN + "-people");
        var spot = json(sent.get(2));
        assertThat(child(spot, "notification")).containsEntry("title", "Tienes plaza: Pádel")
                .containsEntry("body", "Se ha liberado una plaza y es tuya. Empieza a las 18:00.");
        assertThat(child(spot, "data")).containsEntry("type", "spot-freed").containsEntry("url", "/plans/" + PLAN);
        assertThat(child(child(spot, "android"), "notification")).containsEntry("tag", "plan-" + PLAN + "-spot");
    }

    @Test
    void theMessageExpiresWithinLimitsAroundTheStartOfThePlan() throws IOException {
        sender.send(device("es"), withStart(NOW.plusSeconds(10)));
        sender.send(device("es"), withStart(NOW.plus(Duration.ofDays(1))));
        sender.send(device("es"), withStart(NOW.plus(Duration.ofDays(3))));

        assertThat(child(json(sent.get(0)), "android")).containsEntry("ttl", "60s");
        // Plans start up to 48 h ahead (#169): the message lasts until the start, and never beyond 48 h
        assertThat(child(json(sent.get(1)), "android")).containsEntry("ttl", "86400s");
        assertThat(child(json(sent.get(2)), "android")).containsEntry("ttl", "172800s");
    }

    @Test
    void theTokensThatFcmNoLongerAcceptsAreGoneAndTheRestAreTransient() throws Exception {
        for (var code : List.of(MessagingErrorCode.UNREGISTERED, MessagingErrorCode.INVALID_ARGUMENT,
                MessagingErrorCode.SENDER_ID_MISMATCH)) {
            assertThat(failingWith(code).send(device("es"), NOTICE)).as(code.name()).isEqualTo(Result.GONE);
        }
        for (var code : List.of(MessagingErrorCode.UNAVAILABLE, MessagingErrorCode.QUOTA_EXCEEDED,
                MessagingErrorCode.INTERNAL, MessagingErrorCode.THIRD_PARTY_AUTH_ERROR)) {
            assertThat(failingWith(code).send(device("es"), NOTICE)).as(code.name()).isEqualTo(Result.FAILED);
        }
        assertThat(failingWith(null).send(device("es"), NOTICE)).as("without a code").isEqualTo(Result.FAILED);
    }

    @Test
    void anUnexpectedErrorOfTheClientDoesNotReachTheCaller() {
        var broken = new FcmSender(message -> {
            throw new IllegalStateException("network down");
        }, CLOCK);

        assertThat(broken.send(device("es"), NOTICE)).isEqualTo(Result.FAILED);
    }

    @Test
    void withoutCredentialsFcmIsOff() {
        var off = new FcmSender(null, CLOCK);

        assertThat(off.enabled()).isFalse();
        assertThat(off.send(device("es"), NOTICE)).isEqualTo(Result.FAILED);
    }

    /** The SDK does not let anyone else build its exception: a mock gives it the error code of FCM. */
    private static FcmSender failingWith(MessagingErrorCode code) {
        var error = mock(FirebaseMessagingException.class);
        when(error.getMessagingErrorCode()).thenReturn(code);
        return new FcmSender(message -> {
            throw error;
        }, CLOCK);
    }

    private static NearbyPlanNotice withStart(Instant startsAt) {
        return new NearbyPlanNotice(LUCIA, PLAN, Activity.PADEL, "Pádel", "Pistas", startsAt, 1, 700);
    }
}
