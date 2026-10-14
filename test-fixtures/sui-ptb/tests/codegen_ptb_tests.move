#[test_only]
module codegen_ptb::codegen_ptb_tests;
use codegen_ptb::codegen_ptb as oracle;

#[test]
fun values_and_hot_potato() {
    let (a, b) = oracle::values(20);
    oracle::check(oracle::identity(oracle::add(a, b)), 41);
    oracle::check(oracle::redeem(oracle::ticket(59)), 59);
    oracle::check_nested(vector[vector[], vector[0, 18446744073709551615]],
        vector[vector[], vector[0, 18446744073709551615]]);
}

#[test]
fun mutable_borrow_then_move() {
    let ctx = &mut sui::tx_context::dummy();
    let (mut a, b) = oracle::boxes(ctx);
    oracle::check(oracle::increment(&mut a, 41), 48);
    oracle::check(oracle::read(&a), 48);
    oracle::check(oracle::sum_boxes(vector[a, b]), 59);
}

#[test, expected_failure(abort_code = 100, location = codegen_ptb::codegen_ptb)]
fun assertion_fails() { oracle::check(1, 2); }
