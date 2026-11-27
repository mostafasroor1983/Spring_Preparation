/**
 * <b>20 Distributed unique ids</b> (19-fintech-problems, stage: Workflows and operations).
 *
 * <p>Introduces: 41 bits of milliseconds since a custom epoch, 10 bits node id, 12 bits per-ms sequence; synchronized generator; spin to the next ms on sequence overflow; tolerate small backwards clock steps, refuse large ones..</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: Rewrite SnowflakeIdGenerator from empty method bodies; SnowflakeIdGeneratorTest green in 30 minutes; answer the follow-ups in problems/20-snowflake-ids/README.md.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 19-fintech-problems/STUDY-ORDER.md.</p>
 */
package com.fintech.problems.p20_snowflake_ids;
