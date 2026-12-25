package net.craftproxy.mod.legacy.blaze3d.platform;

import org.lwjgl.input.Keyboard;

/** Key codes are the ones of LWJGL 2, which this Minecraft version uses. */
public final class InputConstants {
    public static final int MOUSE_BUTTON_LEFT = 0;
    public static final int MOUSE_BUTTON_RIGHT = 1;
    public static final int MOUSE_BUTTON_MIDDLE = 2;

    public static final int KEY_ESCAPE = Keyboard.KEY_ESCAPE;
    public static final int KEY_RETURN = Keyboard.KEY_RETURN;
    public static final int KEY_NUMPADENTER = Keyboard.KEY_NUMPADENTER;
    public static final int KEY_BACKSPACE = Keyboard.KEY_BACK;
    public static final int KEY_DELETE = Keyboard.KEY_DELETE;
    public static final int KEY_TAB = Keyboard.KEY_TAB;
    public static final int KEY_SPACE = Keyboard.KEY_SPACE;
    public static final int KEY_HOME = Keyboard.KEY_HOME;
    public static final int KEY_END = Keyboard.KEY_END;
    public static final int KEY_PAGEUP = Keyboard.KEY_PRIOR;
    public static final int KEY_PAGEDOWN = Keyboard.KEY_NEXT;
    public static final int KEY_UP = Keyboard.KEY_UP;
    public static final int KEY_DOWN = Keyboard.KEY_DOWN;
    public static final int KEY_LEFT = Keyboard.KEY_LEFT;
    public static final int KEY_RIGHT = Keyboard.KEY_RIGHT;
    public static final int KEY_0 = Keyboard.KEY_0;
    public static final int KEY_NUMPAD0 = Keyboard.KEY_NUMPAD0;
    public static final int KEY_ADD = Keyboard.KEY_ADD;
    public static final int KEY_SUBTRACT = Keyboard.KEY_SUBTRACT;
    public static final int KEY_EQUALS = Keyboard.KEY_EQUALS;
    public static final int KEY_MINUS = Keyboard.KEY_MINUS;
    public static final int KEY_A = Keyboard.KEY_A;
    public static final int KEY_B = Keyboard.KEY_B;
    public static final int KEY_C = Keyboard.KEY_C;
    public static final int KEY_F = Keyboard.KEY_F;
    public static final int KEY_H = Keyboard.KEY_H;
    public static final int KEY_I = Keyboard.KEY_I;
    public static final int KEY_J = Keyboard.KEY_J;
    public static final int KEY_L = Keyboard.KEY_L;
    public static final int KEY_S = Keyboard.KEY_S;
    public static final int KEY_T = Keyboard.KEY_T;
    public static final int KEY_V = Keyboard.KEY_V;
    public static final int KEY_X = Keyboard.KEY_X;
    public static final int KEY_Y = Keyboard.KEY_Y;
    public static final int KEY_Z = Keyboard.KEY_Z;

    public static final Key UNKNOWN = new Key(Keyboard.KEY_NONE);

    private InputConstants() {
    }

    public enum Type {
        KEYSYM, MOUSE
    }

    public record Key(int value) {
        public int getValue() {
            return value;
        }
    }
}
