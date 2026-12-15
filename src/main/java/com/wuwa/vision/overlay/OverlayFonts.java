package com.wuwa.vision.overlay;

import lombok.extern.slf4j.Slf4j;

import java.awt.*;
import java.io.InputStream;

/**
 * 打包内置字体 思源黑体 / Noto Sans SC（SIL OFL 1.1，见 resources/fonts/OFL.txt），
 * 全窗口统一使用——中西文（拉丁/数字/常用符号）均由本字体覆盖，不再依赖系统字体。
 *
 * <p><b>必须是 TrueType 轮廓（.ttf）的静态字重，不能用 .otf/CFF：</b>
 * 开发环境的 Oracle JDK 8u73 光栅化器无法渲染 CFF 轮廓——字体"加载成功"
 * （cmap 可读、canDisplay 返回 true、日志无告警），但 drawString 画不出任何
 * 墨迹、FontMetrics 度量为垃圾值（ascent 为负），导致全部文字消失、按钮塌缩。
 * 现有文件由 google/fonts 的 {@code NotoSansSC[wght].ttf} 经 fontTools
 * instancer 固定 wght=500/700 导出（JDK8 不识别可变字体轴）。
 *
 * <p><b>常规字重用 Medium(500) 而非 Regular(400)：</b>Google 分发版不带
 * Windows Hinting，12px 小字（面板状态行）在灰度抗锯齿下笔画发散偏"虚"；
 * 500 比 400 多约 10% 墨量，小字更实，大字无感知负担（雅黑同尺寸墨量
 * 与 400 相当但靠 hinting 钉在像素网格上——思源补不了 hint，只能补重量）。
 *
 * <p>字重：代码只用 PLAIN / BOLD 两种样式。个别缺字（✗⏳ 等）由本类的
 * {@link #drawRuns} 逐字回退处理（雅黑 → Segoe UI Symbol/Emoji）——
 * 悬浮框与标定面板共用此机制。
 *
 * <p>从 classpath 经 Font.createFont 加载，不依赖目标机器是否安装该字体；
 * 加载失败（资源缺失/损坏）时静默回退系统雅黑。
 */
@Slf4j
public final class OverlayFonts {

    /**
     * 常规样式基字体：Noto Sans SC Medium(500)，见类注释
     */
    private static final String PLAIN_PATH = "/fonts/NotoSansSC-Medium.ttf";
    private static final String BOLD_PATH = "/fonts/NotoSansSC-Bold.ttf";
    /**
     * 加载失败时的兜底族（Windows 自带）
     */
    private static final String FALLBACK_FAMILY = "Microsoft YaHei";

    /**
     * 1pt 基字体（createFont 固定 1pt，用时 deriveFont 指定字号/样式）
     */
    private static Font plainBase;
    private static Font boldBase;

    static {
        plainBase = load(PLAIN_PATH);
        boldBase = load(BOLD_PATH);
        if (plainBase == null || boldBase == null) {
            log.warn("思源黑体加载失败（plain={} bold={}），文字将回退系统微软雅黑",
                    plainBase != null, boldBase != null);
        }
    }

    private OverlayFonts() {
    }

    private static Font load(String path) {
        try (InputStream in = OverlayFonts.class.getResourceAsStream(path)) {
            if (in == null) {
                log.warn("classpath 字体不存在: {}", path);
                return null;
            }
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (Exception e) {
            log.warn("字体解析失败 {}: {}", path, e.toString());
            return null;
        }
    }

    /**
     * 思源黑体（指定字号/样式），加载失败时回退雅黑。
     */
    public static Font font(int size, int style) {
        Font base = (style & Font.BOLD) != 0 ? boldBase : plainBase;
        if (base == null) base = plainBase != null ? plainBase : boldBase;
        if (base == null) return new Font(FALLBACK_FAMILY, style, size);
        return base.deriveFont(style, (float) size);
    }

    // ═══════════════════════════════════════════════
    //  缺字回退绘制（悬浮框 / 标定面板共用；自 OverlayWindow 收编）
    // ═══════════════════════════════════════════════

    /**
     * 基字体（思源）缺字时的回退链。思源缺 ✗⏳ℹ 等，雅黑缺 ⏳⏸ 等，
     * Segoe UI Symbol 实测全覆盖，Dialog 兜底。
     */
    private static final String[] FALLBACK_FONTS =
            {"Microsoft YaHei", "Segoe UI Symbol", "Segoe UI Emoji", "Dialog"};

    /**
     * 单字符选字体：基字体能显示用基字体，否则按回退链逐个试
     */
    public static Font pickFont(char ch, Font base) {
        if (base.canDisplay(ch)) return base;
        for (String name : FALLBACK_FONTS) {
            Font f = new Font(name, base.getStyle(), base.getSize());
            if (f.canDisplay(ch)) return f;
        }
        return base; // 兜底（理论上到不了）
    }

    /**
     * 按字体能力分段绘制（同一 run 内字体一致），x 为起点，y 为基线。
     * 基字体缺的字符自动切回退链——直接 {@code drawString} 会画出豆腐块。
     */
    public static void drawRuns(Graphics2D g, String text, int x, int baseline,
                                Font base, Color color) {
        if (text == null || text.isEmpty()) return;
        int cx = x;
        int i = 0;
        while (i < text.length()) {
            Font f = pickFont(text.charAt(i), base);
            int j = i + 1;
            while (j < text.length() && pickFont(text.charAt(j), base).equals(f)) j++;
            String run = text.substring(i, j);
            g.setFont(f);
            g.setColor(color);
            g.drawString(run, cx, baseline);
            cx += g.getFontMetrics(f).stringWidth(run);
            i = j;
        }
    }

    /**
     * 分段量宽（与 {@link #drawRuns} 同口径，保证测量/绘制一致）
     */
    public static int stringWidth(Graphics2D g, String text, Font base) {
        if (text == null || text.isEmpty()) return 0;
        int w = 0;
        int i = 0;
        while (i < text.length()) {
            Font f = pickFont(text.charAt(i), base);
            int j = i + 1;
            while (j < text.length() && pickFont(text.charAt(j), base).equals(f)) j++;
            w += g.getFontMetrics(f).stringWidth(text.substring(i, j));
            i = j;
        }
        return w;
    }
}
