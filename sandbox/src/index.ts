declare const __pjbHostSend: (json: string) => string;
declare const WebAssembly: any;
declare const console: any;

type CallResult = { ok: boolean, value?: any, code?: string, message?: string };

const hostSend: (json: string) => string = (globalThis as any).__pjbHostSend;
try { delete (globalThis as any).__pjbHostSend; } catch (e) {}

let nextId = 1;
function rawCall(op: string, args: any): any {
    const id = nextId++;
    const req = JSON.stringify({ type: "call", id, op, args: args || {} });
    const respStr = hostSend(req);
    let resp: CallResult;
    try { resp = JSON.parse(respStr); } catch (e) { throw { code: "HOST_ERROR", message: "bad response" }; }
    if (resp.ok) return resp.value;
    const err: any = new Error(resp.message || "call failed");
    err.code = resp.code || "CALL_FAILED";
    err.value = resp.value;
    throw err;
}

function makeApi() {
    const pjb: any = {};
    const timers = new Map<number, any>();
    const handlers = new Map<string, any[]>();
    let timerId = 1;
    let start = Date.now();

    const now = () => Date.now();

    const call = (op: string, args: any) => rawCall(op, args);

    pjb.capabilities = (list: string[]) => { try { hostSend(JSON.stringify({ type: "declare", id: nextId++, capabilities: list || [] })); } catch (e) {} };
    pjb.declare = pjb.capabilities;
    pjb.call = call;
    pjb.send = call;
    pjb.log = (msg: any) => { try { hostSend(JSON.stringify({ type: "log", id: nextId++, message: String(msg) })); } catch (e) {} };
    pjb.request = (key: any) => call("server.request", typeof key === "string" ? { key } : key);
    pjb.now = now;
    pjb.setTimeout = (fn: any, ms: number, ...args: any[]) => { const id = timerId++; const due = now() + (ms || 0); timers.set(id, { fn, args, due, repeat: false }); return id; };
    pjb.clearTimeout = (id: number) => timers.delete(id);
    pjb.setInterval = (fn: any, ms: number, ...args: any[]) => { const id = timerId++; const due = now() + (ms || 0); timers.set(id, { fn, args, due, repeat: true, interval: ms || 0 }); return id; };
    pjb.clearInterval = (id: number) => timers.delete(id);
    pjb.on = (event: string, fn: any) => { if (!handlers.has(event)) handlers.set(event, []); handlers.get(event)!.push(fn); return fn; };
    pjb.off = (event: string, fn: any) => { const arr = handlers.get(event); if (!arr) return; const idx = arr.indexOf(fn); if (idx >= 0) arr.splice(idx, 1); };
    pjb.emit = (event: string, ...args: any[]) => { const arr = handlers.get(event) || []; for (const h of arr) { try { h.apply(null, args); } catch (e) { try { pjb.log("event error: " + e); } catch (e2) {} } } };
    pjb.events = pjb;
    pjb.timers = { setTimeout: pjb.setTimeout, clearTimeout: pjb.clearTimeout, setInterval: pjb.setInterval, clearInterval: pjb.clearInterval };

    // Network
    pjb.network = { send: (channel: string, payload: any) => call("network.custom.send", { channel, payload }), custom: { send: (channel: string, payload: any) => call("network.custom.send", { channel, payload }) } };

    // Chat/commands
    pjb.chat = { send: (msg: string) => call("chat.send", { message: msg }), sendClient: (msg: string) => call("chat.send.client", { message: msg }) };
    pjb.command = (cmd: string) => call("chat.send.client", { message: typeof cmd === "string" ? cmd : (cmd && cmd.message) ? cmd.message : "" });
    pjb.send = pjb.chat.send;
    pjb.commands = { register: (name: string, fn: any) => { pjb.on("command", (payload: any) => { if (payload && (payload.command === name || payload.channel === name)) { try { fn(payload); } catch(e) { try { pjb.log(e); } catch(e2){} } } }); }, unregister: () => {} };
    pjb.register_command = pjb.commands.register;
    pjb.unregister_command = pjb.commands.unregister;

    // Keybinds
    pjb.keybinds = { register: (bind: string, key: string, fn: any) => { pjb.on("keybind", (payload: any) => { if (payload && (payload.bind === bind || payload.channel === bind)) { try { fn(payload); } catch(e){} } }); call("keybinds.register", { bind, key }); call("events.keybind", { bind }); }, unregister: (bind: string) => call("keybinds.unregister", { bind }) };
    pjb.keybind_register = (bind: string, key: string, fn: any) => pjb.keybinds.register(bind, key, fn);
    pjb.keybind_unregister = pjb.keybinds.unregister;

    // Audio
    pjb.audio = { play: (opts: any) => call("audio.play", opts), stop: (id: any) => call("audio.stop", { id }) };
    pjb.microphone = { start: (opts: any) => call("microphone.start", opts), stop: (id: any) => call("microphone.stop", { stream_id: id }), setMute: (v: any) => call("microphone.set_mute", { muted: v }), getState: () => call("microphone.get_state", {}), level: { subscribe: (h: any) => { pjb.on("microphone.level", h); call("microphone.level.subscribe", {}); }, unsubscribe: (h: any) => { pjb.off("microphone.level", h); call("microphone.level.unsubscribe", {}); } }, vad: { set: (opts: any) => call("microphone.vad.set", opts) } };
    pjb.audioStream = { start: (opts: any) => call("audio.stream.start", opts), stop: (id: any) => call("audio.stream.stop", { stream_id: id }), setVolume: (id: any, v: any) => call("audio.stream.set_volume", { stream_id: id, volume: v }), pause: (id: any) => call("audio.stream.pause", { stream_id: id }), resume: (id: any) => call("audio.stream.resume", { stream_id: id }) };

    // Draw 2D
    pjb.draw_2d = pjb.draw2d = {
        line: (o: any) => call("draw.2d.line", o), rect: (o: any) => call("draw.2d.rect", o), circle: (o: any) => call("draw.2d.circle", o),
        text: (o: any) => { const r = call("draw.2d.text", o); return makeHandle(r, "draw.2d"); }, update: (h: any, o: any) => call("draw.2d.update", Object.assign({ handle: h && h.handle ? h.handle : h }, o)),
        remove: (h: any) => call("draw.2d.remove", { handle: h && h.handle ? h.handle : h }),
        image: { show: (o: any) => { const r = call("draw.2d.image.show", o); return makeHandle(r, "draw.2d.image"); }, update: (h: any, o: any) => call("draw.2d.image.update", Object.assign({ handle: h && h.handle ? h.handle : h }, o)), remove: (h: any) => call("draw.2d.image.remove", { handle: h && h.handle ? h.handle : h }) }
    };
    pjb.draw2D = pjb.draw_2d;
    function makeHandle(r: any, base: string) {
        if (!r) return null;
        const h: any = { handle: r.handle, width: r.width, height: r.height, raw: r };
        h.update = (o: any) => { const nr = call(base + ".update", Object.assign({ handle: h.handle }, o || {})); if (nr && nr.width) h.width = nr.width; if (nr && nr.height) h.height = nr.height; return h; };
        h.remove = () => call(base + ".remove", { handle: h.handle });
        return h;
    }

    // Draw 3D
    pjb.draw_3d = pjb.draw3d = { line: (o: any) => call("draw.3d.line", o), rect: (o: any) => call("draw.3d.rect", o), ball: (o: any) => call("draw.3d.ball", o), text: (o: any) => call("draw.3d.text", o), image: (o: any) => call("draw.3d.image", o) };

    // Raycast/entities/particles/metrics
    pjb.raycast = pjb.rayCast = pjb.raycast_cast = (o: any) => call("raycast.cast", o);
    pjb.entities = { list: (o: any) => call("entities.list", o || {}), query: (o: any) => call("entities.query", o || {}) };
    pjb.entities_list = pjb.entities.list;
    pjb.entities_query = pjb.entities.query;
    pjb.particles = { spawn: (o: any) => call("particles.spawn", o) };
    pjb.spawn_particle = pjb.particles.spawn;
    pjb.metrics = { get: () => call("metrics.get", {}) };

    // UI/texture/animate/voice/prefs
    pjb.ui = { create: (o: any) => call("ui.create", o), open: (h: any) => call("ui.open", { handle: h && h.handle ? h.handle : h }), close: (h: any) => call("ui.close", { handle: h && h.handle ? h.handle : h }), destroy: (h: any) => call("ui.destroy", { handle: h && h.handle ? h.handle : h }), prompt: { confirm: (o: any) => call("ui.prompt.confirm", o) } };
    pjb.texture = { upload: (o: any) => call("texture.upload", o), destroy: (h: any) => call("texture.destroy", { handle: h }), atlas: { create: (o: any) => call("texture.atlas.create", o) } };
    pjb.animate = { start: (o: any) => call("animate.start", o), stop: (h: any) => call("animate.stop", { id: h }) };
    pjb.voice = { subscribe: (h: any) => { pjb.on("voice", h); call("voice.subscribe", {}); }, unsubscribe: (h: any) => { pjb.off("voice", h); call("voice.unsubscribe", {}); } };
    pjb.client = { pref: { set: (k: string, v: any) => call("client.pref.set", { key: k, value: v }), get: (k: string) => call("client.pref.get", { key: k }) } };
    pjb.preferences = pjb.client.pref;

    // Player/client
    pjb.Player = function() { return makePlayer(); };
    pjb.client = pjb.client || {};
    const clientPlayerProxy = makePlayerProxy();
    // Copy accessor descriptors without reading them. Object.assign would invoke
    // every player getter (and their permission checks) during API startup.
    for (const key of Object.getOwnPropertyNames(clientPlayerProxy)) {
        Object.defineProperty(pjb.client, key, Object.getOwnPropertyDescriptor(clientPlayerProxy, key)!);
    }
    pjb.resources = { fetch: (name: string) => call("resources.fetch", { name }) };
    pjb.client.send = pjb.chat.send;
    pjb.client.sendClient = pjb.chat.sendClient;
    pjb.client.command = pjb.command;
    function makePlayer() { return makePlayerProxy(); }
    function makePlayerProxy() {
        const p: any = {};
        const getF = (f: string) => { try { return call("player.get", { field: f }); } catch (e) { try { return call("player.call", { method: "get" + f.charAt(0).toUpperCase() + f.slice(1) }); } catch (e2) { return call("player.call", { method: f }); } } };
        const setF = (f: string, v: any) => call("player.set", { field: f, value: v });
        const props = ["pos","velocity","name","health","uuid","yaw","pitch"];
        for (const pr of props) { Object.defineProperty(p, pr, { get() { return getF(pr); }, set(v) { return setF(pr, v); }, enumerable: true }); }
        p.getPos = () => getF("pos");
        p.getVelocity = () => getF("velocity");
        p.getName = () => getF("name");
        p.getHealth = () => getF("health");
        p.getUuid = () => getF("uuid");
        p.getYaw = () => getF("yaw");
        p.getPitch = () => getF("pitch");
        p.setPos = (v: any) => setF("pos", v);
        p.setVelocity = (v: any) => setF("velocity", v);
        p.setYaw = (v: any) => setF("yaw", v);
        p.setPitch = (v: any) => setF("pitch", v);
        return p;
    }

    // Inventory
    pjb.inventory = function() { const inv: any = { list: () => call("inventory.list", {}), get: (i: any) => call("inventory.get", typeof i === "object" ? i : { slot: i }), set: (i: any, v: any) => typeof i === "object" ? call("inventory.set", i) : call("inventory.set", { slot: i, item: v }), clear: (i: any) => i === undefined ? call("inventory.clear", {}) : call("inventory.clear", { slot: i }) }; inv.items = inv.list; return inv; };
    pjb.Inventory = pjb.inventory;

    // Storage
    pjb.storage = { set: (k: string, v: any) => call("storage.set", { key: k, value: v }), get: (k: string) => call("storage.get", { key: k }), delete: (k: string) => call("storage.delete", { key: k }), list: () => call("storage.list", {}) };
    pjb.logger = (name: string) => ({ info: (m: any) => call("logger.info", { name, message: String(m) }), warn: (m: any) => call("logger.warn", { name, message: String(m) }), error: (m: any) => call("logger.error", { name, message: String(m) }) });
    pjb.log = pjb.pjb_log = (...args: any[]) => call("logger.info", { name: "print", message: args.map(String).join(" ") });

    // Menu
    pjb.menu = (title: string, w: number, h: number, modal: boolean) => {
        const m: any = { handle: call("menu.create", { title, width: w, height: h, modal }).handle, components: [] };
        const add = (type: string, props: any, fn: any) => { const r = call("menu.add", { menu: m.handle, type, props }); const comp = r && r.handle ? r.handle : r; if (fn && typeof fn === "function") { pjb.on("menu_click", (payload: any) => { if (payload && (payload.component === comp || payload.channel === comp || payload.handle === comp)) { try { fn(payload); } catch(e){} } }); } m.components.push(comp); return comp; };
        m.add_button = (text: any, x: any, y: any, w2: any, h2: any, fn: any) => add("button", { text, x, y, w: w2, h: h2 }, fn);
        m.add_label = (text: any, x: any, y: any) => add("label", { text, x, y });
        m.add_checkbox = (text: any, x: any, y: any, checked: any, fn: any) => add("checkbox", { text, x, y, checked }, fn);
        m.add_slider = (x: any, y: any, w2: any, min: any, max: any, value: any, fn: any) => add("slider", { x, y, w: w2, min, max, value }, fn);
        m.add_textbox = (x: any, y: any, w2: any, text: any, fn: any) => add("textbox", { x, y, w: w2, text }, fn);
        m.add_progress = (x: any, y: any, w2: any, value: any) => add("progress", { x, y, w: w2, value });
        m.add_dropdown = (x: any, y: any, w2: any, options: any, value: any, fn: any) => add("dropdown", { x, y, w: w2, options, value }, fn);
        m.add_listbox = (x: any, y: any, w2: any, h2: any, items: any, fn: any) => add("listbox", { x, y, w: w2, h: h2, items }, fn);
        m.add_image = (x: any, y: any, w2: any, h2: any, tex: any) => add("image", { x, y, w: w2, h: h2, texture: tex });
        m.add_icon_button = (x: any, y: any, w2: any, h2: any, icon: any, fn: any) => add("icon_button", { x, y, w: w2, h: h2, icon }, fn);
        m.add_toggle = (text: any, x: any, y: any, checked: any, fn: any) => add("toggle", { text, x, y, checked }, fn);
        m.add_spinner = (x: any, y: any, value: any, fn: any) => add("spinner", { x, y, value }, fn);
        m.add_colorpicker = (x: any, y: any, color: any, fn: any) => add("colorpicker", { x, y, color }, fn);
        m.add_canvas = (x: any, y: any, w2: any, h2: any) => add("canvas", { x, y, w: w2, h: h2 });
        m.add_tabs = (x: any, y: any, w2: any, tabs: any) => add("tabs", { x, y, w: w2, tabs });
        m.add_panel = (x: any, y: any, w2: any, h2: any) => add("panel", { x, y, w: w2, h: h2 });
        m.add_tooltip = (comp: any, text: string) => call("menu.addTooltip", { menu: m.handle, component: comp, text });
        m.open = () => call("menu.open", { handle: m.handle });
        m.close = () => call("menu.close", { handle: m.handle });
        m.destroy = () => call("ui.destroy", { handle: m.handle });
        return m;
    };

    // Script control
    pjb.script = { control: { start: (n: string) => call("script.control.start", { name: n }), stop: (n: string) => call("script.control.stop", { name: n }), reload: (n: string) => call("script.control.reload", { name: n }) } };

    // HUD compatibility
    pjb.hud = { text: (o: any) => pjb.draw_2d.text(o), update: (h: any, o: any) => pjb.draw_2d.update(h, o), remove: (h: any) => pjb.draw_2d.remove(h) };

    // dispatch/tick
    pjb._dispatch = (msg: any) => {
        try {
            if (msg.event) {
                const ev = msg.event;
                const payload = msg.payload || {};
                payload.event = ev;
                if (msg.channel) { payload.channel = msg.channel; (payload as any)._channel = msg.channel; }
                pjb.emit(ev, payload);
                pjb.emit("event", ev, payload);
            }
        } catch (e) { try { pjb.log("dispatch error: " + e); } catch(e2){} }
    };
    pjb._tick = (t: number) => {
        try {
            const nowT = t || now();
            for (const [id, tm] of Array.from(timers.entries())) {
                if (tm.due <= nowT) {
                    if (tm.repeat) { tm.due = nowT + (tm.interval || 0); } else { timers.delete(id); }
                    try { tm.fn.apply(null, tm.args || []); } catch (e) { try { pjb.log("timer error: " + e); } catch(e2){} }
                }
            }
            pjb.emit("tick", { time: nowT });
        } catch (e) {}
    };

    return pjb;
}

