package es.upm.miw.oneleft.plans.infrastructure.seed;

import java.util.List;
import java.util.UUID;

/**
 * Everything {@code seed-volume/plans.jsonl} brings, checked and turned into instants with the anchor of the run.
 *
 * @param persons the 50 people of the volume, by number
 * @param plans   the ids of the 500 plans of the volume, by number: the only plans the seed deletes
 */
record PlansVolume(String worldHash, List<UUID> persons, List<UUID> plans, List<VolumePlan> volumePlans,
                   List<VolumeAvailability> availabilities) {

    PlansVolume {
        persons = List.copyOf(persons);
        plans = List.copyOf(plans);
        volumePlans = List.copyOf(volumePlans);
        availabilities = List.copyOf(availabilities);
    }

    /** The people whose free mode the file brings: only theirs is replaced. */
    List<UUID> availabilityUsers() {
        return this.availabilities.stream().map(free -> free.availability().userId()).toList();
    }
}
