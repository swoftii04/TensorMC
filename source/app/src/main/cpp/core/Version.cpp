#include "core/Version.h"

#include <algorithm>
#include <cctype>

namespace amc {

Version::Section::Section(std::string s) : full(std::move(s)) {
    size_t i = 0;
    while (i < full.size() && std::isdigit(static_cast<unsigned char>(full[i]))) {
        hasNum = true;
        num = num * 10 + static_cast<uint64_t>(full[i] - '0');
        ++i;
    }
    text = full.substr(i);
}

bool Version::Section::operator==(const Section& o) const {
    if (hasNum != o.hasNum) return false;
    if (hasNum && num != o.num) return false;
    return text == o.text;
}

bool Version::Section::operator<(const Section& o) const {
    if (hasNum && o.hasNum) {
        if (num != o.num) return num < o.num;
        if (text.empty() && !o.text.empty()) return false;
        if (!text.empty() && o.text.empty()) return true;
        return text < o.text;
    }
    if (hasNum != o.hasNum) return hasNum;
    return full < o.full;
}

Version::Version(std::string str) : raw_(std::move(str)) {
    parse();
}

void Version::parse() {
    sections_.clear();
    if (raw_.empty()) return;
    size_t start = 0;
    while (start <= raw_.size()) {
        size_t dot = raw_.find('.', start);
        if (dot == std::string::npos) {
            sections_.emplace_back(raw_.substr(start));
            break;
        }
        sections_.emplace_back(raw_.substr(start, dot - start));
        start = dot + 1;
    }
}

bool Version::operator<(const Version& other) const {
    const size_t n = std::max(sections_.size(), other.sections_.size());
    const Section zero("0");
    for (size_t i = 0; i < n; ++i) {
        const Section& a = i < sections_.size() ? sections_[i] : zero;
        const Section& b = i < other.sections_.size() ? other.sections_[i] : zero;
        if (a != b) return a < b;
    }
    return false;
}

bool Version::operator<=(const Version& other) const {
    return *this < other || *this == other;
}

bool Version::operator>(const Version& other) const {
    return other < *this;
}

bool Version::operator>=(const Version& other) const {
    return !(*this < other);
}

bool Version::operator==(const Version& other) const {
    const size_t n = std::max(sections_.size(), other.sections_.size());
    const Section zero("0");
    for (size_t i = 0; i < n; ++i) {
        const Section& a = i < sections_.size() ? sections_[i] : zero;
        const Section& b = i < other.sections_.size() ? other.sections_[i] : zero;
        if (a != b) return false;
    }
    return true;
}

bool Version::operator!=(const Version& other) const {
    return !(*this == other);
}

}
