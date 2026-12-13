package es.upm.miw.oneleft.social.infrastructure.seed;

import es.upm.miw.oneleft.social.domain.model.Activity;
import es.upm.miw.oneleft.social.domain.model.FeedAudience;
import es.upm.miw.oneleft.social.domain.model.FollowStatus;
import es.upm.miw.oneleft.social.domain.model.Person;
import es.upm.miw.oneleft.social.domain.model.Visibility;
import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.ActivityRecord;
import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.FollowRecord;
import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.HiddenPlanRecord;
import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.PersonRecord;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The rules between the records of {@code social.jsonl} (section 5.4 of the contract) that the constructors of the
 * domain cannot see. The domain would cut a long name or title; here it is an error, so that the rows are the file.
 */
final class VolumeSocialRules {

    /** The length of {@code activity.plan_activity} */
    static final int MAX_PLAN_ACTIVITY_LENGTH = 30;

    private VolumeSocialRules() {
    }

    static void check(VolumeSocialData data) {
        var persons = Set.copyOf(data.persons());
        var plans = Set.copyOf(data.plans());
        var people = checkPeople(data.people(), persons);
        data.follows().forEach(follow -> checkFollow(follow, people));
        unique(data.follows(), follow -> List.of(follow.followerId(), follow.followeeId()), "follow");
        data.hiddenPlans().forEach(hidden -> checkHiddenPlan(hidden, persons, plans));
        unique(data.hiddenPlans(), hidden -> List.of(hidden.userId(), hidden.planId()), "hidden plan");
        var hiddenAt = data.hiddenPlans().stream().collect(Collectors.toMap(
                hidden -> List.of(hidden.userId(), hidden.planId()), HiddenPlanRecord::hiddenAtSec));
        data.activities().forEach(activity -> checkActivity(activity, people, plans, hiddenAt));
        unique(data.activities(), activity -> List.of(activity.actorId(), activity.kind(), activity.planId()),
                "activity");
    }

    private static Map<UUID, PersonRecord> checkPeople(List<PersonRecord> records, Set<UUID> persons) {
        var people = new HashMap<UUID, PersonRecord>();
        for (var person : records) {
            var name = person.name();
            if (name.isBlank() || !name.equals(name.strip()) || name.length() > Person.MAX_NAME_LENGTH) {
                throw invalid(person, "the name must be trimmed, not blank and up to "
                        + Person.MAX_NAME_LENGTH + " characters");
            }
            people.put(person.userId(), person);
        }
        if (records.size() != persons.size() || !people.keySet().equals(persons)) {
            throw new IllegalStateException(VolumeSocialFile.RESOURCE
                    + ": the person records must be the people of the volume, once each");
        }
        return people;
    }

    private static void checkFollow(FollowRecord follow, Map<UUID, PersonRecord> people) {
        var followee = people.get(follow.followeeId());
        if (!people.containsKey(follow.followerId()) || followee == null) {
            throw invalid(follow, "both people must be of the volume");
        }
        var accepted = follow.acceptedAtSec();
        if (follow.requestedAtSec() > 0 || accepted != null && (accepted > 0 || accepted < follow.requestedAtSec())) {
            throw invalid(follow, "requestedAt <= acceptedAt <= anchor");
        }
        if (follow.status() == FollowStatus.PENDING && followee.visibility() != Visibility.PRIVATE) {
            throw invalid(follow, "only a private profile has pending requests");
        }
        if (followee.visibility() == Visibility.PUBLIC && !Objects.equals(accepted, follow.requestedAtSec())) {
            throw invalid(follow, "following a public profile is accepted at once");
        }
    }

    private static void checkHiddenPlan(HiddenPlanRecord hidden, Set<UUID> persons, Set<UUID> plans) {
        if (!persons.contains(hidden.userId()) || !plans.contains(hidden.planId())) {
            throw invalid(hidden, "a person of the volume hides a plan of the volume");
        }
        if (hidden.hiddenAtSec() > 0) {
            throw invalid(hidden, "hidden after the anchor");
        }
    }

    private static void checkActivity(ActivityRecord activity, Map<UUID, PersonRecord> people, Set<UUID> plans,
                                      Map<List<UUID>, Long> hiddenAt) {
        var actor = people.get(activity.actorId());
        if (actor == null || !plans.contains(activity.planId())) {
            throw invalid(activity, "a person of the volume in a plan of the volume");
        }
        if (actor.feedAudience() == FeedAudience.NOBODY) {
            throw invalid(activity, "the actor shares their activity with nobody");
        }
        var hidden = hiddenAt.get(List.of(activity.actorId(), activity.planId()));
        if (hidden != null && hidden <= activity.occurredAtSec()) {
            throw invalid(activity, "the actor had already hidden the plan");
        }
        var title = activity.planTitle();
        if (activity.occurredAtSec() > 0 || title.isBlank() || !title.equals(title.strip())
                || title.length() > Activity.MAX_TITLE_LENGTH
                || activity.planActivity().isBlank() || activity.planActivity().length() > MAX_PLAN_ACTIVITY_LENGTH) {
            throw invalid(activity, "it happened after the anchor, or its title or activity do not fit");
        }
    }

    private static <T> void unique(List<T> records, Function<T, List<?>> key, String type) {
        var seen = new HashSet<List<?>>();
        records.stream().filter(record -> !seen.add(key.apply(record))).findFirst().ifPresent(record -> {
            throw invalid(record, "a repeated " + type);
        });
    }

    private static IllegalStateException invalid(Object record, String rule) {
        return new IllegalStateException(VolumeSocialFile.RESOURCE + ": " + record + " breaks a rule: " + rule);
    }
}
