package es.upm.miw.oneleft.plans.infrastructure.seed;

import es.upm.miw.oneleft.plans.domain.model.ArrivalStatus;
import es.upm.miw.oneleft.plans.domain.model.CheckIn;
import es.upm.miw.oneleft.plans.domain.model.JoinRequest;
import es.upm.miw.oneleft.plans.domain.model.Participant;
import es.upm.miw.oneleft.plans.domain.model.Plan;
import es.upm.miw.oneleft.plans.domain.model.PlanStatus;
import es.upm.miw.oneleft.plans.domain.model.RequestStatus;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The committed {@code plans.jsonl}, built into the domain with an anchor, follows the rules of plans at that anchor
 * (contract, sections 4.3 and 5.3): statuses as {@link Plan#advance} would leave them, the reminder in its three cases,
 * the minimum, the attendance, who is in each list and in which order ({@code PlanEntity} loads them with
 * {@code @OrderBy}). If the generator and the domain drift apart, this test says where.
 */
class VolumePlanRecordsTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private static final PlansVolume VOLUME = committedVolume();
    private static final List<VolumePlan> PLANS = VOLUME.volumePlans();
    private static final Duration FIVE_MINUTES = Duration.ofMinutes(5);
    private static final Duration HALF_HOUR = Duration.ofMinutes(30);

    private static PlansVolume committedVolume() {
        try {
            return VolumePlansFile.read(new ClassPathResource(VolumePlansSeeder.RESOURCE).getContentAsByteArray(),
                    ANCHOR);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Stream<Plan> plans() {
        return PLANS.stream().map(VolumePlan::plan);
    }

    private static boolean cancelled(Plan plan) {
        return plan.status() == PlanStatus.CANCELLED;
    }

    /** Cancelled at the deadline of its minimum, because not enough people joined. */
    private static boolean cancelledByMinimum(Plan plan) {
        return cancelled(plan) && plan.minimum() != null && plan.minimum().pending()
                && !plan.minimum().deadline().isAfter(ANCHOR);
    }

    /** When a person joined the group: the organizer, when they published it. */
    private static Instant joinedAt(Plan plan, UUID userId) {
        return plan.organizer().id().equals(userId) ? plan.publishedAt() : plan.participants().stream()
                .filter(participant -> participant.userId().equals(userId)).findFirst().orElseThrow().joinedAt();
    }

    private static PlanStatus expectedStatus(Plan plan) {
        if (!plan.startsAt().plus(Plan.DURATION).isAfter(ANCHOR)) {
            return PlanStatus.FINISHED;
        }
        if (!plan.startsAt().isAfter(ANCHOR)) {
            return PlanStatus.IN_PROGRESS;
        }
        return plan.occupied() == plan.spots() ? PlanStatus.FULL : PlanStatus.OPEN;
    }

    @Test
    void theStretchesOfPlansOfTheContract() {
        assertThat(plans().filter(plan -> plan.startsAt().isAfter(ANCHOR.minus(Duration.ofHours(3)))
                && !plan.startsAt().isAfter(ANCHOR.minus(FIVE_MINUTES)))).as("in progress").hasSize(6);
        assertThat(plans().filter(plan -> !plan.startsAt().isAfter(ANCHOR.minus(Duration.ofHours(3)))))
                .as("past").hasSize(458);
        assertThat(plans().filter(plan -> plan.startsAt().isAfter(ANCHOR))).as("future").hasSize(36)
                .allSatisfy(plan -> assertThat(plan.startsAt()).isBetween(ANCHOR.plus(Duration.ofMinutes(20)),
                        ANCHOR.plus(Duration.ofHours(47).plusMinutes(30))));
        assertThat(plans().filter(VolumePlanRecordsTest::cancelled)).hasSize(37);
        assertThat(plans().filter(VolumePlanRecordsTest::cancelledByMinimum)).hasSize(15);
    }

    @Test
    void theStatusIsTheOneOfItsLifecycleAtTheAnchor() {
        assertThat(plans().filter(plan -> !cancelled(plan))).allSatisfy(plan -> {
            assertThat(plan.status()).as(plan.title()).isEqualTo(expectedStatus(plan));
            assertThat(plan.advance(ANCHOR)).as("nothing left to advance").isSameAs(plan);
            assertThat(plan.needsReminder(ANCHOR)).as("no reminder left behind").isFalse();
            assertThat(plan.needsMinimumCheck(ANCHOR)).as("no minimum left unchecked").isFalse();
        });
    }

    @Test
    void publishedWithinTheHorizonAndBeforeTheAnchor() {
        assertThat(plans()).allSatisfy(plan -> {
            assertThat(plan.publishedAt()).isBetween(plan.startsAt().minus(Plan.MAX_HORIZON),
                    plan.startsAt().minus(Plan.MIN_LEAD_TIME));
            assertThat(plan.publishedAt()).isBeforeOrEqualTo(ANCHOR);
            assertThat(plan.occupied()).isEqualTo(plan.participants().size()).isLessThanOrEqualTo(plan.spots());
        });
    }

    @Test
    void theReminderInItsThreeCases() {
        assertThat(plans()).allSatisfy(plan -> {
            var lead = plan.startsAt().minus(Plan.REMINDER_LEAD);
            if (!plan.publishedAt().isBefore(lead)) {
                assertThat(plan.remindedAt()).as("published late: reminded when published")
                        .isEqualTo(plan.publishedAt());
            } else if (plan.minimum() != null && plan.minimum().deadline().isAfter(ANCHOR)) {
                assertThat(plan.remindedAt()).as("its minimum is still pending").isNull();
            } else {
                assertThat(plan.remindedAt()).as(plan.title()).isIn(expectedReminder(plan, lead), null);
                if (!cancelled(plan)) {
                    assertThat(plan.remindedAt()).isEqualTo(expectedReminder(plan, lead));
                }
            }
        });
    }

    /** {@code max(startsAt - 30 min, confirmedAt)} if it came before the anchor, a cancellation and the start. */
    private static Instant expectedReminder(Plan plan, Instant lead) {
        var confirmedAt = plan.minimum() == null ? null : plan.minimum().confirmedAt();
        var reminder = confirmedAt != null && confirmedAt.isAfter(lead) ? confirmedAt : lead;
        var limit = cancelledByMinimum(plan) ? plan.minimum().deadline() : ANCHOR;
        return !reminder.isAfter(limit) && reminder.isBefore(plan.startsAt()) ? reminder : null;
    }

    @Test
    void theMinimumIsConfirmedOrCancelledAtItsDeadline() {
        assertThat(plans().filter(plan -> plan.minimum() != null)).isNotEmpty().allSatisfy(plan -> {
            var minimum = plan.minimum();
            assertThat(minimum.deadline()).isAfterOrEqualTo(plan.publishedAt().plus(FIVE_MINUTES));
            if (minimum.deadline().isAfter(ANCHOR)) {
                assertThat(minimum.pending()).isTrue();
                assertThat(minimum.deadline()).isAfterOrEqualTo(ANCHOR.plus(Duration.ofMinutes(20)));
            } else if (minimum.pending()) {
                assertThat(plan.status()).isEqualTo(PlanStatus.CANCELLED);
                assertThat(minimum.deadline()).isBefore(plan.startsAt());
            } else {
                assertThat(minimum.confirmedAt()).isEqualTo(minimum.deadline());
                assertThat(plan.occupied()).isGreaterThanOrEqualTo(minimum.participants());
            }
        });
    }

    @Test
    void theAttendanceIsClosedOnlyWhereTheCheckInHasClosed() {
        assertThat(PLANS).allSatisfy(volumePlan -> {
            var plan = volumePlan.plan();
            var closed = !cancelled(plan) && !plan.startsAt().plus(HALF_HOUR).isAfter(ANCHOR);
            assertThat(volumePlan.attendanceClosedAt()).as(plan.title())
                    .isEqualTo(closed ? plan.startsAt().plus(CheckIn.CLOSES_AFTER) : null);
        });
    }

    @Test
    void participantsJoinedInOrderAfterPublishingAndBeforeTheStart() {
        assertThat(plans()).allSatisfy(plan -> {
            assertThat(plan.participants()).extracting(Participant::userId).doesNotContain(plan.organizer().id())
                    .doesNotHaveDuplicates();
            assertThat(plan.participants()).allSatisfy(participant -> assertThat(participant.joinedAt())
                    .isAfterOrEqualTo(plan.publishedAt()).isBefore(plan.startsAt()).isBefore(ANCHOR));
            assertThat(plan.participants()).extracting(Participant::joinedAt).isSortedAccordingTo(Comparator
                    .naturalOrder()).doesNotHaveDuplicates();
        });
    }

    @Test
    void theWaitingListOnlyInFullFuturePlansAndInItsOrder() {
        var withWaitlist = plans().filter(plan -> !plan.waitlist().isEmpty()).toList();

        assertThat(withWaitlist).isNotEmpty().allSatisfy(plan -> {
            assertThat(plan.status()).isEqualTo(PlanStatus.FULL);
            assertThat(plan.requiresApproval()).isFalse();
            assertThat(plan.waitlist()).hasSizeLessThanOrEqualTo(Plan.MAX_WAITLIST)
                    .noneMatch(waiting -> plan.isMember(waiting.userId()));
            assertThat(plan.waitlist()).isSortedAccordingTo(Comparator.comparingInt(Participant::priority).reversed()
                    .thenComparing(Participant::joinedAt));
            assertThat(plan.waitlist()).extracting(Participant::joinedAt).doesNotHaveDuplicates();
        });
    }

    @Test
    void requestsOnlyWithApprovalAndAcceptedExactlyForTheParticipants() {
        assertThat(plans().filter(plan -> !plan.requiresApproval())).allSatisfy(plan ->
                assertThat(plan.requests()).isEmpty());
        assertThat(plans().filter(Plan::requiresApproval)).isNotEmpty().allSatisfy(plan -> {
            var accepted = plan.requests().stream().filter(request -> request.status() == RequestStatus.ACCEPTED)
                    .toList();
            assertThat(accepted).extracting(JoinRequest::userId).containsExactlyInAnyOrderElementsOf(
                    plan.participants().stream().map(Participant::userId).toList());
            assertThat(accepted).allSatisfy(request -> assertThat(request.decidedAt())
                    .isEqualTo(joinedAt(plan, request.userId())));
            assertThat(plan.requests()).extracting(JoinRequest::requestedAt)
                    .isSortedAccordingTo(Comparator.naturalOrder()).doesNotHaveDuplicates();
            assertThat(plan.requests()).filteredOn(JoinRequest::isPending)
                    .allSatisfy(request -> assertThat(request.decidedAt()).isNull());
        });
    }

    @Test
    void noRequestIsPendingInAPlanThatFilledUpAndTheOldOnesExpire() {
        assertThat(plans().filter(plan -> plan.occupied() == plan.spots())).allSatisfy(plan ->
                assertThat(plan.requests()).noneMatch(JoinRequest::isPending));
        assertThat(plans().filter(plan -> !plan.startsAt().isAfter(ANCHOR))).allSatisfy(plan ->
                assertThat(plan.requests()).filteredOn(JoinRequest::isPending).allSatisfy(request ->
                        assertThat(plan.statusOf(request, ANCHOR)).isEqualTo(RequestStatus.EXPIRED)));
    }

    @Test
    void arrivalsOnlyBeforeTheStartFromTheGroup() {
        assertThat(plans().filter(plan -> !plan.arrivals().isEmpty())).isNotEmpty().allSatisfy(plan -> {
            assertThat(plan.status()).isIn(PlanStatus.OPEN, PlanStatus.FULL);
            assertThat(plan.arrivals()).allSatisfy(arrival -> {
                assertThat(arrival.at()).isBetween(ANCHOR.minus(HALF_HOUR), ANCHOR)
                        .isAfterOrEqualTo(joinedAt(plan, arrival.userId()));
                assertThat(arrival.minutesLate() != null).isEqualTo(arrival.status() == ArrivalStatus.LATE);
            });
        });
    }

    @Test
    void checkInsOnlyWhileTheCheckInIsOpenAndAfterJoining() {
        assertThat(PLANS).filteredOn(volumePlan -> !volumePlan.checkIns().isEmpty()).isNotEmpty()
                .allSatisfy(volumePlan -> {
                    var plan = volumePlan.plan();
                    assertThat(volumePlan.checkIns()).extracting(CheckIn::userId).doesNotHaveDuplicates();
                    assertThat(volumePlan.checkIns()).allSatisfy(checkIn -> assertThat(checkIn.at())
                            .isBetween(plan.startsAt().minus(CheckIn.OPENS_BEFORE),
                                    plan.startsAt().plus(CheckIn.CLOSES_AFTER))
                            .isBeforeOrEqualTo(ANCHOR).isAfterOrEqualTo(joinedAt(plan, checkIn.userId())));
                });
    }

    @Test
    void theFreeModeOfPeopleWhoHaveNotJoinedAnythingSince() {
        assertThat(VOLUME.availabilities()).hasSize(6).allSatisfy(free -> {
            var userId = free.availability().userId();
            assertThat(free.createdAt()).isBetween(ANCHOR.minus(Duration.ofMinutes(60)),
                    ANCHOR.minus(Duration.ofMinutes(1)));
            assertThat(free.availability().until()).isBetween(free.createdAt().plus(Duration.ofHours(1)),
                    free.createdAt().plus(Duration.ofHours(3))).isAfterOrEqualTo(ANCHOR.plus(Duration.ofMinutes(45)));
            assertThat(plans().flatMap(plan -> plan.participants().stream())
                    .filter(participant -> participant.userId().equals(userId))
                    .map(Participant::joinedAt)).allSatisfy(joined -> assertThat(joined).isBefore(free.createdAt()));
            assertThat(plans().filter(plan -> plan.status() == PlanStatus.IN_PROGRESS))
                    .noneMatch(plan -> plan.isMember(userId));
        });
    }

    @Test
    void everyoneInThePlansIsAPersonOfTheVolume() {
        assertThat(plans().flatMap(plan -> Stream.of(Stream.of(plan.organizer().id()),
                plan.participants().stream().map(Participant::userId),
                plan.waitlist().stream().map(Participant::userId),
                plan.requests().stream().map(JoinRequest::userId)).flatMap(ids -> ids)).filter(Objects::nonNull)
                .distinct()).isSubsetOf(VOLUME.persons());
    }
}
