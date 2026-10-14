# Generated artifact conformance and framework hardening

Generated Kotlin is valid only when it compiles against the published runtime, preserves the Move ABI, encodes the intended transaction, and produces the expected chain effects. A successful generation command, compilation, simulation, and committed transaction establish different properties. None substitutes for the others.

## Acceptance gates

| Gate | Required evidence | Execution policy |
| --- | --- | --- |
| G1: deterministic planning | Same inputs produce identical paths, source bytes, diagnostics, and runtime coordinates; invalid inputs leave existing output intact | Every PR, offline |
| G2: consumer compatibility | All corpus modules compile on JVM and macOS arm64; public JVM/Klib ABI checks pass; actual consumer imports and calls generated methods | Every PR, offline |
| G3: semantic conformance | Independent BCS vectors, descriptor assertions, result composition, view decoding, and negative cases pass | Every PR, offline |
| G4: live discovery and simulation | Fresh testnet definitions generate and compile; generated payloads pass simulation and deliberate invalid payloads fail for the expected reason | Explicit integration run; later a scheduled read-only job |
| G5: committed execution | Exact generated payload is signed and submitted; successful finalized receipt plus independently read state/event assertions | Explicit testnet run with funded test account |
| G6: release consumer | Clean downstream Gradle build resolves candidate published artifacts and compiles/runs without generator libraries on its runtime classpath | Before release |

Do not report a gate as passed when it was skipped, cached from an unrelated input, blocked by infrastructure, or exercised only through handwritten CLI calls. A CLI may sign and submit a generated payload; rebuilding the Move call manually bypasses the property being tested.

## Baseline and corpus

The initial repository has schema/output tests, synthetic network responses, Gradle TestKit checks, two Sui pure-encoding tests, and two generated Aptos behavior tests. Root `check` includes the consumer, dependency boundaries, and ABI checks. Native consumer compilation is separate in CI. There are no existing committed-transaction tests; native tests mostly have no sources. Keep compilation coverage distinct from runtime execution coverage.

Use three complementary input sets:

1. **Controlled contracts:** retain the small counter/registry fixtures; add deployable Sui and Aptos conformance packages with exact assertions for every supported value shape. These isolate generator failures from protocol business rules.
2. **Pinned production-shaped testnet corpus:** DeepBook V3, Sui framework `coin`, `object`, `transfer`, Aptos `managed_coin`, `chain_id`, and Decibel; retain `aptos_account` as an unsupported-signature negative fixture. Record real GraphQL/REST responses, request bodies, pagination cursors, endpoints, package IDs, and acquisition date. Run the production discovery adapters against these recordings offline. DeepBook supplies complex generics, references, many functions, struct layouts, and real cross-module types.
3. **Fresh testnet discovery:** fetch the same targets again and compare normalized ABI identity and source hashes. A package upgrade or framework change requires explicit fixture review. Preserve Sui package object ID separately from original type address. For Aptos, capture ledger version headers when expanding the recording format because account modules can upgrade at the same address.

DeepBook's pinned testnet deployment is sourced from the [official SDK constants](https://github.com/MystenLabs/ts-sdks/blob/main/packages/deepbook-v3/src/utils/constants.ts). Its [BalanceManager contract](https://github.com/MystenLabs/deepbookv3/blob/main/packages/deepbook/sources/balance_manager.move) provides an independent behavioral reference. Moving repository references help explain semantics; recorded on-chain definitions determine the tested ABI.

## Prioritized test matrix

P0 blocks release. P1 is required before calling the framework broadly hardened. P2 extends compatibility and resilience. The matrix is a plan, not a claim that every row is implemented.

