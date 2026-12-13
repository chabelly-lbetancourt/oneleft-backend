package es.upm.miw.oneleft.plans.application;

import es.upm.miw.oneleft.plans.domain.model.Activity;
import es.upm.miw.oneleft.plans.domain.model.Audience;
import es.upm.miw.oneleft.plans.domain.model.EstimatedCost;
import es.upm.miw.oneleft.plans.domain.model.JoinRejectedException;
import es.upm.miw.oneleft.plans.domain.model.MaterialItem;
import es.upm.miw.oneleft.plans.domain.model.MaterialNotFoundException;
import es.upm.miw.oneleft.plans.domain.model.MeetingPoint;
import es.upm.miw.oneleft.plans.domain.model.NotOrganizerException;
import es.upm.miw.oneleft.plans.domain.model.Plan;
import es.upm.miw.oneleft.plans.domain.model.PlanNeeds;
import es.upm.miw.oneleft.plans.domain.model.PlanNeedsChanged;
import es.upm.miw.oneleft.plans.domain.model.PlanNotFoundException;
import es.upm.miw.oneleft.plans.domain.model.ValidationException;
import es.upm.miw.oneleft.plans.domain.port.out.PlanEventPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static es.upm.miw.oneleft.plans.PlanFixtures.CLOCK;
import static es.upm.miw.oneleft.plans.PlanFixtures.NOW;
import static es.upm.miw.oneleft.plans.PlanFixtures.ana;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** HU-041: the organizer writes the material and the cost of the plan, and the group says what each one brings. */
class PlanNeedsServiceTest {

    private static final UUID LUCIA = UUID.randomUUID();
    private static final UUID DIEGO = UUID.randomUUID();
    private static final UUID MARTA = UUID.randomUUID();
    private static final EstimatedCost SIX_EUROS = new EstimatedCost(600, EstimatedCost.EURO);

    private final JoinPlanServiceTest.Plans plans = new JoinPlanServiceTest.Plans();
    private final OptimisticPlanUpdates updates = new OptimisticPlanUpdates(plans,
            TransactionOperations.withoutTransaction());
    private final PlanEventPublisher events = mock(PlanEventPublisher.class);
    private final PlanNeedsService service = new PlanNeedsService(updates, events, CLOCK);
    private final Plan plan = plans.save(Plan.publish(ana(), Activity.PADEL, null, "Padel 2 vs 2", null,
                    new MeetingPoint("Courts", 40.39, -3.62), NOW.plus(Duration.ofHours(1)), 3, null, null, null,
                    false, Audience.EVERYONE, PlanNeeds.of(null, List.of("Racket", "Balls")), CLOCK)
            .join(LUCIA, "Lucía", CLOCK).join(DIEGO, "Diego", CLOCK));
    private final UUID ana = plan.organizer().id();
    private final UUID racket = plan.needs().material().getFirst().id();
    private final UUID balls = plan.needs().material().getLast().id();

