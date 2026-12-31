#!/bin/bash
# An interrupted emulator can leave its PID file behind. The emulator itself
# arbitrates exclusive disk access on restart, so never remove a live lock.
cd "$(dirname "$0")/.." || exit 2
lock=".work/os/avd/PettyOS_System_API36.avd/hardware-qemu.ini.lock"
[[ -f "$lock" ]] || exit 1
pid="$(tr -d '\000\n' < "$lock")"
[[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null
