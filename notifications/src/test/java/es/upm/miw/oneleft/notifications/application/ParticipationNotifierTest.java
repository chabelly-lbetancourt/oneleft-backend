package es.upm.miw.oneleft.notifications.application;

import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static es.upm.miw.oneleft.notifications.application.DeviceNotificationsTest.device;
import static es.upm.miw.oneleft.notifications.application.DeviceNotificationsTest.token;
import static org.assertj.core.api.Assertions.assertThat;

/** frontend#55: who joined or left a plan, and the spot of the waiting list, reach the recipient's Android devices. */
class ParticipationNotifierTest {

    private static final UUID ANA = UUID.randomUUID();
    private static final UUID LUCIA = UUID.randomUUID();
    private static final Instant STARTS_AT = Instant.parse("2026-11-16T17:20:00Z");

    private final DeviceNotificationsTest.Devices devices = new DeviceNotificationsTest.Devices();
    private final DeviceNotificationsTest.DevicePush push = new DeviceNotificationsTest.DevicePush();
    private final ParticipationNotifier notifier = new ParticipationNotifier(new DeviceNotifications(devices, push));

    private static ParticipationNotice notice(Kind kind, UUID recipientId) {
        return new ParticipationNotice(kind, recipientId, UUID.randomUUID(), "Pádel", STARTS_AT, "Diego", null, 1);
    }

    @Test
    void onlyTheRecipientGetsTheNotice() {
        devices.save(device(ANA, "ana"));
        devices.save(device(LUCIA, "lucia"));

        assertThat(notifier.notifyParticipation(notice(Kind.JOINED, ANA))).isEqualTo(1);
        assertThat(notifier.notifyParticipation(notice(Kind.SPOT_FREED, LUCIA))).isEqualTo(1);

        assertThat(push.sent).containsExactly("joined:" + token("ana"), "spot_freed:" + token("lucia"));
    }

    @Test
    void withoutDevicesNothingIsSent() {
        assertThat(notifier.notifyParticipation(notice(Kind.LEFT, ANA))).isZero();
        assertThat(push.sent).isEmpty();
    }
}
