package es.upm.miw.oneleft.notifications.domain.port.out;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;

import java.util.List;
import java.util.UUID;

public interface DeviceTokenRepository {

    /** Saves the device as registered now; a token that belonged to another person moves to this one. */
    void save(DeviceToken device);

    List<DeviceToken> findByUser(UUID userId);

    /** Forgets the devices of the person beyond the {@code max} registered most recently. */
    void keepNewest(UUID userId, int max);

    void delete(String token);

    void delete(UUID userId, String token);
}