function wrapUserCode(source: string) {
    return "(async () => {\n" +
        "try {\n" +
        source + "\n" +
        "} catch(e) { try { globalThis.__pjb_wrapper_error && globalThis.__pjb_wrapper_error(e); } catch(e2){} }\n" +
        "})()";
}

let activeCompartment: any = null;

export function setCompartment(compartment: any) {
    activeCompartment = compartment;
}

function runJs(source: string) {
    try {
        const c: any = activeCompartment || (globalThis as any).__pjbCompartment;
        if (!c) {
            try { hostSend(JSON.stringify({ type: "error", id: nextId++, message: "sandbox compartment unavailable" })); } catch (e) {}
            return;
        }
        c.globalThis.pjb = pjbApi;
        (globalThis as any).pjb = pjbApi;
        (globalThis as any).console = { log: (...a: any[]) => pjbApi.log(a.join(" ")), info: (...a: any[]) => pjbApi.log(a.join(" ")), warn: (...a: any[]) => pjbApi.log(a.join(" ")), error: (...a: any[]) => pjbApi.log(a.join(" ")) };
        (globalThis as any).__pjb_wrapper_error = (e: any) => { try { pjbApi.log("script error: " + (e && e.stack ? e.stack : e)); hostSend(JSON.stringify({ type: "error", id: nextId++, message: String(e && e.message ? e.message : e) })); } catch(e2){} };
        const wrapped = wrapUserCode(String(source || ""));
        try { c.evaluate(wrapped); } catch (e) { try { pjbApi.log("script error: " + e); hostSend(JSON.stringify({ type: "error", id: nextId++, message: String(e) })); } catch(e2){} }
        try { hostSend(JSON.stringify({ type: "ready", id: nextId++, status: "ok" })); } catch (e) {}
    } catch (e) { try { hostSend(JSON.stringify({ type: "error", id: nextId++, message: String(e) })); } catch(e2){} }
}

