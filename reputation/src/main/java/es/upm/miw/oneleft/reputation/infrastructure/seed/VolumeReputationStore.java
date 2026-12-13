package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.model.Kudos;
import es.upm.miw.oneleft.reputation.domain.model.KudosKind;
import es.upm.miw.oneleft.reputation.domain.model.Reason;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What the volume seed of reputation reads and deletes with SQL (contract, sections 1.3 and 3.2): the control table
 * {@code volume_seed_state}, and the rows of the previous run, chosen only by the stable ids of the file. The facts
 * hanging from a plan of the volume go away with it, whoever they belong to; an endorsement only if its key is in the
 * file; the derived rows (streaks, badges and scores) of the 50 people, to be computed again by the replay. Nothing
 * else is touched. Every method runs in the transaction of the caller.
 */
@Component
@Profile(VolumeReputationSeeder.PROFILE)
class VolumeReputationStore {

    private static final String CREATE_STATE = """
            CREATE TABLE IF NOT EXISTS volume_seed_state (
                service    text PRIMARY KEY,
                anchor     timestamp with time zone NOT NULL,
                world_hash text NOT NULL,
                applied_at timestamp with time zone NOT NULL
            )""";
    private static final String LOCK_STATE = """
            SELECT anchor, world_hash FROM volume_seed_state WHERE service = ? FOR UPDATE""";
    private static final String SAVE_STATE = """
            INSERT INTO volume_seed_state (service, anchor, world_hash, applied_at) VALUES (?, ?, ?, now())
            ON CONFLICT (service) DO UPDATE
            SET anchor = EXCLUDED.anchor, world_hash = EXCLUDED.world_hash, applied_at = EXCLUDED.applied_at""";
    private static final String ERASURE = "SELECT set_config('oneleft.ledger_erasure', 'on', true)";
    private static final String KUDOS_OF_PLANS = """
            SELECT giver_id, receiver_id, plan_id, kind, given_at FROM kudos WHERE plan_id = ANY(?)""";
    private static final String OUTSIDERS_CHECK_INS = """
            SELECT user_id, occurred_at FROM reputation_entry
            WHERE reason = 'ATTENDED' AND source_id = ANY(?) AND NOT (user_id = ANY(?))""";
    private static final String DELETE_ENTRIES = """
            DELETE FROM reputation_entry
            WHERE source_id = ANY(?) OR source_id = ANY(?) OR source_id = ANY(?)
               OR (reason = 'WEEKLY_STREAK' AND (user_id = ANY(?) OR source_id = ANY(?)))
            RETURNING user_id""";
    private static final String DELETE_KUDOS = """
            DELETE FROM kudos WHERE plan_id = ANY(?) RETURNING giver_id, receiver_id""";
    private static final String DELETE_ENDORSEMENTS = """
            DELETE FROM endorsement e
            USING unnest(?::uuid[], ?::uuid[], ?::text[]) AS k(endorser_id, receiver_id, activity)
            WHERE e.endorser_id = k.endorser_id AND e.receiver_id = k.receiver_id AND e.activity = k.activity
            RETURNING e.endorser_id, e.receiver_id""";
    private static final String DELETE_TRACK_RECORD = """
            DELETE FROM track_record WHERE plan_id = ANY(?) RETURNING user_id""";
    private static final String DELETE_BADGES = "DELETE FROM badge WHERE user_id = ANY(?)";
    private static final String DELETE_SCORES = "DELETE FROM reputation_score WHERE user_id = ANY(?)";
    private static final String CHECK_INS_AND_STREAKS = """
            SELECT user_id, reason, source_id, plan_title, occurred_at FROM reputation_entry
            WHERE user_id = ANY(?) AND reason IN ('ATTENDED', 'WEEKLY_STREAK')""";
    private static final String ROWS = """
            SELECT (SELECT count(*) FROM reputation_entry) + (SELECT count(*) FROM reputation_score)
                 + (SELECT count(*) FROM track_record) + (SELECT count(*) FROM badge)
                 + (SELECT count(*) FROM kudos) + (SELECT count(*) FROM endorsement)""";

    private final JdbcOperations jdbc;

