#include "anps3/ps1.hpp"

#include <cassert>
#include <cstdint>
#include <iostream>
#include <vector>

namespace {

void write_le32(std::vector<std::uint8_t>& bytes, std::size_t offset, std::uint32_t value) {
    bytes[offset] = static_cast<std::uint8_t>(value);
    bytes[offset + 1] = static_cast<std::uint8_t>(value >> 8);
    bytes[offset + 2] = static_cast<std::uint8_t>(value >> 16);
    bytes[offset + 3] = static_cast<std::uint8_t>(value >> 24);
}

std::vector<std::uint8_t> make_exe() {
    std::vector<std::uint8_t> bytes(0x800 + 16, 0);
    const char magic[] = "PS-X EXE";
    for (std::size_t i = 0; i < 8; ++i) bytes[i] = static_cast<std::uint8_t>(magic[i]);
    write_le32(bytes, 0x10, 0x80010000);
    write_le32(bytes, 0x14, 0x00001000);
    write_le32(bytes, 0x18, 0x80010000);
    write_le32(bytes, 0x1C, 16);
    write_le32(bytes, 0x30, 0x801FFF00);
    write_le32(bytes, 0x34, 0);
    return bytes;
}

} // namespace

int main() {
    const auto valid = anps3::parse_psx_exe(make_exe());
    assert(valid.ok);
    assert(valid.info.initial_pc == 0x80010000);
    assert(valid.info.initial_gp == 0x1000);
    assert(valid.info.load_address == 0x80010000);
    assert(valid.info.payload_size == 16);

    auto bad_magic = make_exe();
    bad_magic[0] = 'X';
    assert(!anps3::parse_psx_exe(bad_magic).ok);

    auto truncated = make_exe();
    truncated.resize(0x800 + 4);
    assert(!anps3::parse_psx_exe(truncated).ok);

    std::vector<std::uint8_t> short_file(32, 0);
    assert(!anps3::parse_psx_exe(short_file).ok);

    std::cout << "PS-X EXE parser tests passed\n";
    return 0;
}
