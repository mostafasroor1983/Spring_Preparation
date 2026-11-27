# P03: Verify PSP webhooks

**Code:** `src/main/java/com/fintech/problems/p03_webhook_signature/WebhookVerifier.java` · **Test:** `src/test/java/com/fintech/problems/p03_webhook_signature/WebhookVerifierTest.java`

## Problem

Accept a webhook only if it came from the PSP, was not altered, is fresh and is not a replay.

## Approach

HMAC-SHA256 over 'timestamp.payload' with the shared secret; constant-time compare (MessageDigest.isEqual); reject if |now - t| exceeds the tolerance; remember event ids (bounded LRU) to reject replays inside the window.

## Complexity

O(payload) per verification, O(remembered ids) memory.

## Edge cases covered by the tests

- tampered amount
- shifted timestamp (it is signed too)
- malformed header
- secret rotation (accept v1 from old and new secret during rollover)

## Follow-up questions

- Why is String.equals unsafe for signature comparison? (timing side channel)
- After verifying, how do you make processing idempotent? (event id dedup in the DB, module 07)

## How to practise

Delete the body of `WebhookVerifier`, keep the signatures, and make `WebhookVerifierTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
