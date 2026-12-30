#include "core/IniFile.h"
#include "core/FileSystem.h"

#include <algorithm>
#include <cctype>
#include <cstdlib>

namespace amc {

namespace {

std::string_view trimView(std::string_view s) {
    while (!s.empty() && std::isspace(static_cast<unsigned char>(s.front()))) s.remove_prefix(1);
    while (!s.empty() && std::isspace(static_cast<unsigned char>(s.back()))) s.remove_suffix(1);
    return s;
}

}

std::string IniFile::unescape(std::string_view orig) {
    std::string out;
    out.reserve(orig.size());
    bool escaped = false;
    for (char c : orig) {
        if (escaped) {
            if (c == 'n') out.push_back('\n');
            else if (c == 't') out.push_back('\t');
            else if (c == '#') out.push_back('#');
            else out.push_back(c);
            escaped = false;
        } else if (c == '\\') {
            escaped = true;
        } else {
            out.push_back(c);
        }
    }
    return out;
}

std::string IniFile::escape(std::string_view orig) {
    std::string out;
    out.reserve(orig.size());
    for (char c : orig) {
        if (c == '\n') out += "\\n";
        else if (c == '\t') out += "\\t";
        else if (c == '\\') out += "\\\\";
        else if (c == '#') out += "\\#";
        else out.push_back(c);
    }
    return out;
}

bool IniFile::loadFile(const std::string& path) {
    auto content = fs::readTextFile(path);
    if (!content) return false;
    return loadString(*content);
}

bool IniFile::loadString(std::string_view content) {
    size_t pos = 0;
    while (pos <= content.size()) {
        size_t nl = content.find('\n', pos);
        std::string_view raw = (nl == std::string_view::npos)
            ? content.substr(pos)
            : content.substr(pos, nl - pos);
        if (!raw.empty() && raw.back() == '\r') raw.remove_suffix(1);

        std::string_view line = raw;
        for (size_t i = 0; i < line.size(); ++i) {
            if (line[i] == '#' && (i == 0 || line[i - 1] != '\\')) {
                line = trimView(line.substr(0, i));
                break;
            }
        }

        size_t eq = line.find('=');
        if (eq != std::string_view::npos) {
            std::string_view key = trimView(line.substr(0, eq));
            std::string_view val = trimView(line.substr(eq + 1));
            if (!key.empty()) {
                entries_[std::string(key)] = unescape(val);
            }
        }

        if (nl == std::string_view::npos) break;
        pos = nl + 1;
    }
    return true;
}

std::string IniFile::serialize() const {
    std::string out;
    for (const auto& [k, v] : entries_) {
        out += k;
        out.push_back('=');
        out += escape(v);
        out.push_back('\n');
    }
    return out;
}

bool IniFile::saveFile(const std::string& path) const {
    return fs::writeAtomic(path, serialize());
}

bool IniFile::contains(std::string_view key) const {
    return entries_.find(key) != entries_.end();
}

std::string IniFile::getString(std::string_view key, std::string_view def) const {
    auto it = entries_.find(key);
    return it == entries_.end() ? std::string(def) : it->second;
}

int64_t IniFile::getInt(std::string_view key, int64_t def) const {
    auto it = entries_.find(key);
    if (it == entries_.end() || it->second.empty()) return def;
    char* end = nullptr;
    long long v = std::strtoll(it->second.c_str(), &end, 10);
    return (end != it->second.c_str() && *end == '\0') ? static_cast<int64_t>(v) : def;
}

bool IniFile::getBool(std::string_view key, bool def) const {
    auto it = entries_.find(key);
    if (it == entries_.end()) return def;
    std::string lower = it->second;
    std::transform(lower.begin(), lower.end(), lower.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    if (lower == "true" || lower == "1" || lower == "yes") return true;
    if (lower == "false" || lower == "0" || lower == "no") return false;
    return def;
}

void IniFile::setString(std::string key, std::string value) {
    entries_.insert_or_assign(std::move(key), std::move(value));
}

void IniFile::setInt(std::string key, int64_t value) {
    entries_.insert_or_assign(std::move(key), std::to_string(value));
}

void IniFile::setBool(std::string key, bool value) {
    entries_.insert_or_assign(std::move(key), value ? "true" : "false");
}

void IniFile::remove(std::string_view key) {
    auto it = entries_.find(key);
    if (it != entries_.end()) entries_.erase(it);
}

}
