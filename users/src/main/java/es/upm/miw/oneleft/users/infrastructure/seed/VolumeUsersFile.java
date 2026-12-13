package es.upm.miw.oneleft.users.infrastructure.seed;

import java.util.List;
import java.util.UUID;

/**
 * The validated content of {@code seed-volume/users.jsonl}.
 *
 * @param worldHash the hash shared by the files of every service and Keycloak
 * @param persons   the ids of the 50 people of the volume: the only profiles the seed deletes
 * @param plans     the ids of the 500 plans of the volume (not used by this service)
 */
record VolumeUsersFile(String worldHash, List<UUID> persons, List<UUID> plans, List<VolumePerson> people) {

    VolumeUsersFile {
        persons = List.copyOf(persons);
        plans = List.copyOf(plans);
        people = List.copyOf(people);
    }
}
