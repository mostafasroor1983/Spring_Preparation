create table if not exists leader_lease (
    name        varchar(60) primary key,
    holder      varchar(60) not null,
    fence       bigint not null,
    expires_at  timestamp with time zone not null
);

-- ShedLock's table (name from the ShedLock docs)
create table if not exists shedlock (
    name        varchar(64) not null primary key,
    lock_until  timestamp(3) not null,
    locked_at   timestamp(3) not null,
    locked_by   varchar(255) not null
);
