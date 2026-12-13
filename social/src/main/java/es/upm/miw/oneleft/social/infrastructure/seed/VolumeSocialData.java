package es.upm.miw.oneleft.social.infrastructure.seed;

import es.upm.miw.oneleft.social.domain.model.Activity;
import es.upm.miw.oneleft.social.domain.model.ActivityType;
import es.upm.miw.oneleft.social.domain.model.FeedAudience;
import es.upm.miw.oneleft.social.domain.model.Follow;
import es.upm.miw.oneleft.social.domain.model.FollowStatus;
import es.upm.miw.oneleft.social.domain.model.Person;
import es.upm.miw.oneleft.social.domain.model.Visibility;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What {@code seed-volume/social.jsonl} holds, as it is written: every time is a number of seconds relative to the
 * anchor. {@link #at(Instant)} turns it into domain objects for one anchor.
 *
 * @param persons the ids of the 50 people of the volume, the only people whose rows the seed may rewrite
 * @param plans   the ids of the 500 plans of the volume, whose activity and hidden plans are rewritten
 */
record VolumeSocialData(String worldHash, List<UUID> persons, List<UUID> plans, List<PersonRecord> people,
                        List<FollowRecord> follows, List<HiddenPlanRecord> hiddenPlans,
                        List<ActivityRecord> activities) {

    VolumeSocialData {
        persons = List.copyOf(persons);
        plans = List.copyOf(plans);
        people = List.copyOf(people);
        follows = List.copyOf(follows);
        hiddenPlans = List.copyOf(hiddenPlans);
        activities = List.copyOf(activities);
    }

    /** The rows of the file for the anchor, built with the constructors of the domain. */
    VolumeSocialWorld at(Instant anchor) {
        return new VolumeSocialWorld(
                people.stream().map(PersonRecord::toPerson).toList(),
                follows.stream().map(follow -> follow.toFollow(anchor)).toList(),
                hiddenPlans.stream().map(hidden -> hidden.toRow(anchor)).toList(),
                activities.stream().map(activity -> activity.toActivity(anchor)).toList());
    }

    record PersonRecord(UUID userId, String name, Visibility visibility, FeedAudience feedAudience) {

        static final Set<String> FIELDS = Set.of("type", "userId", "name", "visibility", "feedAudience");

        static PersonRecord of(VolumeJsonLine line) {
            line.expectFields(FIELDS);
            return new PersonRecord(line.uuid("userId"), line.string("name"),
                    line.code("visibility", Visibility.class), line.code("feedAudience", FeedAudience.class));
        }

        Person toPerson() {
            return new Person(userId, name, visibility, feedAudience);
        }
    }

    record FollowRecord(UUID followerId, UUID followeeId, FollowStatus status, long requestedAtSec,
                        Long acceptedAtSec) {

        static final Set<String> FIELDS =
                Set.of("type", "followerId", "followeeId", "status", "requestedAtSec", "acceptedAtSec");

        static FollowRecord of(VolumeJsonLine line) {
            line.expectFields(FIELDS);
            return new FollowRecord(line.uuid("followerId"), line.uuid("followeeId"),
                    line.code("status", FollowStatus.class), line.integer("requestedAtSec"),
                    line.nullableInteger("acceptedAtSec"));
        }

        Follow toFollow(Instant anchor) {
            return new Follow(followerId, followeeId, status, anchor.plusSeconds(requestedAtSec),
                    acceptedAtSec == null ? null : anchor.plusSeconds(acceptedAtSec));
        }
    }

    record HiddenPlanRecord(UUID userId, UUID planId, long hiddenAtSec) {

        static final Set<String> FIELDS = Set.of("type", "userId", "planId", "hiddenAtSec");

        static HiddenPlanRecord of(VolumeJsonLine line) {
            line.expectFields(FIELDS);
            return new HiddenPlanRecord(line.uuid("userId"), line.uuid("planId"), line.integer("hiddenAtSec"));
        }

        VolumeSocialWorld.HiddenPlan toRow(Instant anchor) {
            return new VolumeSocialWorld.HiddenPlan(userId, planId, anchor.plusSeconds(hiddenAtSec));
        }
    }

    record ActivityRecord(UUID actorId, ActivityType kind, UUID planId, String planTitle, String planActivity,
                          long startsAtSec, long occurredAtSec) {

        static final Set<String> FIELDS = Set.of("type", "actorId", "kind", "planId", "planTitle", "planActivity",
                "startsAtSec", "occurredAtSec");

        static ActivityRecord of(VolumeJsonLine line) {
            line.expectFields(FIELDS);
            return new ActivityRecord(line.uuid("actorId"), line.code("kind", ActivityType.class),
                    line.uuid("planId"), line.string("planTitle"), line.string("planActivity"),
                    line.integer("startsAtSec"), line.integer("occurredAtSec"));
        }

        Activity toActivity(Instant anchor) {
            return new Activity(actorId, kind, planId, planTitle, planActivity, anchor.plusSeconds(startsAtSec),
                    anchor.plusSeconds(occurredAtSec));
        }
    }
}
