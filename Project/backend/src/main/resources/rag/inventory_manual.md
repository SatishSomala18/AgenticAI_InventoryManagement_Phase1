# Inventory Management & Procurement Operations Manual

## POC-07 - Retail Inventory Reference Guide

This manual is the operational knowledge source for policy and process questions in the Inventory Management and Procurement System.
It defines SKU policies, reorder logic, supplier service levels, purchase order workflow, stock movement controls, and audit expectations.
Teams should use this guide to standardize decisions across stores, warehouses, procurement, and inventory governance.

## Section 1: SKU Naming Convention

All product SKUs must follow the structure SKU-{CATEGORY}-{NNNN}.
The CATEGORY segment is a short category code and NNNN is a zero-padded numeric sequence.
SKUs are immutable once assigned and must remain unique across the tenant.
Examples include SKU-GRO-0042 for grocery and SKU-ELC-0015 for electronics.
A SKU should never be recycled for a different product even after archival.
When a category changes due to catalog correction, SKU remains as originally issued and category history is tracked separately.

## Section 2: Product Categories

Standard categories are Grocery, Electronics, Household, and Personal Care.
Category assignment controls shelf-life behavior, pricing review cadence, replenishment strategy, and storage handling.
Grocery often has higher movement velocity and expiration sensitivity, while Electronics has higher unit value and damage-risk handling.
Household and Personal Care typically follow mixed demand patterns and medium lead-time assumptions.
All new products must be classified before first receipt so policy-driven automation can be applied correctly.

## Section 3: Reorder Point Rule

Reorder point is calculated as:
reorder_point = (average_daily_demand x lead_time_days) + safety_stock.
Average daily demand should be computed from a rolling historical window that reflects current seasonality.
Lead time is supplier-specific and should reflect confirmed historical delivery, not contract best-case assumptions.
Safety stock buffers variability in demand and supply delay.
If lead time materially changes, planners must refresh reorder points promptly.
Example: demand 10 units/day, lead time 5 days, safety stock 20 units gives reorder point 70 units.

## Section 4: Stock Alert System

Low Stock Alert is triggered when quantity_available is less than or equal to reorder_point.
Low stock is a warning signal and should trigger review and PO initiation within 24 to 48 hours.
Out of Stock Alert is triggered when quantity_available equals zero.
Out of stock is critical and requires immediate replenishment action because sales loss is active.
Alerts should include SKU, location, available quantity, reorder point, and recommended action.
The alert stream should be reviewed at shift handover and included in daily operations standup.

## Section 5: Purchase Order Lifecycle

Purchase order states are Draft, Submitted, Acknowledged, Received, and Closed.
Cancellation is permitted only before Received.
Draft is editable and not supplier-visible.
Submitted indicates buyer intent and freezes commercial terms unless formally amended.
Acknowledged means supplier accepted quantity and date commitment.
Received confirms physical goods acceptance and is the trigger for stock ledger update.
Closed marks administrative completion after reconciliation.
PO number format is PO-{YEAR}-{NNNN}, for example PO-2026-0042.

## Section 6: PO Approval Matrix

Any PO with total value above INR 50,000 requires Store Manager approval before submission.
POs at or below threshold can follow standard buyer authorization per role policy.
Approval audit must capture approver identity, timestamp, and rationale when override or exception occurs.
Rejected POs must return to Draft with comments and a revision trail.
Escalation is required if approval SLA is breached and stockout risk is imminent.

## Section 7: Supplier SLA

Preferred suppliers must acknowledge submitted POs within 24 hours.
Standard suppliers must acknowledge within 48 hours.
Persistent SLA breach should reduce supplier performance score and trigger sourcing review.
Procurement teams should track acknowledgement lag, fill rate, and on-time delivery trend.
Supplier contact details and escalation matrix must be verified quarterly.
When no acknowledgement is received before SLA expiry, the buyer should follow escalation protocol and consider alternate supplier routing.

## Section 8: Stock Movement Types

Supported movement types are RECEIPT, SALE, ADJUSTMENT, TRANSFER, and RETURN.
RECEIPT increases on-hand after PO or authorized non-PO intake.
SALE decreases available and updates revenue-linked analytics.
ADJUSTMENT applies controlled correction for damage, count variance, or reconciliation.
TRANSFER moves stock between locations and creates in-transit balancing entries.
RETURN handles customer/vendor return flows with quality gate outcomes.
Every movement requires actor identity, timestamp, reason code, and reference number when applicable.

## Section 9: Receiving Process

Receiving workflow has three required checks.
Step 1: Validate delivered quantity against PO lines and tolerances.
Step 2: Capture batch or lot where applicable, including expiry for perishable SKUs.
Step 3: Update stock ledger only after quality check is passed.
Discrepancies must be recorded immediately with exception category.
Partial receipt should leave remaining quantity open until resolved.
If shipment is damaged, quarantine flow and adjustment record must be raised before put-away.

## Section 10: Damage Handling

Damaged stock must be moved to quarantine inventory.
A stock adjustment must be posted with reason code DAMAGED.
Damage records should include unit count, observed condition, receiving reference, and reviewer details.
Quarantined stock is excluded from sellable availability.
Disposition outcome can be vendor return, disposal, rework, or write-off depending on policy.
Repeated damage from the same supplier should trigger corrective action request.

