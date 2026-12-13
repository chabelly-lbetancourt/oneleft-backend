package es.upm.miw.oneleft.chat.infrastructure.seed;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Stable ids of the volume seed, the same ones the generator writes (tools/volume-seed/volume_seed/ids.py): version 3
 * UUIDs of the MD5 of the name, without a namespace.
 */
final class VolumeIds {

    private VolumeIds() {
    }

    static UUID of(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    static UUID person(int nn) {
        return of("oneleft:volume:person:%02d".formatted(nn));
    }

    static UUID plan(int nnn) {
        return of("oneleft:volume:plan:%03d".formatted(nnn));
    }

    /** The {@code k}-th message (1, 2...) sent in the chat of plan {@code nnn}. */
    static UUID message(int nnn, int k) {
        return of("oneleft:volume:plan:%03d:message:%d".formatted(nnn, k));
    }
}
