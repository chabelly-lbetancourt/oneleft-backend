package es.upm.miw.oneleft.plans.domain.model;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU-041: the material of a plan with who brings it, and what it costs each person. */
class PlanNeedsTest {

    private static final UUID LUCIA = UUID.randomUUID();
    private static final UUID DIEGO = UUID.randomUUID();

    private static void rejected(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ValidationException.class,
                error -> assertThat(error.code()).isEqualTo(code));
    }

    @Test
    void theCostIsAnAmountInCentsWithItsCurrency() {
        var cost = EstimatedCost.of(1250, "EUR");

        assertThat(cost.amountCents()).isEqualTo(1250);
        assertThat(cost.currency()).isEqualTo(EstimatedCost.EURO);
        // Free is said with a zero; the top is 1000 €
        assertThat(new EstimatedCost(0, "EUR").amountCents()).isZero();
        assertThat(new EstimatedCost(EstimatedCost.MAX_AMOUNT_CENTS, "EUR").amountCents()).isEqualTo(100_000);
    }

    @Test
    void aCostOutOfRangeOrWithoutAKnownCurrencyIsRejected() {
        rejected(() -> EstimatedCost.of(null, "EUR"), "plan.cost.amount");
        rejected(() -> EstimatedCost.of(-1, "EUR"), "plan.cost.amount");
        rejected(() -> EstimatedCost.of(EstimatedCost.MAX_AMOUNT_CENTS + 1, "EUR"), "plan.cost.amount");
        rejected(() -> EstimatedCost.of(500, null), "plan.cost.currency");
        rejected(() -> EstimatedCost.of(500, "eur"), "plan.cost.currency");
        rejected(() -> EstimatedCost.of(500, "USD"), "plan.cost.currency");
    }

    @Test
    void theNameOfTheMaterialIsTrimmedAndLimited() {
        assertThat(MaterialItem.needed("  Padel racket ").name()).isEqualTo("Padel racket");
        assertThat(MaterialItem.needed("x".repeat(MaterialItem.MAX_NAME_LENGTH)).covered()).isFalse();

        rejected(() -> MaterialItem.needed(null), "plan.material.name");
        rejected(() -> MaterialItem.needed("   "), "plan.material.name");
        rejected(() -> MaterialItem.needed("x".repeat(MaterialItem.MAX_NAME_LENGTH + 1)), "plan.material.name");
        rejected(() -> MaterialItem.needed("Racket\nBall"), "plan.material.name");
        rejected(() -> new MaterialItem(null, "Racket", null), "plan.missingData");
    }

    @Test
    void aPlanSaysNothingUntilItsOrganizerDoes() {
        assertThat(PlanNeeds.NONE.costPerPerson()).isNull();
        assertThat(PlanNeeds.NONE.material()).isEmpty();
        assertThat(new PlanNeeds(null, null).material()).isEmpty();
        assertThat(PlanNeeds.of(null, null)).isEqualTo(PlanNeeds.NONE);
    }

    @Test
    void theMaterialKeepsTheOrderItWasAddedInAndNobodyBringsItYet() {
        var needs = PlanNeeds.of(new EstimatedCost(600, "EUR"), List.of("Racket", "Balls")).adding("Water");

        assertThat(needs.material()).extracting(MaterialItem::name).containsExactly("Racket", "Balls", "Water");
        assertThat(needs.material()).noneMatch(MaterialItem::covered);
        assertThat(needs.costPerPerson().amountCents()).isEqualTo(600);
        assertThat(needs.costing(null).costPerPerson()).isNull();
        assertThat(needs.costing(null).material()).hasSize(3);
    }

    @Test
    void theSameThingIsNotListedTwiceSoARetryAddsNothing() {
        var needs = PlanNeeds.of(null, List.of("Racket", "Balls"));

        assertThatThrownBy(() -> needs.adding(" balls ")).isInstanceOfSatisfying(JoinRejectedException.class,
                error -> assertThat(error.code()).isEqualTo(PlanNeeds.REPEATED_CODE));
        assertThat(needs.adding("Water").material()).extracting(MaterialItem::name)
                .containsExactly("Racket", "Balls", "Water");
    }

    @Test
    void aPlanListsAtMostTwentyThings() {
        var full = PlanNeeds.of(null, Collections.nCopies(PlanNeeds.MAX_MATERIAL, "Ball"));

        assertThat(full.material()).hasSize(PlanNeeds.MAX_MATERIAL);
        rejected(() -> full.adding("One more"), "plan.material.limit");
        rejected(() -> PlanNeeds.of(null, Collections.nCopies(PlanNeeds.MAX_MATERIAL + 1, "Ball")),
                "plan.material.limit");
        rejected(() -> PlanNeeds.of(null, Collections.singletonList(null)), "plan.material.name");
    }

    @Test
    void someoneBringsSomethingAndNobodyElseCanTakeIt() {
        var needs = PlanNeeds.of(null, List.of("Racket", "Balls"));
        var racket = needs.material().getFirst().id();

        var brought = needs.broughtBy(racket, LUCIA);

        assertThat(brought.material().getFirst().broughtBy()).isEqualTo(LUCIA);
        assertThat(brought.material().getLast().covered()).isFalse();
        // Saying it twice changes nothing
        assertThat(brought.broughtBy(racket, LUCIA)).isEqualTo(brought);
        assertThatThrownBy(() -> brought.broughtBy(racket, DIEGO)).isInstanceOfSatisfying(
                JoinRejectedException.class, error -> assertThat(error.code()).isEqualTo("plan.material.taken"));
    }

    @Test
    void onlyWhoBringsSomethingTakesItBack() {
        var needs = PlanNeeds.of(null, List.of("Racket"));
        var racket = needs.material().getFirst().id();
        var brought = needs.broughtBy(racket, LUCIA);

        assertThat(brought.releasedBy(racket, DIEGO)).isEqualTo(brought);
        assertThat(brought.releasedBy(racket, LUCIA).material().getFirst().covered()).isFalse();
        assertThat(needs.releasedBy(racket, LUCIA)).isEqualTo(needs);
    }

    @Test
    void whatSomeoneWhoIsGoneBroughtIsMissingAgain() {
        var needs = PlanNeeds.of(null, List.of("Racket", "Balls", "Water"));
        var ids = needs.material().stream().map(MaterialItem::id).toList();
        var brought = needs.broughtBy(ids.get(0), LUCIA).broughtBy(ids.get(1), DIEGO).broughtBy(ids.get(2), LUCIA);

        var withoutLucia = brought.without(LUCIA);

        assertThat(withoutLucia.material()).extracting(MaterialItem::broughtBy).containsExactly(null, DIEGO, null);
        assertThat(withoutLucia.material()).extracting(MaterialItem::id).containsExactlyElementsOf(ids);
    }

    @Test
    void theOrganizerTakesSomethingOffTheListWhoeverBroughtIt() {
        var needs = PlanNeeds.of(null, List.of("Racket", "Balls"));
        var racket = needs.material().getFirst().id();

        var removed = needs.broughtBy(racket, LUCIA).removing(racket);

        assertThat(removed.material()).extracting(MaterialItem::name).containsExactly("Balls");
    }

    @Test
    void materialThatIsNotInThePlanIsNotFound() {
        var needs = PlanNeeds.of(null, List.of("Racket"));
        var unknown = UUID.randomUUID();

        assertThatThrownBy(() -> needs.removing(unknown)).isInstanceOf(MaterialNotFoundException.class)
                .hasMessageContaining(unknown.toString());
        assertThatThrownBy(() -> needs.broughtBy(unknown, LUCIA)).isInstanceOf(MaterialNotFoundException.class);
        assertThatThrownBy(() -> needs.releasedBy(unknown, LUCIA)).isInstanceOf(MaterialNotFoundException.class);
    }
}
