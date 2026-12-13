package es.upm.miw.oneleft.users.infrastructure.seed;

import es.upm.miw.oneleft.users.domain.model.Demographics;
import es.upm.miw.oneleft.users.domain.model.Gender;
import es.upm.miw.oneleft.users.domain.model.Profile;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * A person of the volume seed, with the instants relative to the anchor: the profile is already built (and so
 * validated) with the domain constructors, the rest depends on the anchor of the run.
 *
 * @param birthdayOffsetDays days between the last birthday and the day of the anchor (1 to 360)
 * @param createdAtSec       sign-up, in seconds relative to the anchor
 */
record VolumePerson(Profile profile, Gender gender, int ageYears, int birthdayOffsetDays, long createdAtSec) {

    /** The local day of the anchor that the age refers to. */
    static final ZoneId ZONE = ZoneId.of("Europe/Madrid");

    UUID userId() {
        return this.profile.userId();
    }

    Instant createdAt(Instant anchor) {
        return anchor.plusSeconds(this.createdAtSec);
    }

    /** With 1 to 360 days, the age on the day of the anchor is exactly {@link #ageYears}. */
    LocalDate birthDate(Instant anchor) {
        return LocalDate.ofInstant(anchor, ZONE).minusYears(this.ageYears).minusDays(this.birthdayOffsetDays);
    }

    /** Built with the rules of the domain (of age, at most 120 years) on the day of the anchor. */
    Demographics demographics(Instant anchor) {
        return Demographics.first(userId(), birthDate(anchor), this.gender, Clock.fixed(anchor, ZONE));
    }
}
