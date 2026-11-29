
# PyJavaBridge Client Mod

Client-side capability bridge for PyJavaBridge. The client now runs untrusted scripts in a secure JavaScript/WASM sandbox.

## Status: Early Alpha

## JavaScript/WASM scripting

Scripts are provided by the server as either a minified JavaScript payload or a WASM module. The client spawns a sandbox host process (Javet/V8) per script and communicates with it over stdio. The TypeScript wrapper exposes the `pjb` API inside a hardened compartment (SES). All capability access is permission-checked by the client mod. WebAssembly is supported.

Declare required permissions in metadata:
```js
pjb.capabilities([
  "logger.info",
  "event.tick",
  "draw.2d.text",
  "draw.2d.update"
]);
```

Example:
```js
const log = pjb.logger("HUD Demo");
const text = pjb.draw_2d.text({ text: "Frame: 0", font_size: 45, pos: [0, 0.1] });
let frame = 0;
pjb.on("tick", () => {
  frame++;
  text.update({ text: `Frame: ${frame}` });
  log.info(`frame=${frame}`);
});
```

## API

- `pjb.capabilities(list)` declare permissions
- `pjb.on(event, handler)` subscribe to events (`tick`, `frame`, `chat`, `command`, `menu_click`, `keybind`, `keydown`, `keyup`, `custom_recv`, etc.)
- `pjb.call(op, args)` raw capability call
- `pjb.logger(name)`, `pjb.log(...)`
- `pjb.client`, `pjb.Player()`, `pjb.inventory()`, `pjb.storage`, `pjb.menu()`
- `pjb.draw_2d`, `pjb.draw_3d`, `pjb.audio`, `pjb.keybinds`, `pjb.commands`, `pjb.network`, `pjb.ui`, `pjb.entities`, `pjb.raycast`, `pjb.particles`, `pjb.metrics`, `pjb.texture`, `pjb.animate`, `pjb.voice`, `pjb.client.pref`, `pjb.script.control`
- `pjb.request(key)`, `pjb.setTimeout/clearTimeout/setInterval/clearInterval`

## Security

- Each script runs in a separate sandbox host process with Javet V8
- JavaScript executes in a SES Compartment with hardened intrinsics
- No access to Node.js, filesystem, or network except via explicit `pjb` API
- Capability calls are validated and permission-checked by the client mod
- WASM modules run with controlled imports only

## Capabilities

Same capability names as before; see full documentation for details.
