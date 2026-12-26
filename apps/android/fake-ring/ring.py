"""A pretend Oura Ring 4 for the emulator. Same manners as the notes in open_oura's docs/factory-reset.md:
fresh from a reset it bonds with anyone and takes a key; once it holds one it hangs up on a phone that
is not bonded, and bonds with nobody new. Commands, one per line, in ./cmd:
  adv on|off     lose-answer (next key: take it, then drop the link)     battery N     drop (the link)     state
  mute on|off (say nothing when asked what it measures, as another generation might)"""
import asyncio, json, math, os, random, struct, sys, time, logging
from bumble.device import Device, AdvertisingData, AdvertisingType
from bumble.transport import open_transport_or_link
from bumble.gatt import Service, Characteristic, CharacteristicValue
from bumble.pairing import PairingConfig, PairingDelegate
from bumble.keys import JsonKeyStore
from bumble.core import UUID
from bumble.hci import Address, HCI_AUTHENTICATION_FAILURE_ERROR
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
NAME = os.environ.get("NAME", "Oura Ring 4"); ADDRESS = os.environ.get("ADDRESS", "C9:BC:A2:5D:AC:56"); SERIAL = os.environ.get("SERIAL", "FAKERING0004")  # 12 characters
HARDWARE = os.environ.get("HARDWARE", "ORE_06"); PRODUCT = json.loads(os.environ.get("PRODUCT", "[1,0,0,0,10,0,0,0,4]"))  # design first, size fifth, colour last
B = "98ED%s-A541-11E4-B6A0-0002A5D5C51B"
T0 = float(open("t0").read()) if os.path.exists("t0") else time.time() - 40 * 3600
open("t0","w").write(str(T0))
def ds(): return int((time.time() - T0) * 10)
def say(*a): print(time.strftime("%H:%M:%S"), *a, flush=True)
S = {"key": None, "lose": False, "adv": True, "battery": 64, "features": {0x0b: 0, 0x03: 0, 0x04: 0}}
EVENTS = []
def event(tag, body, at=None): EVENTS.append((at if at is not None else ds(), tag, bytes(body)))
def keep():
    if S["key"]: json.dump({"key": S["key"].hex(), "events": [(a, t, b.hex()) for a, t, b in EVENTS]}, open("state.json", "w"))
def battery(): event(0x61, bytes([0x24, S["battery"]]) + struct.pack("<H", 3900) + b"\0")

