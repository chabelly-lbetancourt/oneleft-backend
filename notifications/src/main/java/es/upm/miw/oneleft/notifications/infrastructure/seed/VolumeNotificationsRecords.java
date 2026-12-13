package es.upm.miw.oneleft.notifications.infrastructure.seed;

import es.upm.miw.oneleft.notifications.domain.model.Activity;
import es.upm.miw.oneleft.notifications.domain.model.Level;
import es.upm.miw.oneleft.notifications.domain.model.MemberAudience;
import es.upm.miw.oneleft.notifications.domain.model.NotificationPreferences;
import es.upm.miw.oneleft.notifications.domain.model.QuietHours;
import es.upm.miw.oneleft.notifications.domain.model.SavedAlert;
import es.upm.miw.oneleft.notifications.domain.port.in.ManageAlertsUseCase;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The records of {@code notifications.jsonl} after the ids, in their order ({@code audience}, {@code preferences},
 * {@code alert}), each one built with the constructor of the domain. Every person must be one of the volume, and every
 * alert id one of the stable ids of its owner, so the seed can never delete anything created by hand.
 */
final class VolumeNotificationsRecords {

    static final List<String> ORDER = List.of("audience", "preferences", "alert");
    /** Codes of the users service (its Gender) and its minimum age. */
    static final Set<String> GENDERS = Set.of("WOMAN", "MAN", "NON_BINARY", "PREFER_NOT_TO_SAY");
    static final int MIN_AGE = 18;

    private static final Set<String> AUDIENCE_FIELDS = Set.of("type", "userId", "gender", "age", "updatedAtSec");
    private static final Set<String> PREFERENCE_FIELDS = Set.of("type", "userId", "enabled", "lat", "lon",
            "radiusMeters", "activities", "quietHours", "maxPerDay", "updatedAtSec");
    private static final Set<String> QUIET_HOURS_FIELDS = Set.of("start", "end");
    private static final Set<String> ALERT_FIELDS = Set.of("type", "id", "userId", "name", "activities", "level",
            "lat", "lon", "radiusMeters", "days", "timeFrom", "timeTo", "createdAtSec");

    private final List<UUID> persons;
    private final List<UUID> plans;
    private final Map<UUID, Integer> numbers;
    private final List<NotificationsVolume.Audience> audiences = new ArrayList<>();
    private final List<NotificationsVolume.Preferences> preferences = new ArrayList<>();
    private final List<NotificationsVolume.Alert> alerts = new ArrayList<>();
    private final Set<Object> seen = new HashSet<>();
    private final Map<UUID, Integer> alertsPerPerson = new HashMap<>();
    private int lastRank;

    VolumeNotificationsRecords(List<UUID> persons, List<UUID> plans) {
        this.persons = persons;
        this.plans = plans;
        this.numbers = IntStream.range(0, persons.size()).boxed()
                .collect(Collectors.toMap(persons::get, index -> index + 1));
    }

    void add(VolumeSeedLine line) {
        var type = line.type();
        var rank = ORDER.indexOf(type);
        if (rank < 0) {
            throw line.fail("unknown record type '%s'".formatted(type));
        }
        if (rank < this.lastRank) {
            throw line.fail("record '%s' after '%s'".formatted(type, ORDER.get(this.lastRank)));
        }
        this.lastRank = rank;
        switch (type) {
            case "audience" -> this.audiences.add(audience(line.requireFields(AUDIENCE_FIELDS)));
            case "preferences" -> this.preferences.add(preferences(line.requireFields(PREFERENCE_FIELDS)));
            default -> this.alerts.add(alert(line.requireFields(ALERT_FIELDS)));
        }
    }

    /** How many records of each type, the ids included, to compare with the counts of the header. */
    Map<String, Integer> counts() {
        var counts = new HashMap<String, Integer>();
        counts.put("ids", 1);
        putIfAny(counts, "audience", this.audiences.size());
        putIfAny(counts, "preferences", this.preferences.size());
        putIfAny(counts, "alert", this.alerts.size());
        return counts;
    }

