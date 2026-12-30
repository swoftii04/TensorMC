#pragma once

#include <string>

namespace amc {

class TarXzArchive {
public:
    static bool extractTarXz(const std::string& xzPath, const std::string& destDir, std::string* error = nullptr);
    static bool extractTar(const std::string& tarPath, const std::string& destDir, std::string* error = nullptr);
};

}
