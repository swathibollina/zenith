-- ============================================================================
-- LOCAL-ONLY SEED: the events:publish permission, granted to ADMIN.
--
-- catalog-service now guards its publish action behind the
-- 'events:publish' permission. This seed makes that action usable in local
-- play: the permission row is created and linked to the ADMIN role, so the
-- seeded local admin can publish, while the demo user (role USER) cannot -
-- a living example of 403 versus 204 with two real logins.
--
-- Like every file in db/local-seed/, this runs ONLY under the local
-- profile; tests and real environments never see it. And it is a NEW file
-- (not an edit to V100) because applied migrations are immutable: Flyway
-- remembers each file's checksum and refuses a changed past.
--
-- The payoff worth noticing: granting a role a new action is literally
-- these two INSERTs. No code change, no redeploy - the next token minted
-- for an admin simply carries the new permission.
-- ============================================================================

insert into identity.permissions (id, name)
values ('44444444-4444-4444-4444-444444444404', 'events:publish');

insert into identity.role_permissions (role_id, permission_id)
values ('33333333-3333-3333-3333-333333333333', '44444444-4444-4444-4444-444444444404');