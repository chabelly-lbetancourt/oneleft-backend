package es.upm.miw.oneleft.users.infrastructure.seed;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Plain JDBC for the volume seed: batched inserts and deletes only by the stable ids of the file. The control table is
 * not a Flyway migration on purpose: it only exists in the {@code *_volume} databases.
 */
@Component
@Profile(VolumeUsersSeeder.PROFILE)
class JdbcVolumeUsersStore implements VolumeUsersStore {

    private static final String SERVICE = VolumeUsersFileReader.SERVICE;

    private final NamedParameterJdbcOperations jdbc;

    JdbcVolumeUsersStore(NamedParameterJdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String currentDatabase() {
        return this.jdbc.getJdbcOperations().queryForObject("SELECT current_database()", String.class);
    }

    @Override
    public Optional<AppliedVolume> lockApplied() {
        this.jdbc.getJdbcOperations().execute("""
                CREATE TABLE IF NOT EXISTS volume_seed_state (
                    service    text PRIMARY KEY,
                    anchor     timestamp with time zone NOT NULL,
                    world_hash text NOT NULL,
                    applied_at timestamp with time zone NOT NULL
                )""");
        return this.jdbc.query("SELECT anchor, world_hash FROM volume_seed_state WHERE service = :service FOR UPDATE",
                new MapSqlParameterSource("service", SERVICE),
                (row, number) -> new AppliedVolume(row.getTimestamp("anchor").toInstant(),
                        row.getString("world_hash"))).stream().findFirst();
    }

    @Override
    public int deletePeople(List<UUID> persons) {
        var people = new MapSqlParameterSource("persons", persons);
        // The hobbies go with their profile (ON DELETE CASCADE): counted before, for the log
        var hobbies = this.jdbc.queryForObject("SELECT count(*) FROM profile_hobby WHERE user_id IN (:persons)",
                people, Integer.class);
        return hobbies + this.jdbc.update("DELETE FROM profile WHERE user_id IN (:persons)", people)
                + this.jdbc.update("DELETE FROM demographics WHERE user_id IN (:persons)", people)
                + this.jdbc.update("DELETE FROM consent WHERE user_id IN (:persons)", people);
    }

    @Override
    public int insertPeople(List<VolumePerson> people, Instant anchor) {
        return insert("""
                INSERT INTO profile (user_id, display_name, bio, zone_name, zone_latitude, zone_longitude, updated_at)
                VALUES (:userId, :displayName, :bio, :zoneName, :zoneLatitude, :zoneLongitude, :updatedAt)""",
                VolumeUserRows.profiles(people, anchor))
                + insert("INSERT INTO profile_hobby (user_id, activity, level) VALUES (:userId, :activity, :level)",
                VolumeUserRows.hobbies(people))
                + insert("""
                INSERT INTO demographics (user_id, birth_date, gender, changes, updated_at)
                VALUES (:userId, :birthDate, :gender, :changes, :updatedAt)""",
                VolumeUserRows.demographics(people, anchor))
                + insert("INSERT INTO consent (user_id, version, accepted_at) VALUES (:userId, :version, :acceptedAt)",
                VolumeUserRows.consents(people, anchor));
    }

    /** One batch per table; the driver may not report the count of each statement, so the rows are counted here. */
    private int insert(String sql, List<MapSqlParameterSource> rows) {
        this.jdbc.batchUpdate(sql, rows.toArray(SqlParameterSource[]::new));
        return rows.size();
    }

    @Override
    public void saveApplied(AppliedVolume applied) {
        this.jdbc.update("""
                INSERT INTO volume_seed_state (service, anchor, world_hash, applied_at)
                VALUES (:service, :anchor, :worldHash, now())
                ON CONFLICT (service) DO UPDATE
                SET anchor = EXCLUDED.anchor, world_hash = EXCLUDED.world_hash, applied_at = now()""",
                new MapSqlParameterSource("service", SERVICE).addValue("anchor", VolumeUserRows.utc(applied.anchor()))
                        .addValue("worldHash", applied.worldHash()));
    }
}
