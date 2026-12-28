package org.academy.internal.client.util;

import static com.mojang.blaze3d.platform.InputConstants.*;
import static org.lwjgl.sdl.SDLScancode.*;

public final class GlfwKeyMapping {
    private GlfwKeyMapping() {
    }

    public static int scanCode(int code, int fallback) {
        if (code >= 'A' && code <= 'Z') return KEY_A + code - 'A';
        if (code >= '1' && code <= '9') return KEY_1 + code - '1';
        if (code >= 290 && code <= 301) return KEY_F1 + code - 290;
        if (code >= 302 && code <= 313) return KEY_F13 + code - 302;
        if (code >= 321 && code <= 329) return KEY_NUMPAD1 + code - 321;
        return switch (code) {
            case 32 -> KEY_SPACE;
            case 39 -> KEY_APOSTROPHE;
            case 44 -> KEY_COMMA;
            case 45 -> KEY_MINUS;
            case 46 -> KEY_PERIOD;
            case 47 -> KEY_SLASH;
            case 48 -> KEY_0;
            case 59 -> KEY_SEMICOLON;
            case 61 -> KEY_EQUALS;
            case 91 -> KEY_LBRACKET;
            case 92 -> KEY_BACKSLASH;
            case 93 -> KEY_RBRACKET;
            case 96 -> KEY_GRAVE;
            case 161 -> SDL_SCANCODE_NONUSBACKSLASH;
            case 162 -> SDL_SCANCODE_INTERNATIONAL2;
            case 256 -> KEY_ESCAPE;
            case 257 -> KEY_RETURN;
            case 258 -> KEY_TAB;
            case 259 -> KEY_BACKSPACE;
            case 260 -> KEY_INSERT;
            case 261 -> KEY_DELETE;
            case 262 -> KEY_RIGHT;
            case 263 -> KEY_LEFT;
            case 264 -> KEY_DOWN;
            case 265 -> KEY_UP;
            case 266 -> KEY_PAGEUP;
            case 267 -> KEY_PAGEDOWN;
            case 268 -> KEY_HOME;
            case 269 -> KEY_END;
            case 280 -> KEY_CAPSLOCK;
            case 281 -> KEY_SCROLLLOCK;
            case 282 -> KEY_NUMLOCK;
            case 283 -> KEY_PRINTSCREEN;
            case 284 -> KEY_PAUSE;
            case 320 -> KEY_NUMPAD0;
            case 330 -> SDL_SCANCODE_KP_PERIOD;
            case 331 -> SDL_SCANCODE_KP_DIVIDE;
            case 332 -> KEY_MULTIPLY;
            case 333 -> SDL_SCANCODE_KP_MINUS;
            case 334 -> KEY_ADD;
            case 335 -> KEY_NUMPADENTER;
            case 336 -> KEY_NUMPADEQUALS;
            case 340 -> KEY_LSHIFT;
            case 341 -> KEY_LCONTROL;
            case 342 -> KEY_LALT;
            case 343 -> KEY_LGUI;
            case 344 -> KEY_RSHIFT;
            case 345 -> KEY_RCONTROL;
            case 346 -> KEY_RALT;
            case 347 -> KEY_RGUI;
            case 348 -> SDL_SCANCODE_APPLICATION;
            default -> fallback;
        };
    }
}
