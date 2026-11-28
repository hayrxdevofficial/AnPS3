# AnPS

Android PlayStation launcher project. The shared Kotlin/Compose frontend includes PS1 and PS2 runtime modules.

## Platform status
- PS1: PCSX-ReARMed is integrated. Import a folder containing the CUE sheet and every BIN file referenced by it, or import a ZIP with the complete disc set. Multi-track and multi-BIN CUE files are validated before launch.
- PS2: Play! Libretro ARM64 core is integrated into the APK build and launched from the same library. The gameplay surface uses OpenGL ES 3. Supported import types in the current UI: ISO, CHD, CSO, ELF and ISZ. Real-device compatibility and performance still require testing with user-provided game images.
- PS3: experimental project code only; not a playable retail-game emulator. ISO/PKG library entries are metadata/import only.
- PS4: ISO/PKG library entries are metadata/import only; no PS4 runtime is integrated.

PS1 and PS2 launch from the same AnPS3 application. PS3/PS4 entries remain import-only.

## Legal use
Import game images and firmware/BIOS files that you are authorized to use. The project does not provide copyrighted game downloads or console firmware.

See THIRD_PARTY_NOTICES.md for third-party licenses.
