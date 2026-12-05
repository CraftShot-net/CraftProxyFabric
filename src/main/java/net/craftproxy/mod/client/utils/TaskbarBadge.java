package net.craftproxy.mod.client.utils;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.COM.COMUtils;
import com.sun.jna.platform.win32.COM.Unknown;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.managers.FriendManager;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The number of the Social button (unread messages, friend requests, world invites) as a red badge on
 * the game's taskbar button (Windows), like Discord does. Gone again as soon as nothing is open.
 * <p>
 * Uses the shell's {@code ITaskbarList3::SetOverlayIcon} through JNA, which every Minecraft version
 * ships, so it works the same with GLFW and SDL windows. All COM calls stay on one thread.
 */
public final class TaskbarBadge {
    private static final Guid.CLSID CLSID_TASKBAR_LIST = new Guid.CLSID("{56FDF344-FD6D-11d0-958A-006097C9A090}");
    private static final Guid.IID IID_TASKBAR_LIST3 = new Guid.IID("{EA1AFB91-9E28-4B86-90E9-9E9F8A5EEFAF}");
    /** vtable slots: IUnknown 0-2, ITaskbarList 3-7, ITaskbarList2 8, ITaskbarList3 9-20. */
    private static final int VTBL_HR_INIT = 3;
    private static final int VTBL_SET_OVERLAY_ICON = 18;
    private static final int CLSCTX_INPROC_SERVER = 1;
    private static final int GW_OWNER = 4;
    private static final int SIZE = 32;
    private static final int BADGE_COLOR = 0xFFF23F43;

