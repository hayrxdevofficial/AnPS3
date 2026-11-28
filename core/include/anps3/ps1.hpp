#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace anps3 {

struct PsxExeInfo {
    std::uint32_t initial_pc = 0;
    std::uint32_t initial_gp = 0;
    std::uint32_t load_address = 0;
    std::uint32_t payload_size = 0;
    std::uint32_t stack_base = 0;
    std::uint32_t stack_offset = 0;
};

struct PsxExeParseResult {
    bool ok = false;
    PsxExeInfo info{};
    std::string error;
};

// Inspects an unencrypted PS-X EXE homebrew executable. This is not a disc-image
// loader and does not emulate the PS1 CPU, GPU, CD-ROM, BIOS, or audio hardware.
PsxExeParseResult parse_psx_exe(const std::vector<std::uint8_t>& bytes);

} // namespace anps3
