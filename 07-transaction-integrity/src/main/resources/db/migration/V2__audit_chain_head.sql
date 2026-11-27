-- Appending to a hash chain is a read-modify-write on "the last hash". Without serialisation two concurrent
-- transactions read the same last hash and both link to it, forking the chain (verifyChain then flags a row
-- that nobody tampered with). Writers lock this single row (SELECT ... FOR UPDATE) for the rest of their tx.
create table audit_chain_head (
    id         int         primary key,
    last_hash  varchar(64) not null
);

insert into audit_chain_head (id, last_hash)
values (1, coalesce((select hash from audit_events order by id desc limit 1),
                    '0000000000000000000000000000000000000000000000000000000000000000'));

-- Defence in depth: a fork means two rows share a prev_hash, which the database now refuses outright.
alter table audit_events add constraint uk_audit_prev_hash unique (prev_hash);
