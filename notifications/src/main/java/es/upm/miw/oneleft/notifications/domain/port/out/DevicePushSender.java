package es.upm.miw.oneleft.notifications.domain.port.out;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.model.NearbyPlanNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.PlanCancellation;
import es.upm.miw.oneleft.notifications.domain.model.PlanReminder;
import es.upm.miw.oneleft.notifications.domain.port.out.PushSender.Result;

/**
 * Sends a notice as a system notification of an Android device (Firebase Cloud Messaging), even with the app closed.
 * The results mean the same as for {@link PushSender}: {@link Result#GONE} when the token is no longer valid.
 */
public interface DevicePushSender {

    /** Whether FCM is configured (service account). Without it, the app only gets the notices while it is open. */
    boolean enabled();

    Result send(DeviceToken device, NearbyPlanNotice notice);

    Result send(DeviceToken device, PlanReminder reminder);

    Result send(DeviceToken device, PlanCancellation cancellation);

    Result send(DeviceToken device, ParticipationNotice notice);
}
