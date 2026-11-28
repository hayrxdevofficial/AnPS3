# AnPS

Android PlayStation launcher project. The current integrated runtime is PS1 (PCSX-ReARMed) with a Kotlin/Compose frontend and local Wi-Fi Server Controller.

## Platform status
- PS1: integrated; launches supported BIN/CUE images.
- PS2: Play! Libretro ARM64 core is being integrated into the same APK with an OpenGL ES 3 gameplay surface. Supported file types: ISO, CHD, CSO, CUE, ELF and ISZ. Compatibility and device performance still require real-game testing.
- PS3: experimental project code only; not a playable retail-game emulator. ISO/PKG library entries are metadata/import only.
- PS4: ISO/PKG library entries are metadata/import only; no PS4 runtime is integrated.

The PS selector is part of one shared AnPS3 frontend. PS1 currently has a working in-app runtime; PS2 integration is under test; PS3/PS4 entries remain import-only.

## Legal use
Import game images and firmware/BIOS files that you are authorized to use. The project does not provide copyrighted game downloads or console firmware.

See THIRD_PARTY_NOTICES.md for third-party licenses.
