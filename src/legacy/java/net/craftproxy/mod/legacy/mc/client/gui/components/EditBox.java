package net.craftproxy.mod.legacy.mc.client.gui.components;

import net.craftproxy.mod.legacy.blaze3d.platform.InputConstants;
import net.craftproxy.mod.legacy.mc.client.gui.Font;
import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatAllowedCharacters;

import java.util.function.Consumer;

/** One line text field with cursor, selection and clipboard. Always drawn without a border. */
public class EditBox extends AbstractWidget {
    private final Font font;
    private String value = "";
    private int maxLength = 32;
    private int cursor;
    /** Other end of the selection; equal to {@link #cursor} without one. */
    private int anchor;
    /** First visible character. */
    private int scroll;
    private int textColor = 0xFFE0E0E0;
    private boolean editable = true;
    private long blinkStart;
    private Consumer<String> responder;

    public EditBox(Font font, int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
        this.font = font;
    }

    // --- Text ---

    public String getValue() {
        return value;
    }

    public void setValue(String text) {
        value = cut(clean(text), maxLength);
        cursor = anchor = value.length();
        scroll = 0;
        changed();
    }

    public void insertText(String text) {
        int from = Math.min(cursor, anchor), to = Math.max(cursor, anchor);
        String inserted = cut(clean(text), maxLength - value.length() + (to - from));
        value = value.substring(0, from) + inserted + value.substring(to);
        cursor = anchor = from + inserted.length();
        changed();
    }

