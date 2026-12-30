#pragma once

#include <cstdint>
#include <map>
#include <string>
#include <string_view>

namespace amc {

class IniFile {
public:
    bool loadFile(const std::string& path);
    bool loadString(std::string_view content);
    bool saveFile(const std::string& path) const;
    std::string serialize() const;

    bool contains(std::string_view key) const;
    std::string getString(std::string_view key, std::string_view def = {}) const;
    int64_t getInt(std::string_view key, int64_t def = 0) const;
    bool getBool(std::string_view key, bool def = false) const;

    void setString(std::string key, std::string value);
    void setInt(std::string key, int64_t value);
    void setBool(std::string key, bool value);
    void remove(std::string_view key);

    const std::map<std::string, std::string, std::less<>>& entries() const { return entries_; }

    static std::string escape(std::string_view orig);
    static std::string unescape(std::string_view orig);

private:
    std::map<std::string, std::string, std::less<>> entries_;
};

}
