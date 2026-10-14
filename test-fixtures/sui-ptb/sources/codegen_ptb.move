/// Small testnet oracle for generated PTB composition. No administrative functions.
module codegen_ptb::codegen_ptb;

public struct Box has key, store { id: UID, value: u64 }
public struct Ticket { value: u64 }
public struct Verified has copy, drop { nonce: u64, value: u64 }

public fun values(value: u64): (u64, u64) { (value, value + 1) }
public fun add(a: u64, b: u64): u64 { a + b }
public fun identity<T: copy + drop>(value: T): T { value }
public fun check(value: u64, expected: u64) { assert!(value == expected, 100) }
public fun emit_verified(nonce: u64, value: u64) { sui::event::emit(Verified { nonce, value }) }

public fun new_box(value: u64, ctx: &mut TxContext): Box { Box { id: object::new(ctx), value } }
public fun boxes(ctx: &mut TxContext): (Box, Box) { (new_box(7, ctx), new_box(11, ctx)) }
public fun increment(box: &mut Box, delta: u64): u64 { box.value = box.value + delta; box.value }
public fun read(box: &Box): u64 { box.value }
public fun consume(box: Box): u64 { let Box { id, value } = box; id.delete(); value }
public fun sum_boxes(mut boxes: vector<Box>): u64 {
    let mut total = 0;
    while (!boxes.is_empty()) { total = total + consume(boxes.pop_back()); };
    boxes.destroy_empty();
    total
}
public fun ticket(value: u64): Ticket { Ticket { value } }
public fun redeem(ticket: Ticket): u64 { let Ticket { value } = ticket; value }
public fun check_nested(values: vector<vector<u64>>, expected: vector<vector<u64>>) {
    assert!(values == expected, 101)
}
