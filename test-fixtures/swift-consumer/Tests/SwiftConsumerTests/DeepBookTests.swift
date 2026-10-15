import CodegenSuiRuntime
import Foundation
import SuiDeepbook
import SuiFramework
import XCTest

private let smokeAmount: UInt64 = 1_000_000
private let suiType = "0x2::sui::SUI"

final class DeepBookTests: XCTestCase {
  /// The generated-Swift version of `deepBookLifecycle("0x1")` in DeepBookSmoke.kt.
  func testLifecycleMatchesTheGeneratedKotlinBytes() throws {
    let tx = SuiTransaction()
    let manager = try BalanceManagerModule.new(tx)
    let deposit = try XCTUnwrap(
      try tx.splitCoins(.gasCoin, amounts: [tx.pure(.u64(smokeAmount), type: "u64")]).first)
    try BalanceManagerModule.deposit(
      tx, typeArguments: [suiType], arg0: .existing(manager), arg1: .existing(deposit))
    let returned = try BalanceManagerModule.withdraw(
      tx, typeArguments: [suiType], arg0: .existing(manager), arg1: .value(smokeAmount))
    tx.transferObjects([returned], to: try tx.pure(.address("0x1"), type: "address"))
    // The return ABI carries the defining type address; DEFAULT_PACKAGE is the upgraded call target.
    guard case .datatype(let address, let module, let name, _) = BalanceManagerModule.Functions.new.returns.first
    else { return XCTFail("new should return a datatype") }
    try TransferModule.publicShareObject(
      tx, typeArguments: ["\(address)::\(module)::\(name)"], arg0: .existing(manager))

    XCTAssertEqual(
      Data(try tx.transactionKindBytes()).base64EncodedString(),
      try reference("deepbook-lifecycle"))
  }

  func testUpgradedPackageKeepsDefiningTypeInFunctionAbi() throws {
    guard case .datatype(let address, _, _, _) = BalanceManagerModule.Functions.new.returns.first
    else { return XCTFail("new should return a datatype") }
    XCTAssertEqual(address, "0xfb28c4cbc6865bd1c897d26aecbe1f8792d1509a20ffec692c800660cbec6982")
    XCTAssertNotEqual(BalanceManagerModule.DEFAULT_PACKAGE, address)
    XCTAssertEqual(address, BalanceManagerModule.Types.BalanceManager.address)
    // This event was added in a later package version; one package-wide original ID is not enough.
    XCTAssertEqual(
      BalanceManagerModule.Types.BalanceManagerEvent.address,
      "0x984757fc7c0e6dd5f15c2c66e881dd6e5aca98b725f3dbd83c445e057ebb790a")
    XCTAssertEqual(
      BalanceManagerModule.Types.BalanceManager.fields.map(\.name),
      ["id", "owner", "balances", "allow_listed"])
    XCTAssertEqual(BalanceManagerModule.Functions.new.parameters.map(\.source), [.txContext])
  }
}
