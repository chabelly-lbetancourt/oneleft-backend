package es.upm.miw.oneleft.plans.infrastructure.seed;

import es.upm.miw.oneleft.plans.domain.model.CheckIn;
import es.upm.miw.oneleft.plans.domain.model.Plan;

import java.time.Instant;
import java.util.List;

/**
 * A plan of the volume as the file brings it, already built with the rules of the domain, plus what the aggregate
 * does not keep: when its attendance was closed and the check-ins of its group.
 *
 * @param attendanceClosedAt {@code null} while its attendance is still open (or for a cancelled plan)
 */
record VolumePlan(Plan plan, Instant attendanceClosedAt, List<CheckIn> checkIns) {

    VolumePlan {
        checkIns = List.copyOf(checkIns);
    }
}
