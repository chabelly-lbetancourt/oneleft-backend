package es.upm.miw.oneleft.notifications.infrastructure.seed;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.io.IOException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The rows each record becomes for an anchor (contract, sections 1.1 and 5.6), without a database. */
class VolumeNotificationsRowsTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private final NotificationsVolume volume = VolumeTestFile.sample().read();

    private static Map<String, Object> values(MapSqlParameterSource row) {
        return row.getValues();
    }

    @Test
    void secondsBecomeInstantsRelativeToTheAnchor() {
        assertThat(VolumeNotificationsRows.at(ANCHOR, -3600)).isEqualTo(Timestamp.from(ANCHOR.minusSeconds(3600)));
        assertThat(VolumeNotificationsRows.at(ANCHOR.plusSeconds(60), 0))
                .isEqualTo(Timestamp.from(ANCHOR.plusSeconds(60)));
    }

    @Test
    void theAudienceKeepsGenderAgeAndTime() {
        var rows = VolumeNotificationsRows.audiences(this.volume, ANCHOR);

        assertThat(rows).singleElement().extracting(VolumeNotificationsRowsTest::values).isEqualTo(Map.of(
                "userId", VolumeIds.person(7), "gender", "WOMAN", "age", 34,
                "updatedAt", Timestamp.from(ANCHOR.minusSeconds(6_912_000))));
    }

    @Test
    void thePreferencesAndTheirActivities() {
        var row = VolumeNotificationsRows.preferences(this.volume, ANCHOR).getFirst();

        assertThat(values(row)).containsEntry("userId", VolumeIds.person(7)).containsEntry("enabled", true)
                .containsEntry("latitude", 40.43).containsEntry("longitude", -3.7)
                .containsEntry("radiusMeters", 3000).containsEntry("maxPerDay", 5)
                .containsEntry("quietStart", LocalTime.of(23, 0)).containsEntry("quietEnd", LocalTime.of(8, 0))
                .containsEntry("updatedAt", Timestamp.from(ANCHOR.minusSeconds(6_900_000)));
        assertThat(row.getSqlType("quietStart")).isEqualTo(Types.TIME);
        assertThat(VolumeNotificationsRows.preferenceActivities(this.volume)).extracting(activity -> activity.getValue(
                "activity")).containsExactlyInAnyOrder("PADEL", "CYCLING");
    }

    @Test
    void nullablePreferenceColumnsCarryTheirSqlType() {
        var file = VolumeTestFile.sample();
        file.records.get(1).putAll(Map.of("enabled", false, "activities", List.of()));
        file.records.get(1).put("lat", null);
        file.records.get(1).put("lon", null);
        file.records.get(1).put("quietHours", null);

        var row = VolumeNotificationsRows.preferences(file.read(), ANCHOR).getFirst();

        assertThat(row.getValue("latitude")).isNull();
        assertThat(row.getSqlType("latitude")).isEqualTo(Types.DOUBLE);
        assertThat(row.getValue("quietEnd")).isNull();
        assertThat(row.getSqlType("quietEnd")).isEqualTo(Types.TIME);
        assertThat(VolumeNotificationsRows.preferenceActivities(file.read())).as("empty means every activity")
                .isEmpty();
    }

    @Test
    void theAlertsTheirActivitiesAndDays() {
        var row = VolumeNotificationsRows.alerts(this.volume, ANCHOR).getFirst();
        var id = VolumeIds.alert(7, 1);

        assertThat(values(row)).containsEntry("id", id).containsEntry("userId", VolumeIds.person(7))
                .containsEntry("name", "Pádel entre semana").containsEntry("level", "INTERMEDIATE")
                .containsEntry("radiusMeters", 2000).containsEntry("timeFrom", LocalTime.of(18, 0))
                .containsEntry("timeTo", LocalTime.of(22, 0))
                .containsEntry("createdAt", Timestamp.from(ANCHOR.minusSeconds(6_000_000)));
        assertThat(VolumeNotificationsRows.alertActivities(this.volume)).extracting(MapSqlParameterSource::getValues)
                .containsExactly(Map.of("alertId", id, "activity", "PADEL"));
        assertThat(VolumeNotificationsRows.alertDays(this.volume)).extracting(day -> day.getValue("day"))
                .containsExactlyInAnyOrder("TUESDAY", "THURSDAY");
    }

    @Test
    void anAlertForAnyLevelAndTime() {
        var file = VolumeTestFile.sample();
        file.records.get(2).put("level", null);
        file.records.get(2).put("timeFrom", null);
        file.records.get(2).put("timeTo", null);

        var row = VolumeNotificationsRows.alerts(file.read(), ANCHOR).getFirst();

        assertThat(row.getValue("level")).isNull();
        assertThat(row.getSqlType("level")).isEqualTo(Types.VARCHAR);
        assertThat(row.getValue("timeFrom")).isNull();
        assertThat(row.getSqlType("timeTo")).isEqualTo(Types.TIME);
    }

    @Test
    void theCommittedFileBecomesOneRowPerRecord() throws IOException {
        var committed = VolumeNotificationsFile.read(new ClassPathResource(
                VolumeNotificationsSeeder.RESOURCE).getContentAsByteArray());

        assertThat(VolumeNotificationsRows.audiences(committed, ANCHOR)).hasSize(committed.audiences().size());
        assertThat(VolumeNotificationsRows.preferences(committed, ANCHOR)).hasSize(committed.preferences().size());
        assertThat(VolumeNotificationsRows.alerts(committed, ANCHOR)).hasSize(committed.alerts().size());
        assertThat(VolumeNotificationsRows.alertDays(committed)).hasSize(committed.alerts().stream()
                .mapToInt(alert -> alert.alert().days().size()).sum());
    }
}