async def main():
    async with await open_transport_or_link("android-netsim") as t:
        dev = Device.with_hci(NAME, Address(ADDRESS), t.source, t.sink)
        store = "keys.json"
        if os.path.exists("state.json"):
            kept = json.load(open("state.json")); S["key"] = bytes.fromhex(kept["key"]); EVENTS.extend((a, t, bytes.fromhex(b)) for a, t, b in kept["events"])
        elif os.path.exists(store): os.remove(store)
        dev.keystore = JsonKeyStore("ring", store)
        out = Characteristic(B % "0003", Characteristic.Properties.NOTIFY | Characteristic.Properties.READ, Characteristic.READABLE, b"")
        async def send(conn, *frames):
            for f in frames:
                await dev.notify_subscriber(conn, out, bytes(f), True)
        authed = {}
        def on_write(conn, data):
            asyncio.ensure_future(answer(conn, bytes(data)))
        async def answer(conn, d):
            secret = d[0] == 0x24
            say("<-", d[:2].hex() + ("…key" if secret else d[2:].hex()), "encrypted" if conn.is_encrypted else "PLAIN")
            nonce = bytes([7] * 15)
            if d[:3] == b"\x18\x03\x08": return await send(conn, b"\x19\x0d\0" + SERIAL.encode())
            if d[:3] == b"\x18\x03\x18": return await send(conn, b"\x19\x07\0" + HARDWARE.encode())
            if d[:3] == b"\x18\x03\x28": return None if S.get("mute") else await send(conn, b"\x19\x0a\0" + bytes(PRODUCT))
            if secret:
                if S["key"]: return await send(conn, b"\x25\x01\x01")
                S["key"] = d[2:18]; keep(); say("*** holds a key now")
                if S["lose"]:
                    S["lose"] = False; say("*** dropping the link before the answer"); return await conn.disconnect()
                return await send(conn, b"\x25\x01\x00")
            if d == b"\x2f\x01\x2b": return await send(conn, b"\x2f\x10\x2c" + nonce)
            if d[:3] == b"\x2f\x11\x2d":
                right = False
                if S["key"]:
                    e = Cipher(algorithms.AES(S["key"]), modes.ECB()).encryptor()
                    right = e.update(nonce + b"\x01") + e.finalize() == d[3:19]
                authed[conn.handle] = right; say("*** key", "right" if right else "WRONG")
                return await send(conn, bytes([0x2f, 2, 0x2e, 0 if right else 1]))
            if not authed.get(conn.handle): return say("not authenticated: silent")
            if d[0] == 0x16: return await send(conn, b"\x17\x01\0")
            if d[:4] == b"\x2f\x03\x26\x02":  # live pulse: 02 starts a stream of beats, 00 ends it
                on, S["live"] = S.get("live"), d[4] == 2
                if S["live"] and not on: asyncio.ensure_future(beats(conn))
                return await send(conn, b"\x2f\x03\x27\x02\0")
            if S.get("mute") and d[:2] in (b"\x2f\x03", b"\x2f\x02") and d[2] in (0x22, 0x20): return say("   (a ring that does not know the question)")
            if d[:3] == b"\x2f\x03\x22" and d[3] in S["features"]:  # what it measures by itself
                S["features"][d[3]] = d[4]; say("*** feature", d[3], "on" if d[4] else "off")
                if d[3] == 0x0b and d[4]: at = ds(); event(0x7e, bytes(range(1, 15)), at); event(0x7f, bytes(range(1, 15)), at + 1)  # something to sync
                return await send(conn, b"\x2f\x03\x23" + d[3:4] + b"\0")
            if d[:3] == b"\x2f\x02\x20": return await send(conn, b"\x2f\x06\x21" + d[3:4] + bytes([S["features"].get(d[3], 1), 0, 0, 0]))
            if d[:4] == b"\x2f\x03\x22\x02": return await send(conn, b"\x2f\x03\x23\x02\0")
            if d[0] == 0x12:
                event(0x42, d[2:6] + bytes([d[10] if len(d) > 10 else 0])); return await send(conn, b"\x13\x05\0\0\0\0\0")
            if d[0] == 0x28: return await send(conn, b"\x29\x01\0")
            if d[0] == 0x08: return await send(conn, b"\x09\x12" + bytes([2,0,0, 2,12,3, 1,0,0, 1,0,0, *bytes.fromhex(ADDRESS.replace(":", ""))]))
            if d[0] == 0x0c: return await send(conn, bytes([0x0d, 2, S["battery"], 0]))
            if d[:3] == b"\x2f\x0c\x41": return await send(conn, b"\x2f\x01\0")
            if d[0] == 0x10:
                start, most = struct.unpack("<IB", d[2:7])
                rows = [e for e in sorted(EVENTS) if e[0] >= start][: most or 255]
                await send(conn, *[bytes([tag, 4 + len(b)]) + struct.pack("<I", at) + b for at, tag, b in rows])
                return await send(conn, b"\x11\x08" + bytes([len(rows), 0]) + struct.pack("<I", 0) + b"\0\0")
            say("   (no answer)")
        async def beats(conn):
            say("*** live pulse on"); n = 0
            await asyncio.sleep(3)
            while S["live"] and conn.handle in dev.connections:
                n += 1; ibi = int(900 + 70 * math.sin(time.time() * 2 * math.pi / 10) + random.gauss(0, 12))  # rises and falls with ten-second breaths
                await send(conn, b"\x2f\x0f\x28\x02\x01\x02\0\0" + bytes([ibi & 255, 0x10 | ibi >> 8]) + b"\0\0\0\0\x42\x0c\x7f")
                await asyncio.sleep(ibi / 1000)
            say("*** live pulse off after", n, "beats")
        dev.add_service(Service(B % "0001", [
            Characteristic(B % "0002", Characteristic.Properties.WRITE | Characteristic.Properties.WRITE_WITHOUT_RESPONSE, Characteristic.WRITEABLE, CharacteristicValue(write=on_write)), out]))
        class Asks(PairingDelegate):
            async def accept(self):
                ok = S["key"] is None; say("*** asked to bond:", "yes" if ok else "NO, I have an owner"); return ok
            async def confirm(self, auto=False): return True
        dev.pairing_config_factory = lambda c: PairingConfig(sc=True, mitm=False, bonding=True, delegate=Asks(PairingDelegate.NO_OUTPUT_NO_INPUT, PairingDelegate.KeyDistribution.DISTRIBUTE_ENCRYPTION_KEY | PairingDelegate.KeyDistribution.DISTRIBUTE_IDENTITY_KEY, PairingDelegate.KeyDistribution.DISTRIBUTE_ENCRYPTION_KEY))
        async def advertise():
            if S["adv"]: await dev.start_advertising(advertising_type=AdvertisingType.UNDIRECTED_CONNECTABLE_SCANNABLE, auto_restart=False,
                advertising_data=bytes(AdvertisingData([(AdvertisingData.FLAGS, b"\x06"), (AdvertisingData.COMPLETE_LIST_OF_128_BIT_SERVICE_CLASS_UUIDS, bytes(UUID(B % "0001")))])),
                scan_response_data=bytes(AdvertisingData([(AdvertisingData.COMPLETE_LOCAL_NAME, NAME.encode())])))
        def on_connection(conn):
            say("=== connected", conn.peer_address)
            conn.on("disconnection", lambda r: (say("=== disconnected", hex(r)), S.update(live=False), keep(), asyncio.ensure_future(advertise())))
            conn.on("pairing", lambda *a: say("*** bonded")); conn.on("pairing_failure", lambda *a: say("*** bonding failed", a))
            conn.on("connection_encryption_change", lambda: say("*** encrypted", conn.is_encrypted))
            async def stranger():
                await asyncio.sleep(2.5)
                if S["key"] and not conn.is_encrypted and conn.handle in dev.connections:
                    say("*** a phone I am not bonded with: hanging up"); await conn.disconnect(0x15)
            asyncio.ensure_future(stranger())
        dev.on("connection", on_connection)
        await dev.power_on(); battery(); await advertise(); say("ring is up,", "with a key" if S["key"] else "reset, no key")
        open("cmd", "w").close(); seen = 0
        while True:
            await asyncio.sleep(0.3)
            lines = open("cmd").read().splitlines()
            for line in lines[seen:]:
                say("$", line); w = line.split()
                if w[0] == "adv":
                    S["adv"] = w[1] == "on"
                    if not S["adv"]: await dev.stop_advertising()
                    elif not dev.is_advertising: await advertise()
                if w[0] == "drop":
                    for c in list(dev.connections.values()): await c.disconnect(0x15)
                if w[0] == "lose-answer": S["lose"] = True
                if w[0] == "mute": S["mute"] = w[1] == "on"
                if w[0] == "battery": S["battery"] = int(w[1]); battery()
                if w[0] == "state": say({**S, "key": bool(S["key"])}, "events", len(EVENTS), "bonds", os.path.exists(store))
            seen = len(lines)
logging.basicConfig(level=os.environ.get("LOG", "ERROR"))
asyncio.run(main())
