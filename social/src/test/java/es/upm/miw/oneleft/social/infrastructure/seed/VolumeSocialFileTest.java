package es.upm.miw.oneleft.social.infrastructure.seed;

import es.upm.miw.oneleft.social.domain.model.ActivityType;
import es.upm.miw.oneleft.social.domain.model.FeedAudience;
import es.upm.miw.oneleft.social.domain.model.FollowStatus;
import es.upm.miw.oneleft.social.domain.model.Visibility;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VolumeSocialFileTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");

    private final VolumeSocialFixture fixture = new VolumeSocialFixture();

    @Test
    void theFileOfTheGeneratorIsValidAndHasTheCountsOfItsHeader() {
        var data = VolumeSocialFile.load();

        assertThat(data.worldHash()).hasSize(64);
        assertThat(data.persons()).hasSize(50).startsWith(UUID.fromString("d4f205a6-0a9e-32bf-9f14-086be4acb135"));
        assertThat(data.plans()).hasSize(500).startsWith(UUID.fromString("95968502-6fad-3cd7-8bd1-b149d0362ce5"));
        assertThat(data.people()).hasSize(50);
        assertThat(data.follows()).hasSize(444);
        assertThat(data.hiddenPlans()).hasSize(20);
        assertThat(data.activities()).hasSize(2947);
    }

    @Test
    void theDomainAcceptsEveryRecordOfTheFileOfTheGenerator() {
        var world = VolumeSocialFile.load().at(ANCHOR);

        assertThat(world.size()).isEqualTo(50 + 444 + 20 + 2947);
        assertThat(world.follows()).allSatisfy(follow -> assertThat(follow.requestedAt()).isBeforeOrEqualTo(ANCHOR));
    }

    @Test
    void theRecordsBecomeDomainObjectsAtTheAnchor() {
        var world = fixture.parse().at(ANCHOR);

        var person = world.people().get(1);
        assertThat(person.userId()).isEqualTo(VolumeIds.person(2));
        assertThat(person.name()).isEqualTo("Person 2");
        assertThat(person.visibility()).isEqualTo(Visibility.PRIVATE);
        assertThat(world.people().get(2).feedAudience()).isEqualTo(FeedAudience.NOBODY);
        var pending = world.follows().getFirst();
        assertThat(pending.status()).isEqualTo(FollowStatus.PENDING);
        assertThat(pending.requestedAt()).isEqualTo(ANCHOR.minusSeconds(500));
        assertThat(pending.acceptedAt()).isNull();
        assertThat(world.follows().get(1).acceptedAt()).isEqualTo(ANCHOR.minusSeconds(100));
        var hidden = world.hiddenPlans().getFirst();
        assertThat(hidden).isEqualTo(new VolumeSocialWorld.HiddenPlan(VolumeIds.person(5), VolumeIds.plan(1),
                ANCHOR.minusSeconds(50)));
        var activity = world.activities().getFirst();
        assertThat(activity.actorId()).isEqualTo(VolumeIds.person(4));
        assertThat(activity.type()).isEqualTo(ActivityType.PUBLISHED);
        assertThat(activity.planTitle()).isEqualTo("Pádel al salir");
        assertThat(activity.planActivity()).isEqualTo("PADEL");
        assertThat(activity.startsAt()).isEqualTo(ANCHOR.plusSeconds(3600));
        assertThat(activity.occurredAt()).isEqualTo(ANCHOR.minusSeconds(7200));
    }

    @Test
    void aHeaderOfAnotherServiceIsRejected() {
        fixture.header.put("service", "plans");

        assertThatThrownBy(fixture::parse).isInstanceOf(IllegalStateException.class).hasMessageContaining("service");
    }

    @Test
    void anotherVersionIsRejected() {
        fixture.header.put("version", 2);

        assertThatThrownBy(fixture::parse).hasMessageContaining("version 2 is not 1");
    }

    @Test
    void aBodyThatDoesNotMatchItsHashIsRejected() {
        var bytes = new String(fixture.bytes(), StandardCharsets.UTF_8).replace("Person 7\"", "Person 8\"")
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> VolumeSocialFile.parse(bytes)).hasMessageContaining("bodySha256");
    }

    @Test
    void countsThatDoNotMatchAreRejected() {
        fixture.header.put("counts", Map.of("ids", 1, "person", 50, "follow", 2, "hidden_plan", 1));

        assertThatThrownBy(fixture::parse).hasMessageContaining("records of type activity");
    }

    @Test
    void anUnknownRecordTypeIsRejected() {
        fixture.records.add(VolumeSocialFixture.record("type", "block"));

        assertThatThrownBy(fixture::parse).hasMessageContaining("unknown record type 'block'");
    }

    @Test
    void anUnknownFieldIsRejected() {
        fixture.first("follow").put("note", "hello");

        assertThatThrownBy(fixture::parse).hasMessageContaining("unknown fields [note]");
    }

    @Test
    void aMissingFieldIsRejected() {
        fixture.first("activity").remove("planTitle");

        assertThatThrownBy(fixture::parse).hasMessageContaining("missing fields [planTitle]");
    }

    @Test
    void aFieldOfAnotherTypeIsRejected() {
        fixture.first("hidden_plan").put("hiddenAtSec", "-50");

        assertThatThrownBy(fixture::parse).hasMessageContaining("hiddenAtSec must be an integer");
    }

    @Test
    void anUnknownCodeIsRejected() {
        fixture.first("person").put("visibility", "FRIENDS");

        assertThatThrownBy(fixture::parse).hasMessageContaining("unknown code 'FRIENDS'");
    }

    @Test
    void recordsOutOfOrderAreRejected() {
        fixture.records.add(VolumeSocialFixture.record("type", "person", "userId", VolumeSocialFixture.person(1),
                "name", "Late", "visibility", "PUBLIC", "feedAudience", "FOLLOWERS"));

        assertThatThrownBy(fixture::parse).hasMessageContaining("a person record after the activity records");
    }

    @Test
    void idsThatAreNotTheStableOnesAreRejected() {
        var ids = fixture.first("ids");
        var plans = new ArrayList<Object>((List<?>) ids.get("plans"));
        plans.set(0, UUID.randomUUID().toString());
        ids.put("plans", plans);

        assertThatThrownBy(fixture::parse).hasMessageContaining("plans are not the 500 stable ids");
    }

    @Test
    void aFileWithoutTheFinalNewLineIsRejected() {
        var bytes = fixture.bytes();
        var cut = Arrays.copyOf(bytes, bytes.length - 1);

        assertThatThrownBy(() -> VolumeSocialFile.parse(cut)).hasMessageContaining("must end with a new line");
    }

    @Test
    void aLineThatIsNotJsonIsRejected() {
        var text = new String(fixture.bytes(), StandardCharsets.UTF_8);
        var broken = "{not json" + text.substring(text.indexOf('\n'));

        assertThatThrownBy(() -> VolumeSocialFile.parse(broken.getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("line 1: not valid JSON");
    }

    @Test
    void aPendingRequestToAPublicProfileIsRejected() {
        var follow = fixture.first("follow");
        follow.put("followeeId", VolumeSocialFixture.person(6));

        assertThatThrownBy(fixture::parse).hasMessageContaining("only a private profile has pending requests");
    }

    @Test
    void aFollowOfAPublicProfileAcceptedLaterIsRejected() {
        fixture.records.stream().filter(record -> "ACCEPTED".equals(record.get("status"))).findFirst().orElseThrow()
                .put("acceptedAtSec", -10);

        assertThatThrownBy(fixture::parse).hasMessageContaining("accepted at once");
    }

    @Test
    void aFollowOfSomeoneOutsideTheVolumeIsRejected() {
        fixture.first("follow").put("followerId", UUID.randomUUID().toString());

        assertThatThrownBy(fixture::parse).hasMessageContaining("both people must be of the volume");
    }

    @Test
    void aFollowRequestedAfterTheAnchorIsRejected() {
        fixture.first("follow").put("requestedAtSec", 10);

        assertThatThrownBy(fixture::parse).hasMessageContaining("requestedAt <= acceptedAt <= anchor");
    }

    @Test
    void aRepeatedFollowIsRejected() {
        fixture.records.add(fixture.records.indexOf(fixture.first("follow")) + 1,
                new LinkedHashMap<>(fixture.first("follow")));

        assertThatThrownBy(fixture::parse).hasMessageContaining("a repeated follow");
    }

    @Test
    void aPlanOutsideTheVolumeCannotBeHidden() {
        fixture.first("hidden_plan").put("planId", UUID.randomUUID().toString());

        assertThatThrownBy(fixture::parse).hasMessageContaining("hides a plan of the volume");
    }

    @Test
    void theActivityOfSomeoneWhoSharesItWithNobodyIsRejected() {
        fixture.first("activity").put("actorId", VolumeSocialFixture.person(3));

        assertThatThrownBy(fixture::parse).hasMessageContaining("shares their activity with nobody");
    }

    @Test
    void theActivityOfAPlanAlreadyHiddenIsRejected() {
        fixture.first("hidden_plan").put("hiddenAtSec", -7300);
        fixture.first("hidden_plan").put("userId", VolumeSocialFixture.person(4));

        assertThatThrownBy(fixture::parse).hasMessageContaining("had already hidden the plan");
    }

    @Test
    void aTitleLongerThanTheDomainAllowsIsRejectedInsteadOfCut() {
        fixture.first("activity").put("planTitle", "x".repeat(81));

        assertThatThrownBy(fixture::parse).hasMessageContaining("title or activity do not fit");
    }

    @Test
    void aTitleWithSpacesAroundIsRejectedInsteadOfTrimmed() {
        fixture.first("activity").put("planTitle", " Pádel al salir");

        assertThatThrownBy(fixture::parse).hasMessageContaining("title or activity do not fit");
    }

    @Test
    void aNameLongerThanTheDomainAllowsIsRejectedInsteadOfCut() {
        fixture.first("person").put("name", "x".repeat(51));

        assertThatThrownBy(fixture::parse).hasMessageContaining("up to 50 characters");
    }

    @Test
    void aMissingPersonOfTheVolumeIsRejected() {
        fixture.records.remove(fixture.first("person"));

        assertThatThrownBy(fixture::parse).hasMessageContaining("the people of the volume, once each");
    }
}
