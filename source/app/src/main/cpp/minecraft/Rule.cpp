#include "minecraft/Rule.h"

namespace amc {

RuleAction Rule::evaluate() const {
    if (hasFeatureConstraint) return RuleAction::Defer;
    if (osName.has_value() && *osName != kCurrentSystem) return RuleAction::Defer;
    if (!osArch.empty()) {
        if (osArch != "arm64" && osArch != "aarch64" && osArch != "arm64-v8a") {
            return RuleAction::Defer;
        }
    }
    return action;
}

JsonValue Rule::toJson() const {
    JsonValue obj = JsonValue::object();
    obj["action"] = (action == RuleAction::Allow) ? "allow" : "disallow";
    if (osName.has_value() || !osArch.empty()) {
        JsonValue osObj = JsonValue::object();
        if (osName.has_value()) osObj["name"] = opSysToString(*osName);
        if (!osArch.empty()) osObj["arch"] = osArch;
        obj["os"] = std::move(osObj);
    }
    return obj;
}

std::vector<Rule> parseRules(const JsonValue& obj) {
    std::vector<Rule> out;
    if (!obj.isObject() || !obj.contains("rules")) return out;
    const auto& arr = obj.at("rules");
    if (!arr.isArray()) return out;
    for (const auto& item : arr.asArray()) {
        if (!item.isObject()) continue;
        Rule r;
        const auto& act = item.at("action").asString();
        r.action = (act == "disallow") ? RuleAction::Disallow : RuleAction::Allow;
        if (item.contains("os") && item.at("os").isObject()) {
            const auto& osObj = item.at("os");
            if (osObj.contains("name") && osObj.at("name").isString()) {
                r.osName = opSysFromString(osObj.at("name").asString());
            }
            if (osObj.contains("arch") && osObj.at("arch").isString()) {
                r.osArch = osObj.at("arch").asString();
            }
        }
        if (item.contains("features") && item.at("features").isObject()) {
            r.hasFeatureConstraint = true;
        }
        out.push_back(std::move(r));
    }
    return out;
}

bool evaluateRules(const std::vector<Rule>& rules) {
    if (rules.empty()) return true;
    RuleAction res = RuleAction::Disallow;
    for (const auto& r : rules) {
        RuleAction step = r.evaluate();
        if (step != RuleAction::Defer) res = step;
    }
    return res == RuleAction::Allow;
}

}