function runWasm(b64: string) {
    try {
        const bytes = Uint8Array.from(atob(b64), c => c.charCodeAt(0));
        const memory = new WebAssembly.Memory({ initial: 256, maximum: 2048 });
        let wasmMemory = memory;
        const resultStore = new Map<number, Uint8Array>();
        let resultId = 1;
        const imports: any = {
            env: { memory },
            pjb: {
                call: (opPtr: number, opLen: number, argsPtr: number, argsLen: number) => {
                    try {
                        const dec = new TextDecoder();
                        const op = dec.decode(new Uint8Array(wasmMemory.buffer, opPtr, opLen));
                        const argsStr = dec.decode(new Uint8Array(wasmMemory.buffer, argsPtr, argsLen));
                        let args: any = {};
                        try { args = JSON.parse(argsStr); } catch(e) { args = {}; }
                        const r = rawCall(op, args);
                        const enc = new TextEncoder();
                        const s = JSON.stringify(r === undefined ? null : r);
                        const b = enc.encode(s);
                        const id = resultId++;
                        resultStore.set(id, b);
                        return id;
                    } catch (e) { return 0; }
                },
                result_len: (id: number) => { const b = resultStore.get(id); return b ? b.length : 0; },
                result_copy: (id: number, dst: number, cap: number) => { const b = resultStore.get(id); if (!b) return 0; const len = Math.min(cap, b.length); const view = new Uint8Array(wasmMemory.buffer, dst, len); view.set(b.subarray(0, len)); return len; },
                result_free: (id: number) => { resultStore.delete(id); },
                log: (level: number, ptr: number, len: number) => { try { const dec = new TextDecoder(); pjbApi.log(dec.decode(new Uint8Array(wasmMemory.buffer, ptr, len))); } catch(e){} },
                now: () => Date.now(), random: () => Math.random()
            }
        };
        const mod = new WebAssembly.Module(bytes);
        const inst = new WebAssembly.Instance(mod, imports);
        wasmMemory = (inst.exports.memory as any) || memory;
        const exp: any = inst.exports;
        if (typeof exp.pjb_main === "function") exp.pjb_main();
        else if (typeof exp.main === "function") exp.main();
        else if (typeof exp.run === "function") exp.run();
        else if (typeof exp._start === "function") exp._start();
        try { hostSend(JSON.stringify({ type: "ready", id: nextId++, status: "ok" })); } catch (e) {}
    } catch (e) { try { hostSend(JSON.stringify({ type: "error", id: nextId++, message: String(e) })); } catch(e2){} }
}

