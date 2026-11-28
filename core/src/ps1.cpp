#include "anps3/ps1.hpp"

#include <limits>

namespace anps3 {
namespace {

std::uint32_t read_le32(const std::vector<std::uint8_t>& bytes, std::size_t offset) {
    return static_cast<std::uint32_t>(bytes[offset]) |
           (static_cast<std::uint32_t>(bytes[offset + 1]) << 8) |
           (static_cast<std::uint32_t>(bytes[offset + 2]) << 16) |
           (static_cast<std::uint32_t>(bytes[offset + 3]) << 24);
}

} // namespace

PsxExeParseResult parse_psx_exe(const std::vector<std::uint8_t>& bytes) {
    constexpr std::size_t kHeaderSize = 0x800;
    constexpr char kMagic[] = "PS-X EXE";

    PsxExeParseResult result;
    if (bytes.size() < kHeaderSize) {
        result.error = "File is shorter than the 0x800-byte PS-X EXE header";
        return result;
    }

    for (std::size_t i = 0; i < 8; ++i) {
        if (bytes[i] != static_cast<std::uint8_t>(kMagic[i])) {
            result.error = "PS-X EXE magic not found";
            return result;
        }
    }

    PsxExeInfo info;
    info.initial_pc = read_le32(bytes, 0x10);
    info.initial_gp = read_le32(bytes, 0x14);
    info.load_address = read_le32(bytes, 0x18);
    info.payload_size = read_le32(bytes, 0x1C);
    info.stack_base = read_le32(bytes, 0x30);
    info.stack_offset = read_le32(bytes, 0x34);

    if (info.payload_size == 0) {
        result.error = "PS-X EXE payload is empty";
        return result;
    }
    if (info.payload_size > bytes.size() - kHeaderSize) {
        result.error = "PS-X EXE payload extends beyond the file";
        return result;
    }
    if (info.load_address > std::numeric_limits<std::uint32_t>::max() - info.payload_size) {
        result.error = "PS-X EXE load range overflows the address space";
        return result;
    }

    result.ok = true;
    result.info = info;
    return result;
}

} // namespace anps3
