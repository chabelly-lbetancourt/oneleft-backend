package es.upm.miw.oneleft.plans.domain.model;

import java.util.UUID;

/**
 * Something the plan needs (HU-041), such as a racket or a ball, and who of its group brings it.
 *
 * @param broughtBy who brings it; {@code null} while someone is still missing with it
 */
public record MaterialItem(UUID id, String name, UUID broughtBy) {

    public static final int MAX_NAME_LENGTH = 60;
    public static final String NAME_CODE = "plan.material.name";

    public MaterialItem {
        if (id == null) {
            throw new ValidationException("plan.missingData", "Required plan data is missing");
        }
        if (name == null || name.isBlank() || name.strip().length() > MAX_NAME_LENGTH
                || name.chars().anyMatch(Character::isISOControl)) {
            throw new ValidationException(NAME_CODE, "The name of the material must have between 1 and "
                    + MAX_NAME_LENGTH + " characters");
        }
        name = name.strip();
    }

    /** Something new that nobody brings yet. */
    public static MaterialItem needed(String name) {
        return new MaterialItem(UUID.randomUUID(), name, null);
    }

    public boolean covered() {
        return broughtBy != null;
    }

    public boolean isBroughtBy(UUID userId) {
        return userId.equals(broughtBy);
    }

    MaterialItem broughtBy(UUID userId) {
        return new MaterialItem(id, name, userId);
    }
}
