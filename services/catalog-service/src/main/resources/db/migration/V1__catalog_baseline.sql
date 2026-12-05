-- V1: the catalog baseline - the first page of this service's permanent
-- schema history. House rules, never broken: snake_case names, singular
-- table names, a surrogate UUID primary key, and every constraint named by
-- hand - a violation that says "fk_price_tier_event" explains itself; an
-- invented name like "price_tier_event_id_fkey" does not.

create table event (
    id                  uuid        not null,
    title               text        not null,
    venue_timezone      text        not null,
    starts_at           timestamptz not null,
    ends_at             timestamptz not null,
    sales_start_at      timestamptz not null,
    status              text        not null,
    cancellation_reason text,
    -- the audit-and-locking trio every table carries: when the row was
    -- born, when it last changed, and how many times it has been written
    -- (the number the API already shows clients as the ETag).
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    version             bigint      not null default 0,

    constraint pk_event primary key (id),
    -- the domain's own rules, repeated as the last line of defense: bad
    -- data cannot enter even through a stray manual insert in psql.
    constraint ck_event_status
        check (status in ('DRAFT', 'PUBLISHED', 'CANCELLED')),
    constraint ck_event_cancellation_reason
        check ((status = 'CANCELLED') = (cancellation_reason is not null)),
    -- mirrors DateRange exactly: end may equal start, never precede it.
    constraint ck_event_dates check (ends_at >= starts_at)
);

-- GET /api/events walks events in (starts_at, id) order (keyset paging);
-- this composite index is that exact walking order, precomputed.
create index idx_event_starts_at_id on event (starts_at, id);

create table price_tier (
    id             uuid          not null,
    event_id       uuid          not null,
    code           text          not null,
    price_amount   numeric(12, 2) not null,
    price_currency text          not null,
    created_at     timestamptz   not null default now(),
    updated_at     timestamptz   not null default now(),
    version        bigint        not null default 0,

    constraint pk_price_tier primary key (id),
    constraint fk_price_tier_event
        foreign key (event_id) references event (id) on delete cascade,
    -- the domain's "no two tiers of one event share a code" rule. Bonus:
    -- the index enforcing this uniqueness starts with event_id, so it also
    -- serves every lookup by foreign key - no separate index needed
    -- (indexes are never free; each one taxes every write).
    constraint uq_price_tier_event_code unique (event_id, code)
);