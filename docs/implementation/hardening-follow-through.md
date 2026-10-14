# Hardening follow-through — 2026-09-30

Implement the agreed limits in dependency order. Existing 2026-09-28 evidence remains historical; new results belong in a separate report.

- [x] Aptos object references, signed integers, and boundary tests.
- [x] Explicit options on both chains, preserving unambiguous nullable conveniences.
- [x] Aptos structured/enum view models, dependency resolution, multiple returns.
- [x] Sui resolver, persistent balances, capability and bounded trading paths on testnet.
- [x] Aptos testnet conformance contract, multi-agent signing and sequence conflict evidence.
- [x] Adversarial discovery/output and deliberate mutation checks.
- [x] Immutable SDK dependencies, isolated published consumers, native execution evidence.

Each item requires generated-client compilation and independent semantic assertions. Network or protocol preconditions must be recorded separately from generator failures. Never retry an ambiguous submission without inspecting its digest/sequence.

Implemented and verified; see [the execution report](../test-results/2026-09-30.md). Filled swaps still depend on public Testnet liquidity; the committed trading case places and cancels a post-only order. Native network signing/submission is verified for Aptos; Sui transactions use the configured CLI signer.
