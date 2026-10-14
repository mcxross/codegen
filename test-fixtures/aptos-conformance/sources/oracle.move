module codegen_oracle::codegen_hardening_20260930 {
    use std::signer;
    use std::string::{Self, String};
    use std::option::{Self, Option};
    use aptos_framework::object::{Self, Object};
    use aptos_framework::event;

    struct Thing has key { value: u64 }
    struct State has key { nonce: u64, value: u64, peer: address, thing: Object<Thing> }
    public struct Record has copy, drop, store { count: u64, choice: Option<Option<u64>> }
    public enum Choice has copy, drop, store { Empty, Number { value: i64 } }
    #[event]
    struct Updated has drop, store { nonce: u64, value: u64, peer: address }

    fun init_module(owner: &signer) {
        let constructor = object::create_named_object(owner, b"codegen_hardening_20260930");
        let object_signer = object::generate_signer(&constructor);
        move_to(&object_signer, Thing { value: 7 });
        move_to(owner, State { nonce: 0, value: 0, peer: @0x0, thing: object::object_from_constructor_ref<Thing>(&constructor) });
    }

    public entry fun write(owner: &signer, nonce: u64, value: u64) acquires State {
        let state = borrow_global_mut<State>(signer::address_of(owner));
        assert!(nonce > state.nonce, 70);
        state.nonce = nonce;
        state.value = value;
        event::emit(Updated { nonce, value, peer: state.peer });
    }

    public entry fun two_signers(owner: &signer, peer: &signer, expected_peer: address, nonce: u64) acquires State {
        assert!(signer::address_of(peer) == expected_peer, 71);
        assert!(signer::address_of(owner) != expected_peer, 72);
        let state = borrow_global_mut<State>(signer::address_of(owner));
        assert!(nonce > state.nonce, 70);
        state.nonce = nonce;
        state.peer = expected_peer;
        event::emit(Updated { nonce, value: state.value, peer: expected_peer });
    }

    public entry fun check_signed(a: i8, b: i16, c: i32, d: i64, e: i128, f: i256) {
        assert!(a == -1i8 && b == -1i16 && c == -1i32 && d == -1i64 && e == -1i128 && f == -1i256, 73);
    }

    public entry fun check_unsigned(a: u8, b: u16, c: u32, d: u64, e: u128, f: u256) {
        assert!(a == 255 && b == 65535 && c == 4294967295 && d == 18446744073709551615, 74);
        assert!(e == 340282366920938463463374607431768211455, 74);
        assert!(f == 115792089237316195423570985008687907853269984665640564039457584007913129639935, 74);
    }

    public entry fun check_options(none: Option<Option<u64>>, some_none: Option<Option<u64>>, some_some: Option<Option<u64>>) {
        assert!(none.is_none(), 75);
        assert!(some_none.is_some() && some_none.borrow().is_none(), 76);
        assert!(some_some.is_some() && some_some.borrow().is_some() && *some_some.borrow().borrow() == 7, 77);
    }

    public entry fun check_object(thing: Object<Thing>) acquires Thing {
        assert!(borrow_global<Thing>(object::object_address(&thing)).value == 7, 78);
    }

    public entry fun check_containers(flag: bool, text: String, bytes: vector<vector<u8>>, who: address) {
        assert!(flag && text == string::utf8(x"cea9f09f998200") && bytes == vector[vector[], vector[0, 127, 128, 255]], 79);
        assert!(who == @codegen_oracle, 79);
    }
    public entry fun check_record(record: Record) {
        assert!(record.count == 7 && record.choice.is_some() && record.choice.borrow().is_none(), 80);
    }

    public entry fun check_enum(value: Choice) {
        match (value) { Choice::Number { value } => assert!(value == -1i64, 81), Choice::Empty => abort 81 }
    }
    #[view]
    public fun choice(): Choice { Choice::Number { value: -1i64 } }

    #[view]
    public fun state(owner: address): (u64, u64, address) acquires State {
        let s = borrow_global<State>(owner);
        (s.nonce, s.value, s.peer)
    }
    #[view]
    public fun thing(owner: address): Object<Thing> acquires State { borrow_global<State>(owner).thing }
    #[view]
    public fun record(): Record { Record { count: 7, choice: option::some(option::none()) } }
}
