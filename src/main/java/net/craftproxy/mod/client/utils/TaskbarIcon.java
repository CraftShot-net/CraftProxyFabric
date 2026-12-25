package net.craftproxy.mod.client.utils;

import com.sun.jna.Memory;
import com.sun.jna.Native;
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

/**
 * Overlay icon on the game's taskbar button. Uses the shell's {@code ITaskbarList3::SetOverlayIcon} through JNA,
 * which every Minecraft version ships, so it works the same with GLFW and SDL windows.
 * Not on 1.8.9, whose JNA has no COM support: src/legacy has its own version.
 */
final class TaskbarIcon {
    private static final Guid.CLSID CLSID_TASKBAR_LIST = new Guid.CLSID("{56FDF344-FD6D-11d0-958A-006097C9A090}");
    private static final Guid.IID IID_TASKBAR_LIST3 = new Guid.IID("{EA1AFB91-9E28-4B86-90E9-9E9F8A5EEFAF}");
    /** vtable slots: IUnknown 0-2, ITaskbarList 3-7, ITaskbarList2 8, ITaskbarList3 9-20. */
    private static final int VTBL_HR_INIT = 3;
    private static final int VTBL_SET_OVERLAY_ICON = 18;
    private static final int CLSCTX_INPROC_SERVER = 1;
    private static final int GW_OWNER = 4;

    private static TaskbarList taskbar;
    private static WinDef.HWND window;

    private TaskbarIcon() {
    }

    /** Puts the icon ({@link TaskbarBadge#SIZE} square, ARGB) over the taskbar button, or removes it for null. */
    static boolean show(int[] pixels, String text) {
        TaskbarList list = taskbar();
        if (pixels == null) {
            return COMUtils.SUCCEEDED(list.setOverlayIcon(window, null, null));
        }
        WinDef.HICON icon = createIcon(pixels);
        if (icon == null) return false;
        try {
            return COMUtils.SUCCEEDED(list.setOverlayIcon(window, icon, new WString(text)));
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
            throw new IllegalStateException("no taskbar (" + hr + ")");
        }
        TaskbarList list = new TaskbarList(ref.getValue());
        list.hrInit();
        taskbar = list;
        return list;
    }

    /** The visible top-level window of this process: the game window, whatever library created it. */
    static WinDef.HWND gameWindow() {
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
        window = found[0];
        return window;
    }

    private static WinDef.HICON createIcon(int[] pixels) {
        WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
        info.bmiHeader.biWidth = TaskbarBadge.SIZE;
        info.bmiHeader.biHeight = -TaskbarBadge.SIZE; // top-down rows
        info.bmiHeader.biPlanes = 1;
        info.bmiHeader.biBitCount = 32;
        info.bmiHeader.biCompression = WinGDI.BI_RGB;
        PointerByReference bits = new PointerByReference();
        WinDef.HBITMAP color = GDI32.INSTANCE.CreateDIBSection(null, info, WinGDI.DIB_RGB_COLORS, bits, null, 0);
        if (color == null) return null;
        Memory maskBits = new Memory(TaskbarBadge.SIZE * TaskbarBadge.SIZE / 8);
        maskBits.clear();
        WinDef.HBITMAP mask = Gdi.INSTANCE.CreateBitmap(TaskbarBadge.SIZE, TaskbarBadge.SIZE, 1, 1, maskBits);
        try {
            if (mask == null) return null;
            // ARGB ints in little-endian memory are exactly the BGRA bytes a DIB wants.
            bits.getValue().write(0, pixels, 0, TaskbarBadge.SIZE * TaskbarBadge.SIZE);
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