    NotificationsVolume volume(String worldHash) {
        return new NotificationsVolume(worldHash, this.persons, this.plans, this.audiences, this.preferences,
                this.alerts);
    }

    private NotificationsVolume.Audience audience(VolumeSeedLine line) {
        var userId = once(line, "audience", person(line));
        var gender = line.text("gender");
        if (!GENDERS.contains(gender)) {
            throw line.fail("unknown gender '%s'".formatted(gender));
        }
        var age = line.integer("age");
        if (age < MIN_AGE) {
            throw line.fail("age %d is under %d".formatted(age, MIN_AGE));
        }
        return new NotificationsVolume.Audience(new MemberAudience(userId, gender, age), line.seconds("updatedAtSec"));
    }

    private NotificationsVolume.Preferences preferences(VolumeSeedLine line) {
        var userId = once(line, "preferences", person(line));
        var quiet = line.nullableObject("quietHours");
        var quietHours = quiet == null ? null : quietHours(quiet.requireFields(QUIET_HOURS_FIELDS));
        var built = line.domain(() -> new NotificationPreferences(userId, line.bool("enabled"),
                line.nullableNumber("lat"), line.nullableNumber("lon"), line.integer("radiusMeters"),
                activities(line), quietHours, line.integer("maxPerDay")));
        return new NotificationsVolume.Preferences(built, line.seconds("updatedAtSec"));
    }

    private static QuietHours quietHours(VolumeSeedLine quiet) {
        return quiet.domain(() -> new QuietHours(quiet.nullableHour("start"), quiet.nullableHour("end")));
    }

    private NotificationsVolume.Alert alert(VolumeSeedLine line) {
        var userId = person(line);
        var id = once(line, "alert", line.uuid("id"));
        var kept = this.alertsPerPerson.merge(userId, 1, Integer::sum);
        if (kept > ManageAlertsUseCase.MAX_ALERTS) {
            throw line.fail("more than %d alerts of %s".formatted(ManageAlertsUseCase.MAX_ALERTS, userId));
        }
        checkStableAlertId(line, id, userId);
        var level = line.nullableText("level");
        var built = line.domain(() -> new SavedAlert(id, userId, line.text("name"), activities(line),
                level == null ? null : Level.valueOf(level), line.number("lat"), line.number("lon"),
                line.integer("radiusMeters"), days(line), line.nullableHour("timeFrom"), line.nullableHour("timeTo")));
        return new NotificationsVolume.Alert(built, line.seconds("createdAtSec"));
    }

    private void checkStableAlertId(VolumeSeedLine line, UUID id, UUID userId) {
        var number = this.numbers.get(userId);
        var stable = IntStream.rangeClosed(1, ManageAlertsUseCase.MAX_ALERTS)
                .anyMatch(k -> VolumeIds.alert(number, k).equals(id));
        if (!stable) {
            throw line.fail("alert %s is not a stable id of person %02d".formatted(id, number));
        }
    }

    private UUID person(VolumeSeedLine line) {
        var userId = line.uuid("userId");
        if (!this.numbers.containsKey(userId)) {
            throw line.fail("%s is not a person of the volume".formatted(userId));
        }
        return userId;
    }

    private UUID once(VolumeSeedLine line, String type, UUID key) {
        if (!this.seen.add(List.of(type, key))) {
            throw line.fail("repeated %s %s".formatted(type, key));
        }
        return key;
    }

    private static Set<Activity> activities(VolumeSeedLine line) {
        return line.domain(() -> line.texts("activities").stream().map(Activity::valueOf)
                .collect(Collectors.toSet()));
    }

    private static Set<DayOfWeek> days(VolumeSeedLine line) {
        return line.domain(() -> line.texts("days").stream().map(DayOfWeek::valueOf).collect(Collectors.toSet()));
    }

    private static void putIfAny(Map<String, Integer> counts, String type, int count) {
        if (count > 0) {
            counts.put(type, count);
        }
    }
}
