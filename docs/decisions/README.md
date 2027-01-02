# Wayang Architecture Decision Records

This is the **single navigation index** for Wayang Architecture Decision Records (ADRs), including records retained in both the cross-cutting `docs/decisions/` directory and the subsystem-specific `docs/architecture/decisions/` directory.

ADRs are immutable decision history once accepted. Update an existing ADR when clarifying its rationale or recording a dated implementation/verification addendum; do not silently rewrite the original decision. If a decision is superseded, retain the old record and link the replacement.

## Directory ownership

| Location | Intended scope | Rule |
|---|---|---|
| `docs/decisions/` | Cross-cutting product/platform decisions and lifecycle decisions spanning multiple architecture areas | Keep platform-level decisions here. This directory owns the index and authoring rules. |
| `docs/architecture/decisions/` | Subsystem architecture, integration contracts and security-boundary decisions | Keep domain-specific decisions close to the architecture specifications they govern. |

The two directories are intentional. Do not move existing ADRs solely to normalize paths; preserve links and history. Add every new ADR to this index regardless of directory.

## Decision records

### Cross-cutting and platform decisions

| ADR | Decision | Decision status | Implementation / verification boundary |
|---|---|---|---|
| [ADR: Apache Camel as Wayang's integration execution engine](ADR-APACHE-CAMEL-INTEGRATION-ENGINE.md) | Camel is the primary EIP execution engine behind a Wayang-owned, engine-neutral Integration Runtime SPI; Gamelan and Andalus retain distinct responsibilities. | Accepted | The ADR's initial verification text is historical. Use the [Integration / EIP roadmap](../roadmap/INTEGRATIONS-AND-EIP.md) and current Camel architecture specifications for actual delivery status. |
| [ADR: Durable Integration Deployment Registry](ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md) | Use a domain-specific durable Integration Deployment Store, not an overloaded generic deployment ledger. | Accepted; reconciliation and verification gates remain | Focused service/API increments are recorded in dated addenda. Maven/CI and live PostgreSQL verification remain explicitly separate gates. |

### Integration subsystem and security decisions

| ADR | Decision | Decision status | Implementation / verification boundary |
|---|---|---|---|
| [ADR: Governed Apache Camel Kafka connector boundary](../architecture/decisions/ADR-CAMEL-KAFKA-CONNECTOR-SECURITY-BOUNDARY.md) | Model Kafka through typed Integration IR and administrator-owned tenant/policy/credential resolution; do not accept raw broker URIs or secret material from definitions. | Accepted contract; Camel Kafka runtime remains proposed/disabled | Schema and SPI contracts exist; deployment wiring, Camel producer/consumer, broker tests and Quarkus compatibility remain gates. |
| [ADR: Governed condition contract for content-based routing](../architecture/decisions/ADR-CONTENT-BASED-ROUTING-CONDITION-CONTRACT.md) | Define deterministic, typed, engine-neutral conditions and explicit default branches before routing through Camel. | Accepted | Narrow schema-v3/Camel Core implementation is documented; Maven execution, CI and parity with the legacy EIP executor remain unverified/open. |
| [ADR: Governed egress policy and DNS-pinned destinations](../architecture/decisions/ADR-GOVERNED-EGRESS-POLICY-AND-DNS-PINNING.md) | Resolve tenant-scoped destination policy, validate the complete DNS answer set and connect only to validated numeric addresses. | Accepted initial contract | Transport and active-connection revocation increments are documented; Maven/CI verification and distributed revocation integration remain open. |
| [ADR: Governed HTTP connector security boundary](../architecture/decisions/ADR-HTTP-CONNECTOR-SECURITY-BOUNDARY.md) | Admit HTTP only through typed Integration IR, governed egress and bounded transport behavior; keep raw URLs and arbitrary Camel options out of user definitions. | Accepted security contract; connector remains disabled | Typed model, egress SPI and transport foundations are authored; execution of tests, CI, production enablement and migration parity are not claimed. |

## Authoring and lifecycle rules

1. **Separate decision status from delivery status.** `Proposed`, `Accepted`, `Rejected` and `Superseded` describe the decision. They do not mean code is implemented, tests pass, CI is green or production deployment is verified.
2. **Use explicit verification language.** Distinguish source inspected, implementation authored, compiled, unit-tested, integration-tested, CI-verified, live-system verified and production-verified. Never promote a status without evidence.
3. **Record decision metadata.** Every new ADR must include a stable title, decision status, date, decision owner(s), and scope. Add related architecture documents and roadmap workstream links where applicable.
4. **Use a consistent body.** Include Context / Problem, Decision, Alternatives considered (when meaningful), Consequences, Security and operational implications, Compatibility / migration, and Verification requirements. Mark inapplicable sections rather than silently omitting important risks.
5. **Keep the decision narrow.** An ADR records why a boundary or choice exists. Detailed API schemas, implementation inventories and step-by-step delivery plans belong in the owning architecture specification and roadmap.
6. **Append dated implementation updates.** Preserve the original decision and rationale. Add a dated section with changed contracts, code/PR references, tests authored and tests actually executed; leave unresolved gates visible.
7. **Supersede explicitly.** A replacement ADR must link the superseded record; update this index and preserve the old record as history. Do not delete accepted ADRs.
8. **Review security decisions as living boundaries.** Changes to tenant identity, credential resolution, egress, DNS, endpoint options, lifecycle ownership or revocation semantics require explicit security review and regression evidence.
9. **Link both ways.** The owning architecture specification should link to its governing ADR; the ADR should link back to that specification and its roadmap. Avoid copying the decision text into multiple documents.

## New ADR template

Copy this skeleton into the appropriate directory and add the resulting file to the tables above:

```markdown
# ADR: <short decision title>

- **Status:** Proposed | Accepted | Rejected | Superseded
- **Date:** YYYY-MM-DD
- **Decision owners:** <team or maintainers>
- **Scope:** <modules, subsystem or product boundary>
- **Related:** <architecture specification and roadmap links>

## Context / problem

What constraint, failure mode or competing requirement requires a decision?

## Decision

State the chosen boundary and the behavior that must hold. Be precise enough to review and test.

## Alternatives considered

Record credible alternatives and why they were not selected.

## Consequences

Describe benefits, costs, constraints and follow-up work.

## Security and operational implications

Cover trust boundaries, tenant isolation, credentials, failure behavior, observability and lifecycle ownership where relevant.

## Compatibility and migration

Describe compatibility guarantees, migration sequence, rollback and deprecation conditions.

## Verification requirements

List the evidence required before implementation, enablement or production use. Separate tests authored from tests executed.

## Implementation status

Record current code/PR references and the exact verification level. Keep this section updated through dated addenda.
```

## Relationship to other documentation

- [Architecture Documentation Map](../architecture/README.md) is the canonical index for architecture specifications and module ownership.
- [Architecture implementation snapshot](../ARCHITECTURE.md) is a time-sensitive implementation/verification snapshot, not an ADR index.
- [Roadmap index](../ROADMAP.md) routes delivery status to concern-specific workstreams. ADR acceptance does not complete a roadmap item.
