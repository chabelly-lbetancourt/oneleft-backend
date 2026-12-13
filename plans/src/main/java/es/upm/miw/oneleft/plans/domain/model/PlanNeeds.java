package es.upm.miw.oneleft.plans.domain.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * What a plan needs so that nobody gets a surprise (HU-041): the material, with who brings each thing, and what it
 * is expected to cost each person. Its organizer writes it; the group says what each one brings.
 *
 * @param costPerPerson {@code null} while the organizer has said nothing about the cost
 * @param material      in the order it was added
 */
public record PlanNeeds(EstimatedCost costPerPerson, List<MaterialItem> material) {

    public static final int MAX_MATERIAL = 20;
    public static final String LIMIT_CODE = "plan.material.limit";
    public static final String TAKEN_CODE = "plan.material.taken";
    public static final String REPEATED_CODE = "plan.material.repeated";
    public static final PlanNeeds NONE = new PlanNeeds(null, List.of());

    public PlanNeeds {
        material = material == null ? List.of() : List.copyOf(material);
        if (material.size() > MAX_MATERIAL) {
            throw new ValidationException(LIMIT_CODE, "A plan lists at most " + MAX_MATERIAL + " things to bring");
        }
    }

    /** The needs of a plan that is being published: nobody brings anything yet. */
    public static PlanNeeds of(EstimatedCost costPerPerson, List<String> materialNames) {
        var names = materialNames == null ? List.<String>of() : materialNames;
        return new PlanNeeds(costPerPerson, names.stream().map(MaterialItem::needed).toList());
    }

    /** With another cost per person; {@code null} takes it back. */
    public PlanNeeds costing(EstimatedCost cost) {
        return new PlanNeeds(cost, material);
    }

    /**
     * With one more thing, which cannot already be on the list (ignoring case): so a retry of the same request does
     * not list it twice, and two of something go as one item («2 balls»).
     */
    public PlanNeeds adding(String name) {
        var added = MaterialItem.needed(name);
        if (material.stream().anyMatch(item -> item.name().equalsIgnoreCase(added.name()))) {
            throw new JoinRejectedException(REPEATED_CODE, "The plan already lists that material");
        }
        var items = new ArrayList<>(material);
        items.add(added);
        return new PlanNeeds(costPerPerson, items);
    }

    public PlanNeeds removing(UUID itemId) {
        item(itemId);
        return new PlanNeeds(costPerPerson, material.stream().filter(item -> !item.id().equals(itemId)).toList());
    }

    /** {@code userId} brings it. Saying it twice changes nothing; what someone else brings cannot be taken. */
    public PlanNeeds broughtBy(UUID itemId, UUID userId) {
        var item = item(itemId);
        if (item.covered() && !item.isBroughtBy(userId)) {
            throw new JoinRejectedException(TAKEN_CODE, "Someone else already brings it");
        }
        return replacing(itemId, found -> found.broughtBy(userId));
    }

    /** {@code userId} no longer brings it. What they did not bring stays as it was. */
    public PlanNeeds releasedBy(UUID itemId, UUID userId) {
        return item(itemId).isBroughtBy(userId) ? replacing(itemId, found -> found.broughtBy(null)) : this;
    }

    /** Without anything brought by someone who is no longer in the group: those things are missing again. */
    public PlanNeeds without(UUID userId) {
        return new PlanNeeds(costPerPerson, material.stream()
                .map(item -> item.isBroughtBy(userId) ? item.broughtBy(null) : item).toList());
    }

    private MaterialItem item(UUID itemId) {
        return material.stream().filter(item -> item.id().equals(itemId)).findFirst()
                .orElseThrow(() -> new MaterialNotFoundException(itemId));
    }

    private PlanNeeds replacing(UUID itemId, UnaryOperator<MaterialItem> change) {
        return new PlanNeeds(costPerPerson, material.stream()
                .map(item -> item.id().equals(itemId) ? change.apply(item) : item).toList());
    }
}
