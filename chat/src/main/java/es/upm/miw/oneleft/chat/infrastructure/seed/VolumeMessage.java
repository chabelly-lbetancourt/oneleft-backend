package es.upm.miw.oneleft.chat.infrastructure.seed;

import es.upm.miw.oneleft.chat.domain.model.ChatMessage;

import java.time.Instant;
import java.util.UUID;

/**
 * A {@code message} record of {@code chat.jsonl} (contract, section 5.7), with its times in seconds relative to the
 * anchor. It becomes a {@link ChatMessage} only once the anchor of the run is known.
 */
record VolumeMessage(UUID id, UUID planId, UUID authorId, String authorName, String text, long sentAtSec,
                     long planEndsAtSec) {

    /** The message of the domain at this anchor; the constructor of {@link ChatMessage} applies its rules. */
    ChatMessage at(Instant anchor) {
        return new ChatMessage(this.id, this.planId, this.authorId, this.authorName, this.text,
                anchor.plusSeconds(this.sentAtSec), anchor.plusSeconds(this.planEndsAtSec));
    }
}
