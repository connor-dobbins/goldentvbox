#!/usr/bin/env python3
"""Find a TV's Wireless debugging port: the one that answers an adb CNXN with STLS.
Usage: find-adb-port.py <host> [lo hi]   (default range 32768-60999, Linux's ephemeral ports)."""
import asyncio, struct, sys
CNXN = 0x4E584E43
PAYLOAD = b"host::\x00"
HELLO = struct.pack("<6I", CNXN, 0x01000001, 1 << 20, len(PAYLOAD), sum(PAYLOAD), CNXN ^ 0xFFFFFFFF) + PAYLOAD

async def probe(host, port, sem, found):
    async with sem:
        try:
            r, w = await asyncio.wait_for(asyncio.open_connection(host, port), 1.5)
        except Exception:
            return
        try:
            w.write(HELLO); await w.drain()
            d = await asyncio.wait_for(r.read(4), 2)
            if d == b"STLS":
                found.append(port)
        except Exception:
            pass
        finally:
            w.close()

async def main():
    host = sys.argv[1]
    lo, hi = (int(sys.argv[2]), int(sys.argv[3])) if len(sys.argv) > 3 else (32768, 60999)
    sem, found = asyncio.Semaphore(400), []
    await asyncio.gather(*(probe(host, p, sem, found) for p in range(lo, hi + 1)))
    print(" ".join(map(str, sorted(found))) or "none")

asyncio.run(main())
