#pragma once

#include <android/native_window.h>
#include <cstddef>
#include <cstdint>

extern "C" {

using AmcSdlClipboardGetFn = void (*)(char* outBuf, size_t outCap);
using AmcSdlClipboardSetFn = void (*)(const char* text);

void amc_sdl_set_native_window(ANativeWindow* window);
void amc_sdl_set_focus(int focused);
void amc_sdl_resize(int width, int height);
void amc_sdl_set_refresh_rate(int hz);
void amc_sdl_push_cursor_norm(double nx, double ny);
void amc_sdl_push_cursor_delta(double dx, double dy);
void amc_sdl_push_cursor_pos(double x, double y);
void amc_sdl_push_mouse_button(int button, int action, int mods);
void amc_sdl_push_scroll(double xoffset, double yoffset);
void amc_sdl_push_key(int glfwKey, int scancode, int action, int mods);
void amc_sdl_push_char(unsigned int codepoint);
int amc_sdl_is_cursor_grabbed();
void amc_sdl_request_close();
void amc_sdl_set_clipboard_callbacks(AmcSdlClipboardGetFn getFn, AmcSdlClipboardSetFn setFn);

}