    VolumeReputationStore(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    /** The name of the database of the real connection, as the server says it: the guard */
    String databaseName() {
        return this.jdbc.queryForObject("SELECT current_database()", String.class);
    }

    /** The anchor and world applied to this database, locked until the end of the transaction */
    Optional<AppliedSeed> lockState() {
        this.jdbc.execute(CREATE_STATE);
        return this.jdbc.query(LOCK_STATE, (row, number) -> new AppliedSeed(
                row.getObject("anchor", OffsetDateTime.class).toInstant(), row.getString("world_hash")),
                VolumeReputationSeeder.SERVICE).stream().findFirst();
    }

    void saveState(Instant anchor, String worldHash) {
        this.jdbc.update(SAVE_STATE, VolumeReputationSeeder.SERVICE, anchor.atOffset(ZoneOffset.UTC), worldHash);
    }

    /** Deletes what the previous run generated (contract, section 3.2, steps 1 to 8) */
    Deletion delete(ReputationVolume volume) {
        this.jdbc.queryForObject(ERASURE, String.class);
        var persons = volume.persons().toArray(UUID[]::new);
        var plans = volume.plans().toArray(UUID[]::new);
        var kudosIds = this.jdbc.query(KUDOS_OF_PLANS, uuids(plans), (row, number) -> new Kudos(
                row.getObject("giver_id", UUID.class), row.getObject("receiver_id", UUID.class),
                row.getObject("plan_id", UUID.class), KudosKind.valueOf(row.getString("kind")),
                row.getObject("given_at", OffsetDateTime.class).toInstant()).id()).toArray(UUID[]::new);
        var endorsementIds = volume.endorsements().stream()
                .map(endorsement -> endorsement.endorsement(Instant.EPOCH).id()).toArray(UUID[]::new);
        var outsiders = new HashSet<UUID>();
        var outsiderStreakIds = this.jdbc.query(OUTSIDERS_CHECK_INS, uuids(plans, persons), (row, number) -> {
            var userId = row.getObject("user_id", UUID.class);
            outsiders.add(userId);
            return MissingStreaks.streakSourceOf(userId, row.getObject("occurred_at", OffsetDateTime.class)
                    .toInstant());
        }).stream().distinct().toArray(UUID[]::new);
        var deleted = new DeletedRows(Set.copyOf(volume.persons()));
        deleted.add(this.jdbc.query(DELETE_ENTRIES, uuids(plans, kudosIds, endorsementIds, persons,
                outsiderStreakIds), (row, number) -> List.of(row.getObject(1, UUID.class))));
        deleted.add(this.jdbc.query(DELETE_KUDOS, uuids(plans), (row, number) -> List.of(
                row.getObject(1, UUID.class), row.getObject(2, UUID.class))));
        deleted.add(this.jdbc.query(DELETE_ENDORSEMENTS, endorsementKeys(volume), (row, number) -> List.of(
                row.getObject(1, UUID.class), row.getObject(2, UUID.class))));
        deleted.add(this.jdbc.query(DELETE_TRACK_RECORD, uuids(plans), (row, number) -> List.of(
                row.getObject(1, UUID.class))));
        deleted.count(this.jdbc.update(DELETE_BADGES, uuids(persons)));
        deleted.count(this.jdbc.update(DELETE_SCORES, uuids(persons)));
        return deleted.deletion(outsiders);
    }

    /** The check-ins and the streak bonuses of some people, to find the weeks without a bonus (step 10) */
    List<MissingStreaks.LedgerLine> checkInsAndStreaksOf(Collection<UUID> people) {
        return this.jdbc.query(CHECK_INS_AND_STREAKS, uuids(people.toArray(UUID[]::new)), (row, number) ->
                new MissingStreaks.LedgerLine(row.getObject("user_id", UUID.class),
                        Reason.valueOf(row.getString("reason")), row.getObject("source_id", UUID.class),
                        row.getString("plan_title"), row.getObject("occurred_at", OffsetDateTime.class)
                        .toInstant()));
    }

    /** The rows of the tables of reputation, to tell how many the replay inserted */
    long rows() {
        var rows = this.jdbc.queryForObject(ROWS, Long.class);
        return rows == null ? 0 : rows;
    }

    private static PreparedStatementSetter uuids(UUID[]... arrays) {
        return statement -> {
            for (var index = 0; index < arrays.length; index++) {
                statement.setArray(index + 1, statement.getConnection().createArrayOf("uuid", arrays[index]));
            }
        };
    }

    private static PreparedStatementSetter endorsementKeys(ReputationVolume volume) {
        var endorsements = volume.endorsements();
        return statement -> {
            array(statement, 1, "uuid", endorsements.stream().map(VolumeFact.EndorsementRecord::endorserId)
                    .toArray(UUID[]::new));
            array(statement, 2, "uuid", endorsements.stream().map(VolumeFact.EndorsementRecord::receiverId)
                    .toArray(UUID[]::new));
            array(statement, 3, "text", endorsements.stream().map(VolumeFact.EndorsementRecord::activity)
                    .toArray(String[]::new));
        };
    }

    private static void array(PreparedStatement statement, int index, String type, Object[] values)
            throws SQLException {
        statement.setArray(index, statement.getConnection().createArrayOf(type, values));
    }

    record AppliedSeed(Instant anchor, String worldHash) {
    }

    /**
     * @param outsideRows   the deleted rows of someone outside the volume (facts of a plan of the volume)
     * @param outsidePeople how many people outside the volume those rows belonged to
     * @param outsiders     the people outside the volume who lost a check-in of a plan of the volume: their streaks
     *                      of those weeks are computed again
     */
    record Deletion(int rows, int outsideRows, int outsidePeople, Set<UUID> outsiders) {

        Deletion {
            outsiders = Set.copyOf(outsiders);
        }
    }

    /** Counts the deleted rows, and those of people outside the volume, from the people of each one */
    private static final class DeletedRows {

        private final Set<UUID> persons;
        private final Set<UUID> outsidePeople = new HashSet<>();
        private int rows;
        private int outsideRows;

        DeletedRows(Set<UUID> persons) {
            this.persons = persons;
        }

        void add(List<List<UUID>> peopleOfEachRow) {
            this.rows += peopleOfEachRow.size();
            for (var people : peopleOfEachRow) {
                var outside = new ArrayList<>(people);
                outside.removeAll(this.persons);
                if (!outside.isEmpty()) {
                    this.outsideRows++;
                    this.outsidePeople.addAll(outside);
                }
            }
        }

        void count(int deletedRows) {
            this.rows += deletedRows;
        }

        Deletion deletion(Set<UUID> outsiders) {
            return new Deletion(this.rows, this.outsideRows, this.outsidePeople.size(), outsiders);
        }
    }
}
