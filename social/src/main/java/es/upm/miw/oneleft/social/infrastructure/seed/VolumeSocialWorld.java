package es.upm.miw.oneleft.social.infrastructure.seed;

import es.upm.miw.oneleft.social.domain.model.Activity;
import es.upm.miw.oneleft.social.domain.model.Follow;
import es.upm.miw.oneleft.social.domain.model.Person;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The rows the volume seed writes for one anchor, already checked by the domain. */
record VolumeSocialWorld(List<Person> people, List<Follow> follows, List<HiddenPlan> hiddenPlans,
                         List<Activity> activities) {

    VolumeSocialWorld {
        people = List.copyOf(people);
        follows = List.copyOf(follows);
        hiddenPlans = List.copyOf(hiddenPlans);
        activities = List.copyOf(activities);
    }

    int size() {
        return people.size() + follows.size() + hiddenPlans.size() + activities.size();
    }

    /** A plan someone keeps out of their activity (the domain has no type for it: it is only a filter). */
    record HiddenPlan(UUID userId, UUID planId, Instant hiddenAt) {
    }
}
