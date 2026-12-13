package es.upm.miw.oneleft.notifications.infrastructure.seed;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The ids of Java are the ones of the generator: the test vectors of the contract (section 4.1). */
class VolumeIdsTest {

    @ParameterizedTest
    @CsvSource({
            "oneleft:volume:person:01, d4f205a6-0a9e-32bf-9f14-086be4acb135",
            "oneleft:volume:person:07, 407d37aa-31f7-38f1-93b1-47f38c2fead3",
            "oneleft:volume:plan:001, 95968502-6fad-3cd7-8bd1-b149d0362ce5",
            "oneleft:volume:plan:123, 831ccc1e-fcf2-3dee-b817-d4bb3751fdf1",
            "oneleft:volume:plan:480:material:1, 9cbba319-387b-35d7-8151-4dbc9e01f715",
            "oneleft:volume:plan:480:message:3, 984d9a63-bad1-3fd9-a4c0-72576894c08f",
            "oneleft:volume:person:07:alert:1, c95cacc5-1a5d-39bc-83e9-ff2797d22c35"
    })
    void vectorsOfTheContract(String name, String id) {
        assertThat(VolumeIds.of(name)).isEqualTo(UUID.fromString(id));
    }

    @Test
    void numbersArePaddedLikeTheGenerator() {
        assertThat(VolumeIds.person(1)).isEqualTo(UUID.fromString("d4f205a6-0a9e-32bf-9f14-086be4acb135"));
        assertThat(VolumeIds.person(7)).isEqualTo(UUID.fromString("407d37aa-31f7-38f1-93b1-47f38c2fead3"));
        assertThat(VolumeIds.plan(1)).isEqualTo(UUID.fromString("95968502-6fad-3cd7-8bd1-b149d0362ce5"));
        assertThat(VolumeIds.plan(123)).isEqualTo(UUID.fromString("831ccc1e-fcf2-3dee-b817-d4bb3751fdf1"));
        assertThat(VolumeIds.alert(7, 1)).isEqualTo(UUID.fromString("c95cacc5-1a5d-39bc-83e9-ff2797d22c35"));
    }
}
