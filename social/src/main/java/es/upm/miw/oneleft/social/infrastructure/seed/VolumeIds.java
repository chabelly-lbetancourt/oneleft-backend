package es.upm.miw.oneleft.social.infrastructure.seed;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * The stable ids of the volume seed, the same that {@code tools/volume-seed/volume_seed/ids.py} computes: MD5 of the
 * UTF-8 bytes of the name, version 3, IETF variant and no namespace.
 */
final class VolumeIds {

    private VolumeIds() {
    }

    static UUID nameUuid(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    /** @param number from 1 to 50 */
    static UUID person(int number) {
        return nameUuid("oneleft:volume:person:%02d".formatted(number));
    }

    /** @param number from 1 to 500, by the start of the plan */
    static UUID plan(int number) {
        return nameUuid("oneleft:volume:plan:%03d".formatted(number));
    }
}