| ID | Priority | Cases | Oracle / assertion |
| --- | --- | --- | --- |
| CFG-01 | P0 | Unknown fields/backends/input kinds, duplicate keys, schema versions, empty targets, invalid addresses/names | Precise target-qualified diagnostic; no output mutation |
| ABI-01 | P0 | Public/private entry filtering, macros, generics, parameter ordering, field/variant ordering, leading signer and implicit TxContext | Compare normalized descriptors against captured ABI; never silently omit supported functions |
| ABI-02 | P0 | Unsupported Aptos structs/multiple returns; unsupported Sui tuple/function/placeholder types | Explicit diagnostic or documented descriptor-only boundary; no plausible but unusable wrapper |
| ABI-03 | P0 | Upgraded Sui package/type origin; wrong Aptos module name at correct address; wrong package/address; unknown selected module | Reject identity mismatch before writing; call target and type identity remain distinct |
| NAME-01 | P0 | Kotlin keywords, case folding, snake/camel collisions, reserved generated names (`Types`, `Functions`, `dsl`, `packageId`, `typeArguments`), normalized parameter collisions | Generated source compiles or planning rejects collision; no duplicate overload or shadowing |
| GEN-01 | P0 | Generate twice, shuffled map/file order, separate checkout directories, LF/Unicode/docs containing comment delimiters and `$` | Byte-identical owned outputs; no absolute build paths; valid Kotlin string/KDoc escaping |
| OUT-01 | P0 | Removed/renamed modules/targets, unowned files, corrupt manifests, traversal paths, symlinks, conflicts in later targets, failing fetch | Snapshot tree before/after; remove only owned stale files; failed preflight preserves all targets |
| SUI-01 | P0 | All unsigned widths: zero, one, max; LE u128/u256; addresses and ID including leading zeros; UTF-8/ASCII | Compare exact bytes with independent CLI/official SDK vectors; reject wrong widths and invalid ASCII |
| SUI-02 | P0 | Empty/single/nested vectors, lengths 127/128/16383/16384, option none/some, generic substitution nested inside containers | Exact ULEB128 prefixes, element ordering, and payload bytes; no accidental double vector prefix |
| SUI-03 | P0 | Existing result/nested result, owned/immutable/shared objects, mutable and immutable borrowing, object vectors, UID, non-pure option | Correct command/input indices and ownership; invalid raw UID/option rejected; live resolver checks shared version/mutability |
| SUI-04 | P0 | Clock/system/random/deny-list insertion; TxContext removal; type/input arity failures | Exact argument positions; no stray TxContext; invalid calls fail before submission |
| SUI-05 | P1 | Wrong coin type, consumed object reused, stale object version, missing capability, invalid type arguments | Simulation rejects with classified chain error; no automatic submission retry |
| APT-01 | P0 | Every integer width/max, address, UTF-8, vector, option and nested generic; required signer count | Exact entry function BCS and decoded JSON agree with independent SDK/CLI; signer is not serialized as an argument |
| APT-02 | P0 | Zero/one view return; nested vectors; malformed bool/numbers; overflow/underflow; empty/extra returns; service failure and cancellation | Correct Kotlin values or typed failure; cancellation propagates; no truncation/coercion |
| APT-03 | P1 | Published conformance entry plus view; multiple signers, sequence number race, wrong type, expected abort | Committed receipt and view/resource state agree; sequence/transport errors are not generator passes |
| NET-01 | P0 | Empty/multiple pages, duplicate/repeated cursor, null cursor with next page, duplicated modules/functions, GraphQL errors plus partial data | Complete unique discovery or diagnostic; bounded termination; no partial output |
| NET-02 | P1 | Timeout, 429, 500, malformed JSON, redirect, truncated response, cancellation, large ABI | Bounded failure with endpoint/target context; existing outputs survive; retries only for read operations |
| GRD-01 | P0 | JVM/KMP plugin order, selected source set, target isolation, up-to-date, configuration cache, relocated build cache | TestKit task outcomes and actual consumer compilation; network target refetches |
| SDK-01 | P0 | Runtime-only downstream dependencies, published POM/metadata, clean Maven-local-free consumer | No codegen dependency leaks; same result with candidate published artifacts |
| SCALE-01 | P2 | Large module, hundreds of modules, deeply nested types, many generated overloads | Record generation/compile time, memory, class/method size; establish limits from measured baseline |
| MUT-01 | P1 | Reverse argument order, alter width/endian, drop TxContext filtering, change target ID, change option prefix | Corresponding semantic tests must fail; measures assertion strength rather than line coverage |

For randomized encoding tests, use a fixed logged seed and an independent reference encoder. Retain the smallest failing case as a named regression. Round-tripping through the same encoder/decoder is insufficient evidence because matching defects can cancel out.

