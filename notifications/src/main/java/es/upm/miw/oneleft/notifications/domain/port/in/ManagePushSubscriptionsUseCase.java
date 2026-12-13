package es.upm.miw.oneleft.notifications.domain.port.in;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.model.PushSubscription;

import java.util.UUID;

/**
 * Browsers (Web Push) and Android devices (Firebase Cloud Messaging) that receive the notices as system notifications.
 */
public interface ManagePushSubscriptionsUseCase {

    /** Most devices a person keeps: registering one more forgets the one registered longest ago. */
    int MAX_DEVICES = 5;

    void subscribe(PushSubscription subscription);

    void unsubscribe(UUID userId, String endpoint);

    /** Registers the device for the person; a token that belonged to someone else (another session) moves to them. */
    void registerDevice(DeviceToken device);

    void unregisterDevice(UUID userId, String token);
}
