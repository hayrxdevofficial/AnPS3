#include "anps3/pkg.hpp"

#include <algorithm>
#include <limits>

namespace anps3 {
namespace {
std::uint16_t be16(const std::vector<std::uint8_t>& b, std::size_t p) noexcept {
    return static_cast<std::uint16_t>((static_cast<std::uint16_t>(b[p]) << 8) | b[p + 1]);
}
std::uint64_t be64(const std::vector<std::uint8_t>& b, std::size_t p) noexcept {
    std::uint64_t value = 0;
    for (std::size_t i = 0; i < 8; ++i) value = (value << 8) | b[p + i];
    return value;
}
std::string read_content_id(const std::vector<std::uint8_t>& b) {
    std::string result;
    result.reserve(0x30);
    for (std::size_t i = 0x30; i < 0x60; ++i) {
        const char c = static_cast<char>(b[i]);
        if (c == '\0') break;
        result.push_back(c);
    }
    while (!result.empty() && result.back() == ' ') result.pop_back();
    return result;
}
} // namespace

PkgParseResult parse_pkg_header(const std::vector<std::uint8_t>& bytes) noexcept {
    PkgParseResult result;
    if (bytes.size() < 0x80) {
        result.error = PkgParseError::TooSmall;
        return result;
    }
    if (bytes[0] != 0x7f || bytes[1] != 'P' || bytes[2] != 'K' || bytes[3] != 'G') {
        result.error = PkgParseError::InvalidMagic;
        return result;
    }

    const auto platform = be16(bytes, 0x06);
    if (platform != static_cast<std::uint16_t>(PkgPlatform::Ps3)) {
        result.error = PkgParseError::UnsupportedPlatform;
        return result;
    }

    result.info.revision = be16(bytes, 0x04);
    result.info.platform = PkgPlatform::Ps3;
    // These fields are common to the PS3 package header layout.
    result.info.declaredSize = be64(bytes, 0x18);
    result.info.dataOffset = be64(bytes, 0x20);
    result.info.dataSize = be64(bytes, 0x28);
    result.info.contentId = read_content_id(bytes);

    if (result.info.declaredSize != 0 && result.info.declaredSize > bytes.size()) {
        result.error = PkgParseError::InvalidDeclaredSize;
        return result;
    }
    const std::uint64_t effectiveSize = result.info.declaredSize == 0
        ? static_cast<std::uint64_t>(bytes.size()) : result.info.declaredSize;
    if (result.info.dataOffset > effectiveSize ||
        result.info.dataSize > effectiveSize - result.info.dataOffset) {
        result.error = PkgParseError::InvalidDataRange;
        return result;
    }
    return result;
}

} // namespace anps3
