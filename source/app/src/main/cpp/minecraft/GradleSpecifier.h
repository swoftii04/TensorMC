#pragma once

#include <algorithm>
#include <string>
#include <string_view>

namespace amc {

class GradleSpecifier {
public:
    GradleSpecifier() = default;
    explicit GradleSpecifier(std::string_view value) { parse(value); }

    bool parse(std::string_view value) {
        valid_ = false;
        invalidValue_.clear();
        groupId_.clear();
        artifactId_.clear();
        version_.clear();
        classifier_.clear();
        extension_ = "jar";
        explicitExt_ = false;

        std::string_view mainPart = value;
        auto atPos = value.find('@');
        if (atPos != std::string_view::npos) {
            extension_ = std::string(value.substr(atPos + 1));
            explicitExt_ = !extension_.empty();
            mainPart = value.substr(0, atPos);
        }

        size_t c1 = mainPart.find(':');
        if (c1 == std::string_view::npos) { invalidValue_ = std::string(value); return false; }
        size_t c2 = mainPart.find(':', c1 + 1);
        if (c2 == std::string_view::npos) { invalidValue_ = std::string(value); return false; }
        size_t c3 = mainPart.find(':', c2 + 1);

        groupId_ = std::string(mainPart.substr(0, c1));
        artifactId_ = std::string(mainPart.substr(c1 + 1, c2 - c1 - 1));
        if (c3 == std::string_view::npos) {
            version_ = std::string(mainPart.substr(c2 + 1));
        } else {
            version_ = std::string(mainPart.substr(c2 + 1, c3 - c2 - 1));
            classifier_ = std::string(mainPart.substr(c3 + 1));
        }

        if (groupId_.empty() || artifactId_.empty() || version_.empty()) {
            invalidValue_ = std::string(value);
            return false;
        }
        valid_ = true;
        return true;
    }

    std::string serialize() const {
        if (!valid_) return invalidValue_;
        std::string out = groupId_ + ":" + artifactId_ + ":" + version_;
        if (!classifier_.empty()) out += ":" + classifier_;
        if (explicitExt_) out += "@" + extension_;
        return out;
    }

    std::string fileName() const {
        if (!valid_) return {};
        std::string fn = artifactId_ + "-" + version_;
        if (!classifier_.empty()) fn += "-" + classifier_;
        fn += "." + extension_;
        return fn;
    }

    std::string toPath(const std::string& filenameOverride = {}) const {
        if (!valid_) return {};
        std::string path = groupId_;
        std::replace(path.begin(), path.end(), '.', '/');
        path += "/" + artifactId_ + "/" + version_ + "/" +
                (filenameOverride.empty() ? fileName() : filenameOverride);
        return path;
    }

    bool valid() const { return valid_; }
    const std::string& groupId() const { return groupId_; }
    const std::string& artifactId() const { return artifactId_; }
    const std::string& version() const { return version_; }
    const std::string& classifier() const { return classifier_; }
    void setClassifier(std::string c) { classifier_ = std::move(c); }
    const std::string& extension() const { return extension_; }
    std::string artifactPrefix() const { return groupId_ + ":" + artifactId_; }

    bool matchName(const GradleSpecifier& o) const {
        return groupId_ == o.groupId_ && artifactId_ == o.artifactId_ && classifier_ == o.classifier_;
    }

private:
    std::string invalidValue_;
    std::string groupId_;
    std::string artifactId_;
    std::string version_;
    std::string classifier_;
    std::string extension_ = "jar";
    bool explicitExt_ = false;
    bool valid_ = false;
};

}