    private static void conflict(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(JoinRejectedException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    @Test
    void aPlanIsPublishedWithItsNeedsAndAnotherOneWithNone() {
        assertThat(plan.needs().material()).extracting(MaterialItem::name).containsExactly("Racket", "Balls");
        assertThat(plan.needs().costPerPerson()).isNull();
        assertThat(Plan.publish(ana(), Activity.PADEL, "Padel 2 vs 2", null, new MeetingPoint("Courts", 40.39, -3.62),
                NOW.plus(Duration.ofHours(1)), 3, null, CLOCK).needs()).isEqualTo(PlanNeeds.NONE);
    }

    @Test
    void theOrganizerSaysWhatThePlanCostsAndTakesItBack() {
        var priced = service.estimateCost(plan.id(), ana, SIX_EUROS);

        assertThat(priced.needs().costPerPerson()).isEqualTo(SIX_EUROS);
        assertThat(plans.data.get(plan.id()).needs().costPerPerson()).isEqualTo(SIX_EUROS);
        assertThat(priced.needs().material()).hasSize(2);
        assertThat(priced.participants()).hasSize(2);

        assertThat(service.estimateCost(plan.id(), ana, new EstimatedCost(0, "EUR")).needs().costPerPerson()
                .amountCents()).isZero();
        assertThat(service.estimateCost(plan.id(), ana, null).needs().costPerPerson()).isNull();
    }

    @Test
    void theOrganizerAddsAndRemovesMaterial() {
        var added = service.addMaterial(plan.id(), ana, " Water ");

        assertThat(added.needs().material()).extracting(MaterialItem::name)
                .containsExactly("Racket", "Balls", "Water");

        var removed = service.removeMaterial(plan.id(), ana, racket);
        assertThat(removed.needs().material()).extracting(MaterialItem::name).containsExactly("Balls", "Water");
        assertThatThrownBy(() -> service.addMaterial(plan.id(), ana, " "))
                .isInstanceOfSatisfying(ValidationException.class,
                        error -> assertThat(error.code()).isEqualTo("plan.material.name"));
        assertThatThrownBy(() -> service.removeMaterial(plan.id(), ana, racket))
                .isInstanceOf(MaterialNotFoundException.class);
    }

    @Test
    void onlyTheOrganizerWritesTheNeedsOfThePlan() {
        // A participant, and someone from outside: neither of them, whatever they send
        for (var other : List.of(LUCIA, MARTA)) {
            assertThatThrownBy(() -> service.estimateCost(plan.id(), other, SIX_EUROS))
                    .isInstanceOf(NotOrganizerException.class);
            assertThatThrownBy(() -> service.estimateCost(plan.id(), other, null))
                    .isInstanceOf(NotOrganizerException.class);
            assertThatThrownBy(() -> service.addMaterial(plan.id(), other, " "))
                    .isInstanceOf(NotOrganizerException.class);
            assertThatThrownBy(() -> service.removeMaterial(plan.id(), other, racket))
                    .isInstanceOf(NotOrganizerException.class);
        }
        assertThat(plans.data.get(plan.id()).needs()).isEqualTo(plan.needs());
    }

    @Test
    void theGroupSaysWhatEachOneBrings() {
        service.bringMaterial(plan.id(), LUCIA, racket);
        var after = service.bringMaterial(plan.id(), ana, balls);

        assertThat(after.needs().material()).extracting(MaterialItem::broughtBy).containsExactly(LUCIA, ana);
        conflict(() -> service.bringMaterial(plan.id(), DIEGO, racket), "plan.material.taken");
        // Diego cannot take back what Lucía brings; she can
        assertThat(service.releaseMaterial(plan.id(), DIEGO, racket).needs().material().getFirst().broughtBy())
                .isEqualTo(LUCIA);
        assertThat(service.releaseMaterial(plan.id(), LUCIA, racket).needs().material().getFirst().covered())
                .isFalse();
        assertThat(service.bringMaterial(plan.id(), DIEGO, racket).needs().material().getFirst().broughtBy())
                .isEqualTo(DIEGO);
    }

    @Test
    void whoIsNotInTheGroupBringsNothing() {
        conflict(() -> service.bringMaterial(plan.id(), MARTA, racket), "plan.notParticipant");
        conflict(() -> service.releaseMaterial(plan.id(), MARTA, racket), "plan.notParticipant");
        assertThat(plans.data.get(plan.id()).needs().material()).noneMatch(MaterialItem::covered);
    }

    @Test
    void whatSomeoneBroughtIsMissingAgainWhenTheyLeaveThePlan() {
        service.bringMaterial(plan.id(), LUCIA, racket);
        service.bringMaterial(plan.id(), DIEGO, balls);

        var left = plans.data.get(plan.id()).leave(LUCIA, CLOCK).plan();

        assertThat(left.needs().material()).extracting(MaterialItem::broughtBy).containsExactly(null, DIEGO);
        assertThat(left.isMember(LUCIA)).isFalse();
    }

    @Test
    void theNeedsStayWhenThePlanChangesAndNothingChangesOnceItStarts() {
        service.estimateCost(plan.id(), ana, SIX_EUROS);
        service.bringMaterial(plan.id(), LUCIA, racket);
        var started = plans.save(plans.data.get(plan.id()).advance(plan.startsAt()));

        assertThat(started.needs().costPerPerson()).isEqualTo(SIX_EUROS);
        assertThat(started.needs().material().getFirst().broughtBy()).isEqualTo(LUCIA);

        var late = new PlanNeedsService(updates, events, Clock.fixed(plan.startsAt().plusSeconds(1), ZoneOffset.UTC));
        conflict(() -> late.estimateCost(plan.id(), ana, null), "plan.started");
        conflict(() -> late.addMaterial(plan.id(), ana, "Water"), "plan.started");
        conflict(() -> late.removeMaterial(plan.id(), ana, racket), "plan.started");
        conflict(() -> late.bringMaterial(plan.id(), DIEGO, balls), "plan.started");
        conflict(() -> late.releaseMaterial(plan.id(), LUCIA, racket), "plan.started");
    }

    @Test
    void aCancelledPlanKeepsItsNeedsButTheyNoLongerChange() {
        var cancelled = plans.save(plan.cancel(ana, NOW).plan());

        assertThat(cancelled.needs()).isEqualTo(plan.needs());
        conflict(() -> service.addMaterial(plan.id(), ana, "Water"), "plan.started");
        conflict(() -> service.bringMaterial(plan.id(), LUCIA, racket), "plan.started");
    }

    @Test
    void aPlanOrMaterialThatDoesNotExistIsNotFound() {
        var unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.addMaterial(unknown, ana, "Water"))
                .isInstanceOf(PlanNotFoundException.class);
        assertThatThrownBy(() -> service.bringMaterial(plan.id(), LUCIA, unknown))
                .isInstanceOf(MaterialNotFoundException.class);
        assertThatThrownBy(() -> service.releaseMaterial(plan.id(), LUCIA, unknown))
                .isInstanceOf(MaterialNotFoundException.class);
    }

    @Test
    void aChangeIsRetriedWhenSomeoneElseSavedThePlanInTheMeantime() {
        plans.conflictsLeft = 1;

        assertThat(service.bringMaterial(plan.id(), LUCIA, racket).needs().material().getFirst().broughtBy())
                .isEqualTo(LUCIA);
    }

    @Test
    void theParticipantsAreToldWhenTheOrganizerChangesTheCostOrTheMaterial() {
        service.estimateCost(plan.id(), ana, SIX_EUROS);
        service.addMaterial(plan.id(), ana, "Water");
        service.removeMaterial(plan.id(), ana, racket);
        service.estimateCost(plan.id(), ana, null);

        var told = ArgumentCaptor.forClass(PlanNeedsChanged.class);
        verify(events, times(4)).publish(told.capture());
        assertThat(told.getAllValues()).allSatisfy(event -> {
            assertThat(event.planId()).isEqualTo(plan.id());
            assertThat(event.title()).isEqualTo("Padel 2 vs 2");
            assertThat(event.recipientIds()).containsExactlyInAnyOrder(LUCIA, DIEGO);
            assertThat(event.occurredAt()).isEqualTo(NOW);
        });
    }

    @Test
    void nobodyIsToldWhenNothingChangesOrTheChangeIsRejected() {
        service.estimateCost(plan.id(), ana, null);
        service.bringMaterial(plan.id(), LUCIA, racket);
        service.releaseMaterial(plan.id(), LUCIA, racket);
        conflict(() -> service.addMaterial(plan.id(), ana, "racket"), PlanNeeds.REPEATED_CODE);
        assertThatThrownBy(() -> service.estimateCost(plan.id(), LUCIA, SIX_EUROS))
                .isInstanceOf(NotOrganizerException.class);

        verify(events, never()).publish(any(PlanNeedsChanged.class));
        assertThat(plans.data.get(plan.id()).needs().material()).hasSize(2);
    }
}
