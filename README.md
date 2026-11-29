# AnPS

Android PlayStation launcher project. The shared Kotlin/Compose frontend includes PS1 and PS2 runtime modules.

## Platform status
- PS1: PCSX-ReARMed is integrated. Import a folder containing the CUE sheet and every BIN file referenced by it, or import a ZIP with the complete disc set. Multi-track and multi-BIN CUE files are validated before launch.
- PS2: Play! Libretro ARM64 core is integrated into the APK build and launched from the same library. The gameplay surface uses OpenGL ES 3. Supported import types in the current UI: ISO, CHD, CSO, ELF and ISZ. Real-device compatibility and performance still require testing with user-provided game images.
- PS3: experimental PowerPC/PPU interpreter and PKG-header parser are part of the project. The Android app now builds a small native PPU diagnostic library and can run a basic instruction smoke test while inspecting a PowerPC64 ELF. This is not a game loader and does not run retail PS3 games yet.
- PS4: BIOSPS recognizes ELF architecture metadata (including x86-64) and accepts PKG/ISO/ELF files into the library for inspection. No PS4 CPU/GPU emulator or retail-game runtime is integrated yet.
- BIOSPS: built-in read-only BIOS/firmware/file inspector. It reports file size, SHA-256, recognized signatures, ELF machine type and available package metadata. It does not install, decrypt, patch, or distribute firmware. Android's system file picker grants access; root or Device Owner/admin privileges are not required.

PS1 and PS2 launch from the same AnPS3 application. PS3 development has begun with the PPU diagnostic foundation and file-format analysis; PS4 development currently starts with architecture and package inspection. Neither PS3 nor PS4 is currently a playable retail-game emulator.

## Legal use
Import game images and firmware/BIOS files that you are authorized to use. The project does not provide copyrighted game downloads or console firmware.

See THIRD_PARTY_NOTICES.md for third-party licenses.
