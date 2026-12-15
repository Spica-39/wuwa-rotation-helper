package com.wuwa.vision.overlay;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import lombok.extern.slf4j.Slf4j;

/**
 * 托盘注册自检。
 *
 * <p>背景：AWT 的 {@code SystemTray.add()} 内部调用 {@code Shell_NotifyIcon}，
 * 但 <b>JDK 不检查返回值</b>。在受限令牌 / 沙箱会话里 Windows 会拒绝注册，
 * Java 侧却毫无异常 —— 表现为「日志说注册成功、托盘里却没有图标」。
 *
 * <p>这里自己调一次 {@code Shell_NotifyIcon}：注册一个临时图标再立刻删掉，
 * 拿真实的返回值判断系统收不收。探测图标存活时间在毫秒级，正常机器上看不见。
 * <p>JNA 官方封装里没有 NOTIFYICONDATA，所以这里自带一份 x64 布局（cbSize = 976）。
 */
@Slf4j
public final class TrayProbe {

    private static final int NIM_ADD = 0x00000000;
    private static final int NIM_DELETE = 0x00000002;
    private static final int NIF_TIP = 0x00000004;
    /**
     * 探测用 ID，避开 JDK 自己用的 uID。
     */
    private static final int PROBE_ID = 0x5757;

    private TrayProbe() {
    }

    /**
     * 只声明这一个函数，避免引入整套 shell32 映射。
     */
    private interface Shell32Ext extends Library {
        Shell32Ext INSTANCE = Native.load("shell32", Shell32Ext.class);

        boolean Shell_NotifyIcon(int dwMessage, NOTIFYICONDATA lpData);
    }

    /**
     * NOTIFYICONDATAW（x64）。字段顺序与 winuser.h 一致，JNA 自动处理 8 字节对齐。
     */
    @Structure.FieldOrder({"cbSize", "hWnd", "uID", "uFlags", "uCallbackMessage", "hIcon",
            "szTip", "dwState", "dwStateMask", "szInfo", "uVersion", "szInfoTitle",
            "dwInfoFlags", "guidItem", "hBalloonIcon"})
    public static class NOTIFYICONDATA extends Structure {
        public int cbSize;
        public WinDef.HWND hWnd;
        public int uID;
        public int uFlags;
        public int uCallbackMessage;
        public WinNT.HANDLE hIcon;
        public char[] szTip = new char[128];
        public int dwState;
        public int dwStateMask;
        public char[] szInfo = new char[256];
        public int uVersion;
        public char[] szInfoTitle = new char[64];
        public int dwInfoFlags;
        public Guid.GUID guidItem;
        public WinNT.HANDLE hBalloonIcon;

        public NOTIFYICONDATA() {
            super();
            cbSize = size();
        }
    }

    /**
     * 问一次 Windows：这个进程能不能往通知区域放图标。
     *
     * @param tip 探测图标的提示文字
     * @return true = 系统接受了注册（图标应该看得见）；false = 被系统拒绝
     */
    public static boolean shellAcceptsIcon(String tip) {
        try {
            WinDef.HWND hwnd = findOwnWindow();
            if (hwnd == null) {
                log.warn("托盘自检: 找不到本进程的顶层窗口，跳过自检");
                return true;
            }

            NOTIFYICONDATA data = new NOTIFYICONDATA();
            data.hWnd = hwnd;
            data.uID = PROBE_ID;
            data.uFlags = NIF_TIP;
            char[] chars = tip.toCharArray();
            System.arraycopy(chars, 0, data.szTip, 0,
                    Math.min(chars.length, data.szTip.length - 1));
            data.write();   // JNA Structure 改完字段必须 write() 才写进本地内存

            boolean ok = Shell32Ext.INSTANCE.Shell_NotifyIcon(NIM_ADD, data);
            if (ok) {
                Shell32Ext.INSTANCE.Shell_NotifyIcon(NIM_DELETE, data);
            } else {
                log.warn("托盘自检: Shell_NotifyIcon(NIM_ADD) 返回 False，Windows 拒绝了托盘注册"
                        + "（常见原因：受限令牌/沙箱会话，或通知区域被组策略关闭）");
            }
            return ok;
        } catch (Throwable t) {
            // 自检本身失败不能影响主流程，按「可用」处理，避免误伤正常环境
            log.warn("托盘自检异常，按可用处理: {}", t.toString());
            return true;
        }
    }

    /**
     * 找本进程自己的一个顶层窗口（Shell_NotifyIcon 要求 hWnd 属于调用进程）。
     */
    private static WinDef.HWND findOwnWindow() {
        final int pid = Kernel32.INSTANCE.GetCurrentProcessId();
        final WinDef.HWND[] found = new WinDef.HWND[1];
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            IntByReference pidRef = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, pidRef);
            if (pidRef.getValue() == pid) {
                found[0] = hwnd;
                return false;   // 找到就停
            }
            return true;
        }, Pointer.NULL);
        return found[0];
    }
}