    private static final ScheduledExecutorService THREAD = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "CraftProxyTaskbarBadge");
        thread.setDaemon(true);
        return thread;
    });

    private static boolean started;
    // Only touched on THREAD:
    private static TaskbarList taskbar;
    private static WinDef.HWND window;
    private static int shown;
    private static boolean failed;
    private static boolean loggedFailure;

    private TaskbarBadge() {
    }

    /** Starts keeping the badge in sync with the unread count; safe to call more than once. */
    public static synchronized void start() {
        if (started || !Platform.isWindows()) return;
        started = true;
        THREAD.scheduleWithFixedDelay(TaskbarBadge::tick, 2, 2, TimeUnit.SECONDS);
    }

    private static void tick() {
        if (failed) return;
        try {
            int count = ClientSettings.get(ClientSettings.Toggle.TASKBAR_BADGE) ? pendingCount() : 0;
            WinDef.HWND current = gameWindow();
            if (current == null) return;
            // A new window (e.g. after a fullscreen switch) starts without overlay.
            if (!current.equals(window)) {
                window = current;
                shown = 0;
            }
            if (count == shown) return;
            if (show(window, count)) {
                shown = count;
                System.out.println("[CraftProxy] Taskbar badge: " + count);
            } else if (!loggedFailure) {
                loggedFailure = true;
                System.out.println("[CraftProxy] Taskbar badge could not be set (count " + count + ")");
            }
        } catch (Throwable t) {
            failed = true;
            System.out.println("[CraftProxy] Taskbar badge disabled: " + t);
        }
    }

    /** Same sum as the badge on the Social button: friend requests, world invites and unread messages. */
    private static int pendingCount() {
        int count = ChatServices.get().unreadTotal();
        if (FriendManager.isInitialized()) {
            FriendManager manager = FriendManager.getInstance();
            count += manager.getCachedPendingRequests().size() + manager.getCachedWorldInvites().size();
        }
        return count;
    }

    /** Sets the overlay of {@code hwnd} to {@code count}, or removes it for 0. Must run on {@link #THREAD}. */
    static boolean show(WinDef.HWND hwnd, int count) {
        TaskbarList list = taskbar();
        if (list == null) return false;
        if (count <= 0) {
            return COMUtils.SUCCEEDED(list.setOverlayIcon(hwnd, null, null));
        }
        WinDef.HICON icon = createIcon(count > 9 ? "9+" : String.valueOf(count));
        if (icon == null) return false;
        try {
            String text = count == 1 ? "1 new notification" : count + " new notifications";
            return COMUtils.SUCCEEDED(list.setOverlayIcon(hwnd, icon, new WString(text)));
        } finally {
            // The taskbar keeps its own copy.
            User32.INSTANCE.DestroyIcon(icon);
        }
    }

    private static TaskbarList taskbar() {
        if (taskbar != null) return taskbar;
        Ole32.INSTANCE.CoInitializeEx(Pointer.NULL, Ole32.COINIT_APARTMENTTHREADED);
        PointerByReference ref = new PointerByReference();
        WinNT.HRESULT hr = Ole32.INSTANCE.CoCreateInstance(CLSID_TASKBAR_LIST, Pointer.NULL, CLSCTX_INPROC_SERVER,
                IID_TASKBAR_LIST3, ref);
        if (!COMUtils.SUCCEEDED(hr)) {
            failed = true;
            System.out.println("[CraftProxy] Taskbar badge unavailable (" + hr + ")");
            return null;
        }
        TaskbarList list = new TaskbarList(ref.getValue());
        list.hrInit();
        taskbar = list;
        return list;
    }

    /** The visible top-level window of this process: the game window, whatever library created it. */
    private static WinDef.HWND gameWindow() {
        if (window != null && User32.INSTANCE.IsWindow(window) && User32.INSTANCE.IsWindowVisible(window)) {
            return window;
        }
        int pid = Kernel32.INSTANCE.GetCurrentProcessId();
        WinDef.HWND[] found = new WinDef.HWND[1];
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            IntByReference owner = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, owner);
            if (owner.getValue() == pid && User32.INSTANCE.IsWindowVisible(hwnd)
                    && User32.INSTANCE.GetWindow(hwnd, new WinDef.DWORD(GW_OWNER)) == null) {
                found[0] = hwnd;
                return false;
            }
            return true;
        }, Pointer.NULL);
        return found[0];
    }

    // --- Icon ---

    private static final String[][] GLYPHS = {
            {"###", "#.#", "#.#", "#.#", "###"},
            {".#.", "##.", ".#.", ".#.", "###"},
            {"###", "..#", "###", "#..", "###"},
            {"###", "..#", ".##", "..#", "###"},
            {"#.#", "#.#", "###", "..#", "..#"},
            {"###", "#..", "###", "..#", "###"},
            {"###", "#..", "###", "#.#", "###"},
            {"###", "..#", "..#", ".#.", ".#."},
            {"###", "#.#", "###", "#.#", "###"},
            {"###", "#.#", "###", "..#", "###"},
    };
    private static final String[] PLUS = {"...", ".#.", "###", ".#.", "..."};

    /** Red, smoothly edged circle with white pixel digits, as 32-bit ARGB rows top to bottom. */
    static int[] pixels(String label) {
        int[] argb = new int[SIZE * SIZE];
        float r = SIZE / 2.0F;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int inside = 0;
                for (int sy = 0; sy < 4; sy++) {
                    for (int sx = 0; sx < 4; sx++) {
                        float dx = x + (sx + 0.5F) / 4 - r;
                        float dy = y + (sy + 0.5F) / 4 - r;
                        if (dx * dx + dy * dy <= r * r) inside++;
                    }
                }
                int alpha = inside * 255 / 16;
                argb[y * SIZE + x] = (alpha << 24) | (BADGE_COLOR & 0xFFFFFF);
            }
        }
        int scale = label.length() == 1 ? 4 : 3;
        int gap = 2;
        int width = label.length() * 3 * scale + (label.length() - 1) * gap;
        int left = (SIZE - width) / 2;
        int top = (SIZE - 5 * scale) / 2;
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            String[] glyph = c == '+' ? PLUS : GLYPHS[c - '0'];
            int gx = left + i * (3 * scale + gap);
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 3; col++) {
                    if (glyph[row].charAt(col) != '#') continue;
                    for (int py = 0; py < scale; py++) {
                        for (int px = 0; px < scale; px++) {
                            argb[(top + row * scale + py) * SIZE + gx + col * scale + px] = 0xFFFFFFFF;
                        }
                    }
                }
            }
        }
        return argb;
    }

    private static WinDef.HICON createIcon(String label) {
        WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
        info.bmiHeader.biWidth = SIZE;
        info.bmiHeader.biHeight = -SIZE; // top-down rows
        info.bmiHeader.biPlanes = 1;
        info.bmiHeader.biBitCount = 32;
        info.bmiHeader.biCompression = WinGDI.BI_RGB;
        PointerByReference bits = new PointerByReference();
        WinDef.HBITMAP color = GDI32.INSTANCE.CreateDIBSection(null, info, WinGDI.DIB_RGB_COLORS, bits, null, 0);
        if (color == null) return null;
        Memory maskBits = new Memory(SIZE * SIZE / 8);
        maskBits.clear();
        WinDef.HBITMAP mask = Gdi.INSTANCE.CreateBitmap(SIZE, SIZE, 1, 1, maskBits);
        try {
            if (mask == null) return null;
            // ARGB ints in little-endian memory are exactly the BGRA bytes a DIB wants.
            bits.getValue().write(0, pixels(label), 0, SIZE * SIZE);
            WinGDI.ICONINFO icon = new WinGDI.ICONINFO();
            icon.fIcon = true;
            icon.hbmMask = mask;
            icon.hbmColor = color;
            return Icons.INSTANCE.CreateIconIndirect(icon);
        } finally {
            GDI32.INSTANCE.DeleteObject(color);
            if (mask != null) GDI32.INSTANCE.DeleteObject(mask);
        }
    }

    // --- Native bits jna-platform does not cover ---

    private interface Icons extends StdCallLibrary {
        Icons INSTANCE = Native.load("user32", Icons.class, W32APIOptions.DEFAULT_OPTIONS);

        WinDef.HICON CreateIconIndirect(WinGDI.ICONINFO info);
    }

    private interface Gdi extends StdCallLibrary {
        Gdi INSTANCE = Native.load("gdi32", Gdi.class, W32APIOptions.DEFAULT_OPTIONS);

        WinDef.HBITMAP CreateBitmap(int width, int height, int planes, int bitsPerPixel, Pointer bits);
    }

    /** {@code ITaskbarList3}, only the two methods needed here. */
    private static final class TaskbarList extends Unknown {
        TaskbarList(Pointer pointer) {
            super(pointer);
        }

        void hrInit() {
            _invokeNativeInt(VTBL_HR_INIT, new Object[]{getPointer()});
        }

        WinNT.HRESULT setOverlayIcon(WinDef.HWND hwnd, WinDef.HICON icon, WString description) {
            return new WinNT.HRESULT(_invokeNativeInt(VTBL_SET_OVERLAY_ICON,
                    new Object[]{getPointer(), hwnd, icon, description}));
        }
    }
}
