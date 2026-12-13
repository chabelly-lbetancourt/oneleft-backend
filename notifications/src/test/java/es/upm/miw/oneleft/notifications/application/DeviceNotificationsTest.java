package es.upm.miw.oneleft.notifications.application;

import es.upm.miw.oneleft.notifications.domain.model.Activity;
import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.model.NearbyPlanNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.PlanCancellation;
import es.upm.miw.oneleft.notifications.domain.model.PlanReminder;
import es.upm.miw.oneleft.notifications.domain.port.out.DevicePushSender;
import es.upm.miw.oneleft.notifications.domain.port.out.DeviceTokenRepository;
import es.upm.miw.oneleft.notifications.domain.port.out.PushSender.Result;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** frontend#55: the notices reach every Android device of the person, and the dead tokens are forgotten. */
class DeviceNotificationsTest {

    private static final UUID LUCIA = UUID.randomUUID();
    private static final UUID DIEGO = UUID.randomUUID();
    private static final ParticipationNotice JOINED = new ParticipationNotice(ParticipationNotice.Kind.JOINED, LUCIA,
            UUID.randomUUID(), "Pádel", Instant.parse("2026-11-16T17:20:00Z"), "Diego", null, 1);

    private final Devices devices = new Devices();
    private final DevicePush push = new DevicePush();
    private final DeviceNotifications notifications = new DeviceNotifications(devices, push);

    /** A token with the shape of the ones FCM gives. */
    static String token(String name) {
        return name + ":APA91bExampleTokenForTheTestsOnly0123456789";
    }

    static DeviceToken device(UUID userId, String name) {
        return new DeviceToken(userId, token(name), "es");
    }

    @Test
    void everyDeviceOfThePersonGetsTheNotice() {
        devices.save(device(LUCIA, "lucia-phone"));
        devices.save(device(LUCIA, "lucia-tablet"));
        devices.save(device(DIEGO, "diego"));

        assertThat(notifications.send(LUCIA, JOINED)).isEqualTo(2);
        assertThat(push.sent).containsExactlyInAnyOrder("joined:" + token("lucia-phone"),
                "joined:" + token("lucia-tablet"));
    }

    @Test
    void forgetsTheTokensThatFcmNoLongerAcceptsAndKeepsThoseThatFailedForAWhile() {
        devices.save(device(LUCIA, "uninstalled"));
        devices.save(device(LUCIA, "offline"));
        push.gone.add(token("uninstalled"));
        push.failing.add(token("offline"));

        assertThat(notifications.send(LUCIA, JOINED)).isZero();
        assertThat(devices.findByUser(LUCIA)).extracting(DeviceToken::token).containsExactly(token("offline"));
    }

    @Test
    void everyKindOfNoticeGoesToTheDevices() {
        devices.save(device(LUCIA, "lucia"));
        var planId = UUID.randomUUID();
        var startsAt = Instant.parse("2026-11-16T17:20:00Z");

        notifications.send(LUCIA, new NearbyPlanNotice(LUCIA, planId, Activity.PADEL, "Pádel", "Pistas", startsAt, 1,
                700));
        notifications.send(LUCIA, new PlanReminder(planId, "Pádel", "Pistas", startsAt, List.of(LUCIA)));
        notifications.send(LUCIA, new PlanCancellation(planId, "Pádel", "Pistas", startsAt, List.of(LUCIA)));

        assertThat(push.sent).containsExactly("nearby:" + token("lucia"), "reminder:" + token("lucia"),
                "cancelled:" + token("lucia"));
    }

    @Test
    void withoutFcmNothingIsSent() {
        devices.save(device(LUCIA, "lucia"));
        push.enabled = false;

        assertThat(notifications.send(LUCIA, JOINED)).isZero();
        assertThat(push.sent).isEmpty();
    }

    /** The devices of each person in memory: the last one saved is the newest. */
    static final class Devices implements DeviceTokenRepository {
        final Map<String, DeviceToken> all = new LinkedHashMap<>();

        @Override
        public void save(DeviceToken device) {
            all.remove(device.token());
            all.put(device.token(), device);
        }

        @Override
        public List<DeviceToken> findByUser(UUID userId) {
            return all.values().stream().filter(d -> d.userId().equals(userId)).toList().reversed();
        }

        @Override
        public void keepNewest(UUID userId, int max) {
            findByUser(userId).stream().skip(max).forEach(d -> all.remove(d.token()));
        }

        @Override
        public void delete(String token) {
            all.remove(token);
        }

        @Override
        public void delete(UUID userId, String token) {
            var device = all.get(token);
            if (device != null && device.userId().equals(userId)) {
                all.remove(token);
            }
        }
    }

    /** FCM in memory: what was sent to each token, which tokens are dead and which fail for a while. */
    static final class DevicePush implements DevicePushSender {
        boolean enabled = true;
        final List<String> sent = new ArrayList<>();
        final Set<String> gone = new HashSet<>();
        final Set<String> failing = new HashSet<>();

        @Override
        public boolean enabled() {
            return enabled;
        }

        @Override
        public Result send(DeviceToken device, NearbyPlanNotice notice) {
            return send(device, "nearby");
        }

        @Override
        public Result send(DeviceToken device, PlanReminder reminder) {
            return send(device, "reminder");
        }

        @Override
        public Result send(DeviceToken device, PlanCancellation cancellation) {
            return send(device, "cancelled");
        }

        @Override
        public Result send(DeviceToken device, ParticipationNotice notice) {
            return send(device, notice.kind().name().toLowerCase(Locale.ROOT));
        }

        private Result send(DeviceToken device, String kind) {
            if (gone.contains(device.token())) {
                return Result.GONE;
            }
            if (failing.contains(device.token())) {
                return Result.FAILED;
            }
            sent.add(kind + ":" + device.token());
            return Result.SENT;
        }
    }
}
