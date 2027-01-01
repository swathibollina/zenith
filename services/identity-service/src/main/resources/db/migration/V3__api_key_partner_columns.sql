-- ============================================================================
-- PARTNER API KEYS BECOME REAL.
--
-- The api_keys table was created earlier with just enough columns to exist
-- (id, organization_id, name, key_hash, created_at, revoked_at). Now that
-- keys are actually issued and verified, four things were missing:
--
--   key_prefix   - the FIRST FEW CHARACTERS of the key, stored in the
--                  clear. The key itself is stored only as a hash, and a
--                  hash cannot be searched ("which row matches zk_live..?"
--                  is unanswerable against hashes). So verification goes:
--                  find the candidate rows by prefix (one indexed lookup),
--                  then compare the full hash. The prefix alone is useless
--                  to a thief - it is a street name without a house key.
--   scopes       - what the key may do, space separated
--                  (e.g. 'events:read orders:write')
--   expires_at   - keys do not live forever
--   last_used_at - stamped on every successful verification, so unused
--                  keys can be found and retired
--
-- Applied migrations are immutable history, so these columns arrive in a
-- new file instead of editing the old one. `not null` is safe here because
-- no code has ever inserted a row into this table - there is nothing that
-- could violate it.
-- ============================================================================
alter table identity.api_keys add column key_prefix text not null;
alter table identity.api_keys add column scopes text not null;
alter table identity.api_keys add column expires_at timestamptz not null;
alter table identity.api_keys add column last_used_at timestamptz;

-- the one indexed lookup verification performs. Not unique on purpose:
-- prefixes are random and collisions are astronomically rare, but the
-- verifier is written to check the hash of EVERY candidate row, so even a
-- collision would be harmless.
create index idx_api_keys_prefix on identity.api_keys (key_prefix);