function dispatch(msgStr: string) {
    try {
        const msg = JSON.parse(msgStr);
        if (pjbApi._dispatch) pjbApi._dispatch(msg);
    } catch (e) {}
}

function tick(t: number) {
    try {
        if (pjbApi._tick) pjbApi._tick(t);
    } catch (e) {}
}

const pjbApi = makeApi();
try { (globalThis as any).__pjbCompartment = new Compartment({ console: console, WebAssembly: WebAssembly, Date: Date, Math: Math, JSON: JSON, Array: Array, Object: Object, Function: Function, String: String, Number: Number, Boolean: Boolean, RegExp: RegExp, Error: Error, TypeError: TypeError, RangeError: RangeError, ReferenceError: ReferenceError, SyntaxError: SyntaxError, Map: Map, Set: Set, WeakMap: WeakMap, WeakSet: WeakSet, Promise: Promise, ArrayBuffer: ArrayBuffer, Uint8Array: Uint8Array, Int8Array: Int8Array, Uint16Array: Uint16Array, Int16Array: Int16Array, Uint32Array: Uint32Array, Int32Array: Int32Array, Float32Array: Float32Array, Float64Array: Float64Array, BigInt64Array: BigInt64Array, BigUint64Array: BigUint64Array, DataView: DataView, parseInt: parseInt, parseFloat: parseFloat, isNaN: isNaN, isFinite: isFinite, decodeURI: decodeURI, decodeURIComponent: decodeURIComponent, encodeURI: encodeURI, encodeURIComponent: encodeURIComponent }, {}, { name: 'pjb-script' }); } catch (e) { (globalThis as any).__pjbCompartment = (globalThis as any); }
try { (globalThis as any).pjb = pjbApi; } catch (e) {}
try { (globalThis as any).capability = (l: any) => pjbApi.capabilities(l); } catch (e) {}
try { (globalThis as any).print = (...a: any[]) => pjbApi.log(a.join(" ")); } catch (e) {}
try { (globalThis as any).log = pjbApi.log; } catch (e) {}
try { (globalThis as any).request = pjbApi.request; } catch (e) {}
try { (globalThis as any).send = pjbApi.chat.send; } catch (e) {}
try { (globalThis as any).command = pjbApi.command; } catch (e) {}
try { (globalThis as any).register_command = pjbApi.register_command; } catch (e) {}
try { (globalThis as any).unregister_command = pjbApi.unregister_command; } catch (e) {}
try { (globalThis as any).keybind_register = pjbApi.keybind_register; } catch (e) {}
try { (globalThis as any).keybind_unregister = pjbApi.keybind_unregister; } catch (e) {}
try { (globalThis as any).raycast = pjbApi.raycast; } catch (e) {}
try { (globalThis as any).entities_list = pjbApi.entities_list; } catch (e) {}
try { (globalThis as any).entities_query = pjbApi.entities_query; } catch (e) {}
try { (globalThis as any).spawn_particle = pjbApi.spawn_particle; } catch (e) {}
try { (globalThis as any).metrics = pjbApi.metrics; } catch (e) {}
try { (globalThis as any).client = pjbApi.client; } catch (e) {}
try { (globalThis as any).Player = pjbApi.Player; } catch (e) {}
try { (globalThis as any).inventory = pjbApi.inventory; } catch (e) {}
try { (globalThis as any).storage = pjbApi.storage; } catch (e) {}
try { (globalThis as any).logger = pjbApi.logger; } catch (e) {}
try { (globalThis as any).menu = pjbApi.menu; } catch (e) {}

(globalThis as any).__pjbBundle = { runJs, runWasm, dispatch, tick, setCompartment, pjb: pjbApi };
export { runJs, runWasm, dispatch, tick };
export default { runJs, runWasm, dispatch, tick, setCompartment };
