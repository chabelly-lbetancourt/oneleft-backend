package es.upm.miw.oneleft.social.infrastructure.seed;

import java.time.Instant;
import java.util.Optional;

/** Where the volume seed reads and writes, inside the transaction of the seed (except the guard). */
interface VolumeSocialStore {

    /** The name the server gives to the database of the connection. */
    String currentDatabase();

    /** Creates the control table if needed and locks the row of this service until the end of the transaction. */
    Optional<AppliedAnchor> lockAppliedAnchor();

    /** Deletes only what hangs from the plans of the file and the follows of the file. */
    Deletion deleteVolumeRows(VolumeSocialData data);

    /** Inserts the rows of the world (the people are inserted or updated). */
    int insert(VolumeSocialWorld world);

    void saveAppliedAnchor(Instant anchor, String worldHash);

    record AppliedAnchor(Instant anchor, String worldHash) {
    }

    /**
     * @param rows           every deleted row
     * @param outsiderRows   the rows of people outside the volume that hung from the plans of the volume
     * @param outsiderPeople how many people those rows were of
     */
    record Deletion(int rows, int outsiderRows, int outsiderPeople) {
    }
}
