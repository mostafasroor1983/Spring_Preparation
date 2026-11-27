# P08: Fraud velocity rule

**Code:** `src/main/java/com/fintech/problems/p08_velocity_rules/VelocityChecker.java` · **Test:** `src/test/java/com/fintech/problems/p08_velocity_rules/VelocityCheckerTest.java`

## Problem

Block a card after N authorisations or X amount within a sliding window.

## Approach

Per card, a deque of (time, amount) and a running total; evict expired events on each check; only approved attempts consume budget. ConcurrentHashMap.compute makes the check-and-add atomic per card.

## Complexity

O(1) amortised per check, O(N) memory per card.

## Edge cases covered by the tests

- burst of concurrent auths (card testing)
- window boundaries
- declines must not count
- memory growth: expire idle cards

## Follow-up questions

- How would you run this across 50 instances? (Redis sorted sets / Lua, or partition by card in Kafka Streams)
- Fixed vs sliding windows trade-offs

## How to practise

Delete the body of `VelocityChecker`, keep the signatures, and make `VelocityCheckerTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
