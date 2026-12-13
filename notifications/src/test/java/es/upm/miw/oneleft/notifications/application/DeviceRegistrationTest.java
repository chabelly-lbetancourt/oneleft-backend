package es.upm.miw.oneleft.notifications.application;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.port.in.ManagePushSubscriptionsUseCase;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static es.upm.miw.oneleft.notifications.application.DeviceNotificationsTest.device;
import static es.upm.miw.oneleft.notifications.application.DeviceNotificationsTest.token;
import static org.assertj.core.api.Assertions.assertThat;

/** frontend#55: each person registers the Android devices that get the notices. */
class DeviceRegistrationTest {

    private static final UUID LUCIA = UUID.randomUUID();
    private static final UUID DIEGO = UUID.randomUUID();

    private final DeviceNotificationsTest.Devices devices = new DeviceNotificationsTest.Devices();
    private final PreferencesService service = new PreferencesService(new NearbyPlanNotifierTest.Preferences(),
            new NearbyPlanNotifierTest.Subscriptions(), devices);

    @Test
    void aPersonRegistersADeviceAndOnlyTheyCanUnregisterIt() {
        service.registerDevice(device(LUCIA, "lucia"));

        service.unregisterDevice(DIEGO, token("lucia"));
        assertThat(devices.findByUser(LUCIA)).as("only its owner can remove it").hasSize(1);
        service.unregisterDevice(LUCIA, token("lucia"));
        assertThat(devices.findByUser(LUCIA)).isEmpty();
    }

    @Test
    void theTokenMovesToWhoeverSignsInOnTheSamePhone() {
        service.registerDevice(device(LUCIA, "shared-phone"));

        service.registerDevice(new DeviceToken(DIEGO, token("shared-phone"), "en"));

        assertThat(devices.findByUser(LUCIA)).isEmpty();
        assertThat(devices.findByUser(DIEGO)).singleElement()
                .satisfies(device -> assertThat(device.language()).isEqualTo("en"));
    }

    @Test
    void eachPersonKeepsTheDevicesRegisteredMostRecently() {
        for (var index = 0; index <= ManagePushSubscriptionsUseCase.MAX_DEVICES; index++) {
            service.registerDevice(device(LUCIA, "phone" + index));
        }
        assertThat(devices.findByUser(LUCIA)).hasSize(ManagePushSubscriptionsUseCase.MAX_DEVICES)
                .extracting(DeviceToken::token).doesNotContain(token("phone0"));

        // Registering it again (every time the app starts) makes it the newest
        service.registerDevice(device(LUCIA, "phone1"));
        service.registerDevice(device(LUCIA, "phone6"));

        assertThat(devices.findByUser(LUCIA)).extracting(DeviceToken::token)
                .contains(token("phone1"), token("phone6")).doesNotContain(token("phone2"));
    }
}
