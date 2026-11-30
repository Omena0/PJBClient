"""Client Mod lifecycle probe script.

Can be run standalone (with a Python bridge connection) or
as a probe case on the server.
"""

from __future__ import annotations

import asyncio
import json
import os
import sys
import traceback
from typing import Any

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "..", ".."))

from bridge import _connection  # noqa: E402
from client_mod import client  # noqa: E402


async def run(player: Any) -> dict[str, Any]:
    """Run the lifecycle test sequence."""
    session = client.session(player)

    results: dict[str, Any] = {}

    # 1. Check availability
    results["available"] = await session.is_available()

    # 2. Get permissions
    results["permissions"] = await session.get_permissions()

    # 3. Get metrics
    results["metrics"] = await session.metrics_get()

    # 4. Raycast command
    results["raycast"] = await session.raycast(max_distance=5.0, timeout_ms=3000)

    return {"status": "ok", "results": results}


async def main() -> None:
    """Entry point when run as a standalone script."""
    # Find an online player
    from bridge.wrappers import Player  # noqa: E402
    players = [p async for p in _connection.server.players] if hasattr(_connection.server, "players") else []
    if not players:
        print("FAIL: No online players found")
        sys.exit(1)

    player = players[0]
    try:
        result = await run(player)
        print("PASS: " + json.dumps(result, default=str))
    except Exception as exc:  # noqa: BLE001
        print("FAIL: " + str(exc))
        traceback.print_exc()
        sys.exit(1)


if __name__ == "__main__":
    asyncio.run(main())
