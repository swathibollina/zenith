-- ============================================================================
-- LOCAL-ONLY SEED (Task 2.1, Step 9). THIS FILE MUST NEVER RUN OUTSIDE A
-- DEVELOPER'S MACHINE.
--
-- How that is enforced: this file lives in db/local-seed/, a folder Flyway
-- does NOT read by default. Only the "local" Spring profile adds it
-- (application-local.yml -> spring.flyway.locations). Real environments
-- never activate that profile, so this insert can never reach them - a
-- seeded admin in a real environment would be a ready-made break-in. The
-- test theSeededAdminStaysOutOfOrdinaryRuns pins the guard forever.
--
-- Why V100: the real table migrations count up from V2, and Flyway runs
-- files in number order - the seed must come after every table it fills.
-- The big gap means new tables (V3, V4, ...) never collide with it.
--
-- The password column holds the Argon2id HASH of 'admin-dev-password' (an
-- obviously fake local-dev value, same policy as every secret in this
-- repo). The hash was computed with the service's own encoder settings
-- (Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8) - never invented,
-- never plain text.
--
-- The organization id is deliberately the SAME fixed id TokenClaimsConfig
-- has used as the demo org since Step 6 - the pretend organization becomes
-- a real row.
-- ============================================================================

insert into identity.organizations (id, name)
values ('11111111-1111-1111-1111-111111111111', 'Local Dev Organization');

insert into identity.users (id, username, email, password_hash)
values (
    '22222222-2222-2222-2222-222222222222',
    'admin',
    null,
    '{argon2}$argon2id$v=19$m=16384,t=2,p=1$nP+3wByeTnYyeaNVcRsA5A$z9GewqPguIAlTUe1HebmQCPlDx9SWqGe/4kNEJlXeVI'
);

insert into identity.roles (id, name)
values ('33333333-3333-3333-3333-333333333333', 'ADMIN');

insert into identity.permissions (id, name)
values
    ('44444444-4444-4444-4444-444444444401', 'events:read'),
    ('44444444-4444-4444-4444-444444444402', 'orders:write');

insert into identity.role_permissions (role_id, permission_id)
values
    ('33333333-3333-3333-3333-333333333333', '44444444-4444-4444-4444-444444444401'),
    ('33333333-3333-3333-3333-333333333333', '44444444-4444-4444-4444-444444444402');

-- admin belongs to the local organization, wearing the ADMIN hat
insert into identity.memberships (user_id, organization_id, role_id)
values (
    '22222222-2222-2222-2222-222222222222',
    '11111111-1111-1111-1111-111111111111',
    '33333333-3333-3333-3333-333333333333'
);