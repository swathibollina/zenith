-- V1: claim the room. Flyway has already created the `identity` schema (the
-- `spring.flyway.schemas` setting); this first migration records, inside the
-- database itself, whose room it is. Tables arrive in later numbered files
-- (users, organizations, memberships, roles, permissions, api_keys - Task
-- 2.1 Step 9); this file never changes again, because applied migrations are
-- immutable history.
comment on schema identity is
    'Owned by identity-service (Task 2.1). No other service may read or write here.';