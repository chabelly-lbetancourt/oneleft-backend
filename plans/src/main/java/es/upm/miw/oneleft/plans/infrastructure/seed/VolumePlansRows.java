package es.upm.miw.oneleft.plans.infrastructure.seed;

import es.upm.miw.oneleft.plans.domain.model.CheckIn;
import es.upm.miw.oneleft.plans.domain.model.Interest;
import es.upm.miw.oneleft.plans.domain.model.Plan;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The rows of each table of plans for the volume (contract, section 5.3), from the domain objects of the file. Every
 * value carries its SQL type, so a null needs no guess from the driver.
 */
final class VolumePlansRows {

    private VolumePlansRows() {
    }

    static List<MapSqlParameterSource> plans(PlansVolume volume) {
        return volume.volumePlans().stream().map(VolumePlansRows::plan).toList();
    }

    static List<MapSqlParameterSource> accessibility(PlansVolume volume) {
        return each(volume, plan -> plan.meetingPoint().accessibility().stream()
                .map(feature -> new Row().uuid("planId", plan.id()).text("feature", feature.name())));
    }

    static List<MapSqlParameterSource> material(PlansVolume volume) {
        return each(volume, plan -> {
            var items = plan.needs().material();
            return IntStream.range(0, items.size()).mapToObj(order -> new Row().uuid("planId", plan.id())
                    .uuid("id", items.get(order).id()).text("name", items.get(order).name())
                    .uuid("broughtBy", items.get(order).broughtBy()).integer("itemOrder", order));
        });
    }

    static List<MapSqlParameterSource> participants(PlansVolume volume) {
        return each(volume, plan -> plan.participants().stream().map(participant -> new Row()
                .uuid("planId", plan.id()).uuid("userId", participant.userId()).text("name", participant.name())
                .instant("joinedAt", participant.joinedAt())));
    }

    static List<MapSqlParameterSource> waitlist(PlansVolume volume) {
        return each(volume, plan -> plan.waitlist().stream().map(waiting -> new Row()
                .uuid("planId", plan.id()).uuid("userId", waiting.userId()).text("name", waiting.name())
                .instant("joinedAt", waiting.joinedAt()).integer("priority", waiting.priority())));
    }

    static List<MapSqlParameterSource> requests(PlansVolume volume) {
        return each(volume, plan -> plan.requests().stream().map(request -> new Row()
                .uuid("planId", plan.id()).uuid("userId", request.userId()).text("name", request.name())
                .text("message", request.message()).text("status", request.status().name())
                .instant("requestedAt", request.requestedAt()).instant("decidedAt", request.decidedAt())
                .text("ageBand", request.ageBand()).text("level", name(request.level()))));
    }

    static List<MapSqlParameterSource> arrivals(PlansVolume volume) {
        return each(volume, plan -> plan.arrivals().stream().map(arrival -> new Row()
                .uuid("planId", plan.id()).uuid("userId", arrival.userId()).text("name", arrival.name())
                .text("status", arrival.status().name()).integer("minutesLate", arrival.minutesLate())
                .instant("announcedAt", arrival.at())));
    }

    static List<MapSqlParameterSource> checkIns(PlansVolume volume) {
        return volume.volumePlans().stream().flatMap(plan -> plan.checkIns().stream())
                .map(VolumePlansRows::checkIn).toList();
    }

    static List<MapSqlParameterSource> availabilities(PlansVolume volume) {
        return volume.availabilities().stream().map(free -> (MapSqlParameterSource) new Row()
                .uuid("userId", free.availability().userId()).decimal("latitude", free.availability().latitude())
                .decimal("longitude", free.availability().longitude()).instant("until", free.availability().until())
                .instant("createdAt", free.createdAt())).toList();
    }

    static List<MapSqlParameterSource> interests(PlansVolume volume) {
        return volume.availabilities().stream().flatMap(free -> free.availability().interests().stream()
                .sorted(Comparator.comparing(Interest::activity))
                .map(interest -> (MapSqlParameterSource) new Row().uuid("userId", free.availability().userId())
                        .text("activity", interest.activity().name()).text("level", name(interest.level()))))
                .toList();
    }

    private static MapSqlParameterSource plan(VolumePlan volumePlan) {
        var plan = volumePlan.plan();
        var point = plan.meetingPoint();
        var minimum = plan.minimum();
        var cost = plan.needs().costPerPerson();
        return new Row().uuid("id", plan.id()).uuid("organizerId", plan.organizer().id())
                .text("organizerName", plan.organizer().name()).text("activity", plan.activity().name())
                .text("activityOther", plan.activityOther()).text("title", plan.title())
                .text("description", plan.description()).text("meetingPoint", point.name())
                .decimal("latitude", point.latitude()).decimal("longitude", point.longitude())
                .instant("startsAt", plan.startsAt()).integer("spots", plan.spots())
                .integer("occupied", plan.occupied()).text("level", name(plan.level()))
                .text("status", plan.status().name()).instant("publishedAt", plan.publishedAt())
                .instant("remindedAt", plan.remindedAt())
                .integer("minParticipants", minimum == null ? null : minimum.participants())
                .instant("minimumDeadline", minimum == null ? null : minimum.deadline())
                .instant("confirmedAt", minimum == null ? null : minimum.confirmedAt())
                .instant("attendanceClosedAt", volumePlan.attendanceClosedAt())
                .bool("requiresApproval", plan.requiresApproval())
                .text("audienceGender", plan.audience().gender().name())
                .integer("minAge", plan.audience().minAge()).integer("maxAge", plan.audience().maxAge())
                .integer("costCents", cost == null ? null : cost.amountCents())
                .text("costCurrency", cost == null ? null : cost.currency());
    }

    private static MapSqlParameterSource checkIn(CheckIn checkIn) {
        return new Row().uuid("planId", checkIn.planId()).uuid("userId", checkIn.userId())
                .text("name", checkIn.name()).instant("checkedInAt", checkIn.at());
    }

    private static List<MapSqlParameterSource> each(PlansVolume volume,
                                                    Function<Plan, Stream<Row>> rowsOfPlan) {
        return volume.volumePlans().stream().map(VolumePlan::plan).flatMap(rowsOfPlan)
                .map(MapSqlParameterSource.class::cast).toList();
    }

    private static String name(Enum<?> code) {
        return code == null ? null : code.name();
    }

    /** One row, each value with its SQL type. */
    private static final class Row extends MapSqlParameterSource {

        Row uuid(String name, UUID value) {
            addValue(name, value, Types.OTHER);
            return this;
        }

        Row text(String name, String value) {
            addValue(name, value, Types.VARCHAR);
            return this;
        }

        Row integer(String name, Integer value) {
            addValue(name, value, Types.INTEGER);
            return this;
        }

        Row decimal(String name, double value) {
            addValue(name, value, Types.DOUBLE);
            return this;
        }

        Row bool(String name, boolean value) {
            addValue(name, value, Types.BOOLEAN);
            return this;
        }

        Row instant(String name, Instant value) {
            addValue(name, value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC),
                    Types.TIMESTAMP_WITH_TIMEZONE);
            return this;
        }
    }
}