## Section 11: Expiry and Rotation Rules

FEFO (First Expiry First Out) applies to perishable categories.
Items with less than 15 days shelf life should trigger markdown or return-to-vendor review.
Shelf-life controls should be visible in replenishment and picking screens.
Expired units must be blocked from sale and moved to non-sellable inventory status.
Cycle audits should verify expiry accuracy for high-risk categories.
Any expiry mismatch requires immediate stock reconciliation and root-cause tagging.

## Section 12: Reorder Quantity Guidance

For practical planning, reorder quantity should cover expected demand during lead time plus safety window.
Illustrative method: reorder_qty = (daily_demand x lead_time_days) + (daily_demand x safety_days).
Example: 5 units/day, 7-day lead time, 14 safety days gives reorder quantity of 105 units.
EOQ may be used where carrying and ordering costs are reliable and stable.
Planner overrides should be documented with commercial or seasonal justification.
Emergency procurement can bypass normal cadence when projected cover falls below critical threshold.

## Section 13: Transfer and In-Transit Policy

Inter-warehouse transfers require both dispatch and receive confirmation.
In-transit quantities must not be included in available stock at destination before receipt confirmation.
Source location should reflect issued transfer out with reference to transfer document.
Destination location should show pending in-transit visibility without sellable impact.
Transfer discrepancy must trigger reconciliation workflow with dual sign-off.
Unauthorized transfer adjustments are prohibited and should be blocked by role controls.

## Section 14: System Integration and Exceptions

When ERP or external integration is active, PO receipts and stock movement should synchronize automatically.
When integration is unavailable, manual stock movement posting is required with audit annotation.
Negative stock indicates sequencing or data-entry issue and requires immediate investigation.
Common causes include sale posted before receipt or delayed receipt confirmation.
Common fixes include API retry, PO state validation, and manual receipt trigger under approval.
Operational dashboards should surface these exceptions for daily governance.

## Section 15: Governance, Cycle Count, and Audit Trail

Cycle count frequency baseline:
Fast-moving SKUs are counted weekly.
Medium-moving SKUs are counted bi-weekly.
Slow-moving SKUs are counted monthly.
All stock movements must capture user, timestamp, reason, and reference for traceability.
PO actions must maintain immutable status timeline and actor identity.
Audit evidence should support forensic reconstruction of inventory decisions.
Teams should review exception patterns and policy compliance at weekly governance meetings.

Operational governance notes:
Inventory governance should include a daily exception review, weekly category performance review, and monthly policy compliance review.
Exception review should classify each issue by root cause category such as planning, execution, receiving variance, supplier delay, or data quality.
Category performance review should compare forecast accuracy, stock turn, and service level by category and by location.
Policy compliance review should verify that approvals, quarantine flows, and count cadences were executed according to documented controls.

Audit traceability notes:
Each system event must preserve immutable identifiers so a full transaction narrative can be reconstructed.
When a product experiences repeated low-stock incidents, the trace should allow analysts to correlate prior alerts, PO submission lag, and supplier acknowledgment lag.
When a discrepancy is detected in stock count, the audit should link the discrepancy to the latest adjustment, transfer, sale, or receipt events.
When integration failures occur, manual recovery actions must be logged with actor identity and evidence of dual verification where required.

Continuous improvement notes:
Procurement should periodically recalibrate reorder assumptions using recent sales velocity and updated lead-time distributions.
Operations teams should monitor out-of-stock recurrence by SKU and trigger preventive action plans for high-frequency offenders.
Warehouse teams should review receiving discrepancies by supplier and prioritize training or process redesign where variance remains above tolerance.
Leadership should use policy breach trends to target focused controls, automation improvements, and coaching interventions.

Reference examples:
Example low-stock action sequence: alert generated, planner review completed within two hours, PO raised within same day, supplier acknowledged within SLA window, receipt confirmed on expected date.
Example damaged stock action sequence: receiving flags damage, quarantine transfer posted, adjustment recorded with DAMAGED reason, supplier claim initiated, final disposition captured.
Example transfer exception sequence: dispatch confirmed, destination receipt delayed, in-transit reconciliation performed, mismatch corrected with signed adjustment.
Example cycle count recovery: weekly count discovers variance, movement history reviewed, correction entered, and process root cause documented.

Data quality expectations:
SKU, category, supplier, unit cost, reorder point, and reorder quantity should never be null once a product becomes active.
Purchase orders should always have valid supplier reference, date fields, status state, and at least one line item.
Stock movement records should carry movement type, quantity, reference context, and reason where policy requires explicit reason codes.
Alert records should include severity and status fields so closure performance can be measured.

Service-level monitoring expectations:
Alert response SLA should be tracked for low-stock and out-of-stock incidents separately.
Supplier acknowledgment SLA and receipt punctuality should be measured by category and by supplier tier.
Cycle count completion rate should be tracked against planned cadence for each movement-class bucket.
PO approval turnaround should be tracked for above-threshold orders to reduce replenishment friction.
