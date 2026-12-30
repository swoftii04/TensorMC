#pragma once

#include <string>
#include <string_view>

namespace amc {

enum class OpSys {
    Linux,
    Windows,
    OSX,
    FreeBSD,
    Other
};

inline constexpr OpSys kCurrentSystem = OpSys::Linux;
inline constexpr std::string_view kTargetAbi = "arm64-v8a";
inline constexpr std::string_view kTargetArch = "arm64";

OpSys opSysFromString(std::string_view name);
std::string opSysToString(OpSys os);

}