## DeepBook testnet scenarios

Start with BalanceManager lifecycle because it exercises the generated API without depending on order-book liquidity. Bound gas and temporary deposits in the harness.

| Scenario | Generated operation sequence | Required result |
| --- | --- | --- |
| DB-01 | `new` → split a small amount from gas → `deposit<SUI>` → `withdraw<SUI>` → transfer returned coin to sender → `public_share_object<BalanceManager>` | Committed success; exactly one new shared manager; owner field equals sender; deposit/withdraw events match amount and manager; net deposited SUI is zero |
| DB-02 | Read the created shared manager with generated `owner` and `balance<SUI>` | Owner equals sender; balance zero; object type uses correct original package identity |
| DB-03 | Deposit into the existing manager in one transaction; read balance; withdraw in a second transaction; read balance again | Persistent balance transitions `0 → amount → 0`; explicit shared version/mutability and resolver path exercised |
| DB-04 | Attempt withdrawal greater than deposited balance | Simulation fails at expected balance check; no state mutation; do not spend gas submitting an expected failure |
| DB-05 | Mint capability and use capability path, then revoke and retry | Authorized call succeeds; revoked capability fails; cleanup returns remaining coins to test sender |
| DB-06 | Fund a manager with test assets, read lot/tick/min sizes, place post-only order away from market, query, cancel, withdraw | Order ID and fields match generated args; cancellation removes order; no residual order or deposit |
| DB-07 | Quote and bounded swap using dedicated test assets | Minimum output respected, asset deltas and events agree; use explicit slippage/size bounds |

DB-01 and DB-02 are the first smoke gate. DB-03 through DB-07 expand coverage; a passing lifecycle must not be described as validation of trading, margin, or the entire DeepBook package. Compile all selected modules even when only a subset is exercised live.

## PTB composition scenarios

Use the published `test-fixtures/sui-ptb` oracle alongside DeepBook. Every generated result must remain a PTB reference, not be prematurely serialized as a pure value.

| ID | Scenario | Assertion |
| --- | --- | --- |
| PTB-01 | Multiple scalar returns → `NestedResult` → generic call → checked event | Command and secondary indices are correct; event equals independent arithmetic result |
| PTB-02 | Multiple object returns → mutable borrow → repeated immutable borrow → object vector → consume | Mutation is visible; legal reuse succeeds; all linear values are consumed |
| PTB-03 | Non-droppable value → consuming call → scalar passed onward | Successful finalization, with no unused-value error |
| PTB-04 | Invalid result index/arity, forward reference, wrong result type | Specific argument-validation error at the expected command |
| PTB-05 | Use after move, unused non-droppable value | VM rejects ownership violation; failure must not be confused with encoding/transport failure |
| PTB-06 | Assertion abort and maximum-u64 overflow | Expected module/code or arithmetic error; no submission of negative cases |
| PTB-07 | Larger DAG, repeated scalar use, empty and nested vectors, pure and object generic substitution | Stable graph indices and independent semantic checks |
| PTB-08 | Split/merge/transfer, package overrides, persistent shared/owned objects | Exact balances/ownership and result dependencies; exercise resolver and stale-version failures |

PTB-01 through PTB-06 have live evidence. PTB-07/08 are partial: the 19-command oracle covers repeated scalars and nested vectors; DeepBook covers split/transfer and explicit shared-object reads. Larger generated DAGs, merge, normal resolver paths, and persistence remain additional work. Publish/upgrade command semantics belong primarily to the SDK; wrapper tests still need to establish interoperability where a transaction mixes those commands with generated calls.

## Aptos Decibel scenarios

Use the testnet deployment `0xe7da2794b1d8af76532ed95f38bfdf1136abfd8ea3a240189971988a83101b7f`. Preserve full module ABIs, including rejected modules. Maintain separate counts for generated modules, callable functions, descriptor-only modules, and executed functions.

