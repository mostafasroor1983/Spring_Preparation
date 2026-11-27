-- A reservation is owned by one attempt (owner_token) for a bounded time (reserved_at + timeout).
-- * crash after reserve: the key no longer blocks retries forever; a later attempt takes over a stale reservation
-- * slow-but-alive first attempt: its completion is fenced (status/owner check) and rolls back if it lost ownership
-- * in-doubt commit: release deletes only rows still IN_PROGRESS for this owner, never a committed COMPLETED row
alter table idempotency_keys add column owner_token varchar(36);
alter table idempotency_keys add column reserved_at timestamp with time zone;
update idempotency_keys set owner_token = 'legacy', reserved_at = created_at;
alter table idempotency_keys alter column owner_token set not null;
alter table idempotency_keys alter column reserved_at set not null;
