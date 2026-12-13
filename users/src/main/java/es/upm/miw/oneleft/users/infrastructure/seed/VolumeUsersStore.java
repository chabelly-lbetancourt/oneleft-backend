package es.upm.miw.oneleft.users.infrastructure.seed;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The writes of the volume seed. Every method but {@link #currentDatabase()} runs inside the seed transaction. */
interface VolumeUsersStore {

    /** The name the server gives to the database of the connection. */
    String currentDatabase();

    /** Creates the control table if needed and locks the row of this service until the transaction ends. */
    Optional<AppliedVolume> lockApplied();

    /** Deletes the profiles (and their hobbies), demographics and consents of these people; returns the rows. */
    int deletePeople(List<UUID> persons);

    /** Inserts the profiles, hobbies, demographics and consents of the people; returns the rows. */
    int insertPeople(List<VolumePerson> people, Instant anchor);

    void saveApplied(AppliedVolume applied);
}
