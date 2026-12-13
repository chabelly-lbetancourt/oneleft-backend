package es.upm.miw.oneleft.notifications.infrastructure.fcm;

import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.Notification;
import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.model.NearbyPlanNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.PlanCancellation;
import es.upm.miw.oneleft.notifications.domain.model.PlanReminder;
import es.upm.miw.oneleft.notifications.domain.port.out.DevicePushSender;
import es.upm.miw.oneleft.notifications.domain.port.out.PushSender.Result;
import es.upm.miw.oneleft.notifications.infrastructure.webpush.NoticeTexts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Output adapter: sends the notice to an Android device through Firebase Cloud Messaging. Android shows it as a system
 * notification with the app closed; when it is tapped, the app opens the plan of the {@code planId} of its data. The
 * texts are those of Web Push, in the language the device registered with.
 */
class FcmSender implements DevicePushSender {

    private static final Logger log = LoggerFactory.getLogger(FcmSender.class);
    /** As in Web Push: FCM keeps the message until the device is online, but never beyond the start of the plan. */
    private static final Duration MIN_TTL = Duration.ofMinutes(1);
    private static final Duration MAX_TTL = Duration.ofHours(12);

    /** What each kind of notice is in the data of the message, for the app. */
    static final String NEARBY_PLAN = "nearby-plan";
    static final String REMINDER = "reminder";
    static final String CANCELLATION = "cancellation";

    private final FcmClient client;
    private final Clock clock;

    /** @param client {@code null} when FCM is not configured */
    FcmSender(FcmClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    @Override
    public boolean enabled() {
        return client != null;
    }

    @Override
    public Result send(DeviceToken device, NearbyPlanNotice notice) {
        var language = device.language();
        return deliver(device, new Notice(NEARBY_PLAN, notice.planId(), NoticeTexts.title(notice, language),
                NoticeTexts.body(notice, language, clock.getZone()), "plan-" + notice.planId(), notice.startsAt()));
    }

    @Override
    public Result send(DeviceToken device, PlanReminder reminder) {
        var language = device.language();
        return deliver(device, new Notice(REMINDER, reminder.planId(), NoticeTexts.title(reminder, language),
                NoticeTexts.body(reminder, language, clock.getZone()), "plan-" + reminder.planId() + "-reminder",
                reminder.startsAt()));
    }

    @Override
    public Result send(DeviceToken device, PlanCancellation cancellation) {
        var language = device.language();
        // Same tag as the reminder: if it is still shown, the cancellation replaces it
        return deliver(device, new Notice(CANCELLATION, cancellation.planId(),
                NoticeTexts.title(cancellation, language), NoticeTexts.body(cancellation, language, clock.getZone()),
                "plan-" + cancellation.planId() + "-reminder", cancellation.startsAt()));
    }

    @Override
    public Result send(DeviceToken device, ParticipationNotice notice) {
        var language = device.language();
        var type = notice.kind().name().toLowerCase(Locale.ROOT).replace('_', '-');
        // Joins and departures of a plan share a tag: the organizer sees the latest change, not one per person
        var tag = "plan-" + notice.planId()
                + (notice.kind() == ParticipationNotice.Kind.SPOT_FREED ? "-spot" : "-people");
        return deliver(device, new Notice(type, notice.planId(), NoticeTexts.title(notice, language),
                NoticeTexts.body(notice, language, clock.getZone()), tag, notice.startsAt()));
    }

    /** What every notification carries: its kind and plan for the app, the texts and the tag that replaces it. */
    private record Notice(String type, UUID planId, String title, String body, String tag, Instant startsAt) {
    }

    private Result deliver(DeviceToken device, Notice notice) {
        if (client == null) {
            return Result.FAILED;
        }
        try {
            client.send(message(device.token(), notice));
            return Result.SENT;
        } catch (FirebaseMessagingException e) {
            var result = resultOf(e.getMessagingErrorCode());
            if (result == Result.FAILED) {
                // Never the token: it identifies the person's device
                log.warn("FCM send failed: {}", e.getMessagingErrorCode());
            }
            return result;
        } catch (RuntimeException e) {
            log.warn("FCM send failed: {}", e.getClass().getSimpleName());
            return Result.FAILED;
        }
    }

    private Message message(String token, Notice notice) {
        var ttl = Duration.between(clock.instant(), notice.startsAt());
        ttl = ttl.compareTo(MIN_TTL) < 0 ? MIN_TTL : ttl.compareTo(MAX_TTL) > 0 ? MAX_TTL : ttl;
        return Message.builder()
                .setToken(token)
                .setNotification(Notification.builder().setTitle(notice.title()).setBody(notice.body()).build())
                .putData("type", notice.type())
                .putData("planId", notice.planId().toString())
                .putData("url", "/plans/" + notice.planId())
                .setAndroidConfig(AndroidConfig.builder()
                        .setPriority(AndroidConfig.Priority.HIGH)
                        .setTtl(ttl.toMillis())
                        .setNotification(AndroidNotification.builder().setTag(notice.tag()).build())
                        .build())
                .build();
    }

    /**
     * The token is no longer valid when FCM says it is not registered (app uninstalled, data cleared), malformed or of
     * another Firebase project: the device is forgotten. Anything else (quota, FCM down) is transient.
     */
    static Result resultOf(MessagingErrorCode code) {
        if (code == null) {
            return Result.FAILED;
        }
        return switch (code) {
            case UNREGISTERED, INVALID_ARGUMENT, SENDER_ID_MISMATCH -> Result.GONE;
            default -> Result.FAILED;
        };
    }
}
