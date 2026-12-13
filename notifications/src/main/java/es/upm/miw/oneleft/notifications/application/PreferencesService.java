package es.upm.miw.oneleft.notifications.application;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.model.NotificationPreferences;
import es.upm.miw.oneleft.notifications.domain.model.PushSubscription;
import es.upm.miw.oneleft.notifications.domain.port.in.ManagePreferencesUseCase;
import es.upm.miw.oneleft.notifications.domain.port.in.ManagePushSubscriptionsUseCase;
import es.upm.miw.oneleft.notifications.domain.port.out.DeviceTokenRepository;
import es.upm.miw.oneleft.notifications.domain.port.out.PreferencesRepository;
import es.upm.miw.oneleft.notifications.domain.port.out.PushSubscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class PreferencesService implements ManagePreferencesUseCase, ManagePushSubscriptionsUseCase {

    private final PreferencesRepository preferences;
    private final PushSubscriptionRepository subscriptions;
    private final DeviceTokenRepository devices;

    public PreferencesService(PreferencesRepository preferences, PushSubscriptionRepository subscriptions,
                              DeviceTokenRepository devices) {
        this.preferences = preferences;
        this.subscriptions = subscriptions;
        this.devices = devices;
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPreferences preferencesOf(UUID userId) {
        return preferences.findByUser(userId).orElseGet(() -> NotificationPreferences.defaults(userId));
    }

    @Override
    @Transactional
    public NotificationPreferences update(NotificationPreferences updated) {
        return preferences.save(updated);
    }

    @Override
    @Transactional
    public void subscribe(PushSubscription subscription) {
        subscriptions.save(subscription);
    }

    @Override
    @Transactional
    public void unsubscribe(UUID userId, String endpoint) {
        subscriptions.delete(userId, endpoint);
    }

    @Override
    @Transactional
    public void registerDevice(DeviceToken device) {
        devices.save(device);
        devices.keepNewest(device.userId(), MAX_DEVICES);
    }

    @Override
    @Transactional
    public void unregisterDevice(UUID userId, String token) {
        devices.delete(userId, token);
    }
}
