
# Client mod plan

This document is for planning the implementation of the client mod.

The mod should support all 1.21 versions. The versions should be put under dist/MODVER/pjb_client-MCVER-MODVER.jar.

Starting mod version is `1A`.

All binary is big-endian.

## Integration

Will be exposed as an extension (`bridge.extensions.client_mod`).

Will have a method to send commands to the client.
Also has a method to register scripts.

## Communication

The server and client communicate via custom packets.
They are capable of transmitting commands, or any custom user-defined data.

## Commands

These will control everything the client/server is capable of executing.
Each arg value in args can either be a normal type, in which case it is assumed to be default,
or it can be a dict of `"$type": "value"`. `$type` can be anything, from `$vec3` to `$img.png` or a handle type, like `$ui.element`.

The client will reply with a command-specific reply, or a simple `{"status":"ok"}` or `{"status":"fail","message":"error message"}`

### Examples

#### Play sound

```json
{
  "capability": "audio.play",
  "args": {
    "sound": "block.note_block.bell",
    "volume": 1.0,
    "pitch": 1.0
  }
}
```

#### Display image

The image uri is requested from the server via the same connection. `image` can also be the raw image data.

Supported types for `image`:

- string: Image URI
- img.png: Png image encoded in base64
- img.jpg: Jpeg image encoded in base64
- img.raw: Raw image pixels encoded in base64. First four bytes are for the image size, two bytes each.
Followed by 4-byte RGBA data.

`pos` is the screen-space 2d position for the image.

`width` and `height` are in screen-space as well (by default). 1.0 is the full size of the game window.

`handle` is a string that can be used to access this object later, for changes or to remove it.

```json
{
  "capability": "render.2d.image",
  "args": {
    "image": "/example_img.png",
    "pos": [0, 0],
    "width": 1.0,
    "height": 1.0
  },
  "handle": "img"
}
```

## Capabilities

Capabilities are the functions of the underlying API.
They allow you to do literally anything a normal client mod could, without a security risk.
Capabilities should be defined in a modular way where its easy to add / edit them.
Both scripts and commands can call any capabilities that they have permission to use.

## Scripts

Scripts use a custom basic interpreted dynamically typed scripting language.

Scripts can call the exact same capabilities as the server can, but locally instead of via the network.

### Syntax example

Draws frame number on the top left of screen

```py
capability([
    "event.frame",
    "draw.2d.component.text"
])

frame = 0

text = draw_2d.component.text(
    text="Frame: 0",
    font_size=45,
    pos=[0, 0]
)

@event("frame"):
    frame += 1
    text.update(
        text=f"Frame: {frame}"
    )
```

## Permissions

Capabilities are like permissions, to use a capability, you have to request that permission via `client_mod.set_permissions()`.
If the server tries to use a capability it doesnt have a permission for, the client will reject the request.

When the server requests permissions, the user is shown a menu which asks them whether they want to accept the permissions or not.
If the user rejects the permissions, the client can still join as a normal client, or with reduced permissions.

The user is also given a "dont ask again for this server" option, which will grant these permissions to the server permanently.
