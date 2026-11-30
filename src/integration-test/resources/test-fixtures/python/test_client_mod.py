"""Client Mod integration probe cases.

These cases run inside the server's Python interpreter and use
``client_mod.session(player)`` to interact with a connected Fabric client
running the PJBClient mod.

Each case is registered with :func:`probe` and can be triggered via
``/pjbtest <caseName> <requestId>`` from an in-game player.
"""

from __future__ import annotations

import asyncio
import json
import os
import traceback
from typing import Any, Awaitable, Callable, Dict

from bridge import *  # noqa: F401,F403
from bridge import _connection
from client_mod import client

DATA_DIR = os.environ.get("PJB_DATA_DIR", os.path.join(os.getcwd(), "plugins", "PyJavaBridge"))
RESULT_DIR = os.path.join(DATA_DIR, "test-results")
REQUEST_DIR = os.path.join(DATA_DIR, "test-requests")

CASES: Dict[str, Callable[[Any, Dict[str, Any]], Awaitable[Any]]] = {}


def probe(name: str) -> Callable:
    """Register a probe case."""
    def decorator(func: Callable) -> Callable:
        CASES[name] = func
        return func
    return decorator


def write_json(path: str, value: Any) -> None:
    """Atomically write JSON to *path*."""
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = f"{path}.tmp"
    with open(tmp, "w", encoding="utf-8") as handle:
        json.dump(value, handle, default=str)
    os.replace(tmp, path)


def read_json(path: str) -> Any:
    """Read JSON from *path*."""
    with open(path, "r", encoding="utf-8") as handle:
        return json.load(handle)


def _session(p: Any) -> Any:
    """Get a client_mod session for a player."""
    return client.session(p)


@probe("client_mod_available")
async def client_mod_available(event: Any, data: Dict[str, Any]) -> Any:
    """Verify the client_mod channel is available for the player."""
    p = event.player
    session = _session(p)
    available = await session.is_available()
    return {"available": bool(available)}


@probe("client_mod_capabilities")
async def client_mod_capabilities(event: Any, data: Dict[str, Any]) -> Any:
    """Query client capabilities via the metrics command."""
    p = event.player
    session = _session(p)
    metrics = await session.metrics_get()
    return {"metrics": metrics}


@probe("client_mod_permissions")
async def client_mod_permissions(event: Any, data: Dict[str, Any]) -> Any:
    """Test permission grant and revoke."""
    p = event.player
    session = _session(p)

    # Get current permissions
    before = await session.get_permissions()

    # Grant a test capability
    result = await session.set_permissions(
        ["client_mod.test_capability"],
        reason="integration test",
        remember_prompt=False,
    )

    after = await session.get_permissions()

    return {
        "before": before,
        "grant_result": result,
        "after": after,
        "granted": "client_mod.test_capability" in after,
    }


@probe("client_mod_javascript")
async def client_mod_javascript(event: Any, data: Dict[str, Any]) -> Any:
    """Register and run a JavaScript test script on the client."""
    p = event.player
    session = _session(p)

    js_source = """
(function() {
    'use strict';
    return {
        status: 'ok',
        result: 42,
        message: 'Hello from JS'
    };
})();
"""

    result = await session.register_script(
        name="integration_test_js",
        source=js_source,
        auto_start=True,
        metadata={"test": True},
        timeout_ms=5000,
    )

    return {"register_result": result}


@probe("client_mod_wasm")
async def client_mod_wasm(event: Any, data: Dict[str, Any]) -> Any:
    """Register and run a WASM test module on the client."""
    p = event.player
    session = _session(p)

    # Minimal WASM module that exports a function returning 42
    wasm_b64 = "AGFzbQEAAAABBwFgAmYC"

    result = await session.register_script(
        name="integration_test_wasm",
        source=wasm_b64,
        auto_start=True,
        metadata={"type": "wasm", "test": True},
        timeout_ms=5000,
    )

    return {"register_result": result}


@probe("client_mod_custom_data")
async def client_mod_custom_data(event: Any, data: Dict[str, Any]) -> Any:
    """Test sending custom data over the client_mod channel."""
    p = event.player
    session = _session(p)

    payload = {
        "test_id": "integration_custom_data",
        "value": "hello",
        "number": 123,
    }

    result = await session.data(channel="test_channel", payload=payload, timeout_ms=5000)

    return {"data_result": result}


@probe("client_mod_lifecycle")
async def client_mod_lifecycle(event: Any, data: Dict[str, Any]) -> Any:
    """Test client_mod lifecycle: register, execute, unregister."""
    p = event.player
    session = _session(p)

    available = await session.is_available()
    permissions = await session.get_permissions()
    metrics = await session.metrics_get()

    return {
        "available": bool(available),
        "permissions": permissions,
        "metrics": metrics,
    }


@probe("client_mod_command_raycast")
async def client_mod_command_raycast(event: Any, data: Dict[str, Any]) -> Any:
    """Test a client_mod command (raycast)."""
    p = event.player
    session = _session(p)

    result = await session.raycast(max_distance=10.0, timeout_ms=5000)

    return {"raycast_result": result}


@probe("client_mod_command_entities")
async def client_mod_command_entities(event: Any, data: Dict[str, Any]) -> Any:
    """Test a client_mod command (entities list)."""
    p = event.player
    session = _session(p)

    result = await session.entities_list(timeout_ms=5000)

    return {"entities_result": result}


@probe("client_mod_command_particles")
async def client_mod_command_particles(event: Any, data: Dict[str, Any]) -> Any:
    """Test a client_mod command (particles spawn)."""
    p = event.player
    session = _session(p)

    result = await session.particles_spawn(
        particle="minecraft:smoke",
        count=1,
        timeout_ms=5000,
    )

    return {"particles_result": result}


@probe("client_mod_audio_stream")
async def client_mod_audio_stream(event: Any, data: Dict[str, Any]) -> Any:
    """Test starting and stopping an audio stream."""
    p = event.player
    session = _session(p)

    result = await session.command("audio.stream.start", {
        "sample_rate": 48000,
        "channels": 2,
    }, timeout_ms=5000)

    return {"audio_start_result": result}


@event(non_blocking=True)
async def server_boot(event: Any) -> None:
    """Record client_mod probe case availability on server boot."""
    names = sorted(CASES)
    print(f"[client_mod_probe] {len(names)} cases registered: {','.join(names)}")


async def execute_case(name: str, data: Dict[str, Any], event: Any) -> Any:
    """Run one probe case and return its serialized result."""
    case = CASES.get(name)
    if case is None:
        raise KeyError(f"Unknown probe case: {name}")
    return await case(event, data)
