#include "core/Json.h"
#include "core/FileSystem.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>

namespace amc {

namespace {

const std::string kEmptyString;
const JsonValue::Array kEmptyArray;
const JsonValue::Object kEmptyObject;
const JsonValue kNullValue;

void escapeJsonString(std::string_view s, std::string& out) {
    out.push_back('"');
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
                break;
        }
    }
    out.push_back('"');
}

void appendUtf8(uint32_t cp, std::string& out) {
    if (cp <= 0x7F) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | ((cp >> 6) & 0x1F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | ((cp >> 12) & 0x0F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0x10FFFF) {
        out.push_back(static_cast<char>(0xF0 | ((cp >> 18) & 0x07)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
}

class Parser {
public:
    explicit Parser(std::string_view in) : in_(in) {}

    std::optional<JsonValue> parseRoot() {
        skipWs();
        auto v = parseValue();
        if (!v) return std::nullopt;
        skipWs();
        if (pos_ != in_.size()) {
            err_ = "trailing characters";
            return std::nullopt;
        }
        return v;
    }

    const std::string& error() const { return err_; }

private:
    void skipWs() {
        while (pos_ < in_.size()) {
            char c = in_[pos_];
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                ++pos_;
            } else {
                break;
            }
        }
    }

    std::optional<JsonValue> parseValue() {
        skipWs();
        if (pos_ >= in_.size()) {
            err_ = "unexpected eof";
            return std::nullopt;
        }
        char c = in_[pos_];
        if (c == '{') return parseObject();
        if (c == '[') return parseArray();
        if (c == '"') {
            auto s = parseString();
            if (!s) return std::nullopt;
            return JsonValue(std::move(*s));
        }
        if (c == 't') return parseLiteral("true", JsonValue(true));
        if (c == 'f') return parseLiteral("false", JsonValue(false));
        if (c == 'n') return parseLiteral("null", JsonValue(nullptr));
        if (c == '-' || (c >= '0' && c <= '9')) return parseNumber();
        err_ = "unexpected character";
        return std::nullopt;
    }

    std::optional<JsonValue> parseLiteral(std::string_view lit, JsonValue val) {
        if (in_.substr(pos_, lit.size()) == lit) {
            pos_ += lit.size();
            return val;
        }
        err_ = "invalid literal";
        return std::nullopt;
    }

    std::optional<uint32_t> parseHex4() {
        if (pos_ + 4 > in_.size()) return std::nullopt;
        uint32_t v = 0;
        for (int i = 0; i < 4; ++i) {
            char c = in_[pos_++];
            v <<= 4;
            if (c >= '0' && c <= '9') v |= static_cast<uint32_t>(c - '0');
            else if (c >= 'a' && c <= 'f') v |= static_cast<uint32_t>(c - 'a' + 10);
            else if (c >= 'A' && c <= 'F') v |= static_cast<uint32_t>(c - 'A' + 10);
            else return std::nullopt;
        }
        return v;
    }

    std::optional<std::string> parseString() {
        if (pos_ >= in_.size() || in_[pos_] != '"') {
            err_ = "expected string";
            return std::nullopt;
        }
        ++pos_;
        std::string out;
        while (pos_ < in_.size()) {
            char c = in_[pos_++];
            if (c == '"') return out;
            if (c == '\\') {
                if (pos_ >= in_.size()) {
                    err_ = "unterminated escape";
                    return std::nullopt;
                }
                char e = in_[pos_++];
                switch (e) {
                    case '"': out.push_back('"'); break;
                    case '\\': out.push_back('\\'); break;
                    case '/': out.push_back('/'); break;
                    case 'b': out.push_back('\b'); break;
                    case 'f': out.push_back('\f'); break;
                    case 'n': out.push_back('\n'); break;
                    case 'r': out.push_back('\r'); break;
                    case 't': out.push_back('\t'); break;
                    case 'u': {
                        auto h1 = parseHex4();
                        if (!h1) {
                            err_ = "invalid unicode escape";
                            return std::nullopt;
                        }
                        uint32_t cp = *h1;
                        if (cp >= 0xD800 && cp <= 0xDBFF && pos_ + 2 <= in_.size() &&
                            in_[pos_] == '\\' && in_[pos_ + 1] == 'u') {
                            pos_ += 2;
                            auto h2 = parseHex4();
                            if (!h2 || *h2 < 0xDC00 || *h2 > 0xDFFF) {
                                err_ = "invalid surrogate pair";
                                return std::nullopt;
                            }
                            cp = 0x10000 + (((cp - 0xD800) << 10) | (*h2 - 0xDC00));
                        }
                        appendUtf8(cp, out);
                        break;
                    }
                    default:
                        err_ = "invalid escape";
                        return std::nullopt;
                }
            } else {
                out.push_back(c);
            }
        }
        err_ = "unterminated string";
        return std::nullopt;
    }

    std::optional<JsonValue> parseNumber() {
        size_t start = pos_;
        bool isFloat = false;
        if (in_[pos_] == '-') ++pos_;
        if (pos_ >= in_.size()) {
            err_ = "invalid number";
            return std::nullopt;
        }
        if (in_[pos_] == '0') {
            ++pos_;
        } else if (in_[pos_] >= '1' && in_[pos_] <= '9') {
            while (pos_ < in_.size() && in_[pos_] >= '0' && in_[pos_] <= '9') ++pos_;
        } else {
            err_ = "invalid number";
            return std::nullopt;
        }
        if (pos_ < in_.size() && in_[pos_] == '.') {
            isFloat = true;
            ++pos_;
            if (pos_ >= in_.size() || in_[pos_] < '0' || in_[pos_] > '9') {
                err_ = "invalid fraction";
                return std::nullopt;
            }
            while (pos_ < in_.size() && in_[pos_] >= '0' && in_[pos_] <= '9') ++pos_;
        }
        if (pos_ < in_.size() && (in_[pos_] == 'e' || in_[pos_] == 'E')) {
            isFloat = true;
            ++pos_;
            if (pos_ < in_.size() && (in_[pos_] == '+' || in_[pos_] == '-')) ++pos_;
            if (pos_ >= in_.size() || in_[pos_] < '0' || in_[pos_] > '9') {
                err_ = "invalid exponent";
                return std::nullopt;
            }
            while (pos_ < in_.size() && in_[pos_] >= '0' && in_[pos_] <= '9') ++pos_;
        }
        std::string token(in_.substr(start, pos_ - start));
        char* endPtr = nullptr;
        if (!isFloat) {
            errno = 0;
            long long iv = std::strtoll(token.c_str(), &endPtr, 10);
            if (errno == 0 && endPtr == token.c_str() + token.size()) {
                return JsonValue(static_cast<int64_t>(iv));
            }
        }
        double dv = std::strtod(token.c_str(), &endPtr);
        if (endPtr != token.c_str() + token.size()) {
            err_ = "number parse failure";
            return std::nullopt;
        }
        return JsonValue(dv);
    }

    std::optional<JsonValue> parseArray() {
        ++pos_;
        JsonValue::Array arr;
        skipWs();
        if (pos_ < in_.size() && in_[pos_] == ']') {
            ++pos_;
            return JsonValue(std::move(arr));
        }
        while (true) {
            auto v = parseValue();
            if (!v) return std::nullopt;
            arr.push_back(std::move(*v));
            skipWs();
            if (pos_ >= in_.size()) {
                err_ = "unterminated array";
                return std::nullopt;
            }
            if (in_[pos_] == ']') {
                ++pos_;
                return JsonValue(std::move(arr));
            }
            if (in_[pos_] != ',') {
                err_ = "expected comma in array";
                return std::nullopt;
            }
            ++pos_;
        }
    }

    std::optional<JsonValue> parseObject() {
        ++pos_;
        JsonValue::Object obj;
        skipWs();
        if (pos_ < in_.size() && in_[pos_] == '}') {
            ++pos_;
            return JsonValue(std::move(obj));
        }
        while (true) {
            skipWs();
            auto key = parseString();
            if (!key) return std::nullopt;
            skipWs();
            if (pos_ >= in_.size() || in_[pos_] != ':') {
                err_ = "expected colon";
                return std::nullopt;
            }
            ++pos_;
            auto val = parseValue();
            if (!val) return std::nullopt;
            obj.insert_or_assign(std::move(*key), std::move(*val));
            skipWs();
            if (pos_ >= in_.size()) {
                err_ = "unterminated object";
                return std::nullopt;
            }
            if (in_[pos_] == '}') {
                ++pos_;
                return JsonValue(std::move(obj));
            }
            if (in_[pos_] != ',') {
                err_ = "expected comma in object";
                return std::nullopt;
            }
            ++pos_;
        }
    }

    std::string_view in_;
    size_t pos_ = 0;
    std::string err_;
};

}

bool JsonValue::asBool(bool def) const {
    if (auto* v = std::get_if<bool>(&data_)) return *v;
    return def;
}

int64_t JsonValue::asInt(int64_t def) const {
    if (auto* v = std::get_if<int64_t>(&data_)) return *v;
    if (auto* d = std::get_if<double>(&data_)) return static_cast<int64_t>(*d);
    return def;
}

double JsonValue::asDouble(double def) const {
    if (auto* d = std::get_if<double>(&data_)) return *d;
    if (auto* v = std::get_if<int64_t>(&data_)) return static_cast<double>(*v);
    return def;
}

const std::string& JsonValue::asString() const {
    if (auto* s = std::get_if<std::string>(&data_)) return *s;
    return kEmptyString;
}

std::string JsonValue::asString(std::string_view def) const {
    if (auto* s = std::get_if<std::string>(&data_)) return *s;
    return std::string(def);
}

const JsonValue::Array& JsonValue::asArray() const {
    if (auto* a = std::get_if<Array>(&data_)) return *a;
    return kEmptyArray;
}

JsonValue::Array& JsonValue::asArray() {
    if (!isArray()) data_ = Array{};
    return std::get<Array>(data_);
}

const JsonValue::Object& JsonValue::asObject() const {
    if (auto* o = std::get_if<Object>(&data_)) return *o;
    return kEmptyObject;
}

JsonValue::Object& JsonValue::asObject() {
    if (!isObject()) data_ = Object{};
    return std::get<Object>(data_);
}

bool JsonValue::contains(std::string_view key) const {
    if (auto* o = std::get_if<Object>(&data_)) {
        return o->find(key) != o->end();
    }
    return false;
}

const JsonValue& JsonValue::at(std::string_view key) const {
    if (auto* o = std::get_if<Object>(&data_)) {
        auto it = o->find(key);
        if (it != o->end()) return it->second;
    }
    return kNullValue;
}

JsonValue& JsonValue::operator[](const std::string& key) {
    if (!isObject()) data_ = Object{};
    return std::get<Object>(data_)[key];
}

void JsonValue::push(JsonValue v) {
    if (!isArray()) data_ = Array{};
    std::get<Array>(data_).push_back(std::move(v));
}

std::string JsonValue::dump(bool pretty, int indent) const {
    std::string out;
    dumpImpl(out, pretty, indent);
    return out;
}

void JsonValue::dumpImpl(std::string& out, bool pretty, int indent) const {
    if (isNull()) {
        out += "null";
    } else if (isBool()) {
        out += std::get<bool>(data_) ? "true" : "false";
    } else if (isInt()) {
        out += std::to_string(std::get<int64_t>(data_));
    } else if (isDouble()) {
        double d = std::get<double>(data_);
        if (!std::isfinite(d)) {
            out += "null";
        } else {
            char buf[64];
            std::snprintf(buf, sizeof(buf), "%.17g", d);
            out += buf;
        }
    } else if (isString()) {
        escapeJsonString(std::get<std::string>(data_), out);
    } else if (isArray()) {
        const auto& arr = std::get<Array>(data_);
        out.push_back('[');
        if (!arr.empty()) {
            for (size_t i = 0; i < arr.size(); ++i) {
                if (i > 0) out.push_back(',');
                if (pretty) {
                    out.push_back('\n');
                    out.append(static_cast<size_t>(indent + 2), ' ');
                }
                arr[i].dumpImpl(out, pretty, indent + 2);
            }
            if (pretty) {
                out.push_back('\n');
                out.append(static_cast<size_t>(indent), ' ');
            }
        }
        out.push_back(']');
    } else if (isObject()) {
        const auto& obj = std::get<Object>(data_);
        out.push_back('{');
        if (!obj.empty()) {
            bool first = true;
            for (const auto& [k, v] : obj) {
                if (!first) out.push_back(',');
                first = false;
                if (pretty) {
                    out.push_back('\n');
                    out.append(static_cast<size_t>(indent + 2), ' ');
                }
                escapeJsonString(k, out);
                out += pretty ? ": " : ":";
                v.dumpImpl(out, pretty, indent + 2);
            }
            if (pretty) {
                out.push_back('\n');
                out.append(static_cast<size_t>(indent), ' ');
            }
        }
        out.push_back('}');
    }
}

std::optional<JsonValue> JsonValue::parse(std::string_view input, std::string* error) {
    Parser p(input);
    auto res = p.parseRoot();
    if (!res && error) *error = p.error();
    return res;
}

std::optional<JsonValue> JsonValue::parseFile(const std::string& path, std::string* error) {
    auto content = fs::readTextFile(path);
    if (!content) {
        if (error) *error = "cannot read file: " + path;
        return std::nullopt;
    }
    return parse(*content, error);
}

bool JsonValue::writeFile(const std::string& path, const JsonValue& value, bool pretty) {
    return fs::writeAtomic(path, value.dump(pretty) + "\n");
}

}
