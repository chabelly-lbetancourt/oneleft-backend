package es.upm.miw.oneleft.reputation.infrastructure.seed;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The ids of Java are those of the generator: the vectors of the contract (section 4.1), computed with Python. */
class VolumeIdsTest {

    @Test
    void personsHaveTheIdsOfTheGenerator() {
        assertThat(VolumeIds.person(1)).isEqualTo(UUID.fromString("d4f205a6-0a9e-32bf-9f14-086be4acb135"));
        assertThat(VolumeIds.person(7)).isEqualTo(UUID.fromString("407d37aa-31f7-38f1-93b1-47f38c2fead3"));
    }

    @Test
    void plansHaveTheIdsOfTheGenerator() {
        assertThat(VolumeIds.plan(1)).isEqualTo(UUID.fromString("95968502-6fad-3cd7-8bd1-b149d0362ce5"));
        assertThat(VolumeIds.plan(123)).isEqualTo(UUID.fromString("831ccc1e-fcf2-3dee-b817-d4bb3751fdf1"));
    }

    @Test
    void anyNameGivesTheIdOfTheGenerator() {
        assertThat(VolumeIds.of("oneleft:volume:plan:480:material:1"))
                .isEqualTo(UUID.fromString("9cbba319-387b-35d7-8151-4dbc9e01f715"));
        assertThat(VolumeIds.of("oneleft:volume:plan:480:message:3"))
                .isEqualTo(UUID.fromString("984d9a63-bad1-3fd9-a4c0-72576894c08f"));
        assertThat(VolumeIds.of("oneleft:volume:person:07:alert:1"))
                .isEqualTo(UUID.fromString("c95cacc5-1a5d-39bc-83e9-ff2797d22c35"));
    }
}
