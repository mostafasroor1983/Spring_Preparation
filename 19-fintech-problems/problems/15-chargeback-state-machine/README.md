# P15: Chargeback lifecycle

**Code:** `src/main/java/com/fintech/problems/p15_chargeback_state_machine/Chargeback.java` · **Test:** `src/test/java/com/fintech/problems/p15_chargeback_state_machine/ChargebackTest.java`

## Problem

Model a card dispute with legal transitions, deadlines, audit history and money effects.

## Approach

Explicit transition table (EnumMap of allowed targets), guarded moves that throw on illegal transitions, a scheduled expiry that auto-accepts after the response window, provisional merchant debit reversed only on WON.

## Complexity

O(1) per transition.

## Edge cases covered by the tests

- representment without evidence
- acting after the deadline
- terminal states
- every transition audited with actor and time

## Follow-up questions

- How would you persist it? (state column + history table, or event sourcing)
- Concurrency: two operators acting at once (optimistic locking)

## How to practise

Delete the body of `Chargeback`, keep the signatures, and make `ChargebackTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
