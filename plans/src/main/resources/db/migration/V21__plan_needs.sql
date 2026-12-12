-- HU-041: what a plan needs so that nobody gets a surprise. Information only: no money moves in OneLeft.

-- What the plan is expected to cost each person, as its organizer estimates it: an integer amount in cents (never a
-- decimal number) with its ISO 4217 currency. Both null while the organizer has said nothing: the plans from before
-- stay like that, so this is backwards compatible.
ALTER TABLE plan
    ADD COLUMN cost_per_person_cents integer,
    ADD COLUMN cost_currency         varchar(3),
    ADD CONSTRAINT plan_cost_complete CHECK ((cost_per_person_cents IS NULL) = (cost_currency IS NULL)),
    ADD CONSTRAINT plan_cost_range CHECK (cost_per_person_cents BETWEEN 0 AND 100000);

-- The material of the plan, in the order it was added, and who of its group brings each thing (null: someone is
-- still missing with it). It goes with the plan.
CREATE TABLE plan_material
(
    plan_id    uuid        NOT NULL REFERENCES plan (id) ON DELETE CASCADE,
    id         uuid        NOT NULL,
    name       varchar(60) NOT NULL,
    brought_by uuid,
    item_order integer     NOT NULL,
    PRIMARY KEY (plan_id, id)
);

-- What a person brings: for the download and the deletion of their data (HU-045)
CREATE INDEX plan_material_brought_by ON plan_material (brought_by) WHERE brought_by IS NOT NULL;
