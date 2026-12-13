package es.upm.miw.oneleft.plans.infrastructure.seed;

import es.upm.miw.oneleft.plans.domain.model.Availability;

import java.time.Instant;

/** The free mode of a person of the volume (HU-035), built with the rules of the domain, and since when. */
record VolumeAvailability(Availability availability, Instant createdAt) {
}
