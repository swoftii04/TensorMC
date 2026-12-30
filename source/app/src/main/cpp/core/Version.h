#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace amc {

class Version {
public:
    Version() = default;
    explicit Version(std::string str);

    bool operator<(const Version& other) const;
    bool operator<=(const Version& other) const;
    bool operator>(const Version& other) const;
    bool operator>=(const Version& other) const;
    bool operator==(const Version& other) const;
    bool operator!=(const Version& other) const;

    const std::string& toString() const { return raw_; }
    bool empty() const { return raw_.empty(); }

private:
    struct Section {
        std::string full;
        uint64_t num = 0;
        std::string text;
        bool hasNum = false;

        explicit Section(std::string s);
        bool operator==(const Section& o) const;
        bool operator!=(const Section& o) const { return !(*this == o); }
        bool operator<(const Section& o) const;
        bool operator>(const Section& o) const { return o < *this; }
    };

    void parse();

    std::string raw_;
    std::vector<Section> sections_;
};

}
