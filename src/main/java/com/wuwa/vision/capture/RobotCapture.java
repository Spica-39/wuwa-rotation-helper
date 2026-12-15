package com.wuwa.vision.capture;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * 基于 {@link java.awt.Robot} 的屏幕截取实现。
 *
 * <h3>屏幕探测策略</h3>
 * <p>不同 JDK 版本、Windows DPI 缩放、多显示器组合下，单一 API 可能返回不准确的值。
 * 这里用 3 种 JDK API 分别获取宽高，取各自的最大值，确保截取范围覆盖真实屏幕。
 *
 * <h3>后续优化方向</h3>
 * <p>如需更高帧率（30+ FPS），可替换为 JNA BitBlt 或 DXGI 实现，都实现了
 * {@link ScreenCapture} 接口，调用方无需修改代码。
 *
 * @see ScreenCapture
 * @see CaptureRegion
 */
@Slf4j
@Component
public class RobotCapture implements ScreenCapture {

    /**
     * JDK 的屏幕"机器人"
     */
    private final Robot robot;

    /**
     * 探测到的主屏幕真实像素范围，原点为 (0,0)，宽高为实际分辨率。
     * 后续所有截取都以这个区域为边界进行裁剪。
     */
    private final Rectangle screenBounds;

    /**
     * 构造 Robot 实例并探测屏幕尺寸。
     *
     * <p>构造失败（如当前环境无图形界面）会直接抛 {@link RuntimeException}，
     * 因为这是应用的核心依赖，没有截屏能力整个程序无法工作。
     */
    public RobotCapture() {
        try {
            this.robot = new Robot();
            // setAutoDelay(0): 关闭 Robot 模拟操作时的自动延迟。
            // Robot 默认在每次 mouseMove/keyPress 等操作后会 sleep 一小段时间，
            // 但我们只用它截图，不模拟输入，设为 0 避免不必要的等待。
            robot.setAutoDelay(0);
            this.screenBounds = detectScreenBounds();
            log.info("RobotCapture 初始化: 屏幕 {}x{}", screenBounds.width, screenBounds.height);
        } catch (AWTException e) {
            throw new RuntimeException("无法创建 Robot 实例", e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>实现细节：调用 {@link Rectangle#intersection(Rectangle)} 取请求区域与屏幕边界的交集。
     * 这样即使调用方传入了一个部分超出屏幕的区域（比如窗口被拖到屏幕边缘），
     * 也不会导致 Robot 抛异常或截到黑边——自动裁剪到屏幕范围内。
     */
    @Override
    public BufferedImage capture(Rectangle region) {
        if (region == null) {
            return captureFullScreen();
        }
        // intersection = 两个矩形的交集区域。
        // 例如：屏幕 0,0-1920x1080，请求 1900,1000-100x100
        //      → 交集为 1900,1000-20x80（超出屏幕的部分被裁掉）
        Rectangle safeRect = screenBounds.intersection(region);
        if (safeRect.isEmpty()) {
            log.warn("截取区域 {} 超出屏幕范围 {}，返回 1x1 空图", region, screenBounds);
            // TYPE_INT_ARGB = 每像素 4 字节 (Alpha + Red + Green + Blue)，
            // 带透明通道，和 Robot.createScreenCapture 的输出格式一致（TYPE_INT_RGB→TYPE_3BYTE_BGR 需转换）
            return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        }
        return robot.createScreenCapture(safeRect);
    }

    /**
     * {@inheritDoc}
     *
     * <p>直接截取整个 screenBounds 区域，不做裁剪。
     */
    @Override
    public BufferedImage captureFullScreen() {
        return robot.createScreenCapture(screenBounds);
    }

    /**
     * {@inheritDoc}
     *
     * <p>每次调用都 new 一个 Dimension 返回，避免外部修改影响内部状态。
     */
    @Override
    public Dimension getScreenSize() {
        return new Dimension(screenBounds.width, screenBounds.height);
    }

    // ═══════════════════════════════════════════════
    //  屏幕尺寸探测
    // ═══════════════════════════════════════════════

    /**
     * 多种方式探测屏幕真实像素尺寸，取最大值。
     *
     * <h3>为什么要多种方式？</h3>
     * <p>不同 JDK 版本、Windows DPI 缩放比例下，单一 API 返回值不一致：
     * <ul>
     *   <li>Windows 125%/150% 缩放时，{@code Toolkit.getScreenSize()} 可能返回"缩放后"的逻辑尺寸</li>
     *   <li>多显示器环境下，{@code getDefaultScreenDevice()} 可能拿到副屏的数据</li>
     *   <li>某些 JDK 版本 bug 导致 {@code getDisplayMode()} 返回 0×0</li>
     * </ul>
     * 取三个值的各自最大值，宁可多截一点，也不漏掉边缘像素。
     *
     * <h3>为什么 union 不参与计算？</h3>
     * <p>{@link #logUnionBounds()} 计算的是<b>所有显示器联合</b>的矩形区域。
     * 如果有两个 1920×1080 的屏幕左右并排，union 会是 3840×1080——
     * 但我们只关心主屏幕（游戏全屏所在的屏幕），union 过大反而会截到副屏内容。
     * 所以 union 仅作为 debug 日志，不参与宽度/高度计算。
     */
    private Rectangle detectScreenBounds() {
        int w = 0, h = 0;

        // 三个探测路径各取一次，每次 Math.max 保留更大的值
        w = Math.max(w, fromToolkit().width);
        w = Math.max(w, fromDisplayMode().width);
        w = Math.max(w, fromGraphicsConfig().width);

        h = Math.max(h, fromToolkit().height);
        h = Math.max(h, fromDisplayMode().height);
        h = Math.max(h, fromGraphicsConfig().height);

        // 多屏联合区域仅作参考日志，不参与最大值计算（可能远超主屏）
        logUnionBounds();

        // 极端兜底：如果三种方式都失败（返回 0），退回到最常见的 1080p 分辨率
        if (w <= 0 || h <= 0) {
            w = 1920;
            h = 1080;
            log.warn("无法获取屏幕尺寸，使用兜底值 {}x{}", w, h);
        }

        // 返回以 (0,0) 为原点、实际分辨率为宽高的矩形，
        // 表示"主屏幕左上角到右下角"的完整区域
        return new Rectangle(0, 0, w, h);
    }

    /**
     * 方式1: {@link Toolkit#getScreenSize()} —— 通常最可靠。
     *
     * <p>{@link Toolkit} 是 AWT 的"工具箱"单例，封装了与底层系统的交互。
     * {@code getScreenSize()} 返回主屏幕尺寸，大多数情况下准确。
     *
     * <p><b>已知问题：</b>Windows 高 DPI 缩放（125%/150%）且 JDK 8 未配置
     * {@code -Dsun.java2d.dpiaware=true} 时，可能返回缩放后的"逻辑像素"而非物理像素。
     */
    private Dimension fromToolkit() {
        Dimension d = Toolkit.getDefaultToolkit().getScreenSize();
        log.debug("  Toolkit: {}x{}", d.width, d.height);
        return d;
    }

    /**
     * 方式2: {@link GraphicsDevice#getDisplayMode()} —— 获取当前显示模式。
     *
     * <p>{@link GraphicsDevice} 代表一个物理显示设备（显示器），
     * 通过 {@link GraphicsEnvironment}（本地图形环境）拿到默认设备。
     * {@code getDisplayMode()} 返回当前分辨率、刷新率、位深等信息。
     *
     * <p><b>已知问题：</b>多显示器 + JDK 8 时，{@code getDefaultScreenDevice()}
     * 可能错误地返回副屏设备，导致宽高偏小。这也是为什么要和另外两个值取 max。
     */
    private Dimension fromDisplayMode() {
        try {
            GraphicsDevice dev = GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice();
            DisplayMode mode = dev.getDisplayMode();
            log.debug("  DisplayMode: {}x{}", mode.getWidth(), mode.getHeight());
            return new Dimension(mode.getWidth(), mode.getHeight());
        } catch (Exception e) {
            log.debug("  DisplayMode 获取失败: {}", e.getMessage());
            return new Dimension(0, 0);
        }
    }

    /**
     * 方式3: {@link GraphicsConfiguration#getBounds()} —— 多屏下更准确。
     *
     * <p>{@link GraphicsConfiguration} 描述一个图形设备的配置（分辨率、颜色模型等）。
     * 通过 {@code GraphicsDevice.getDefaultConfiguration().getBounds()} 拿到该设备的
     * 屏幕矩形区域（包含左上角坐标和宽高）。
     *
     * <p>与 {@link #fromDisplayMode()} 的区别：
     * <ul>
     *   <li>{@code DisplayMode} — 纯粹的分辨率（宽×高×位深×刷新率）</li>
     *   <li>{@code GraphicsConfiguration.getBounds()} — 屏幕矩形（含坐标偏移），
     *       在多屏环境下 width/height 就是该屏幕的分辨率，但带了坐标信息</li>
     * </ul>
     */
    private Dimension fromGraphicsConfig() {
        try {
            GraphicsDevice dev = GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice();
            Rectangle bounds = dev.getDefaultConfiguration().getBounds();
            log.debug("  GraphicsConfig bounds: {}x{}", bounds.width, bounds.height);
            return new Dimension(bounds.width, bounds.height);
        } catch (Exception e) {
            log.debug("  GraphicsConfig 获取失败: {}", e.getMessage());
            return new Dimension(0, 0);
        }
    }

    /**
     * 方式4 (仅日志): 所有显示器联合区域。
     *
     * <p>遍历系统中<b>所有</b> {@link GraphicsDevice}（每个显示器对应一个设备），
     * 获取每个设备的 {@link GraphicsConfiguration#getBounds()}，
     * 然后用 {@link Rectangle#union(Rectangle)} 不断合并，得到"覆盖所有屏幕的最小矩形"。
     *
     * <p>例如：两块 1920×1080 显示器左右排列 →
     * 设备0 bounds = (0, 0, 1920, 1080)
     * 设备1 bounds = (1920, 0, 1920, 1080)
     * union 结果 = (0, 0, 3840, 1080)  // 覆盖两块屏幕的矩形
     *
     * <p><b>仅作调试参考，不参与屏幕尺寸计算。</b>
     * 因为我们只截取主屏幕（游戏窗口所在的屏幕），union 会把副屏也算进来。
     */
    private void logUnionBounds() {
        try {
            Rectangle union = new Rectangle();
            for (GraphicsDevice gd : GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getScreenDevices()) {
                for (GraphicsConfiguration gc : gd.getConfigurations()) {
                    // union = 包含当前矩形和参数矩形的最小外接矩形，不断向外"撑大"
                    union = union.union(gc.getBounds());
                }
            }
            log.debug("  所有屏幕联合: {}x{}", union.width, union.height);
        } catch (Exception e) {
            log.debug("  联合区域获取失败: {}", e.getMessage());
        }
    }
}
