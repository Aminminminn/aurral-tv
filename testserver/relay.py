"""Plays a server that goes away, for testing on a TV.

Passes port 3102 on to the test server on 3101, until a file called relay.down
exists next to this script; then it cuts every connection, until the file is gone.
Stopping the server itself would also upset the adb tunnel the TV reaches it by.

    python testserver/relay.py
    adb reverse tcp:3101 tcp:3102
"""
import asyncio
from pathlib import Path

DOWN = Path(__file__).with_name("relay.down")
open_writers = set()


async def copy(reader, writer):
    try:
        while data := await reader.read(65536):
            writer.write(data)
            await writer.drain()
    except OSError:
        pass
    finally:
        writer.close()


async def connected(reader, writer):
    if DOWN.exists():
        return writer.close()
    try:
        server_reader, server_writer = await asyncio.open_connection("127.0.0.1", 3101)
    except OSError:
        return writer.close()
    pair = {writer, server_writer}
    open_writers.update(pair)
    await asyncio.gather(copy(reader, server_writer), copy(server_reader, writer))
    open_writers.difference_update(pair)


async def main():
    await asyncio.start_server(connected, "127.0.0.1", 3102)
    while True:
        await asyncio.sleep(0.3)
        if DOWN.exists():
            for writer in list(open_writers):
                writer.close()


asyncio.run(main())
