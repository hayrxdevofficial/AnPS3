#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace anps3 {

struct CueTrack {
    unsigned number = 0;
    std::string mode;
    unsigned index01_frames = 0;
};

struct CueSheetInfo {
    std::string file_name;
    std::string file_type;
    std::vector<CueTrack> tracks;
};

struct CueParseResult {
    bool ok = false;
    CueSheetInfo info{};
    std::string error;
};

// Parses a single-BIN CUE descriptor. It does not load copyrighted content,
// decrypt discs, or emulate the PS1 CD-ROM hardware.
CueParseResult parse_cue_sheet(const std::string& text);

} // namespace anps3
