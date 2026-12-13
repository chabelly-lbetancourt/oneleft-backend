package es.upm.miw.oneleft.users.infrastructure.seed;

import es.upm.miw.oneleft.users.domain.model.Activity;
import es.upm.miw.oneleft.users.domain.model.ApproximateZone;
import es.upm.miw.oneleft.users.domain.model.Gender;
import es.upm.miw.oneleft.users.domain.model.Hobby;
import es.upm.miw.oneleft.users.domain.model.Level;
import es.upm.miw.oneleft.users.domain.model.PrivacyPolicy;
import es.upm.miw.oneleft.users.domain.model.Profile;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Each person becomes one row of profile, demographics and consent, and one of profile_hobby per hobby. */
class VolumeUserRowsTest {

    private static final Instant A = Instant.parse("2026-12-13T11:00:00Z");
    private static final UUID NEREA = UUID.fromString("407d37aa-31f7-38f1-93b1-47f38c2fead3");
    private static final OffsetDateTime SIGN_UP = OffsetDateTime.parse("2026-09-24T11:00:00Z");

    private final VolumePerson nerea = new VolumePerson(new Profile(NEREA, "Nerea", "Pádel los martes.",
            new ApproximateZone("Chamberí", 40.43, -3.7), List.of(new Hobby(Activity.PADEL, Level.INTERMEDIATE),
            new Hobby(Activity.CYCLING, Level.BEGINNER))), Gender.WOMAN, 34, 121, -6_912_000);

    private final VolumePerson withoutZone = new VolumePerson(new Profile(UUID.randomUUID(), "Iker", null, null,
            List.of()), Gender.MAN, 40, 1, 0);

    @Test
    void mapsTheProfile() {
        var rows = VolumeUserRows.profiles(List.of(this.nerea, this.withoutZone), A);
        assertThat(rows.getFirst().getValues()).containsEntry("userId", NEREA).containsEntry("displayName", "Nerea")
                .containsEntry("bio", "Pádel los martes.").containsEntry("zoneName", "Chamberí")
                .containsEntry("zoneLatitude", new BigDecimal("40.43"))
                .containsEntry("zoneLongitude", new BigDecimal("-3.7")).containsEntry("updatedAt", SIGN_UP);
        assertThat(rows.get(1).getValues()).containsEntry("bio", null).containsEntry("zoneName", null)
                .containsEntry("zoneLatitude", null).containsEntry("zoneLongitude", null);
    }

    @Test
    void mapsOneRowPerHobby() {
        assertThat(VolumeUserRows.hobbies(List.of(this.nerea, this.withoutZone)))
                .extracting(row -> row.getValue("activity") + ":" + row.getValue("level"))
                .containsExactly("PADEL:INTERMEDIATE", "CYCLING:BEGINNER");
    }

    @Test
    void mapsTheDemographicsOnTheDayOfTheAnchor() {
        var row = VolumeUserRows.demographics(List.of(this.nerea), A).getFirst();
        assertThat(row.getValues()).containsEntry("userId", NEREA)
                .containsEntry("birthDate", LocalDate.of(1992, 8, 14)).containsEntry("gender", "WOMAN")
                .containsEntry("changes", 0).containsEntry("updatedAt", SIGN_UP);
    }

    @Test
    void acceptsThePrivacyPolicyInForceWhenSigningUp() {
        var row = VolumeUserRows.consents(List.of(this.nerea), A).getFirst();
        assertThat(row.getValues()).containsEntry("userId", NEREA)
                .containsEntry("version", PrivacyPolicy.CURRENT_VERSION).containsEntry("acceptedAt", SIGN_UP);
    }
}
