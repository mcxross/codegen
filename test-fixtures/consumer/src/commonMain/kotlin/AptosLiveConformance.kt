import com.acme.generated.aptos.oracle.CodegenHardening20260930Module as Oracle
import conformance.aptos.chain.ChainIdModule
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import xyz.mcxross.codegen.runtime.aptos.EntryCall
import xyz.mcxross.codegen.runtime.aptos.MoveOption
import xyz.mcxross.codegen.runtime.aptos.ViewRequest
import xyz.mcxross.kaptos.Aptos
import xyz.mcxross.kaptos.AptosConfig
import xyz.mcxross.kaptos.account.Ed25519Account
import xyz.mcxross.kaptos.core.crypto.Ed25519PrivateKey
import xyz.mcxross.kaptos.model.*
import xyz.mcxross.kaptos.move.MoveArgument
import xyz.mcxross.kaptos.transaction.authenticator.AccountAuthenticator

/**
 * Identical generated-client, signing and network code is exercised by JVM and native executables.
 */
suspend fun aptosLiveConformance(key: ByteArray, mode: String, save: (String, String) -> Unit) {
  require(mode in setOf("encodings", "multiagent", "sequence", "native"))
  val json = Json { prettyPrint = true }
  fun record(name: String, value: JsonElement) =
    save("$name.json", json.encodeToString(JsonElement.serializer(), value))
  fun <T> AptosResult<T>.ok(): T =
    when (this) {
      is AptosResult.Success -> value
      is AptosResult.Failure -> error(toString())
    }
  Ed25519Account(Ed25519PrivateKey(key)).use { sender ->
    check(sender.accountAddress.toString() == Oracle.ADDRESS)
    Aptos(AptosConfig(network = Network.TESTNET)).use { aptos ->
      suspend fun <T> view(request: ViewRequest<T>): T = request.execute(aptos.views).ok()
      check(view(ChainIdModule._get()) == 2u.toUByte())
      val service = aptos.transactions
      val options =
        TransactionOptions(
          maxGasAmount = 20_000uL,
          gasUnitPrice = 100uL,
          expirationSecondsFromNow = 120uL,
        )
      suspend fun build(call: EntryCall) =
        service.build(sender.accountAddress, call.payload(), options).ok().also {
          check(it.rawTransaction.chainId.chainId == 2u.toUByte())
        }
      suspend fun simulation(
        label: String,
        tx: UnsignedTransaction,
        peers: List<Ed25519Account> = emptyList(),
        expected: String? = null,
      ) {
        val response =
          service.simulate(tx, sender.publicKey, peers.map { it.publicKey }).ok().single()
        record(label, json.encodeToJsonElement(UserTransactionResponse.serializer(), response))
        if (expected == null) check(response.success) { "$label: ${response.vmStatus}" }
        else
          check(!response.success && expected in response.vmStatus) {
            "$label: ${response.vmStatus}"
          }
      }
      fun journal(
        label: String,
        tx: UnsignedTransaction,
        auth: AccountAuthenticator,
        peers: List<AccountAuthenticator>,
      ): String {
        val hash = service.userTransactionHash(tx, auth, peers).ok()
        record(
          "$label-intent",
          buildJsonObject {
            put("hash", hash)
            put("sender", sender.accountAddress.toString())
            put("chainId", 2)
            put("sequence", tx.rawTransaction.sequenceNumber.toString())
            put("maxGas", "20000")
            put("gasUnitPrice", "100")
            put(
              "rawTransactionHex",
              tx.rawTransaction.toBcs().joinToString("") {
                it.toUByte().toString(16).padStart(2, '0')
              },
            )
          },
        )
        return hash
      }
      suspend fun committed(label: String, hash: String): UserTransactionResponse {
        val receipt =
          service.waitForTransaction(hash, WaitForTransactionOptions(timeoutSecs = 30)).ok()
            as UserTransactionResponse
        record(
          "$label-receipt",
          json.encodeToJsonElement(UserTransactionResponse.serializer(), receipt),
        )
        check(
          receipt.success &&
            receipt.hash == hash &&
            receipt.sender == sender.accountAddress.toString()
        )
        check(receipt.gasUsed.toULong() * receipt.gasUnitPrice.toULong() <= 2_000_000uL)
        return receipt
      }
      suspend fun submit(
        label: String,
        tx: UnsignedTransaction,
        peers: List<Ed25519Account> = emptyList(),
      ): UserTransactionResponse {
        simulation("$label-simulation", tx, peers)
        val auth = service.sign(sender, tx).ok()
        val secondary = peers.map { service.sign(it, tx).ok() }
        val hash = journal(label, tx, auth, secondary)
        // The journal precedes the single write. A failure must be reconciled by hash, never
        // automatically retried.
        val pending = service.submit(tx, auth, secondary).ok()
        check(pending.hash == hash)
        return committed(label, hash)
      }
      val initial = view(Oracle.state(sender.accountAddress))
      record(
        "state-before",
        buildJsonObject {
          put("nonce", initial.value0.toString())
          put("value", initial.value1.toString())
          put("peer", initial.value2.toString())
        },
      )
      when (mode) {
        "encodings" -> {
          val thing = view(Oracle.thing(sender.accountAddress))
          val record = view(Oracle.record())
          check(record.count == 7uL && record.choice == MoveOption.Some(MoveOption.None))
          val choice = view(Oracle.choice())
          val calls =
            listOf(
              "signed" to Oracle.checkSigned(-1, -1, -1, -1, "-1", "-1"),
              "unsigned" to
                Oracle.checkUnsigned(
                  UByte.MAX_VALUE,
                  UShort.MAX_VALUE,
                  UInt.MAX_VALUE,
                  ULong.MAX_VALUE,
                  "340282366920938463463374607431768211455",
                  "115792089237316195423570985008687907853269984665640564039457584007913129639935",
                ),
              "options" to
                Oracle.checkOptions(
                  MoveOption.None,
                  MoveOption.Some(MoveOption.None),
                  MoveOption.Some(MoveOption.Some(7uL)),
                ),
              "object" to Oracle.checkObject(thing),
              "containers" to
                Oracle.checkContainers(
                  true,
                  "Ω🙂\u0000",
                  listOf(emptyList(), listOf(0u, 127u, 128u, 255u)),
                  sender.accountAddress,
                ),
              "record" to Oracle.checkRecord(record),
              "enum" to Oracle.checkEnum(choice),
            )
          for ((label, call) in calls) submit(label, build(call))
          val invalidObject =
            Oracle.checkObject(thing.copy(address = AccountAddress.fromString("0x1")))
          simulation(
            "missing-object",
            build(invalidObject),
            expected = "EOBJECT_DOES_NOT_EXIST(0x60002)",
          )
          val invalid =
            Oracle.checkOptions(
              MoveOption.None,
              MoveOption.None,
              MoveOption.Some(MoveOption.Some(7uL)),
            )
          simulation(
            "wrong-nested-option",
            build(invalid),
            expected = "codegen_hardening_20260930: 0x4c",
          )
          check(view(Oracle.state(sender.accountAddress)) == initial)
        }
        "multiagent" ->
          Ed25519Account.generate().use { peer ->
            // Setup only: creates an unfunded secondary account; the funded sender pays all gas.
            val setup =
              EntryCall(
                "0x1::aptos_account::create_account",
                emptyList(),
                listOf(MoveArgument.Address(peer.accountAddress)),
                1,
              )
            submit("create-peer", build(setup))
            val call = Oracle.twoSigners(peer.accountAddress, initial.value0 + 1uL)
            check(call.requiredSigners == 2)
            val tx =
              service
                .buildMultiAgent(
                  sender.accountAddress,
                  listOf(peer.accountAddress),
                  call.payload(),
                  options,
                )
                .ok()
            check(tx.rawTransaction.chainId.chainId == 2u.toUByte())
            val auth = service.sign(sender, tx).ok()
            check(service.userTransactionHash(tx, auth, emptyList()) is AptosResult.Failure)
            val wrong = service.sign(sender, tx).ok()
            val wrongHash = journal("wrong-secondary", tx, auth, listOf(wrong))
            val rejected = service.submit(tx, auth, listOf(wrong))
            check(rejected is AptosResult.Failure && "INVALID_AUTH_KEY" in rejected.toString())
            record(
              "wrong-secondary-rejected",
              buildJsonObject {
                put("hash", wrongHash)
                put("error", rejected.toString())
              },
            )
            submit("two-signers", tx, listOf(peer))
            val after = view(Oracle.state(sender.accountAddress))
            check(
              after.value0 == initial.value0 + 1uL &&
                after.value2 == peer.accountAddress &&
                after.value1 == initial.value1
            )
          }
        "sequence" -> {
          val first = build(Oracle.write(initial.value0 + 1uL, 111uL))
          val second =
            service
              .build(
                sender.accountAddress,
                Oracle.write(initial.value0 + 1uL, 222uL).payload(),
                options.copy(
                  replayProtection =
                    ReplayProtection.SequenceNumber(first.rawTransaction.sequenceNumber)
                ),
              )
              .ok()
          val txs = listOf(first, second)
          val auths = txs.map { service.sign(sender, it).ok() }
          val hashes = txs.indices.map { journal("race-$it", txs[it], auths[it], emptyList()) }
          val results = coroutineScope {
            txs.indices.map { async { service.submit(txs[it], auths[it]) } }.awaitAll()
          }
          results.forEachIndexed { i, r ->
            record("race-$i-submit", buildJsonObject { put("result", r.toString()) })
          }
          val receipts = hashes.mapIndexed { i, hash ->
            if (results[i] is AptosResult.Success)
              service.waitForTransaction(hash, WaitForTransactionOptions(timeoutSecs = 15))
            else results[i]
          }
          val winner =
            receipts
              .mapIndexedNotNull { i, r ->
                (r as? AptosResult.Success<*>)?.value?.let {
                  i to (it as UserTransactionResponse)
                }
              }
              .single()
          check(
            winner.second.success &&
              winner.second.sequenceNumber.toULong() == first.rawTransaction.sequenceNumber
          )
          record(
            "race-winner-receipt",
            json.encodeToJsonElement(UserTransactionResponse.serializer(), winner.second),
          )
          val after = view(Oracle.state(sender.accountAddress))
          check(
            after.value0 == initial.value0 + 1uL &&
              after.value1 == if (winner.first == 0) 111uL else 222uL
          )
          val loser = 1 - winner.first
          val stale = service.submit(txs[loser], auths[loser])
          check(stale is AptosResult.Failure && "SEQUENCE_NUMBER_TOO_OLD" in stale.toString())
          record("stale-sequence-rejected", buildJsonObject { put("result", stale.toString()) })
          val recovered =
            submit("sequence-recovery", build(Oracle.write(after.value0 + 1uL, 333uL)))
          check(recovered.sequenceNumber.toULong() == first.rawTransaction.sequenceNumber + 1uL)
          check(view(Oracle.state(sender.accountAddress)).value1 == 333uL)
        }
        "native" -> {
          submit("native-write", build(Oracle.write(initial.value0 + 1uL, 444uL)))
          val after = view(Oracle.state(sender.accountAddress))
          check(after.value0 == initial.value0 + 1uL && after.value1 == 444uL)
        }
      }
      record(
        "report",
        buildJsonObject {
          put("status", "PASS")
          put("chain", "aptos-testnet")
          put("mode", mode)
        },
      )
    }
  }
}
