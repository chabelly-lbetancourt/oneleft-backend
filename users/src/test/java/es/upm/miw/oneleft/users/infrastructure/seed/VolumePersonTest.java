package es.upm.miw.oneleft.users.infrastructure.seed;

import es.upm.miw.oneleft.users.domain.model.Gender;
import es.upm.miw.oneleft.users.domain.model.Profile;
import es.upm.miw.oneleft.users.domain.model.ValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The parts of a person that depend on the anchor: sign-up and date of birth (contract, sections 1.1 and 5.2). */
class VolumePersonTest {

    private static final List<VolumePerson> PEOPLE = new VolumeUsersFileReader().load().people();

    /** Midday, a 29 of February, New Year's Eve after 23:00 UTC (already the next day in Madrid) and a 1 of March. */
    @ParameterizedTest
    @ValueSource(strings = {"2026-12-13T11:00:00Z", "2028-02-29T11:00:00Z", "2026-12-31T23:30:00Z",
            "2027-03-01T00:30:00Z", "2028-02-28T23:30:00Z"})
    void everyPersonHasTheirAgeOnTheDayOfTheAnchor(String text) {
        var anchor = Instant.parse(text);
        var dayOfTheAnchor = LocalDate.ofInstant(anchor, VolumePerson.ZONE);
        assertThat(PEOPLE).hasSize(VolumeUsersFileReader.PERSONS).allSatisfy(person -> {
            var demographics = person.demographics(anchor);
            assertThat(demographics.age(Clock.fixed(anchor, VolumePerson.ZONE))).isEqualTo(person.ageYears());
            assertThat(demographics.birthDate()).isBefore(dayOfTheAnchor.minusYears(person.ageYears()));
            assertThat(demographics.changes()).isZero();
        });
    }

    @Test
    void placesTheSignUpRelativeToTheAnchor() {
        var anchor = Instant.parse("2026-12-13T11:00:00Z");
        var person = person(18, 1, -6_912_000);
        assertThat(person.createdAt(anchor)).isEqualTo(Instant.parse("2026-09-24T11:00:00Z"));
    }

    @Test
    void theDomainRejectsAMinor() {
        var person = person(17, 360, 0);
        assertThatThrownBy(() -> person.demographics(Instant.parse("2026-12-13T11:00:00Z")))
                .isInstanceOf(ValidationException.class);
    }

    private static VolumePerson person(int age, int birthdayOffsetDays, long createdAtSec) {
        return new VolumePerson(new Profile(UUID.randomUUID(), "Nerea", null, null, List.of()), Gender.WOMAN, age,
                birthdayOffsetDays, createdAtSec);
    }
}
