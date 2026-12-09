-- ============================================================================
-- V2: the identity tables (Task 2.1, Step 9).
--
-- Until now the service kept its one demo user in MEMORY - gone at every
-- restart. These tables are the real, lasting answer to six questions:
--
--   organizations  - which customer companies exist? (the "tenants"; every
--                    tenant-owned row anywhere in zenith points at one of
--                    these through an org_id column)
--   users          - which people can log in?
--   memberships    - who belongs to which organization, wearing which hat?
--                    (a separate table because one person can belong to
--                    several organizations)
--   roles          - which hats exist? (USER, ADMIN, ...)
--   permissions    - which exact actions exist? ("events:read", ...)
--   api_keys       - which machine keys did an organization create for
--                    partner programs? (filled in properly in Task 2.2)
--
-- plus one small linking table (role_permissions) saying which actions each
-- hat allows - the same many-to-many trick memberships does for people.
--
-- Two standing rules visible here:
--   * ids are uuid and the APPLICATION generates them (UUIDv7, sortable by
--     time) - the database does not invent ids.
--   * secrets are stored ONLY as hashes: users.password_hash (Argon2id,
--     Step 8) and api_keys.key_hash. Never the real value.
-- ============================================================================

create table identity.organizations (
    id          uuid primary key,
    name        text not null,
    created_at  timestamptz not null default now()
);

create table identity.users (
    id            uuid primary key,
    username      text not null unique,
    email         text,
    -- the Argon2id hash in its '{argon2}$argon2id$...' form - never the
    -- password itself (Step 8)
    password_hash text not null,
    enabled       boolean not null default true,
    created_at    timestamptz not null default now()
);

create table identity.roles (
    id   uuid primary key,
    name text not null unique
);

create table identity.permissions (
    id   uuid primary key,
    name text not null unique
);

-- which actions each hat allows
create table identity.role_permissions (
    role_id       uuid not null references identity.roles (id),
    permission_id uuid not null references identity.permissions (id),
    primary key (role_id, permission_id)
);

-- who belongs where, wearing which hat. The primary key (user, organization)
-- means: one row - one hat - per person per organization.
create table identity.memberships (
    user_id         uuid not null references identity.users (id),
    organization_id uuid not null references identity.organizations (id),
    role_id         uuid not null references identity.roles (id),
    primary key (user_id, organization_id)
);

create table identity.api_keys (
    id              uuid primary key,
    organization_id uuid not null references identity.organizations (id),
    name            text not null,
    -- only the hash of the key - the real key is shown once at creation
    -- and never stored (same rule as passwords)
    key_hash        text not null,
    created_at      timestamptz not null default now(),
    revoked_at      timestamptz
);