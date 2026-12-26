# A pretend ring for the emulator

`ring.py` is an Oura Ring 4 as far as Bluetooth goes: it advertises, bonds, takes an auth key once,
runs the real key exchange, sends a few events, and hangs up on a phone it is not bonded with. With it
pairing and background sync can be tried without a ring, and without spending a factory reset on every try.

    python3 -m venv venv && ./venv/bin/pip install bumble grpcio protobuf
    ./venv/bin/python ring.py          # with an Android emulator running

It keeps its key and its bond in the folder (`state.json`, `keys.json`, `t0`): delete those three for a
ring fresh from a factory reset. Stop it to take the ring out of range. A line in `cmd` tells it
something: `lose-answer` drops the link right after taking the next key, `battery 15` sets the battery.

Two rings at once: run a second copy from a folder of its own, with another name and address:
`NAME="Oura Ring Gen3" ADDRESS=C9:BC:A2:5D:AC:33 SERIAL=FAKERING0003 HARDWARE=BLB_03 PRODUCT=[6,0,0,0,9,0,0,0,3] python ring.py`.

What it cannot tell is how a real ring behaves: its radio, its firmware, how often a worn one advertises.
