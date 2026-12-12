package es.upm.miw.oneleft.plans.domain.model;

/**
 * What a plan is expected to cost each person (HU-041), as its organizer estimates it: information only. OneLeft
 * moves no money, so nobody pays or owes anything here.
 *
 * @param amountCents the amount in cents, never a decimal number: 1250 is 12,50 €; 0 says the plan is free
 * @param currency    the ISO 4217 code of the currency, always explicit
 */
public record EstimatedCost(int amountCents, String currency) {

    /** The only currency for now: the plans are in the euro area. */
    public static final String EURO = "EUR";
    /** 1000 €: far more than a plan for the next few hours costs, and it keeps typing mistakes out. */
    public static final int MAX_AMOUNT_CENTS = 100_000;
    public static final String AMOUNT_CODE = "plan.cost.amount";
    public static final String CURRENCY_CODE = "plan.cost.currency";

    public EstimatedCost {
        if (amountCents < 0 || amountCents > MAX_AMOUNT_CENTS) {
            throw new ValidationException(AMOUNT_CODE, "The cost per person must be between 0 and "
                    + MAX_AMOUNT_CENTS + " cents");
        }
        if (!EURO.equals(currency)) {
            throw new ValidationException(CURRENCY_CODE, "The currency of the cost must be " + EURO);
        }
    }

    /** The cost as it comes from outside, where the amount can be missing or not be a whole number. */
    public static EstimatedCost of(Integer amountCents, String currency) {
        if (amountCents == null) {
            throw new ValidationException(AMOUNT_CODE, "The cost per person needs its amount as a whole number of cents");
        }
        return new EstimatedCost(amountCents, currency);
    }
}
