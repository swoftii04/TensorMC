#pragma once

#include "launch/LaunchBuilder.h"

#include <android/native_window.h>
#include <atomic>
#include <functional>
#include <mutex>
#include <string>
#include <thread>

namespace amc {

struct JreInspection {
    bool valid = false;
    std::string libJvmPath;
    std::string libJliPath;
    std::string libDir;
    std::string javaVersion;
    std::string launchMode;
    std::string arch;
    std::string error;
};

using LogSinkFn = std::function<void(const std::string& level, const std::string& message)>;

class IRuntimeRunner {
public:
    virtual ~IRuntimeRunner() = default;
    virtual bool start(const LaunchPlan& plan, ANativeWindow* surfaceWindow, LogSinkFn logSink) = 0;
    virtual void stop() = 0;
    virtual bool isRunning() const = 0;
};

class EmbeddedJreRunner final : public IRuntimeRunner {
public:
    EmbeddedJreRunner() = default;
    ~EmbeddedJreRunner() override;

    static JreInspection inspectJre(const std::string& jreRoot);

    bool start(const LaunchPlan& plan, ANativeWindow* surfaceWindow, LogSinkFn logSink) override;
    void stop() override;
    bool isRunning() const override { return running_.load(); }
    void updateSurface(ANativeWindow* surfaceWindow);

private:
    void runLaunchThread(LaunchPlan plan, LogSinkFn logSink);

    std::atomic<bool> running_{false};
    std::atomic<bool> stopRequested_{false};
    std::mutex surfaceMutex_;
    ANativeWindow* surfaceWindow_ = nullptr;
    std::thread worker_;
};

}
