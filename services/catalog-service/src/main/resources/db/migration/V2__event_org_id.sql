-- V2: every event now has an OWNER - the customer organization it belongs
-- to. All tenants share these tables, so the only thing standing between
-- one organization and another's rows is this column plus the discipline
-- of filtering on it in every query. This migration adds the column; the
-- adapter adds the filtering.
--
-- NULLABLE, for now, on purpose: rows written while the security guard is
-- off (ordinary tests, unguarded local play) have no caller and therefore
-- no owner. Once every caller is guaranteed to arrive with a tenant (the
-- edge gateway task), this column becomes NOT NULL - tightening a column
-- later is a small migration; loosening a broken deploy is a bad night.
alter table event
    add column org_id uuid;

-- The scoped search's exact walking order, precomputed: first narrow to
-- the organization, then walk (starts_at, id) - the same keyset order the
-- existing idx_event_starts_at_id serves for unscoped walks.
create index idx_event_org_starts_at_id on event (org_id, starts_at, id);

-- price_tier deliberately gets NO org_id: tier rows are reachable only
-- through their event (the aggregate's one entrance), so the event's owner
-- check already covers them. One owner column per aggregate, on its root.