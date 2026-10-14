# Hardening APIs and verification

A generated value must preserve its Move meaning before it is signed. Compilation establishes Kotlin validity; byte assertions, VM execution, and state checks establish separate properties. The [September 30 report](test-results/2026-09-30.md) records the evidence for this change.

## Explicit options

Both runtimes now provide a chain-specific `MoveOption` with `None` and `Some(value)`. These states remain distinct:

```kotlin
val none = MoveOption.None
val someNone = MoveOption.Some(MoveOption.None)
val someSeven = MoveOption.Some(MoveOption.Some(7uL))
```

For `Option<Option<u64>>`, their BCS encodings begin `00`, `01 00`, and `01 01 07 00 00 00 00 00 00 00`. `Some(null)` is not permitted.

Regenerate clients together with the matching runtime. Canonical option parameters now use `MoveOption<T>`. Where Kotlin nullable values preserve all states, generated entry functions expose a named `…Nullable` convenience. For example, an existing `encodeAll(..., valueOrNull, ...)` call becomes `encodeAllNullable(...)`, or uses explicit option values with `encodeAll(...)`. Named conveniences avoid JVM signature erasure conflicts for nested collections. Ambiguous nested nullable options are rejected; Sui `MoveInput.Existing` remains available for results constructed by earlier PTB commands. A generic Sui type argument that resolves to a nested option must also use explicit values.

## Aptos values and views

- `i8`, `i16`, `i32`, and `i64` use Kotlin `Byte`, `Short`, `Int`, and `Long`. Signed 128/256-bit values use checked decimal strings, as unsigned 128/256-bit values already did.
- `Object<T>` uses `AptosObject(address, resourceType)`. The generated call checks the resource type before encoding the address. Existence and ownership remain VM checks.
- Reachable concrete structs and enums have generated Kotlin models, including substituted generic fields. Names include a deterministic type-identity suffix to prevent cross-module collisions. Fields and variant indexes follow ABI order.
- Multiple view returns use a generated `FunctionNameResult(value0, value1, …)` because the ABI does not name return positions. Exact return count, required fields, variant names, options, and numeric bounds are checked. Decoding failures return `AptosError.Serialization`; cancellation propagates.

For local value dependencies, provide `dependencies/<canonical-address>/<module>.json` beside the input ABI, or a sibling module ABI with the matching identity. Namespaced dependencies take precedence. On-chain inputs fetch the referenced module from the same configured network. Missing dependencies, identity mismatches, recursive value layouts, and excessive type/model expansion fail planning.

Aptos public, copyable value structs/enums can be entry arguments on supported VM versions. The REST ABI currently exposes abilities and layout but not struct visibility. Generated serialization therefore establishes layout correctness; it cannot prove public constructibility from that ABI alone. Resource structs with `key` are rejected as values, and the VM still enforces constructibility. The Testnet oracle verifies public struct and enum arguments. Function-value arguments remain unsupported; generation rejects the entire affected module with a diagnostic.

## Dependencies and output guarantees

Ksui is pinned to published `3.0.0`; Kaptos remains pinned to `1.0.0`. Normal resolution uses Maven Central, with no snapshot repository or `mavenLocal`. Intel macOS is removed from `runtime-sui` and the combined consumer fixture. JVM, Apple Silicon macOS, and both supported iOS targets remain. Generator modules and the Aptos runtime retain Intel macOS.

The output writer preflights all selected targets and manifest paths, including stale files and symlinks. It stages all targets before committing and restores earlier targets if a later write throws. If restoration fails, backups remain available. This is recovery from caught I/O failures, not a claim that multiple filesystem renames are atomic across process termination or machine failure. Do not run concurrent generators against the same output root.

## Reproduce the checks

The Python runners in `scripts/` are maintainer-local test tools, ignored by Git and absent from fresh clones. The commands below document their use for maintainers who have those files. CI runs the Gradle verification and artifact-publication tasks; isolated consumption, mutation checks, and Python network runners are local checks.

```bash
# Offline corpus replay, generated consumers, JVM/native tests, API and plugin checks.
./gradlew check

# Publish into build/release-repository, then consume actual metadata/artifacts.
./gradlew publishAllPublicationsToConformanceRepository
python3 scripts/published-consumer.py build/published-consumer-new

# Six deliberate defects in a disposable copy; original sources remain intact.
python3 scripts/mutation-check.py

# Sui Testnet; requires the configured test wallet and the existing fixture manager.
python3 scripts/sui-persistent-conformance.py --output build/testnet/persistent-new
python3 scripts/sui-ptb-conformance.py --submit --output build/testnet/ptb-new
python3 scripts/sui-encoding-conformance.py --output build/testnet/encodings-new
python3 scripts/sui-trading-conformance.py --output build/testnet/trading-new

# Read-only checks of the newly supported Decibel signatures.
./gradlew :consumer-fixture:decibelStructuredViews \
  -PtestnetOutput=/absolute/path/to/new-evidence

# Use a private key FILE outside version control. Never put the key in Gradle arguments.
./gradlew :consumer-fixture:aptosConformance \
  -PtestnetKeyFile=/private/path/aptos.key \
  -PtestnetMode=encodings -PtestnetOutput=/absolute/path/to/new-evidence
# Other modes: multiagent, sequence. Each submits bounded Testnet transactions.

./gradlew :consumer-fixture:linkAptosConformanceDebugExecutableMacosArm64
./test-fixtures/consumer/build/bin/macosArm64/aptosConformanceDebugExecutable/aptosConformance.kexe \
  /private/path/aptos.key /absolute/path/to/new-native-evidence

python3 scripts/verify-aptos-evidence.py docs/test-results/2026-09-30
```

Use new evidence directories for new runs. A saved intent without a confirmed receipt is an ambiguous submission: inspect the exact hash, sequence, and ledger before proceeding. These fixtures pin Testnet package and account identities; changing them requires checking the oracle deployment and protocol preconditions. The trading runner requires one coin covering 1.1 test SUI plus its 0.05 test SUI gas cap and returns the deposit after cancellation. The persistent runner caps each transaction at 0.02 test SUI. Aptos calls cap gas at 0.02 test APT; oracle publication has a separate 0.1 test APT cap. The scripts do not modify the default wallet network or Aptos profile.
