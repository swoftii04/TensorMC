#pragma once

#include <android/native_window.h>
#include <cstddef>
#include <cstdint>

extern "C" {

using AmcGlfwClipboardGetFn = void (*)(char* outBuf, size_t outCap);
using AmcGlfwClipboardSetFn = void (*)(const char* text);

void amc_glfw_set_native_window(ANativeWindow* window);
void amc_glfw_set_focus(int focused);
void amc_glfw_resize(int width, int height);
void amc_glfw_set_refresh_rate(int hz);
void amc_glfw_push_cursor_norm(double nx, double ny);
void amc_glfw_push_cursor_delta(double dx, double dy);
void amc_glfw_push_cursor_pos(double x, double y);
void amc_glfw_push_mouse_button(int button, int action, int mods);
void amc_glfw_push_scroll(double xoffset, double yoffset);
void amc_glfw_push_key(int key, int scancode, int action, int mods);
void amc_glfw_push_char(unsigned int codepoint);
int amc_glfw_is_cursor_grabbed();
void amc_glfw_request_close();
void amc_glfw_set_clipboard_callbacks(AmcGlfwClipboardGetFn getFn, AmcGlfwClipboardSetFn setFn);

}
