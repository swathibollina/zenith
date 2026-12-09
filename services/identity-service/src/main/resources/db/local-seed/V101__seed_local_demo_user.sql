-- ============================================================================
-- LOCAL-ONLY SEED #2 (Task 2.1, Step 9 part 2): the demo user.
--
-- Same guard as V100: this folder is only read under the "local" profile,
-- so none of this can ever reach a real environment.
--
-- Why demo exists: every Postman collection and finger-memory login so far
-- uses demo / demo-dev-password. Until this step demo lived in the
-- service's MEMORY; the login now reads the DATABASE, so demo gets a real
-- row - wearing the USER hat, in the same local organization as admin.
--
-- Why a NEW file instead of editing V100: applied migrations are immutable
-- history. Flyway remembers a checksum for every file it has already run;
-- editing V100 would make every already-seeded database refuse to start.
--
-- The hash is Argon2id of 'demo-dev-password' (an obviously fake local-dev
-- value), computed with the service's own encoder settings - never
-- invented, never plain text.
-- ============================================================================

insert into identity.users (id, username, email, password_hash)
values (
    '22222222-2222-2222-2222-222222222202',
    'demo',
    null,
    '{argon2}$argon2id$v=19$m=16384,t=2,p=1$mNGbkRXi636yRKWJcboMyQ$WBB+upsH+BHlWJo5I+VQlfO2bzuCNoQl5v51stiF4Ow'
);

insert into identity.roles (id, name)
values ('33333333-3333-3333-3333-333333333302', 'USER');

-- the USER hat allows the same two actions the old in-code table allowed
insert into identity.role_permissions (role_id, permission_id)
values
    ('33333333-3333-3333-3333-333333333302', '44444444-4444-4444-4444-444444444401'),
    ('33333333-3333-3333-3333-333333333302', '44444444-4444-4444-4444-444444444402');

-- demo belongs to the same local organization as admin, as a plain USER
insert into identity.memberships (user_id, organization_id, role_id)
values (
    '22222222-2222-2222-2222-222222222202',
    '11111111-1111-1111-1111-111111111111',
    '33333333-3333-3333-3333-333333333302'
);