#include "anps3/cue.hpp"

#include <cassert>
#include <iostream>
#include <string>

int main() {
    const std::string cue =
        "FILE \"Resident Evil.bin\" BINARY\n"
        "  TRACK 01 MODE2/2352\n"
        "    INDEX 00 00:00:00\n"
        "    INDEX 01 00:02:00\n"
        "  TRACK 02 AUDIO\n"
        "    INDEX 01 12:34:56\n";
    const auto parsed = anps3::parse_cue_sheet(cue);
    assert(parsed.ok);
    assert(parsed.info.file_name == "Resident Evil.bin");
    assert(parsed.info.file_type == "BINARY");
    assert(parsed.info.tracks.size() == 2);
    assert(parsed.info.tracks[0].number == 1);
    assert(parsed.info.tracks[0].mode == "MODE2/2352");
    assert(parsed.info.tracks[0].index01_frames == 150);
    assert(parsed.info.tracks[1].index01_frames == (12u * 60u + 34u) * 75u + 56u);

    assert(!anps3::parse_cue_sheet("FILE \"../outside.bin\" BINARY\nTRACK 01 MODE2/2352\nINDEX 01 00:00:00\n").ok);
    assert(!anps3::parse_cue_sheet("FILE \"disc.bin\" WAVE\nTRACK 01 AUDIO\nINDEX 01 00:00:00\n").ok);
    assert(!anps3::parse_cue_sheet("TRACK 01 MODE2/2352\nINDEX 01 00:00:00\n").ok);
    assert(!anps3::parse_cue_sheet("FILE \"disc.bin\" BINARY\nTRACK 01 MODE2/2352\nINDEX 01 00:75:00\n").ok);

    std::cout << "CUE parser tests passed\n";
    return 0;
}
