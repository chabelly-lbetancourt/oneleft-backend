package es.upm.miw.oneleft.reputation.infrastructure.seed;

import java.util.List;
import java.util.UUID;

/**
 * The checked content of {@code seed-volume/reputation.jsonl}: the world it belongs to, the stable ids of the volume
 * and its facts in the order they are replayed.
 *
 * @param persons the 50 people of the volume, by number
 * @param plans   the 500 plans of the volume, by number: what hangs from them is deleted with them
 */
record ReputationVolume(String worldHash, List<UUID> persons, List<UUID> plans, List<VolumeFact> facts) {

    ReputationVolume {
        persons = List.copyOf(persons);
        plans = List.copyOf(plans);
        facts = List.copyOf(facts);
    }

    /** The endorsements of the file: only those are deleted, since an endorsement has no plan */
    List<VolumeFact.EndorsementRecord> endorsements() {
        return this.facts.stream().filter(VolumeFact.EndorsementRecord.class::isInstance)
                .map(VolumeFact.EndorsementRecord.class::cast).toList();
    }
}
