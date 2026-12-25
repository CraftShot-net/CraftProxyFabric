package net.craftproxy.mod.client.utils;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;

/** Overlay icon on the game's taskbar button, like the shared version, but with nothing beyond JNA 3.4 itself. */
final class TaskbarIcon {
    /** Slots of ITaskbarList3: IUnknown 0-2, ITaskbarList 3-7, ITaskbarList2 8, ITaskbarList3 9-20. */
    private static final int HR_INIT = 3;
    private static final int SET_OVERLAY_ICON = 18;
    private static final int COINIT_APARTMENTTHREADED = 2;
    private static final int CLSCTX_INPROC_SERVER = 1;
    private static final int GW_OWNER = 4;

    private static Pointer taskbar;
    private static Pointer window;

    private TaskbarIcon() {
    }

    /** The visible top-level window of this process. */
    static Object gameWindow() {
        if (window != null && User32.INSTANCE.IsWindow(window) && User32.INSTANCE.IsWindowVisible(window)) return window;
        int pid = Kernel32.INSTANCE.GetCurrentProcessId();
        Pointer[] found = new Pointer[1];
        User32.WindowCallback callback = (hwnd, data) -> {
            IntByReference owner = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, owner);
            if (owner.getValue() != pid || !User32.INSTANCE.IsWindowVisible(hwnd)
                    || User32.INSTANCE.GetWindow(hwnd, GW_OWNER) != null) return true;
            found[0] = hwnd;
            return false;
        };
        User32.INSTANCE.EnumWindows(callback, null);
        window = found[0];
        return window;
    }

    /** Puts the icon ({@link TaskbarBadge#SIZE} square, ARGB) over the taskbar button, or removes it for null. */
    static boolean show(int[] pixels, String text) {
        Pointer list = taskbar();
        if (pixels == null) return call(list, SET_OVERLAY_ICON, window, null, null) >= 0;
        Pointer icon = createIcon(pixels);
        if (icon == null) return false;
        try {
            return call(list, SET_OVERLAY_ICON, window, icon, new WString(text)) >= 0;
        } finally {
            // The taskbar keeps its own copy.
            User32.INSTANCE.DestroyIcon(icon);
        }
    }

    private static Pointer taskbar() {
        if (taskbar != null) return taskbar;
        Ole32.INSTANCE.CoInitializeEx(null, COINIT_APARTMENTTHREADED);
        PointerByReference result = new PointerByReference();
        int hr = Ole32.INSTANCE.CoCreateInstance(guid(0x56FDF344, 0xFD6D, 0x11D0, 0x95, 0x8A, 0x00, 0x60, 0x97, 0xC9, 0xA0, 0x90),
                null, CLSCTX_INPROC_SERVER,
                guid(0xEA1AFB91, 0x9E28, 0x4B86, 0x90, 0xE9, 0x9E, 0x9F, 0x8A, 0x5E, 0xEF, 0xAF), result);
        if (hr < 0) throw new IllegalStateException("no taskbar (0x" + Integer.toHexString(hr) + ")");
        taskbar = result.getValue();
        call(taskbar, HR_INIT);
        return taskbar;
    }

    /** Calls a method of a COM object through its table of functions; negative results are errors. */
    private static int call(Pointer object, int slot, Object... args) {
        Object[] all = new Object[args.length + 1];
        all[0] = object;
        System.arraycopy(args, 0, all, 1, args.length);
        Pointer method = object.getPointer(0).getPointer((long) slot * Pointer.SIZE);
        return Function.getFunction(method, StdCallLibrary.STDCALL_CONVENTION).invokeInt(all);
    }

    private static Memory guid(int a, int b, int c, int... rest) {
        Memory guid = new Memory(16);
        guid.setInt(0, a);
        guid.setShort(4, (short) b);
        guid.setShort(6, (short) c);
        for (int i = 0; i < rest.length; i++) guid.setByte(8 + i, (byte) rest[i]);
        return guid;
    }

    private static Pointer createIcon(int[] pixels) {
        int size = TaskbarBadge.SIZE;
        Memory info = new Memory(44); // BITMAPINFO
        info.clear();
        info.setInt(0, 40);
        info.setInt(4, size);
        info.setInt(8, -size); // top-down rows
        info.setShort(12, (short) 1);
        info.setShort(14, (short) 32);
        PointerByReference bits = new PointerByReference();
        Pointer color = Gdi32.INSTANCE.CreateDIBSection(null, info, 0, bits, null, 0);
        if (color == null) return null;
        Memory maskBits = new Memory(size * size / 8);
        maskBits.clear();
        Pointer mask = Gdi32.INSTANCE.CreateBitmap(size, size, 1, 1, maskBits);
        try {
            if (mask == null) return null;
            // ARGB ints in little-endian memory are exactly the BGRA bytes a DIB wants.
            bits.getValue().write(0, pixels, 0, size * size);
            // ICONINFO: three ints, then the two handles at the next multiple of their size
            int handles = Pointer.SIZE == 8 ? 16 : 12;
            Memory icon = new Memory(handles + 2L * Pointer.SIZE);
            icon.clear();
            icon.setInt(0, 1);
            icon.setPointer(handles, mask);
            icon.setPointer(handles + Pointer.SIZE, color);
            return User32.INSTANCE.CreateIconIndirect(icon);
        } finally {
            Gdi32.INSTANCE.DeleteObject(color);
            if (mask != null) Gdi32.INSTANCE.DeleteObject(mask);
        }
    }

    interface User32 extends StdCallLibrary {
        User32 INSTANCE = (User32) Native.loadLibrary("user32", User32.class);

        interface WindowCallback extends StdCallCallback {
            boolean callback(Pointer hwnd, Pointer data);
        }

        boolean EnumWindows(WindowCallback callback, Pointer data);

        int GetWindowThreadProcessId(Pointer hwnd, IntByReference pid);

        boolean IsWindow(Pointer hwnd);

        boolean IsWindowVisible(Pointer hwnd);

        Pointer GetWindow(Pointer hwnd, int command);

        Pointer CreateIconIndirect(Pointer info);

        boolean DestroyIcon(Pointer icon);
    }

    interface Kernel32 extends StdCallLibrary {
        Kernel32 INSTANCE = (Kernel32) Native.loadLibrary("kernel32", Kernel32.class);

        int GetCurrentProcessId();
    }

    interface Gdi32 extends StdCallLibrary {
        Gdi32 INSTANCE = (Gdi32) Native.loadLibrary("gdi32", Gdi32.class);

        Pointer CreateDIBSection(Pointer hdc, Pointer info, int usage, PointerByReference bits, Pointer section, int offset);

        Pointer CreateBitmap(int width, int height, int planes, int bitsPerPixel, Pointer bits);

        boolean DeleteObject(Pointer object);
    }

    interface Ole32 extends StdCallLibrary {
        Ole32 INSTANCE = (Ole32) Native.loadLibrary("ole32", Ole32.class);

        int CoInitializeEx(Pointer reserved, int flags);

        int CoCreateInstance(Pointer clsid, Pointer outer, int context, Pointer iid, PointerByReference result);
    }
}
