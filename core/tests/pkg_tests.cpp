#include "anps3/pkg.hpp"

#include <cassert>
#include <cstdint>
#include <iostream>
#include <vector>

using namespace anps3;

static void put16(std::vector<std::uint8_t>& b, std::size_t p, std::uint16_t v) {
    b[p] = static_cast<std::uint8_t>(v >> 8);
    b[p + 1] = static_cast<std::uint8_t>(v);
}
static void put64(std::vector<std::uint8_t>& b, std::size_t p, std::uint64_t v) {
    for (int i = 7; i >= 0; --i) {
        b[p + static_cast<std::size_t>(7 - i)] = static_cast<std::uint8_t>(v >> (i * 8));
    }
}
static std::vector<std::uint8_t> make_pkg() {
    std::vector<std::uint8_t> b(0x100, 0);
    b[0] = 0x7f; b[1] = 'P'; b[2] = 'K'; b[3] = 'G';
    put16(b, 0x04, 0x8000);
    put16(b, 0x06, 1);
    put64(b, 0x18, b.size());
    put64(b, 0x20, 0x80);
    put64(b, 0x28, 0x80);
    const char id[] = "UP0001-TEST00001_00-ANPS3TESTPACKAGE";
    for (std::size_t i = 0; i < sizeof(id) - 1; ++i) b[0x30 + i] = static_cast<std::uint8_t>(id[i]);
    return b;
}
int main() {
    auto bytes = make_pkg();
    auto parsed = parse_pkg_header(bytes);
    assert(parsed);
    assert(parsed.info.platform == PkgPlatform::Ps3);
    assert(parsed.info.revision == 0x8000);
    assert(parsed.info.declaredSize == bytes.size());
    assert(parsed.info.dataOffset == 0x80);
    assert(parsed.info.dataSize == 0x80);
    assert(parsed.info.contentId.find("UP0001-TEST00001") == 0);

    auto badMagic = bytes;
    badMagic[0] = 0;
    assert(parse_pkg_header(badMagic).error == PkgParseError::InvalidMagic);

    auto badRange = bytes;
    put64(badRange, 0x28, 0x1000);
    assert(parse_pkg_header(badRange).error == PkgParseError::InvalidDataRange);

    std::vector<std::uint8_t> shortFile(12, 0);
    assert(parse_pkg_header(shortFile).error == PkgParseError::TooSmall);
    std::cout << "AnPS3 PKG header tests passed\n";
}
