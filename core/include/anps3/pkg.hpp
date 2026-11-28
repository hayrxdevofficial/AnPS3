#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace anps3 {

enum class PkgPlatform : std::uint16_t {
    Ps3 = 1,
    Psp = 2,
    Unknown = 0xffff
};

struct PkgInfo {
    std::uint16_t revision = 0;
    PkgPlatform platform = PkgPlatform::Unknown;
    std::uint64_t declaredSize = 0;
    std::uint64_t dataOffset = 0;
    std::uint64_t dataSize = 0;
    std::string contentId;
};

enum class PkgParseError {
    None,
    TooSmall,
    InvalidMagic,
    UnsupportedPlatform,
    InvalidDeclaredSize,
    InvalidDataRange
};

struct PkgParseResult {
    PkgParseError error = PkgParseError::None;
    PkgInfo info;
    explicit operator bool() const noexcept { return error == PkgParseError::None; }
};

// Parses the public PS3 PKG header only. This does not decrypt or install content.
PkgParseResult parse_pkg_header(const std::vector<std::uint8_t>& bytes) noexcept;

} // namespace anps3