    private static String clean(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) if (ChatAllowedCharacters.isAllowedCharacter(c)) out.append(c);
        return out.toString();
    }

    /** At most {@code length} characters, never half of an emoji. */
    private static String cut(String text, int length) {
        if (text.length() <= length) return text;
        int end = Math.max(0, length);
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }

    private void changed() {
        reveal();
        if (responder != null) responder.accept(value);
    }

    public void setResponder(Consumer<String> responder) {
        this.responder = responder;
    }

    public void setMaxLength(int maxLength) {
        this.maxLength = maxLength;
    }

    public void setBordered(boolean bordered) {
    }

    public void setTextColor(int color) {
        this.textColor = color;
    }

    public void setEditable(boolean editable) {
        this.editable = editable;
    }

    public boolean isVisible() {
        return visible;
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    // --- Cursor ---

    public int getCursorPosition() {
        return cursor;
    }

    public String getHighlighted() {
        return value.substring(Math.min(cursor, anchor), Math.max(cursor, anchor));
    }

    public void setCursorPosition(int position) {
        cursor = anchor = Math.max(0, Math.min(value.length(), position));
        reveal();
    }

    public void setHighlightPos(int position) {
        anchor = Math.max(0, Math.min(value.length(), position));
    }

    private void moveTo(int position, boolean select) {
        cursor = Math.max(0, Math.min(value.length(), position));
        if (!select) anchor = cursor;
        reveal();
    }

    private int step(int direction, boolean word) {
        int position = cursor;
        if (word) {
            if (direction < 0) {
                while (position > 0 && value.charAt(position - 1) == ' ') position--;
                while (position > 0 && value.charAt(position - 1) != ' ') position--;
            } else {
                while (position < value.length() && value.charAt(position) != ' ') position++;
                while (position < value.length() && value.charAt(position) == ' ') position++;
            }
            return position;
        }
        if (direction < 0) return position == 0 ? 0 : value.offsetByCodePoints(position, -1);
        return position == value.length() ? position : value.offsetByCodePoints(position, 1);
    }

    private void delete(int direction, boolean word) {
        if (cursor == anchor) anchor = step(direction, word);
        if (cursor != anchor) insertText("");
    }

    /** Scrolls so that the cursor is visible. */
    private void reveal() {
        blinkStart = System.currentTimeMillis();
        scroll = Math.min(scroll, value.length());
        if (cursor < scroll) scroll = cursor;
        while (scroll < cursor && font.width(value.substring(scroll, cursor)) > width - 2) {
            scroll = value.offsetByCodePoints(scroll, 1);
        }
        while (scroll > 0) {
            int previous = value.offsetByCodePoints(scroll, -1);
            if (font.width(value.substring(previous)) > width - 2) break;
            scroll = previous;
        }
    }

    private int positionAt(double mouseX) {
        String shown = value.substring(scroll);
        for (int i = 0; i < shown.length(); ) {
            int next = shown.offsetByCodePoints(i, 1);
            float middle = (font.width(shown.substring(0, i)) + font.width(shown.substring(0, next))) / 2.0F;
            if (mouseX - getX() < middle) return scroll + i;
            i = next;
        }
        return value.length();
    }

    @Override
    public void setFocused(boolean focused) {
        if (focused && !isFocused()) blinkStart = System.currentTimeMillis();
        super.setFocused(focused);
    }

    // --- Input ---

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || !isMouseOver(mouseX, mouseY)) return false;
        moveTo(positionAt(mouseX), GuiScreen.isShiftKeyDown());
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (button != 0 || !isFocused()) return false;
        moveTo(positionAt(mouseX), true);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!visible || !isFocused()) return false;
        boolean shift = GuiScreen.isShiftKeyDown();
        boolean ctrl = GuiScreen.isCtrlKeyDown();
        if (GuiScreen.isKeyComboCtrlA(key)) {
            cursor = value.length();
            anchor = 0;
        } else if (GuiScreen.isKeyComboCtrlC(key)) {
            if (cursor != anchor) GuiScreen.setClipboardString(getHighlighted());
        } else if (GuiScreen.isKeyComboCtrlV(key)) {
            if (editable) insertText(GuiScreen.getClipboardString());
        } else if (GuiScreen.isKeyComboCtrlX(key)) {
            if (cursor != anchor) {
                GuiScreen.setClipboardString(getHighlighted());
                if (editable) insertText("");
            }
        } else if (key == InputConstants.KEY_BACKSPACE) {
            if (editable) delete(-1, ctrl);
        } else if (key == InputConstants.KEY_DELETE) {
            if (editable) delete(1, ctrl);
        } else if (key == InputConstants.KEY_LEFT) {
            moveTo(cursor != anchor && !shift ? Math.min(cursor, anchor) : step(-1, ctrl), shift);
        } else if (key == InputConstants.KEY_RIGHT) {
            moveTo(cursor != anchor && !shift ? Math.max(cursor, anchor) : step(1, ctrl), shift);
        } else if (key == InputConstants.KEY_HOME) {
            moveTo(0, shift);
        } else if (key == InputConstants.KEY_END) {
            moveTo(value.length(), shift);
        } else {
            return false;
        }
        return true;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (!visible || !isFocused() || !editable || !ChatAllowedCharacters.isAllowedCharacter(character)) return false;
        insertText(String.valueOf(character));
        return true;
    }

    // --- Drawing ---

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        String shown = value.substring(Math.min(scroll, value.length()));
        shown = font.plainSubstrByWidth(shown, width);
        int end = scroll + shown.length();
        int x = getX(), y = getY();
        if (cursor != anchor) {
            int from = Math.max(scroll, Math.min(cursor, anchor)), to = Math.min(end, Math.max(cursor, anchor));
            if (from < to) {
                graphics.fill(x + font.width(value.substring(scroll, from)), y - 1,
                        x + font.width(value.substring(scroll, to)), y + 9, 0x803B82F6);
            }
        }
        graphics.drawString(font, shown, x, y, textColor, false);
        if (isFocused() && editable && cursor >= scroll && cursor <= end && (System.currentTimeMillis() - blinkStart) / 500 % 2 == 0) {
            int cursorX = x + font.width(value.substring(scroll, cursor));
            graphics.fill(cursorX, y - 1, cursorX + 1, y + 9, textColor);
        }
    }
}
