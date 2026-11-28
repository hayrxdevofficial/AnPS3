# AnPS

Android PlayStation launcher project. The current integrated runtime is PS1 (PCSX-ReARMed) with a Kotlin/Compose frontend and local Wi-Fi Server Controller.

## Platform status
- PS1: integrated; launches supported BIN/CUE images.
- PS2: library import accepts ISO, CHD, CSO, CUE, ELF and ISZ; the Play! ARM64 core is the planned runtime and is not yet wired into the game screen.
- PS3: experimental project code only; not a playable retail-game emulator. ISO/PKG library entries are metadata/import only.
- PS4: ISO/PKG library entries are metadata/import only; no PS4 runtime is integrated.

The PS selector is a frontend selector. PS2/PS3/PS4 entries can be catalogued, but only PS1 currently has a working in-app game runtime.

## Legal use
Import game images and firmware/BIOS files that you are authorized to use. The project does not provide copyrighted game downloads or console firmware.

See THIRD_PARTY_NOTICES.md for third-party licenses.
