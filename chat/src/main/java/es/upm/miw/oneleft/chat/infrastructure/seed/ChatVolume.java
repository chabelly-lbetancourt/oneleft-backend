package es.upm.miw.oneleft.chat.infrastructure.seed;

import java.util.List;
import java.util.UUID;

/**
 * The checked content of {@code chat.jsonl}: the world it belongs to, the stable ids of the volume and the messages.
 *
 * @param worldHash the same in the six files of one generation
 * @param persons   the 50 people of the volume, by number
 * @param plans     the 500 plans of the volume, by number; their messages are the only ones the seed deletes
 * @param messages  in the order of the file
 */
record ChatVolume(String worldHash, List<UUID> persons, List<UUID> plans, List<VolumeMessage> messages) {

    ChatVolume {
        persons = List.copyOf(persons);
        plans = List.copyOf(plans);
        messages = List.copyOf(messages);
    }
}
