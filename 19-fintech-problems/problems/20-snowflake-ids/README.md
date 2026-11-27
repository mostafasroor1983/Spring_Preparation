# P20: Distributed unique ids

**Code:** `src/main/java/com/fintech/problems/p20_snowflake_ids/SnowflakeIdGenerator.java` · **Test:** `src/test/java/com/fintech/problems/p20_snowflake_ids/SnowflakeIdGeneratorTest.java`

## Problem

Generate unique, time-ordered 64-bit ids on many nodes without coordination.

## Approach

41 bits of milliseconds since a custom epoch, 10 bits node id, 12 bits per-ms sequence; synchronized generator; spin to the next ms on sequence overflow; tolerate small backwards clock steps, refuse large ones.

## Complexity

O(1) per id.

## Edge cases covered by the tests

- 4096+ ids in one ms
- clock moving backwards (NTP)
- duplicate node ids (assign from config/lease, module 11)
- ids leak volume and time (do not expose as public references)

## Follow-up questions

- Snowflake vs UUIDv4 vs UUIDv7 vs DB sequences
- Why do random UUID primary keys hurt B-tree inserts?

## How to practise

Delete the body of `SnowflakeIdGenerator`, keep the signatures, and make `SnowflakeIdGeneratorTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
