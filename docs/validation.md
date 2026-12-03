# Validation and limits

The public site deliberately separates historical observed totals from example schedules. NICC request sums reconcile to filled + canceled + unable to fill for both years. The years are historical census summaries of requests handled by NICC, not probability samples. No confidence interval or regression is claimed for them.

The tabletop calculator is deterministic arithmetic over authored schedules, not a model or simulation of real staffing. BLS example duration equality checks cover all three published duration anchors, so the discrepancy is zero minutes for these source-to-template parameters. There is no real crew time ground truth, and this does not validate actual workload, travel, sleep, risk, or safety. No modeled travel is published.

Before changing the final shift, Crew A has 2,880 known duty minutes; after shifting it to the previously unrecorded Crew D, each labeled crew has 1,440. National orders are not used in that arithmetic. The calculation does not imply the new schedule is better or feasible. Changing to "Unassigned" leaves 1,440 minutes of required coverage missing. The tests cover conflict names, clipping, eligibility based only on record kind, unknown gaps, continuity and provenance. Twelve SQLite comparisons independently check Java duty, travel and longest recorded duty; they use the same inputs but different implementations.
