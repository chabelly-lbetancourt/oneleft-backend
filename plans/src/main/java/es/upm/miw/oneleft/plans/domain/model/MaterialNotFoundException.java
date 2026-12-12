package es.upm.miw.oneleft.plans.domain.model;

import java.util.UUID;

/** The plan has no such material (HU-041). */
public class MaterialNotFoundException extends RuntimeException {

    public static final String CODE = "plan.material.notFound";

    public MaterialNotFoundException(UUID itemId) {
        super("Material not found: " + itemId);
    }
}
