package com.pyjavabridge.client.sandbox.host;

import com.caoccao.javet.enums.V8ValueInternalType;
import com.caoccao.javet.interop.V8Host;
import com.caoccao.javet.interop.V8Runtime;
import com.caoccao.javet.interop.callback.IJavetDirectCallable;
import com.caoccao.javet.interop.callback.JavetCallbackContext;
import com.caoccao.javet.interop.callback.JavetCallbackType;
import com.caoccao.javet.values.V8Value;
import com.caoccao.javet.values.reference.V8ValueFunction;
import com.caoccao.javet.values.reference.V8ValueObject;
import com.pyjavabridge.client.sandbox.SandboxJson;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class SandboxHost {
    private static V8Runtime runtime;
    private static Stdio stdio;
    private static V8ValueFunction dispatchFn;
    private static V8ValueFunction tickFn;
    private static V8ValueFunction runJsFn;
    private static V8ValueFunction runWasmFn;
    private static final ConcurrentLinkedQueue<Map<String, Object>> inbox = new ConcurrentLinkedQueue<>();

    public static void main(String[] args) throws Exception {
        System.setErr(System.out);
        stdio = new Stdio();

        try {
            runtime = V8Host.getV8Instance().createV8Runtime();
            loadSES();
            setupHostBridge();
            loadWrapper();
            // Start consuming run/event messages only after the bundle exists.
            // SandboxProcess writes its init frame immediately after spawn;
            // reading it earlier would drop the first run because runJsFn is null.
            stdio.startReader(inbox::add);
            stdio.write(Map.of("type", "ready", "status", "ok"));
            mainLoop();
        } catch (Throwable t) {
            stdio.sendError(t.toString());
            System.exit(1);
        }
    }

    private static void mainLoop() {
        while (true) {
            try {
                Thread.sleep(10);
                Map<String, Object> message;
                while ((message = inbox.poll()) != null) {
                    onMessage(message);
                }
                if (tickFn != null) {
                    try {
                        tickFn.call(null, Double.valueOf(System.currentTimeMillis()));
                    } catch (Throwable ignored) {
                    }
                }
                stdio.write(Map.of("type", "heartbeat"));
            } catch (InterruptedException e) {
                break;
            } catch (Throwable ignored) {
            }
        }
    }

    private static void loadSES() throws Exception {
        String ses = readResource("/pjb_sandbox/ses.umd.min.js");
        runtime.getExecutor(ses).executeVoid();
        runtime.getExecutor("try { lockdown({ errorTaming: 'unsafe' }); } catch(e) { try { lockdown(); } catch(e2) {} }").executeVoid();
    }

    private static void setupHostBridge() throws Exception {
        JavetCallbackContext ctx = new JavetCallbackContext("__pjbHostSend",
                JavetCallbackType.DirectCallNoThisAndResult,
                (IJavetDirectCallable.NoThisAndResult<com.caoccao.javet.exceptions.JavetException>) v8Values -> {
                    try {
                        String json = v8Values[0].asString();
                        String result = stdio.send((Map<String, Object>) SandboxJson.parse(json));
                        return runtime.createV8ValueString(result);
                    } catch (Exception e) {
                        try {
                            return runtime.createV8ValueString("{\"ok\":false,\"code\":\"HOST_ERROR\",\"message\":\"" + escape(e.getMessage()) + "\"}");
                        } catch (Exception ex) {
                            return runtime.createV8ValueString("{\"ok\":false,\"code\":\"HOST_ERROR\",\"message\":\"host error\"}");
                        }
                    }
                });
        V8ValueFunction fn = runtime.createV8ValueFunction(ctx);
        runtime.getGlobalObject().set("__pjbHostSend", fn);
        fn.close();
    }

    private static void loadWrapper() throws Exception {
        String wrapper = readResource("/pjb_sandbox/sandbox.js");
        String loader = "(() => {" +
                "const c = new Compartment({" +
                "console: console," +
                "WebAssembly: WebAssembly," +
                "Date: Date," +
                "Math: Math," +
                "JSON: JSON," +
                "Array: Array," +
                "Object: Object," +
                "Function: Function," +
                "String: String," +
                "Number: Number," +
                "Boolean: Boolean," +
                "RegExp: RegExp," +
                "Error: Error," +
                "TypeError: TypeError," +
                "RangeError: RangeError," +
                "ReferenceError: ReferenceError," +
                "SyntaxError: SyntaxError," +
                "Map: Map," +
                "Set: Set," +
                "WeakMap: WeakMap," +
                "WeakSet: WeakSet," +
                "Promise: Promise," +
                "ArrayBuffer: ArrayBuffer," +
                "Uint8Array: Uint8Array," +
                "Int8Array: Int8Array," +
                "Uint16Array: Uint16Array," +
                "Int16Array: Int16Array," +
                "Uint32Array: Uint32Array," +
                "Int32Array: Int32Array," +
                "Float32Array: Float32Array," +
                "Float64Array: Float64Array," +
                "BigInt64Array: BigInt64Array," +
                "BigUint64Array: BigUint64Array," +
                "DataView: DataView," +
                "eval: undefined," +
                "parseInt: parseInt," +
                "parseFloat: parseFloat," +
                "isNaN: isNaN," +
                "isFinite: isFinite," +
                "decodeURI: decodeURI," +
                "decodeURIComponent: decodeURIComponent," +
                "encodeURI: encodeURI," +
                "encodeURIComponent: encodeURIComponent," +
                "__pjbHostSend: harden(globalThis.__pjbHostSend)" +
                "}, {}, {name: 'pjb-script'});" +
                "const bundle = c.evaluate(\"(() => { " + wrapper.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\\n; return (globalThis.__pjbBundle || (typeof PJB !== 'undefined' ? PJB : globalThis.pjbBundle)); })()\");" +
                "if (!bundle) throw new Error('bundle not found');" +
                "if (bundle.setCompartment) bundle.setCompartment(c);" +
                "globalThis.__pjbBundleObj = bundle;" +
                "return bundle;" +
                "})()";
        // Keep the bundle alive for the lifetime of the sandbox host. Closing
        // this V8ValueObject after extracting its functions deadlocks Javet.
        V8ValueObject bundle = runtime.getExecutor(loader).execute();
        {
            // Keep these V8 function wrappers alive for the process lifetime;
            // closing them invalidates the functions used by the host loop.
            V8Value runJsVal = bundle.get("runJs");
            if (runJsVal != null) runJsFn = (V8ValueFunction) runJsVal;
            V8Value runWasmVal = bundle.get("runWasm");
            if (runWasmVal != null) runWasmFn = (V8ValueFunction) runWasmVal;
            V8Value dispatchVal = bundle.get("dispatch");
            if (dispatchVal != null) dispatchFn = (V8ValueFunction) dispatchVal;
            V8Value tickVal = bundle.get("tick");
            if (tickVal != null) tickFn = (V8ValueFunction) tickVal;
        }
    }

    private static void onMessage(Map<String, Object> map) {
        String type = String.valueOf(map.get("type"));
        try {
            if ("run".equals(type)) {
                String kind = String.valueOf(map.get("kind"));
                if ("wasm".equals(kind)) {
                    String b64 = map.get("wasm") == null ? String.valueOf(map.get("source")) : String.valueOf(map.get("wasm"));
                    if (runWasmFn != null) {
                        runWasmFn.call(null, b64);
                    }
                } else {
                    String source = String.valueOf(map.get("source"));
                    if (runJsFn != null) {
                        runJsFn.call(null, source);
                    } else {
                        stdio.sendError("runJs unavailable: sandbox bundle did not expose runJs");
                    }
                }
            } else if ("event".equals(type)) {
                if (dispatchFn != null) {
                    dispatchFn.call(null, SandboxJson.stringify(map));
                }
            } else if ("stop".equals(type)) {
                System.exit(0);
            }
        } catch (Throwable t) {
            stdio.sendError(t.toString());
        }
    }

    private static String readResource(String path) throws Exception {
        try (InputStream is = SandboxHost.class.getResourceAsStream(path)) {
            if (is == null) {
                throw new IllegalStateException("Missing resource: " + path);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
