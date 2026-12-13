package es.upm.miw.oneleft.users.infrastructure.seed;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Stable ids of the volume seed, equal to the ones of {@code tools/volume-seed/volume_seed/ids.py}: MD5 of the UTF-8
 * bytes of the name, version 3, without a namespace.
 */
final class VolumeIds {

    private VolumeIds() {
    }

    static UUID of(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    /** Person {@code NN}, from 1 to 50. */
    static UUID person(int number) {
        return of("oneleft:volume:person:%02d".formatted(number));
    }

    /** Plan {@code NNN}, from 1 to 500. */
    static UUID plan(int number) {
        return of("oneleft:volume:plan:%03d".formatted(number));
    }
}
