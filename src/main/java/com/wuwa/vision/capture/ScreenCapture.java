package com.wuwa.vision.capture;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * 屏幕截取接口，支持多种实现：
 * <ul>
 *   <li>{@link java.awt.Robot} — JDK 自带，~10-15 FPS，兼容性最好</li>
 *   <li>JNA BitBlt — 调用 Win32 GDI32，~30+ FPS，仅 Windows</li>
 *   <li>DXGI Screen Capture — DirectX，最高性能</li>
 * </ul>
 *
 * <p>所有坐标使用屏幕绝对坐标（与多显示器兼容）。</p>
 */
public interface ScreenCapture {

    /**
     * 截取屏幕指定区域。
     *
     * @param region 屏幕绝对坐标区域
     * @return 截取的图像（ARGB 格式）
     */
    BufferedImage capture(Rectangle region);

    /**
     * 截取整个主屏幕。
     */
    BufferedImage captureFullScreen();

    /**
     * 获取主屏幕尺寸。
     */
    Dimension getScreenSize();
}
