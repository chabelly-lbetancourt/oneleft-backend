package es.upm.miw.oneleft.notifications.infrastructure.seed;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;

/**
 * The rows of each table for a volume and an anchor: the seconds of the file become instants
 * ({@code anchor.plusSeconds(sec)}) and the nullable columns carry their SQL type.
 */
final class VolumeNotificationsRows {

    private VolumeNotificationsRows() {
    }

    static List<MapSqlParameterSource> audiences(NotificationsVolume volume, Instant anchor) {
        return volume.audiences().stream().map(item -> new MapSqlParameterSource()
                .addValue("userId", item.audience().userId())
                .addValue("gender", item.audience().gender())
                .addValue("age", item.audience().age())
                .addValue("updatedAt", at(anchor, item.updatedAtSec()))).toList();
    }

    static List<MapSqlParameterSource> preferences(NotificationsVolume volume, Instant anchor) {
        return volume.preferences().stream().map(item -> {
            var preferences = item.preferences();
            var quiet = preferences.quietHours();
            return new MapSqlParameterSource()
                    .addValue("userId", preferences.userId())
                    .addValue("enabled", preferences.enabled())
                    .addValue("latitude", preferences.latitude(), Types.DOUBLE)
                    .addValue("longitude", preferences.longitude(), Types.DOUBLE)
                    .addValue("radiusMeters", preferences.radiusMeters())
                    .addValue("quietStart", quiet == null ? null : quiet.start(), Types.TIME)
                    .addValue("quietEnd", quiet == null ? null : quiet.end(), Types.TIME)
                    .addValue("maxPerDay", preferences.maxPerDay())
                    .addValue("updatedAt", at(anchor, item.updatedAtSec()));
        }).toList();
    }

    static List<MapSqlParameterSource> preferenceActivities(NotificationsVolume volume) {
        return volume.preferences().stream().map(NotificationsVolume.Preferences::preferences)
                .flatMap(preferences -> preferences.activities().stream().map(activity -> new MapSqlParameterSource()
                        .addValue("userId", preferences.userId()).addValue("activity", activity.name())))
                .toList();
    }

    static List<MapSqlParameterSource> alerts(NotificationsVolume volume, Instant anchor) {
        return volume.alerts().stream().map(item -> {
            var alert = item.alert();
            return new MapSqlParameterSource()
                    .addValue("id", alert.id())
                    .addValue("userId", alert.userId())
                    .addValue("name", alert.name())
                    .addValue("level", alert.level() == null ? null : alert.level().name(), Types.VARCHAR)
                    .addValue("latitude", alert.latitude())
                    .addValue("longitude", alert.longitude())
                    .addValue("radiusMeters", alert.radiusMeters())
                    .addValue("timeFrom", alert.from(), Types.TIME)
                    .addValue("timeTo", alert.to(), Types.TIME)
                    .addValue("createdAt", at(anchor, item.createdAtSec()));
        }).toList();
    }

    static List<MapSqlParameterSource> alertActivities(NotificationsVolume volume) {
        return volume.alerts().stream().map(NotificationsVolume.Alert::alert)
                .flatMap(alert -> alert.activities().stream().map(activity -> new MapSqlParameterSource()
                        .addValue("alertId", alert.id()).addValue("activity", activity.name())))
                .toList();
    }

    static List<MapSqlParameterSource> alertDays(NotificationsVolume volume) {
        return volume.alerts().stream().map(NotificationsVolume.Alert::alert)
                .flatMap(alert -> alert.days().stream().map(day -> new MapSqlParameterSource()
                        .addValue("alertId", alert.id()).addValue("day", day.name())))
                .toList();
    }

    static Timestamp at(Instant anchor, long seconds) {
        return Timestamp.from(anchor.plusSeconds(seconds));
    }
}
