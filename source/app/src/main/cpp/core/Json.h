#pragma once

#include <cstdint>
#include <map>
#include <optional>
#include <string>
#include <string_view>
#include <variant>
#include <vector>

namespace amc {

class JsonValue {
public:
    using Array = std::vector<JsonValue>;
    using Object = std::map<std::string, JsonValue, std::less<>>;
    using Storage = std::variant<std::nullptr_t, bool, int64_t, double, std::string, Array, Object>;

    JsonValue() : data_(nullptr) {}
    JsonValue(std::nullptr_t) : data_(nullptr) {}
    JsonValue(bool v) : data_(v) {}
    JsonValue(int v) : data_(static_cast<int64_t>(v)) {}
    JsonValue(int64_t v) : data_(v) {}
    JsonValue(double v) : data_(v) {}
    JsonValue(const char* v) : data_(std::string(v ? v : "")) {}
    JsonValue(std::string v) : data_(std::move(v)) {}
    JsonValue(std::string_view v) : data_(std::string(v)) {}
    JsonValue(Array v) : data_(std::move(v)) {}
    JsonValue(Object v) : data_(std::move(v)) {}

    static JsonValue object() { return JsonValue(Object{}); }
    static JsonValue array() { return JsonValue(Array{}); }

    bool isNull() const { return std::holds_alternative<std::nullptr_t>(data_); }
    bool isBool() const { return std::holds_alternative<bool>(data_); }
    bool isInt() const { return std::holds_alternative<int64_t>(data_); }
    bool isDouble() const { return std::holds_alternative<double>(data_); }
    bool isNumber() const { return isInt() || isDouble(); }
    bool isString() const { return std::holds_alternative<std::string>(data_); }
    bool isArray() const { return std::holds_alternative<Array>(data_); }
    bool isObject() const { return std::holds_alternative<Object>(data_); }

    bool asBool(bool def = false) const;
    int64_t asInt(int64_t def = 0) const;
    double asDouble(double def = 0.0) const;
    const std::string& asString() const;
    std::string asString(std::string_view def) const;
    const Array& asArray() const;
    Array& asArray();
    const Object& asObject() const;
    Object& asObject();

    bool contains(std::string_view key) const;
    const JsonValue& at(std::string_view key) const;
    JsonValue& operator[](const std::string& key);
    void push(JsonValue v);

    std::string dump(bool pretty = false, int indent = 0) const;

    static std::optional<JsonValue> parse(std::string_view input, std::string* error = nullptr);
    static std::optional<JsonValue> parseFile(const std::string& path, std::string* error = nullptr);
    static bool writeFile(const std::string& path, const JsonValue& value, bool pretty = true);

private:
    void dumpImpl(std::string& out, bool pretty, int indent) const;
    Storage data_;
};

}
