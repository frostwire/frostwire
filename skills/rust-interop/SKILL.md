---
name: rust-interop
description: Review Rust interoperability with FrostWire when changing bindings, protocol contracts or shared test vectors.
---

# Rust interoperability with FrostWire

Compare the Java relay under common/src/main/java/com/frostwire/search/relay with icebridge-rs/spec/vectors. Pin both revisions and use a shared deterministic fixture. Check exact packet bytes, fragment ordering, retransmission deadlines and shutdown after a final acknowledgment. Keep the Java implementation authoritative for compatibility. Record discrepancies on the Rust side before proposing any protocol change.

## Evidence for a change

Run both implementations against the same minimized fixture. Report versions, commands, expected and observed values and platforms exercised. If only one side can run, mark the other side unverified. Keep native builds and Rust tests in their own checkouts.
