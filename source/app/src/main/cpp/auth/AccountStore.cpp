#include "auth/AccountStore.h"
#include "core/FileSystem.h"

#include <algorithm>

namespace amc {

JsonValue OAuthToken::toJson() const {
    JsonValue obj = JsonValue::object();
    if (iat > 0) obj["iat"] = iat;
    if (exp > 0) obj["exp"] = exp;
    if (!token.empty()) obj["token"] = token;
    if (!refreshToken.empty()) obj["refresh_token"] = refreshToken;
    if (!extra.empty()) {
        JsonValue ex = JsonValue::object();
        for (const auto& [k, v] : extra) ex[k] = v;
        obj["extra"] = std::move(ex);
    }
    return obj;
}

OAuthToken OAuthToken::fromJson(const JsonValue& obj) {
    OAuthToken t;
    if (!obj.isObject()) return t;
    t.iat = obj.at("iat").asInt(0);
    t.exp = obj.at("exp").asInt(0);
    t.token = obj.at("token").asString();
    t.refreshToken = obj.at("refresh_token").asString();
    if (obj.at("extra").isObject()) {
        for (const auto& [k, v] : obj.at("extra").asObject()) {
            if (v.isString()) t.extra[k] = v.asString();
        }
    }
    return t;
}

std::string AccountRecord::effectiveId() const {
    if (!profile.id.empty()) return profile.id;
    return profile.name;
}

JsonValue AccountRecord::toJsonV3() const {
    JsonValue obj = JsonValue::object();
    obj["type"] = type;
    if (active) obj["active"] = true;
    if (!msa.empty()) obj["msa"] = msa.toJson();
    if (!userToken.empty()) obj["utoken"] = userToken.toJson();
    if (!xboxApiToken.empty()) obj["xrp-main"] = xboxApiToken.toJson();
    if (!mojangServicesToken.empty()) obj["xrp-mc"] = mojangServicesToken.toJson();
    if (!yggdrasilToken.empty()) obj["ygg"] = yggdrasilToken.toJson();

    if (!profile.id.empty() || !profile.name.empty()) {
        JsonValue prof = JsonValue::object();
        prof["id"] = profile.id;
        prof["name"] = profile.name;
        JsonValue skin = JsonValue::object();
        skin["id"] = "";
        skin["url"] = profile.skinUrl;
        skin["variant"] = profile.skinVariant;
        prof["skin"] = std::move(skin);
        prof["capes"] = JsonValue::array();
        obj["profile"] = std::move(prof);
    }

    JsonValue ent = JsonValue::object();
    ent["ownsMinecraft"] = ownsMinecraft;
    ent["canPlayMinecraft"] = canPlayMinecraft;
    obj["entitlement"] = std::move(ent);
    return obj;
}

std::optional<AccountRecord> AccountRecord::fromJsonV3(const JsonValue& obj) {
    if (!obj.isObject()) return std::nullopt;
    std::string t = obj.at("type").asString();
    if (t != "MSA" && t != "Offline") return std::nullopt;
    AccountRecord r;
    r.type = std::move(t);
    r.active = obj.at("active").asBool(false);
    r.msa = OAuthToken::fromJson(obj.at("msa"));
    r.userToken = OAuthToken::fromJson(obj.at("utoken"));
    r.xboxApiToken = OAuthToken::fromJson(obj.at("xrp-main"));
    r.mojangServicesToken = OAuthToken::fromJson(obj.at("xrp-mc"));
    r.yggdrasilToken = OAuthToken::fromJson(obj.at("ygg"));
    if (obj.at("profile").isObject()) {
        const auto& prof = obj.at("profile");
        r.profile.id = prof.at("id").asString();
        r.profile.name = prof.at("name").asString();
        if (prof.at("skin").isObject()) {
            r.profile.skinUrl = prof.at("skin").at("url").asString();
            r.profile.skinVariant = prof.at("skin").at("variant").asString("CLASSIC");
        }
    }
    if (obj.at("entitlement").isObject()) {
        r.ownsMinecraft = obj.at("entitlement").at("ownsMinecraft").asBool(false);
        r.canPlayMinecraft = obj.at("entitlement").at("canPlayMinecraft").asBool(false);
    }
    return r;
}

bool AccountStore::load(const std::string& dataRoot) {
    accounts_.clear();
    std::string path = fs::joinPath(dataRoot, "accounts.json");
    if (!fs::exists(path)) return true;
    auto doc = JsonValue::parseFile(path);
    if (!doc || !doc->isObject()) return false;
    if (doc->at("formatVersion").asInt(-1) != kFormatVersion) return false;
    const auto& arr = doc->at("accounts");
    if (!arr.isArray()) return false;
    for (const auto& item : arr.asArray()) {
        if (auto rec = AccountRecord::fromJsonV3(item)) {
            accounts_.push_back(std::move(*rec));
        }
    }
    return true;
}

bool AccountStore::save(const std::string& dataRoot) const {
    JsonValue root = JsonValue::object();
    root["formatVersion"] = kFormatVersion;
    JsonValue arr = JsonValue::array();
    for (const auto& acc : accounts_) arr.push(acc.toJsonV3());
    root["accounts"] = std::move(arr);
    return JsonValue::writeFile(fs::joinPath(dataRoot, "accounts.json"), root, true);
}

const AccountRecord* AccountStore::activeAccount() const {
    for (const auto& acc : accounts_) {
        if (acc.active) return &acc;
    }
    return accounts_.empty() ? nullptr : &accounts_.front();
}

const AccountRecord* AccountStore::findByProfileId(const std::string& profileId) const {
    for (const auto& acc : accounts_) {
        if (acc.effectiveId() == profileId) return &acc;
    }
    return nullptr;
}

bool AccountStore::hasVerifiedMsaAccount() const {
    for (const auto& acc : accounts_) {
        if (acc.type == "MSA" && acc.ownsMinecraft && acc.canPlayMinecraft && !acc.profile.id.empty()) {
            return true;
        }
    }
    return false;
}

void AccountStore::upsertAccount(AccountRecord record) {
    bool makeActive = record.active || accounts_.empty();
    if (makeActive) {
        for (auto& a : accounts_) a.active = false;
        record.active = true;
    }
    for (auto& a : accounts_) {
        if (a.effectiveId() == record.effectiveId()) {
            if (record.type == a.type && record.msa.empty() && !a.msa.empty()) {
                record.msa = a.msa;
                record.userToken = a.userToken;
                record.xboxApiToken = a.xboxApiToken;
                record.mojangServicesToken = a.mojangServicesToken;
                record.yggdrasilToken = a.yggdrasilToken;
                record.ownsMinecraft = a.ownsMinecraft;
                record.canPlayMinecraft = a.canPlayMinecraft;
            } else if (record.type == a.type &&
                       !a.profile.skinUrl.empty() &&
                       a.profile.skinUrl.rfind("http", 0) != 0 &&
                       fs::exists(a.profile.skinUrl) &&
                       (record.profile.skinUrl.empty() || record.profile.skinUrl.rfind("http", 0) == 0)) {
                record.profile.skinUrl = a.profile.skinUrl;
                record.profile.skinVariant = a.profile.skinVariant;
            }
            a = std::move(record);
            return;
        }
    }
    accounts_.push_back(std::move(record));
}

bool AccountStore::setActive(const std::string& profileId) {
    bool found = false;
    for (auto& a : accounts_) {
        if (a.effectiveId() == profileId) {
            a.active = true;
            found = true;
        } else {
            a.active = false;
        }
    }
    return found;
}

bool AccountStore::removeAccount(const std::string& profileId) {
    auto it = std::remove_if(accounts_.begin(), accounts_.end(), [&](const AccountRecord& a) {
        return a.effectiveId() == profileId;
    });
    if (it == accounts_.end()) return false;
    bool wasActive = it->active;
    accounts_.erase(it, accounts_.end());
    if (wasActive && !accounts_.empty()) accounts_.front().active = true;
    return true;
}

std::map<std::string, std::string> AccountStore::buildCensorMap(const AccountRecord* acc) const {
    std::map<std::string, std::string> map;
    if (!acc) return map;
    auto add = [&](const std::string& secret, const char* label) {
        if (!secret.empty()) map[secret] = label;
    };
    add(acc->yggdrasilToken.token, "<ACCESS TOKEN>");
    add(acc->msa.token, "<MSA TOKEN>");
    add(acc->msa.refreshToken, "<MSA REFRESH TOKEN>");
    add(acc->userToken.token, "<XBOX TOKEN>");
    add(acc->mojangServicesToken.token, "<MOJANG XSTS TOKEN>");
    add(acc->profile.id, "<PROFILE ID>");
    return map;
}

JsonValue AccountStore::toPublicListJson() const {
    JsonValue arr = JsonValue::array();
    for (const auto& a : accounts_) {
        JsonValue item = JsonValue::object();
        item["type"] = a.type;
        item["active"] = a.active;
        item["profileId"] = a.profile.id;
        item["profileName"] = a.profile.name;
        item["skinUrl"] = a.profile.skinUrl;
        item["skinVariant"] = a.profile.skinVariant;
        item["ownsMinecraft"] = a.ownsMinecraft;
        item["canPlayMinecraft"] = a.canPlayMinecraft;
        item["yggExp"] = a.yggdrasilToken.exp;
        item["hasRefreshToken"] = !a.msa.refreshToken.empty();
        arr.push(std::move(item));
    }
    return arr;
}

}
