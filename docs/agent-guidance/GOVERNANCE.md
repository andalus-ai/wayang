# Agent Guidance and Documentation Governance

This document defines where Wayang engineering knowledge lives, when scoped `AGENTS.md` files are justified, and how guidance stays discoverable without becoming a second documentation system.

## 1. Source-of-truth hierarchy

Use each artifact for one purpose:

| Artifact | Owns | Must not become |
|---|---|---|
| Root `AGENTS.md` | Repository-wide invariants, mandatory workflow and navigation | A subsystem manual, architecture encyclopedia or task history |
| Nested `AGENTS.md` | Short, enforceable instructions for one directory subtree | A copy of root guidance or a full technical specification |
| `docs/agent-guidance/` | Durable contributor rules grouped by concern | A duplicate of API/schema/architecture references |
| Canonical technical docs | Product behavior, architecture, contracts, protocols, operations and examples | A second set of agent-only instructions |
| ADRs | Context, decision, alternatives and consequences of a material decision | A task checklist or implementation diary |
| `ROADMAP.md` | Planned work, priorities and status | Proof that a feature is implemented or verified |

If a rule describes what the product does, document it in the canonical technical document. If it tells contributors how to change that product safely, place the rule in focused agent guidance and link to the technical source.

## 2. Root AGENTS.md budget

Keep root `AGENTS.md` approximately 60–100 lines. Treat 120 lines as a hard review threshold, not a target.

It may contain only:
- repository-wide ownership and architecture invariants;
- mandatory contribution and verification workflow;
- links to concern-specific guidance;
- documentation governance and conflict-resolution rules.

When a proposed change would exceed the threshold, move the detailed rule to its owning guide before merging. Do not remove important requirements merely to meet a line budget.

## 3. When to add a nested AGENTS.md

Add a nested file only when all of these are true:

1. The directory is a stable ownership boundary (for example, a separately maintained application, security-sensitive host, generator, adapter, or independently tested package family).
2. Contributors working there repeatedly need rules that are materially different from repository-wide rules.
3. Those rules are actionable and enforceable during code changes, reviews or verification.
4. The guidance cannot be expressed more clearly as a short section in an existing focused guide.

Good candidates include security-sensitive process boundaries and independently governed UI workspaces. Existing examples include `UI/studio/AGENTS.md` and `wayang-generator-host/AGENTS.md`.

Do not add nested files:
- for every Maven module or package by default;
- solely to restate Java, Quarkus, Flutter or general testing conventions;
- as a substitute for a module README or architecture document;
- when the only content would be a list of links.

## 4. Nested AGENTS.md contract

Every nested file must:
- state the exact subtree it governs;
- explicitly require compliance with the root `AGENTS.md`;
- link to the owning focused guidance and canonical technical docs;
- contain only local boundaries, prohibited shortcuts, required checks and local test commands;
- avoid duplicating long explanations, schemas, protocol definitions or roadmap status;
- stay concise (normally 20–60 lines; review anything over 80);
- be reviewed when its module boundary, build commands or referenced docs change.

Instructions are inherited by files below that directory. Do not create deeper nested files unless a genuinely different boundary exists.

## 5. Ownership map and placement

| Concern | Authoritative home |
|---|---|
| Repository-wide rules and navigation | `/AGENTS.md` |
| Architecture, product boundaries and modes | `docs/agent-guidance/10-architecture-and-product.md` plus canonical architecture docs |
| Agent Builder and Studio contribution rules | `docs/agent-guidance/20-agent-builder-and-studio.md`; local Flutter rules in `UI/studio/AGENTS.md` |
| Publishing and generator contribution rules | `docs/agent-guidance/30-publishing-and-generators.md` |
| WEM and error presentation rules | `docs/agent-guidance/40-errors-and-feedback.md` |
| Plugin, runtime and generator security | `docs/agent-guidance/50-security-and-runtime.md`; local generator-host rules in `wayang-generator-host/AGENTS.md` |
| Integration, connector, Camel, EIP and governed transport rules | `docs/agent-guidance/55-integration-and-connectors.md`; canonical integration architecture and ADRs |
| Development workflow and quality | `docs/agent-guidance/60-development-and-quality.md` |
| This policy and future documentation placement | `docs/agent-guidance/GOVERNANCE.md` |

The focused guide is the authoritative home for cross-module contributor policy. A nested file may summarize a local non-negotiable boundary, but should link to the detailed rule rather than copy it.

## 6. Adding or changing guidance

Before adding a rule:

1. Search the root file, focused guides, nested `AGENTS.md` files and relevant canonical docs for an existing rule.
2. Identify the rule's owner and intended audience.
3. Choose the narrowest durable home that still makes the rule discoverable.
4. Prefer updating an existing section over creating another overlapping heading.
5. Add a link from the root index only for repository-wide navigation; do not turn the root into a link to every module.
6. Update related canonical docs when the rule changes a product contract or supported behavior.
7. Verify every relative link from the directory containing the file.

Do not add instructions based on an unverified assumption. Mark proposals as proposed and implementation-dependent requirements as conditional until the corresponding implementation and tests exist.

## 7. Deduplication and lifecycle

- Keep one authoritative copy of each detailed rule.
- Replace duplicated passages with a concise statement and relative link.
- When a subsystem moves, update its guidance owner and links in the same change.
- When a nested boundary disappears, remove its nested file and move any still-valid rules to the correct parent guide.
- When a guide is retired, update the root index and all inbound links; do not leave empty placeholder files.
- Keep dated task notes and completed implementation narratives out of permanent agent instructions unless they encode a durable invariant.

## 8. Review checklist

A documentation change is ready when:
- [ ] Root `AGENTS.md` remains an index and stays within its budget.
- [ ] Every nested file has a clear subtree owner and inherits root guidance.
- [ ] No detailed rule is duplicated across multiple authoritative documents.
- [ ] Relative links resolve from their actual locations.
- [ ] Commands and verification claims are current and reproducible.
- [ ] Planned, implemented and verified states are not conflated.
- [ ] Canonical product documentation is updated for changed contracts.
