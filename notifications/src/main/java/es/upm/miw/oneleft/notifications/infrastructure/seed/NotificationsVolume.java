package es.upm.miw.oneleft.notifications.infrastructure.seed;

import es.upm.miw.oneleft.notifications.domain.model.MemberAudience;
import es.upm.miw.oneleft.notifications.domain.model.NotificationPreferences;
import es.upm.miw.oneleft.notifications.domain.model.SavedAlert;

import java.util.List;
import java.util.UUID;

/**
 * The content of {@code notifications.jsonl}, already validated with the constructors of the domain. Instants are
 * kept as seconds relative to the anchor, which is only known when seeding.
 *
 * @param persons the 50 people of the volume, by their number
 * @param plans   the 500 plans of the volume, by their number
 */
record NotificationsVolume(String worldHash, List<UUID> persons, List<UUID> plans, List<Audience> audiences,
                           List<Preferences> preferences, List<Alert> alerts) {

    NotificationsVolume {
        persons = List.copyOf(persons);
        plans = List.copyOf(plans);
        audiences = List.copyOf(audiences);
        preferences = List.copyOf(preferences);
        alerts = List.copyOf(alerts);
    }

    /** The people whose preferences come in the file: only theirs are replaced. */
    List<UUID> preferenceUsers() {
        return preferences.stream().map(item -> item.preferences().userId()).toList();
    }

    /** The alerts of the file: alerts created by hand have random ids and are never touched. */
    List<UUID> alertIds() {
        return alerts.stream().map(item -> item.alert().id()).toList();
    }

    record Audience(MemberAudience audience, long updatedAtSec) {
    }

    record Preferences(NotificationPreferences preferences, long updatedAtSec) {
    }

    record Alert(SavedAlert alert, long createdAtSec) {
    }
}
