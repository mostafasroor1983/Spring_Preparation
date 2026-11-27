/**
 * <b>03 Verify PSP webhooks</b> (19-fintech-problems, stage: Money basics).
 *
 * <p>Introduces: HMAC-SHA256 over 'timestamp.payload' with the shared secret; constant-time compare (MessageDigest.isEqual); reject if |now - t| exceeds the tolerance; remember event ids (bounded LRU) to reject replays inside the window..</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: Rewrite WebhookVerifier from empty method bodies; WebhookVerifierTest green in 30 minutes; answer the follow-ups in problems/03-webhook-signature/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p03_webhook_signature;
