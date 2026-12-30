#pragma once

#include "core/Json.h"
#include "minecraft/OpSys.h"

#include <optional>
#include <string>
#include <vector>

namespace amc {

enum class RuleAction {
    Allow,
    Disallow,
    Defer
};

struct Rule {
    RuleAction action = RuleAction::Allow;
    std::optional<OpSys> osName;
    std::string osArch;
    bool hasFeatureConstraint = false;

    RuleAction evaluate() const;
    JsonValue toJson() const;
};

std::vector<Rule> parseRules(const JsonValue& obj);
bool evaluateRules(const std::vector<Rule>& rules);

}
