#include "minecraft/OpSys.h"

namespace amc {

OpSys opSysFromString(std::string_view name) {
    if (name == "linux" || name == "android") return OpSys::Linux;
    if (name == "windows") return OpSys::Windows;
    if (name == "osx") return OpSys::OSX;
    if (name == "freebsd") return OpSys::FreeBSD;
    return OpSys::Other;
}

std::string opSysToString(OpSys os) {
    switch (os) {
        case OpSys::Linux: return "linux";
        case OpSys::Windows: return "windows";
        case OpSys::OSX: return "osx";
        case OpSys::FreeBSD: return "freebsd";
        default: return "other";
    }
}

}
