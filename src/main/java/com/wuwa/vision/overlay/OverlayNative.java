package com.wuwa.vision.overlay;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import lombok.extern.slf4j.Slf4j;

import java.awt.Component;
import java.lang.reflect.Method;

/**
 * Win32 原生窗口样式助手（JNA）：悬浮窗鼠标穿透。
 *
 * <p>原理：给窗口的扩展样式加/去 {@code WS_EX_TRANSPARENT}（鼠标事件直接穿透到下层窗口），
 * 同时保证 {@code WS_EX_LAYERED}（逐像素透明必需）、{@code WS_EX_TOOLWINDOW}（不进任务栏/Alt-Tab）、
 * {@code WS_EX_NOACTIVATE}（永不抢焦点）。
 *
 * <p>窗口句柄通过 AWT peer 反射获取（{@code sun.awt.windows.WComponentPeer.getHWnd()}，JDK 8 public 方法）。
 * <b>任何失败都只降级告警一次、绝不抛出</b> —— 最坏情况悬浮窗照常显示，只是拦截鼠标点击。
 *
 * <p>本类是项目中唯一触碰 JNA/原生窗口的类。
 */
@Slf4j
final class OverlayNative {

    /**
     * JNA 5.13 的 WinUser 未声明这两个常量（值取自 winuser.h，稳定不变）
     */
    private static final int WS_EX_TOOLWINDOW = 0x00000080;
    private static final int WS_EX_NOACTIVATE = 0x08000000;

    private static volatile boolean hwndWarned;
    private static volatile boolean styleWarned;

    private OverlayNative() {
    }

    /**
     * 获取 AWT 窗口的原生 HWND。
     *
     * @return 句柄值；获取失败返回 0
     */
    static long getHwnd(Component window) {
        if (window == null || !window.isDisplayable()) return 0;
        try {
            Object peer = window.getPeer(); // JDK 8: public（deprecated），peer 未初始化时为 null
            if (peer == null) return 0;
            Method m = peer.getClass().getMethod("getHWnd");
            return ((Number) m.invoke(peer)).longValue();
        } catch (Throwable t) {
            if (!hwndWarned) {
                hwndWarned = true;
                log.warn("无法获取窗口句柄，鼠标穿透不可用（悬浮窗将拦截鼠标点击）: {}", t.toString());
            }
            return 0;
        }
    }

    /**
     * 幂等地应用窗口扩展样式（读-改-写，仅在有差异时写入，可周期性重复调用防样式漂移）。
     *
     * @param window       AWT 窗口
     * @param clickThrough true = 鼠标穿透（WS_EX_TRANSPARENT）
     */
    static void applyStyle(Component window, boolean clickThrough) {
        long hwnd = getHwnd(window);
        if (hwnd == 0) return;
        try {
            WinDef.HWND h = new WinDef.HWND(Pointer.createConstant(hwnd));

            int old = User32.INSTANCE.GetWindowLong(h, WinUser.GWL_EXSTYLE);
            int desired = old | WinUser.WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE;
            if (clickThrough) {
                desired |= WinUser.WS_EX_TRANSPARENT;
            } else {
                desired &= ~WinUser.WS_EX_TRANSPARENT;
            }

            if (desired != old) {
                // 诊断：样式发生漂移才会走到这里（幂等复查本应相等跳过）。
                // 每次真实写入都会带 SWP_FRAMECHANGED 刷窗口，可能造成可见闪烁——
                // 若日志高频出现此条，说明有外部组件在改扩展样式。
                log.debug("窗口扩展样式漂移并被纠正: old=0x{} desired=0x{}", Integer.toHexString(old), Integer.toHexString(desired));
                User32.INSTANCE.SetWindowLong(h, WinUser.GWL_EXSTYLE, desired);
                // 刷新非客户区/任务栏登记，让 TOOLWINDOW 立即生效
                User32.INSTANCE.SetWindowPos(h, null, 0, 0, 0, 0,
                        WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE | WinUser.SWP_NOZORDER
                                | WinUser.SWP_NOACTIVATE | WinUser.SWP_FRAMECHANGED);
            }
        } catch (Throwable t) {
            if (!styleWarned) {
                styleWarned = true;
                log.warn("设置窗口扩展样式失败，鼠标穿透不可用（悬浮窗将拦截鼠标点击）: {}", t.toString());
            }
        }
    }
}
