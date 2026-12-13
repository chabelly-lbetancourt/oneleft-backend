package es.upm.miw.oneleft.plans.infrastructure.seed;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.ANCHOR;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.FREE;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.ORGANIZER;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.PARTICIPANT;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.WAITING;
import static org.assertj.core.api.Assertions.assertThat;

/** The rows each table of plans gets from the records of the file (contract, sections 3.2 and 5.3). */
class VolumePlansRowsTest {

    private static final PlansVolume VOLUME = VolumePlansTestFile.sample().read();
    private static final UUID PLAN = VolumeIds.plan(1);

    private static OffsetDateTime at(int seconds) {
        return OffsetDateTime.ofInstant(ANCHOR.plusSeconds(seconds), ZoneOffset.UTC);
    }

    private static MapSqlParameterSource single(List<MapSqlParameterSource> rows) {
        assertThat(rows).hasSize(1);
        return rows.getFirst();
    }

    @Test
    void thePlanRowHasEveryColumn() {
        var row = single(VolumePlansRows.plans(VOLUME)).getValues();

        assertThat(row).containsAllEntriesOf(Map.of("id", PLAN, "organizerId", ORGANIZER, "organizerName",
                "Nerea Vidal", "activity", "PADEL", "title", "Partido de pádel, faltan dos", "meetingPoint",
                "Polideportivo Vallehermoso", "latitude", 40.4305, "longitude", -3.7041, "spots", 3, "occupied", 1));
        assertThat(row).containsAllEntriesOf(Map.of("level", "INTERMEDIATE", "status", "IN_PROGRESS",
                "startsAt", at(-600), "publishedAt", at(-7200), "remindedAt", at(-2400), "minParticipants", 1,
                "minimumDeadline", at(-3000), "confirmedAt", at(-3000), "requiresApproval", true,
                "audienceGender", "WOMAN"));
        assertThat(row).containsAllEntriesOf(Map.of("minAge", 25, "costCents", 600, "costCurrency", "EUR",
                "description", "Pista cubierta, nivel medio"));
        assertThat(row).containsEntry("activityOther", null).containsEntry("maxAge", null)
                .containsEntry("attendanceClosedAt", null);
    }

    @Test
    void everyValueCarriesItsSqlTypeAlsoWhenNull() {
        var row = single(VolumePlansRows.plans(VOLUME));

        assertThat(row.getSqlType("id")).isEqualTo(Types.OTHER);
        assertThat(row.getSqlType("activityOther")).isEqualTo(Types.VARCHAR);
        assertThat(row.getSqlType("maxAge")).isEqualTo(Types.INTEGER);
        assertThat(row.getSqlType("attendanceClosedAt")).isEqualTo(Types.TIMESTAMP_WITH_TIMEZONE);
        assertThat(row.getSqlType("latitude")).isEqualTo(Types.DOUBLE);
        assertThat(row.getSqlType("requiresApproval")).isEqualTo(Types.BOOLEAN);
    }

    @Test
    void aPlanWithoutMinimumNorCostHasThoseColumnsNull() {
        var file = new VolumePlansTestFile();
        var plan = VolumePlansTestFile.plan(1);
        plan.put("minimum", null);
        plan.put("cost", null);
        file.records.add(plan);

        var row = single(VolumePlansRows.plans(file.read())).getValues();

        assertThat(row).containsEntry("minParticipants", null).containsEntry("minimumDeadline", null)
                .containsEntry("confirmedAt", null).containsEntry("costCents", null)
                .containsEntry("costCurrency", null);
    }

    @Test
    void theChildrenOfThePlan() {
        assertThat(VolumePlansRows.accessibility(VOLUME)).extracting(row -> row.getValue("feature"))
                .containsExactly("WHEELCHAIR_ACCESSIBLE", "ACCESSIBLE_TOILET");
        assertThat(VolumePlansRows.material(VOLUME)).extracting(MapSqlParameterSource::getValues).containsExactly(
                VolumePlansTestFile.nullable("planId", PLAN, "id", VolumeIds.material(1, 1), "name",
                        "Bote de pelotas", "broughtBy", PARTICIPANT, "itemOrder", 0),
                VolumePlansTestFile.nullable("planId", PLAN, "id", VolumeIds.material(1, 2), "name",
                        "Pala de pádel", "broughtBy", null, "itemOrder", 1));
        assertThat(single(VolumePlansRows.participants(VOLUME)).getValues()).isEqualTo(Map.of("planId", PLAN,
                "userId", PARTICIPANT, "name", "Iván Soler", "joinedAt", at(-3600)));
        assertThat(single(VolumePlansRows.waitlist(VOLUME)).getValues()).isEqualTo(Map.of("planId", PLAN,
                "userId", WAITING, "name", "Laura Gil", "joinedAt", at(-3000), "priority", 2));
        assertThat(single(VolumePlansRows.checkIns(VOLUME)).getValues()).isEqualTo(Map.of("planId", PLAN,
                "userId", ORGANIZER, "name", "Nerea Vidal", "checkedInAt", at(-650)));
    }

    @Test
    void theRequestsAndArrivalsOfThePlan() {
        assertThat(single(VolumePlansRows.requests(VOLUME)).getValues()).isEqualTo(VolumePlansTestFile.nullable(
                "planId", PLAN, "userId", PARTICIPANT, "name", "Iván Soler", "message", "¡Me apunto!", "status",
                "ACCEPTED", "requestedAt", at(-4000), "decidedAt", at(-3600), "ageBand", "25–34", "level",
                "BEGINNER"));
        assertThat(single(VolumePlansRows.arrivals(VOLUME)).getValues()).isEqualTo(Map.of("planId", PLAN,
                "userId", PARTICIPANT, "name", "Iván Soler", "status", "LATE", "minutesLate", 10, "announcedAt",
                at(-900)));
    }

    @Test
    void theFreeModeAndItsInterests() {
        assertThat(single(VolumePlansRows.availabilities(VOLUME)).getValues()).isEqualTo(Map.of("userId", FREE,
                "latitude", 40.43, "longitude", -3.61, "until", at(6360), "createdAt", at(-840)));
        assertThat(VolumePlansRows.interests(VOLUME)).extracting(MapSqlParameterSource::getValues).containsExactly(
                VolumePlansTestFile.nullable("userId", FREE, "activity", "PADEL", "level", "INTERMEDIATE"),
                VolumePlansTestFile.nullable("userId", FREE, "activity", "COFFEE", "level", null));
    }
}
