package es.upm.miw.oneleft.chat.infrastructure.seed;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The ids of the seed are the ones the Python generator writes: the vectors of the contract, section 4.1. */
class VolumeIdsTest {

    @Test
    void theIdsMatchTheVectorsOfTheContract() {
        assertThat(VolumeIds.person(1)).hasToString("d4f205a6-0a9e-32bf-9f14-086be4acb135");
        assertThat(VolumeIds.person(7)).hasToString("407d37aa-31f7-38f1-93b1-47f38c2fead3");
        assertThat(VolumeIds.plan(1)).hasToString("95968502-6fad-3cd7-8bd1-b149d0362ce5");
        assertThat(VolumeIds.plan(123)).hasToString("831ccc1e-fcf2-3dee-b817-d4bb3751fdf1");
        assertThat(VolumeIds.message(480, 3)).hasToString("984d9a63-bad1-3fd9-a4c0-72576894c08f");
        assertThat(VolumeIds.of("oneleft:volume:plan:480:material:1"))
                .hasToString("9cbba319-387b-35d7-8151-4dbc9e01f715");
        assertThat(VolumeIds.of("oneleft:volume:person:07:alert:1"))
                .hasToString("c95cacc5-1a5d-39bc-83e9-ff2797d22c35");
    }

    @Test
    void theIdsAreVersion3WithoutANamespace() {
        var id = VolumeIds.plan(1);

        assertThat(id.version()).isEqualTo(3);
        assertThat(id.variant()).isEqualTo(2);
        assertThat(id).isNotEqualTo(UUID.nameUUIDFromBytes(("\0".repeat(16) + "oneleft:volume:plan:001")
                .getBytes(StandardCharsets.UTF_8)));
    }
}