| ID | Scenario | Assertion |
| --- | --- | --- |
| DEC-01 | Assess all account modules; compile all accepted modules | Reviewed diagnostic inventory; unsupported modules produce no partial target |
| DEC-02 | Generated views for eligibility, allowance, cooldown, admins and global mint state | Correct booleans/u64; chain ID 2; compare views before/after at known ledger versions |
| DEC-03 | Generated restricted mint of a bounded amount to the signer | Full payload BCS equals independent framing; receipt and ledger-version-pinned balance delta agree; Decibel event matches |
| DEC-04 | Zero/excess amount, missing argument, truncated/trailing BCS, wrong type-argument arity | Each simulation has the expected VM result; sequence and balance do not change |
| DEC-05 | Repeat restricted mint during cooldown | Exact contract abort; distinguish cooldown eligibility from a balance-based allowance |
| DEC-06 | Decode actual enum-event metadata | Preserve variant and field order; never present an enum as an empty struct |
| DEC-07 | Object/signed arguments, multi-return views, subaccounts and trading | Add explicit backend support before acceptance; compile and execute each added shape with bounded test assets |

DEC-01 through DEC-06 have evidence. DEC-07 is outside the current supported signature set. Synthetic Aptos fixtures additionally exercise integer widths, nested containers, signer ordering/counts, full payload encoding, malformed view values, cardinality, and cancellation. A synthetic two-signer count check does not validate multi-agent signing.

## Controlled contract specification

Add a test-only Sui package exposing calls that assert each supplied primitive/container value and emit a canonical digest. Include generic pure/object values, enum/struct descriptors, references, clock, multiple results and object vectors. Add a test-only Aptos package that stores a nonce and value digest, exposes matching views, and tests one/two signer functions. Use unique run nonces; verify the exact nonce from independently fetched events/state to avoid passing against stale data. Keep expected digests outside the generator/runtime implementation.

Publish once per relevant Move source hash on testnet, record the deployment receipt, then regenerate from the deployed ABI. The authoritative acceptance path is `source → deployed ABI → generated Kotlin → runtime payload → signed transaction → receipt → independent state read`.

## Execution and evidence policy

- Offline `check` must never access a key or spend gas. Live execution is a separate explicit command; simulations and submissions are distinct modes.
- Pin the testnet endpoint and verify chain identity, not merely the CLI environment alias. Preserve the user's default network/profile. Use existing CLI signing; never export private keys into fixtures, scripts, or logs.
- Use a dedicated sender or isolate objects created by the run. Cap gas per transaction and total run spend; stop when the balance is insufficient. Return temporary funds to that sender. Record any persistent objects.
- Persist source revision/dirty status, generator/Kotlin/SDK/CLI versions, input/ABI and generated-source hashes, payload hash, package ID, endpoint, chain identity, sender, simulation result, digest/version/checkpoint, gas, event assertions, and pre/post state.
- Assert execution status inside JSON. A CLI exit code or transaction digest alone does not establish success. Poll read visibility with a bounded deadline. On ambiguous submission timeout, inspect the transaction digest/account sequence before any further write; never blindly resend.
- Classify outcomes as **PASS**, **FAIL**, **BLOCKED** (infrastructure/funding), or **NOT RUN**. A changed ABI or SDK must cause review or failure rather than silently updating expected output.

## Rollout and completion criteria

1. Establish the offline real-package corpus, JVM/native compilation, first generated DeepBook lifecycle, and durable receipts. Document observed limitations.
2. Add every P0 regression, deploy the controlled contracts, cover Aptos committed execution, and verify transport pagination/error behavior. Close defects with minimal reproductions.
3. Add DB-03 through DB-07, mutation checks, published-artifact consumers, and native runtime tests. Use nightly read-only freshness checks and explicitly authorized funded integration runs.
4. Release only with zero unexplained P0 failures, reproducible offline gates, current successful live evidence for both supported chains, and a reviewed list of unsupported signatures. Do not claim full hardening while Aptos execution or the P0 matrix remains incomplete.

## Current implementation status

See [the measured execution report](test-results/2026-09-28.md) and its machine-readable evidence. The repository now has offline real-package replay/consumer compilation, full Decibel compatibility assessment, portable encoding/view regressions, Sui committed DeepBook and PTB-oracle runs, and an Aptos committed Decibel mint. Live runners are separate from `check`; they verify testnet identity, cap gas, persist intent/digests, and avoid automatic resubmission. Remaining matrix rows are not implied to pass by these results.
