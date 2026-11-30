// WASM test module (base64-encoded)
// Minimal WASM module that exports a function returning 42.
// Module text:
// (module
//   (func (export "answer") (result i32)
//     (i32.const 42)))
//
// Base64: AGFzbQEAAAABBwFgAmYC
export const WASM_BASE64 = "AGFzbQEAAAABBwFgAmYC";
export const WASM_EXPORT_NAME = "answer";
export const EXPECTED_RESULT = 42;
