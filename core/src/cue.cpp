#include "anps3/cue.hpp"

#include <algorithm>
#include <cctype>
#include <sstream>

namespace anps3 {
namespace {

std::string trim(std::string value) {
    const auto first = value.find_first_not_of(" \t\r");
    if (first == std::string::npos) return {};
    const auto last = value.find_last_not_of(" \t\r");
    return value.substr(first, last - first + 1);
}

std::string upper(std::string value) {
    std::transform(value.begin(), value.end(), value.begin(),
        [](unsigned char c) { return static_cast<char>(std::toupper(c)); });
    return value;
}

bool safe_relative_file(const std::string& name) {
    if (name.empty() || name.front() == '/' || name.front() == '\\') return false;
    if (name.find(':') != std::string::npos) return false;
    std::stringstream parts(name);
    std::string part;
    while (std::getline(parts, part, '/')) if (part == "..") return false;
    std::stringstream backslash_parts(name);
    while (std::getline(backslash_parts, part, '\\')) if (part == "..") return false;
    return true;
}

bool parse_msf(const std::string& value, unsigned& frames) {
    unsigned mm = 0, ss = 0, ff = 0;
    char c1 = 0, c2 = 0;
    std::istringstream in(value);
    if (!(in >> mm >> c1 >> ss >> c2 >> ff) || c1 != ':' || c2 != ':' ||
        ss >= 60 || ff >= 75) return false;
    frames = (mm * 60u + ss) * 75u + ff;
    return true;
}

} // namespace

CueParseResult parse_cue_sheet(const std::string& text) {
    CueParseResult result;
    std::istringstream input(text);
    std::string line;
    bool saw_file = false;
    bool saw_track = false;

    while (std::getline(input, line)) {
        line = trim(line);
        if (line.empty()) continue;
        std::istringstream row(line);
        std::string command;
        row >> command;
        command = upper(command);

        if (command == "REM" || command == "TITLE" || command == "PERFORMER" ||
            command == "SONGWRITER" || command == "CATALOG" || command == "ISRC" ||
            command == "FLAGS" || command == "PREGAP" || command == "POSTGAP") {
            continue;
        }

        if (command == "FILE") {
            if (saw_file) {
                result.error = "Multiple FILE entries are not supported yet";
                return result;
            }
            std::string rest;
            std::getline(row, rest);
            rest = trim(rest);
            if (rest.size() < 3 || rest.front() != '"') {
                result.error = "CUE FILE name must be quoted";
                return result;
            }
            const auto quote = rest.find('"', 1);
            if (quote == std::string::npos) {
                result.error = "Unclosed CUE FILE name";
                return result;
            }
            result.info.file_name = rest.substr(1, quote - 1);
            std::istringstream tail(trim(rest.substr(quote + 1)));
            tail >> result.info.file_type;
            result.info.file_type = upper(result.info.file_type);
            if (!safe_relative_file(result.info.file_name)) {
                result.error = "CUE FILE path must be a safe relative path";
                return result;
            }
            if (result.info.file_type != "BINARY") {
                result.error = "Only BINARY CUE images are supported";
                return result;
            }
            saw_file = true;
        } else if (command == "TRACK") {
            unsigned number = 0;
            std::string mode;
            if (!(row >> number >> mode) || number == 0 || number > 99) {
                result.error = "Invalid TRACK declaration";
                return result;
            }
            if (!saw_file) {
                result.error = "TRACK appears before FILE";
                return result;
            }
            if (!result.info.tracks.empty() &&
                number <= result.info.tracks.back().number) {
                result.error = "Track numbers must be strictly increasing";
                return result;
            }
            result.info.tracks.push_back({number, upper(mode), 0});
            saw_track = true;
        } else if (command == "INDEX") {
            unsigned index = 0;
            std::string timestamp;
            if (!(row >> index >> timestamp) || index > 99 || !saw_track) {
                result.error = "Invalid INDEX declaration";
                return result;
            }
            unsigned frames = 0;
            if (!parse_msf(timestamp, frames)) {
                result.error = "Invalid INDEX 01 timestamp";
                return result;
            }
            if (index == 1) {
                auto& track = result.info.tracks.back();
                if (track.index01_frames != 0) {
                    result.error = "Duplicate INDEX 01";
                    return result;
                }
                track.index01_frames = frames;
            }
        } else {
            result.error = "Unsupported CUE directive: " + command;
            return result;
        }
    }

    if (!saw_file || result.info.tracks.empty()) {
        result.error = "CUE sheet must contain FILE and TRACK entries";
        return result;
    }
    for (const auto& track : result.info.tracks) {
        if (track.mode != "MODE1/2048" && track.mode != "MODE1/2352" &&
            track.mode != "MODE2/2336" && track.mode != "MODE2/2352" &&
            track.mode != "AUDIO") {
            result.error = "Unsupported track mode: " + track.mode;
            return result;
        }
    }
    result.ok = true;
    return result;
}

} // namespace anps3
