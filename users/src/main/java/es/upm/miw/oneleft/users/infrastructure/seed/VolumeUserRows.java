package es.upm.miw.oneleft.users.infrastructure.seed;

import es.upm.miw.oneleft.users.domain.model.PrivacyPolicy;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** The rows of each table for the people of the volume seed, with the instants placed on the anchor. */
final class VolumeUserRows {

    private VolumeUserRows() {
    }

    static List<MapSqlParameterSource> profiles(List<VolumePerson> people, Instant anchor) {
        return people.stream().map(person -> {
            var profile = person.profile();
            var zone = profile.zone();
            return new MapSqlParameterSource("userId", person.userId())
                    .addValue("displayName", profile.displayName())
                    .addValue("bio", profile.bio(), Types.VARCHAR)
                    .addValue("zoneName", zone == null ? null : zone.name(), Types.VARCHAR)
                    .addValue("zoneLatitude", zone == null ? null : BigDecimal.valueOf(zone.latitude()), Types.NUMERIC)
                    .addValue("zoneLongitude", zone == null ? null : BigDecimal.valueOf(zone.longitude()),
                            Types.NUMERIC)
                    .addValue("updatedAt", utc(person.createdAt(anchor)));
        }).toList();
    }

    static List<MapSqlParameterSource> hobbies(List<VolumePerson> people) {
        return people.stream().flatMap(person -> person.profile().hobbies().stream()
                .map(hobby -> new MapSqlParameterSource("userId", person.userId())
                        .addValue("activity", hobby.activity().name()).addValue("level", hobby.level().name())))
                .toList();
    }

    /** The domain checks the age on the day of the anchor; nobody has changed their date yet. */
    static List<MapSqlParameterSource> demographics(List<VolumePerson> people, Instant anchor) {
        return people.stream().map(person -> {
            var demographics = person.demographics(anchor);
            return new MapSqlParameterSource("userId", demographics.userId())
                    .addValue("birthDate", demographics.birthDate())
                    .addValue("gender", demographics.gender().name())
                    .addValue("changes", demographics.changes())
                    .addValue("updatedAt", utc(person.createdAt(anchor)));
        }).toList();
    }

    /** The policy in force, so that the people of the volume are not asked to accept it again. */
    static List<MapSqlParameterSource> consents(List<VolumePerson> people, Instant anchor) {
        return people.stream().map(person -> new MapSqlParameterSource("userId", person.userId())
                .addValue("version", PrivacyPolicy.CURRENT_VERSION)
                .addValue("acceptedAt", utc(person.createdAt(anchor)))).toList();
    }

    static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
