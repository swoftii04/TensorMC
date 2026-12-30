#pragma once

#include "core/Json.h"

#include <cstdint>
#include <map>
#include <optional>
#include <string>
#include <vector>

namespace amc {

struct OAuthToken {
    int64_t iat = 0;
    int64_t exp = 0;
    std::string token;
    std::string refreshToken;
    std::map<std::string, std::string> extra;

    bool empty() const { return token.empty() && refreshToken.empty(); }
    JsonValue toJson() const;
    static OAuthToken fromJson(const JsonValue& obj);
};

struct AccountProfile {
    std::string id;
    std::string name;
    std::string skinUrl;
    std::string skinVariant = "CLASSIC";
};

struct AccountRecord {
    std::string type = "MSA";
    bool active = false;
    bool ownsMinecraft = false;
    bool canPlayMinecraft = false;
    OAuthToken msa;
    OAuthToken userToken;
    OAuthToken xboxApiToken;
    OAuthToken mojangServicesToken;
    OAuthToken yggdrasilToken;
    AccountProfile profile;

    std::string effectiveId() const;
    JsonValue toJsonV3() const;
    static std::optional<AccountRecord> fromJsonV3(const JsonValue& obj);
};

class AccountStore {
public:
    static constexpr int kFormatVersion = 3;

    bool load(const std::string& dataRoot);
    bool save(const std::string& dataRoot) const;

    const std::vector<AccountRecord>& accounts() const { return accounts_; }
    const AccountRecord* activeAccount() const;
    const AccountRecord* findByProfileId(const std::string& profileId) const;
    bool hasVerifiedMsaAccount() const;

    void upsertAccount(AccountRecord record);
    bool setActive(const std::string& profileId);
    bool removeAccount(const std::string& profileId);

    std::map<std::string, std::string> buildCensorMap(const AccountRecord* acc) const;
    JsonValue toPublicListJson() const;

private:
    std::vector<AccountRecord> accounts_;
};

}
