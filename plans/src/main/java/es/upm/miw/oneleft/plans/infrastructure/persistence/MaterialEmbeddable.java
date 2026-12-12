package es.upm.miw.oneleft.plans.infrastructure.persistence;

import es.upm.miw.oneleft.plans.domain.model.MaterialItem;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.UUID;

@Embeddable
class MaterialEmbeddable {

    @Column(nullable = false)
    private UUID id;
    @Column(nullable = false, length = 60)
    private String name;
    /** Who brings it; null while someone is missing with it */
    @Column(name = "brought_by")
    private UUID broughtBy;
    /** The place in the list, which is the order it was added in */
    @Column(name = "item_order", nullable = false)
    private int itemOrder;

    protected MaterialEmbeddable() {
    }

    MaterialEmbeddable(MaterialItem item, int itemOrder) {
        this.id = item.id();
        this.name = item.name();
        this.broughtBy = item.broughtBy();
        this.itemOrder = itemOrder;
    }

    MaterialItem toDomain() {
        return new MaterialItem(id, name, broughtBy);
    }
}
