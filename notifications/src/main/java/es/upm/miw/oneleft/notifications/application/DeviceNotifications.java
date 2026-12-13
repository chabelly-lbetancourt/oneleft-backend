package es.upm.miw.oneleft.notifications.application;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.model.NearbyPlanNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.PlanCancellation;
import es.upm.miw.oneleft.notifications.domain.model.PlanReminder;
import es.upm.miw.oneleft.notifications.domain.port.out.DevicePushSender;
import es.upm.miw.oneleft.notifications.domain.port.out.DeviceTokenRepository;
import es.upm.miw.oneleft.notifications.domain.port.out.PushSender.Result;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Function;

/**
 * Sends a notice to every Android device of a person (frontend#55) and forgets the tokens that FCM no longer accepts
 * (app uninstalled, data cleared...). Shared by every notice that also goes to the browsers.
 */
@Component
public class DeviceNotifications {

    private final DeviceTokenRepository devices;
    private final DevicePushSender sender;

    public DeviceNotifications(DeviceTokenRepository devices, DevicePushSender sender) {
        this.devices = devices;
        this.sender = sender;
    }

    /** @return how many devices got the notice */
    public int send(UUID userId, NearbyPlanNotice notice) {
        return send(userId, device -> sender.send(device, notice));
    }

    public int send(UUID userId, PlanReminder reminder) {
        return send(userId, device -> sender.send(device, reminder));
    }

    public int send(UUID userId, PlanCancellation cancellation) {
        return send(userId, device -> sender.send(device, cancellation));
    }

    public int send(UUID userId, ParticipationNotice notice) {
        return send(userId, device -> sender.send(device, notice));
    }

    private int send(UUID userId, Function<DeviceToken, Result> push) {
        if (!sender.enabled()) {
            return 0;
        }
        var sent = 0;
        for (var device : devices.findByUser(userId)) {
            var result = push.apply(device);
            if (result == Result.SENT) {
                sent++;
            } else if (result == Result.GONE) {
                devices.delete(device.token());
            }
        }
        return sent;
    }
}
