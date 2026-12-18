package com.wuwa.vision.overlay;

import com.wuwa.vision.config.CalibrationPanelConfigService;
import lombok.extern.slf4j.Slf4j;

import static com.wuwa.vision.overlay.OverlayFonts.drawRuns;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 匹配标定悬浮面板 —— 独立可点小窗，与游戏提示窗 {@link OverlayWindow} 完全解耦。
 *
 * <p><b>职责边界：</b>
 * <ul>
 *   <li>展示「开始标定」按钮与状态/通知文案；</li>
 *   <li>点击后在<b>单线程</b>后台执行注入的任务（{@link #setTask}），防重入；</li>
 *   <li>显隐由托盘菜单控制（{@link #show()} / {@link #hide()}），本身无关闭钮。</li>
 * </ul>
 *
 * <p>不引用 OverlayWindow / 引擎 / 截屏任何类型；标定编排由装配方
 * （{@code DesktopConfig}）通过 {@code setTask} 注入，便于单独维护与替换。
 *
 * <p>窗口样式：无边框逐像素透明 + alwaysOnTop + 非穿透（要收点击）+
 * {@link OverlayNative} TOOLWINDOW/NOACTIVATE（不进任务栏、不抢焦点）。
 * 整窗可拖拽挪位置，松手落盘 {@code config/calibration-panel-settings.json}，
 * 重启还原（与主悬浮窗同规则）。
 *
 * <p><b>外观与 {@link OverlayWindow} 同源</b>：冰蓝强调色、实心底座
 * （上浅下深不透明渐变 + 顶部内高光 + 发丝内描边，不画外阴影——半透明像素
 * 压在浏览器上会闪，详见 {@code OverlayWindow#renderPanelBase}）、同一套
 * 状态/按钮语义色；
 * 字号刻意比主窗小一档（标题 13 / 按钮 13 / 状态 12）——面板只有按钮和
 * 一块固定高度的结果区，字一大就显得局促发胀；同样按屏幕分辨率同倍缩放。
 *
 * <h3>线程</h3>
 * <p>公开方法任意线程可调（内部切 EDT）；任务跑在面板私有单线程池，
 * 同一时刻只允许一轮标定。
 */
@Slf4j
public class CalibrationPanelWindow {

    // ═══════════════════════════════════════════════
    //  基准常量（1080p 设计稿，随屏幕分辨率缩放，与 OverlayWindow 同规则）
    // ═══════════════════════════════════════════════
    private static final int REF_SCREEN_W = 1920;
    private static final int REF_SCREEN_H = 1080;

    private static final int BASE_W = 352;
    private static final int BASE_ARC = 14;
    private static final int BASE_PAD = 14;
    /**
     * 底座到窗口边缘的留白（底座实心、不再画外阴影，只留圆角边距）
     */
    private static final int BASE_MARGIN = 4;

    private static final int BASE_FONT_TITLE = 13;
    private static final int BASE_FONT_BTN = 13;
    private static final int BASE_FONT_STATUS = 12;

    /**
     * 结果区固定信息行数（窗口高度写死、不随内容增高）：
     * 超出截断加省略号（完整原文走悬停提示）。
     */
    private static final int MAX_STATUS_LINES = 4;

    // ── 运行时缩放 ──
    private static double SCALE = 1.0;
    private static int W, H, ARC, PAD, MARGIN;
    private static Font FONT_TITLE, FONT_BTN, FONT_STATUS, FONT_CAPTION;

    private static int s(int base) {
        return (int) Math.round(base * SCALE);
    }

    private static Font font(int size, int style) {
        return OverlayFonts.font(size, style);
    }

    private static void applyScale(double scale) {
        SCALE = Math.max(0.7, Math.min(2.5, scale));
        W = s(BASE_W);
        ARC = s(BASE_ARC);
        PAD = s(BASE_PAD);
        MARGIN = s(BASE_MARGIN);
        FONT_TITLE = font(s(BASE_FONT_TITLE), Font.BOLD);
        FONT_BTN = font(s(BASE_FONT_BTN), Font.BOLD);
        // 状态行用 BOLD：思源无 Windows Hinting，12px 常规字重发散偏虚，
        // 粗体补足墨量后与标题/按钮观感一致（标题按钮本就是 BOLD13，显示正常）
        FONT_STATUS = font(s(BASE_FONT_STATUS), Font.BOLD);
        FONT_CAPTION = font(s(11), Font.PLAIN);
    }

    static {
        applyScale(1.0);
    }

    // ═══════════════════════════════════════════════
    //  调色板（取自 OverlayWindow，#RRGGBBAA）
    // ═══════════════════════════════════════════════
    private static Color c(int r, int g, int b, int a) {
        return new Color(r, g, b, a);
    }

    // 底座：必须不透明——半透明像素压在浏览器上会被 DWM 逐帧重混、闪一下，
    // 与主悬浮窗同因同治（见 OverlayWindow#renderPanelBase 的说明）
    private static final Color PANEL_TOP = c(0x16, 0x20, 0x2B, 0xFF);
    private static final Color PANEL_BOT = c(0x0A, 0x11, 0x19, 0xFF);
    private static final Color PANEL_BORDER = c(0xFF, 0xFF, 0xFF, 0x26);
    private static final Color PANEL_HIGHLIGHT = c(0xFF, 0xFF, 0xFF, 0x46);
    // 主强调色（冰蓝）
    private static final Color ACCENT = c(0x7F, 0xB2, 0xFF, 0xFF);
    private static final Color ACCENT_LIGHT = c(0xB6, 0xD1, 0xFF, 0xFF);
    // 文本
    private static final Color TEXT = c(0xFF, 0xFF, 0xFF, 0xF5);
    // 按钮（低调玻璃态：半透明填充 + 冰蓝字，hover 才提亮——避免大色块抢戏）
    private static final Color BTN_BG = c(0xFF, 0xFF, 0xFF, 0x10);
    private static final Color BTN_BG_HOVER = c(0x7F, 0xB2, 0xFF, 0x38);
    private static final Color BTN_BG_DISABLED = c(0xFF, 0xFF, 0xFF, 0x0C);
    private static final Color BTN_TEXT = ACCENT_LIGHT;
    private static final Color BTN_TEXT_HOVER = c(0xFF, 0xFF, 0xFF, 0xF5);
    private static final Color BTN_TEXT_DISABLED = c(0xFF, 0xFF, 0xFF, 0x55);
    private static final Color BTN_BORDER = c(0x7F, 0xB2, 0xFF, 0x4D);
    // "标定结果"小标题（压暗的说明性灰蓝，弱于正文）
    private static final Color RESULT_CAPTION = c(0x7E, 0x8A, 0x97, 0xFF);
    // 状态（就绪=中性灰、标定中=冰蓝，成功/警告/失败沿用主窗 Toast 语义色）
    private static final Color ST_INFO = c(0xB8, 0xC2, 0xCE, 0xFF);
    private static final Color ST_OK = c(0x50, 0xDC, 0x78, 0xFF);
    private static final Color ST_WARN = c(0xFF, 0x96, 0x32, 0xFF);
    private static final Color ST_ERR = c(0xFF, 0x5C, 0x5C, 0xFF);
    private static final Color ST_BUSY = ACCENT;

    // ── 任务契约 ─────────────────────────────────────

    /**
     * 标定任务：在后台单线程执行；返回值作为完成通知文案，抛异常则展示错误信息。
     * <ul>
     *   <li>以 {@code △} 开头按警告色展示（部分成功，如只回填了部分分组），其余按成功色；</li>
     *   <li><b>返回值整体显示</b>：支持 {@code \n} 分行与自动换行，结果区固定
     *       {@link #MAX_STATUS_LINES} 行内展示，超出截断加省略号；</li>
     *   <li>悬停状态行始终显示完整原文（含被截断部分）。</li>
     * </ul>
     * 装配方在此串 {@code MatchScanService#run} → {@code MatchScanApplyService#apply(true)}。
     */
    public interface Task {
        String run() throws Exception;
    }

    // ── 窗口 / 状态 ──────────────────────────────────
    private final CalibrationPanelConfigService positionSettings;

    private JFrame frame;
    private Panel panel;
    private JButton startBtn;

    /**
     * 状态行：g2 直绘（与面板标题同管线）。原 JLabel + htmlWrap 的 HTML 管线
     * 在同字体（Noto Bold12）下出墨比纯文本细约 1/3、观感偏虚——弃用 HTML；
     * 而 JLabel 纯文本不认 \n 做不了多行，故改为直绘 + FontMetrics 折行。
     * 这样与轴控制面板"就绪"（纯文本 JLabel）出墨一致。
     */
    private volatile String[] statusLines = {"● 就绪"};
    private volatile Color statusColor = ST_INFO;
    /**
     * 悬停完整原文（仅状态行区域命中）
     */
    private volatile String statusTooltip;
    /**
     * 状态行纵向区域（面板坐标），applyLayout 维护、悬停命中判断用
     */
    private volatile int statusTopY;
    private volatile int statusAreaH;

    private volatile Task task;
    /**
     * 单线程执行器：保证标定不并发；daemon 避免挡 JVM 退出。
     */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "match-scan-panel");
        t.setDaemon(true);
        return t;
    });
    /**
     * 防重入：true = 一轮标定进行中（EDT 与 worker 两侧都读）。
     */
    private final AtomicBoolean running = new AtomicBoolean(false);

    private int dragOffX, dragOffY;
    private boolean btnHover;

    public CalibrationPanelWindow(CalibrationPanelConfigService positionSettings) {
        this.positionSettings = positionSettings;
        if (SwingUtilities.isEventDispatchThread()) {
            initUi();
        } else {
            try {
                SwingUtilities.invokeAndWait(this::initUi);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (InvocationTargetException e) {
                throw new IllegalStateException("标定面板初始化失败", e.getCause());
            }
        }
    }

    /**
     * 按钮在面板内的区域（拖拽时避开；绘制用）。
     */
    private Rectangle btnBounds() {
        return new Rectangle(PAD, PAD + s(24), W - PAD * 2, s(30));
    }

    private void initUi() {
        panel = new Panel();
        panel.setLayout(null);

        frame = new JFrame("Wuwa Rotation Helper Calibration");
        frame.setUndecorated(true);
        frame.setBackground(new Color(0, 0, 0, 0));
        frame.setAlwaysOnTop(true);
        frame.setFocusableWindowState(false);   // 不抢游戏焦点；鼠标事件仍按光标投递
        frame.setResizable(false);
        frame.setContentPane(panel);

        startBtn = new JButton("开始标定");
        startBtn.setFocusable(false);
        startBtn.setBorderPainted(true);   // 冰蓝发丝描边（applyLayout 里 setBorder）
        startBtn.setContentAreaFilled(true);
        startBtn.setOpaque(true);
        startBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        startBtn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                btnHover = true;
                styleButton(running.get());
                panel.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                btnHover = false;
                styleButton(running.get());
                panel.repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                tryStart();
            }
        });
        panel.add(startBtn);

        // 状态行已改为 g2 直绘（无组件）；提前注册 ToolTipManager，
        // 实际提示内容/命中区域由 Panel#getToolTipText(MouseEvent) 决定
        panel.setToolTipText("");

        applyLayout();
        frame.pack();

        // 拖拽：按在按钮以外的区域挪窗（按钮自身 consume 事件，不会冒泡到 panel）
        MouseAdapter drag = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    dragOffX = e.getXOnScreen() - frame.getX();
                    dragOffY = e.getYOnScreen() - frame.getY();
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragOffX != 0 || dragOffY != 0) {
                    frame.setLocation(e.getXOnScreen() - dragOffX, e.getYOnScreen() - dragOffY);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                // 写回配置并落盘，重启后还原（与主悬浮窗拖拽同一语义）
                if (dragOffX != 0 || dragOffY != 0) {
                    Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
                    positionSettings.savePosition(
                            ratio(frame.getX(), screen.width),
                            ratio(frame.getY(), screen.height));
                }
                dragOffX = 0;
                dragOffY = 0;
            }
        };
        panel.addMouseListener(drag);
        panel.addMouseMotionListener(drag);
    }

    /**
     * 按当前缩放同步尺寸 / 字体 / 组件边界（EDT 内调用）。
     * 结果区高度写死（"标定结果"标题行 + {@link #MAX_STATUS_LINES} 行信息），
     * 窗口不随内容增高——超出由 fitStatus 截断，完整原文走悬停提示。
     */
    private void applyLayout() {
        startBtn.setBounds(btnBounds());
        startBtn.setFont(FONT_BTN);
        startBtn.setBorder(BorderFactory.createLineBorder(BTN_BORDER, Math.max(1, s(1))));
        styleButton(running.get());
        int statusTop = PAD + s(60);   // 标题(24) + 按钮(30) + 间距(6)
        int statusH = (1 + MAX_STATUS_LINES) * s(16);   // 标题行 + 信息行
        statusTopY = statusTop;
        statusAreaH = statusH;
        H = statusTop + statusH + PAD;
        panel.setPreferredSize(new Dimension(W, H));
    }

    /**
     * 按配置比例定位窗口（左上角锚点，钳制在屏幕内），与主悬浮窗同规则。
     * <p>须在 {@code frame.pack()} 之后调用（钳制需要最终窗口尺寸）。
     */
    private void positionFromConfig(Dimension screen) {
        int x = (int) Math.round(positionSettings.getXOffset() * screen.width);
        int y = (int) Math.round(positionSettings.getYOffset() * screen.height);
        x = Math.max(0, Math.min(x, screen.width - W));
        y = Math.max(0, Math.min(y, screen.height - H));
        frame.setLocation(x, y);
    }

    /**
     * 像素 → 4 位小数比例（与主悬浮窗同精度，round 可精确还原）。
     */
    private static double ratio(int px, int total) {
        return Math.round(px * 10000.0 / total) / 10000.0;
    }

    private void styleButton(boolean disabled) {
        Color bg = disabled ? BTN_BG_DISABLED : (btnHover ? BTN_BG_HOVER : BTN_BG);
        Color fg = disabled ? BTN_TEXT_DISABLED : (btnHover ? BTN_TEXT_HOVER : BTN_TEXT);
        startBtn.setBackground(bg);
        startBtn.setForeground(fg);
    }

    // ═══════════════════════════════════════════════
    //  公开方法
    // ═══════════════════════════════════════════════

    /**
     * 注入标定任务（run → apply 等），须在首次 {@link #show()} 前调用。
     */
    public void setTask(Task task) {
        this.task = task;
    }

    public void show() {
        positionSettings.saveVisible(true);   // 显隐落盘，重启还原
        SwingUtilities.invokeLater(() -> {
            // 与主悬浮窗同规则的分辨率缩放（1080p 基准）
            Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
            applyScale(Math.min(
                    (double) screen.width / REF_SCREEN_W,
                    (double) screen.height / REF_SCREEN_H));
            applyLayout();
            frame.pack();
            // 每次 show 都按配置比例定位（拖拽后内存即最新，hide/show 往返不跳位）
            positionFromConfig(screen);

            if (!frame.isDisplayable()) frame.addNotify();
            OverlayNative.applyStyle(frame, false);  // 非穿透：要收点击
            frame.setVisible(true);
            OverlayNative.applyStyle(frame, false);
            panel.repaint();
        });
    }

    public void hide() {
        positionSettings.saveVisible(false);  // 显隐落盘，重启还原
        SwingUtilities.invokeLater(() -> frame.setVisible(false));
    }

    public void destroy() {
        worker.shutdownNow();
        SwingUtilities.invokeLater(() -> frame.dispose());
    }

    /**
     * 是否有一轮标定正在执行。
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * 尝试启动标定：空闲则切到后台单线程执行 {@code task}，进行中则忽略。
     * 任意线程可调。
     */
    public void tryStart() {
        Task t = this.task;
        if (t == null) {
            setStatus("标定任务未配置", "info");
            return;
        }
        if (!running.compareAndSet(false, true)) {
            return; // 已在跑，防重入
        }
        SwingUtilities.invokeLater(() -> {
            startBtn.setEnabled(false);
            styleButton(true);
            setStatus("● 标定中…（请保持游戏画面可见）", "busy");
            panel.repaint();
        });

        worker.execute(() -> {
            String raw;
            String level;
            try {
                raw = t.run();
                if (raw == null || raw.isEmpty()) {
                    raw = "✓ 标定完成";
                }
                // △ 开头 = 部分成功（如只回填了部分分组/有用例未匹配），按警告色展示
                level = raw.startsWith("△") ? "warn" : "ok";
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                raw = "✗ 标定已中断";
                level = "error";
            } catch (Exception ex) {
                log.warn("匹配标定失败: {}", ex.getMessage(), ex);
                raw = "✗ " + (ex.getMessage() != null ? ex.getMessage() : ex.toString());
                level = "error";
            } finally {
                running.set(false);
            }
            // 完整文案整体显示（多行自适应、固定行数内展示，超高由 setStatus 截断）；
            // 悬停始终给原文，截断部分也能看全
            final String text = raw;
            final String tip = raw;
            final String lv = level;
            SwingUtilities.invokeLater(() -> {
                startBtn.setEnabled(true);
                styleButton(false);
                setStatus(text, lv, tip);
            });
        });
    }

    /**
     * 状态/通知文案（任意线程）。level: info | busy | ok | warn | error
     */
    public void setStatus(String text, String level) {
        setStatus(text, level, text);
    }

    /**
     * 状态/通知文案（任意线程）。按结果区宽度自动折行，固定
     * {@link #MAX_STATUS_LINES} 行内展示、超出截断加省略号
     * （窗口高度固定，只重绘不改尺寸）。
     *
     * @param level   {@code info | busy | ok | warn | error}
     * @param tooltip 悬停提示（始终传完整原文，结果行被截断时悬停可看全）
     */
    public void setStatus(String text, String level, String tooltip) {
        SwingUtilities.invokeLater(() -> {
            if (panel == null) return;
            statusColor = colorFor(level);
            statusTooltip = wrapTooltip(tooltip);
            panel.setToolTipText(statusTooltip == null ? "" : statusTooltip);
            statusLines = fitStatus(text);
            panel.repaint();
        });
    }

    /**
     * 按状态行宽度用 FontMetrics 折行，并压进 {@link #MAX_STATUS_LINES} 行上限：
     * 超限则截断最后一行并加省略号「…」。EDT 内调用。
     */
    private String[] fitStatus(String text) {
        if (text == null || text.isEmpty()) {
            return new String[]{""};
        }
        int maxW = W - PAD * 2;
        FontMetrics fm = panel.getFontMetrics(FONT_STATUS);
        List<String> lines = new ArrayList<>();
        for (String para : text.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < para.length(); i++) {
                char ch = para.charAt(i);
                if (line.length() > 0 && fm.stringWidth(line.toString() + ch) > maxW) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                line.append(ch);
            }
            lines.add(line.toString());
        }
        if (lines.size() > MAX_STATUS_LINES) {
            lines = new ArrayList<>(lines.subList(0, MAX_STATUS_LINES));
            StringBuilder last = new StringBuilder(lines.get(lines.size() - 1));
            while (last.length() > 0 && fm.stringWidth(last.toString() + "…") > maxW) {
                last.deleteCharAt(last.length() - 1);
            }
            last.append("…");
            lines.set(lines.size() - 1, last.toString());
        }
        return lines.toArray(new String[0]);
    }

    /**
     * 悬停提示：多行（\n）转 <br>，长文案 HTML 定宽换行；短文案走纯文本。
     */
    private static String wrapTooltip(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String esc = escapeHtml(text);
        boolean multi = esc.indexOf('\n') >= 0;
        esc = esc.replace("\n", "<br>");
        return esc.length() <= 20 && !multi
                ? esc
                : "<html><body style='width:300px'>" + esc + "</body></html>";
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Color colorFor(String level) {
        if (level == null) return ST_INFO;
        switch (level) {
            case "ok":
                return ST_OK;
            case "warn":
                return ST_WARN;
            case "error":
                return ST_ERR;
            case "busy":
                return ST_BUSY;
            default:
                return ST_INFO;
        }
    }

    // ═══════════════════════════════════════════════
    //  绘制
    // ═══════════════════════════════════════════════

    private final class Panel extends JPanel {
        private static final long serialVersionUID = 1L;

        Panel() {
            setOpaque(false);
        }

        /**
         * 悬停提示只在状态行区域内响应（其它区域是标题/按钮，不该弹状态原文）。
         */
        @Override
        public String getToolTipText(MouseEvent e) {
            String tip = statusTooltip;
            if (tip == null || tip.isEmpty()) return null;
            return e.getY() >= statusTopY && e.getY() <= statusTopY + statusAreaH
                    ? tip : null;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            // 底座区域（窗口边缘留 MARGIN 作为圆角边距）
            int x = MARGIN, y = MARGIN, w = W - MARGIN * 2, h = H - MARGIN * 2;

            // 1) 实心底：上浅下深（不透明，无外阴影——半透明像素在浏览器上会闪）
            g2.setPaint(new GradientPaint(x, y, PANEL_TOP, x, y + h, PANEL_BOT));
            g2.fill(new RoundRectangle2D.Double(x, y, w, h, ARC, ARC));

            // 2) 顶部内高光（上边缘一条渐隐亮线，玻璃质感的关键）
            g2.setColor(PANEL_HIGHLIGHT);
            g2.setStroke(new BasicStroke(s(3) / 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(new Line2D.Double(x + ARC * 0.6, y + 1, x + w - ARC * 0.6, y + 1));

            // 3) 内描边（内缩 1.5px，整条线都落在不透明底色上）
            g2.setColor(PANEL_BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new RoundRectangle2D.Double(x + 1.5, y + 1.5, w - 3, h - 3, ARC, ARC));

            // 标题左侧冰蓝小方点（与 13 号字视觉居中）
            g2.setColor(ACCENT);
            g2.fill(new RoundRectangle2D.Double(PAD - s(8), PAD + s(4), s(5), s(5), s(5), s(5)));

            // 标题
            g2.setFont(FONT_TITLE);
            g2.setColor(TEXT);
            g2.drawString("匹配标定", PAD, PAD + s(15));

            // 标定结果区（固定高度：小标题行 + 信息行，与标题同一条 g2 直绘管线）
            int lineH = s(16);
            g2.setFont(FONT_CAPTION);
            g2.setColor(RESULT_CAPTION);
            FontMetrics fc = g2.getFontMetrics(FONT_CAPTION);
            g2.drawString("标定结果", PAD,
                    statusTopY + (lineH - fc.getHeight()) / 2 + fc.getAscent());

            FontMetrics fm = g2.getFontMetrics(FONT_STATUS);
            String[] lines = statusLines;
            for (int i = 0; i < lines.length; i++) {
                int baseline = statusTopY + lineH + i * lineH
                        + (lineH - fm.getHeight()) / 2 + fm.getAscent();
                // 逐字回退绘制：思源缺 ✗ 等符号，直接 drawString 会画豆腐块
                drawRuns(g2, lines[i], PAD, baseline, FONT_STATUS, statusColor);
            }

            g2.dispose();
        }
    }
}
