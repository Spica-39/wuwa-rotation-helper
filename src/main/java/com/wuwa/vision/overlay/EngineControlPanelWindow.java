package com.wuwa.vision.overlay;

import com.wuwa.vision.config.ControlPanelConfigService;
import com.wuwa.vision.engine.RotationEngine;
import com.wuwa.vision.engine.model.Rotation;
import lombok.extern.slf4j.Slf4j;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.lang.reflect.InvocationTargetException;

/**
 * 轴控制悬浮面板 —— 独立可点小窗，与游戏提示窗 {@link OverlayWindow} 解耦。
 *
 * <p><b>职责边界：</b>
 * <ul>
 *   <li>展示当前轴简略信息（轴名 + 状态/进度）与「开始 / 停止」按钮；</li>
 *   <li>按钮直调 {@link RotationEngine#start()} / {@link RotationEngine#stop()}；</li>
 *   <li>可见期间每 500ms 轮询引擎状态刷新展示；显隐由托盘菜单控制，本身无关闭钮。</li>
 * </ul>
 *
 * <p>窗口样式与 {@link CalibrationPanelWindow} 同规格：无边框逐像素透明 +
 * alwaysOnTop + 非穿透（要收点击）+ {@link OverlayNative} TOOLWINDOW/NOACTIVATE
 * （不进任务栏、不抢游戏焦点）。整窗可拖拽挪位置，松手落盘
 * {@code config/control-panel-settings.json}，重启还原（与主悬浮窗同规则）。
 *
 * <h3>线程</h3>
 * <p>公开方法任意线程可调（内部切 EDT）；轮询 Timer 只在可见期间运行。
 */
@Slf4j
public class EngineControlPanelWindow {

    // ═══════════════════════════════════════════════
    //  基准常量（1080p 设计稿，随屏幕分辨率缩放，与主窗同规则）
    // ═══════════════════════════════════════════════
    private static final int REF_SCREEN_W = 1920;
    private static final int REF_SCREEN_H = 1080;

    private static final int BASE_W = 248;
    private static final int BASE_H = 126;
    private static final int BASE_ARC = 14;
    private static final int BASE_PAD = 14;
    /**
     * 底座到窗口边缘的留白（底座实心、不再画外阴影，只留圆角边距）
     */
    private static final int BASE_MARGIN = 4;

    private static final int BASE_FONT_TITLE = 13;
    private static final int BASE_FONT_BTN = 13;
    private static final int BASE_FONT_STATUS = 12;

    // ── 运行时缩放 ──
    private static double SCALE = 1.0;
    private static int W, H, ARC, PAD, MARGIN;
    private static Font FONT_TITLE, FONT_BTN, FONT_STATUS;

    private static int s(int base) {
        return (int) Math.round(base * SCALE);
    }

    private static Font font(int size, int style) {
        return OverlayFonts.font(size, style);
    }

    private static void applyScale(double scale) {
        SCALE = Math.max(0.7, Math.min(2.5, scale));
        W = s(BASE_W);
        H = s(BASE_H);
        ARC = s(BASE_ARC);
        PAD = s(BASE_PAD);
        MARGIN = s(BASE_MARGIN);
        FONT_TITLE = font(s(BASE_FONT_TITLE), Font.BOLD);
        FONT_BTN = font(s(BASE_FONT_BTN), Font.BOLD);
        // 状态行用 BOLD：思源无 Windows Hinting，12px 常规字重发散偏虚，
        // 粗体补足墨量后与标题/按钮观感一致（标题按钮本就是 BOLD13，显示正常）
        FONT_STATUS = font(s(BASE_FONT_STATUS), Font.BOLD);
    }

    static {
        applyScale(1.0);
    }

    // ═══════════════════════════════════════════════
    //  调色板（取自 CalibrationPanelWindow，#RRGGBBAA）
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
    private static final Color TEXT_DIM = c(0xB8, 0xC2, 0xCE, 0xFF);
    // 按钮（低调玻璃态，同标定面板）
    private static final Color BTN_BG = c(0xFF, 0xFF, 0xFF, 0x10);
    private static final Color BTN_BG_HOVER = c(0x7F, 0xB2, 0xFF, 0x38);
    private static final Color BTN_BG_DISABLED = c(0xFF, 0xFF, 0xFF, 0x0C);
    private static final Color BTN_TEXT = ACCENT_LIGHT;
    private static final Color BTN_TEXT_HOVER = c(0xFF, 0xFF, 0xFF, 0xF5);
    private static final Color BTN_TEXT_DISABLED = c(0xFF, 0xFF, 0xFF, 0x55);
    private static final Color BTN_BORDER = c(0x7F, 0xB2, 0xFF, 0x4D);
    // 状态（就绪/停止=中性灰、执行中=冰蓝、未加载=偏红）
    private static final Color ST_INFO = c(0xB8, 0xC2, 0xCE, 0xFF);
    private static final Color ST_ERR = c(0xFF, 0x5C, 0x5C, 0xFF);
    private static final Color ST_BUSY = ACCENT;
    private static final Color ST_OK = c(0x50, 0xDC, 0x78, 0xFF);

    // ── 窗口 / 状态 ──────────────────────────────────
    private final RotationEngine engine;
    /**
     * 位置比例读写（config/control-panel-settings.json）
     */
    private final ControlPanelConfigService positionSettings;

    private JFrame frame;
    private Panel panel;
    private JButton startBtn;
    private JButton stopBtn;
    private JLabel nameLabel;
    private JLabel statusLabel;

    /**
     * 可见期间的状态轮询（EDT Timer，hide 时停）
     */
    private final Timer pollTimer = new Timer(500, e -> refreshFromEngine());

    private int dragOffX, dragOffY;
    private boolean startHover, stopHover;

    public EngineControlPanelWindow(RotationEngine engine, ControlPanelConfigService positionSettings) {
        this.engine = engine;
        this.positionSettings = positionSettings;
        if (SwingUtilities.isEventDispatchThread()) {
            initUi();
        } else {
            try {
                SwingUtilities.invokeAndWait(this::initUi);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (InvocationTargetException e) {
                throw new IllegalStateException("控制面板初始化失败", e.getCause());
            }
        }
        pollTimer.setRepeats(true);
    }

    // ── 按钮区域（两枚并排，拖拽时避开；绘制无关） ──
    private int btnY() {
        return PAD + s(68);
    }

    private int btnW() {
        return (W - PAD * 2 - s(8)) / 2;
    }

    private Rectangle startBtnBounds() {
        return new Rectangle(PAD, btnY(), btnW(), s(30));
    }

    private Rectangle stopBtnBounds() {
        return new Rectangle(PAD + btnW() + s(8), btnY(), btnW(), s(30));
    }

    private void initUi() {
        panel = new Panel();
        panel.setLayout(null);

        frame = new JFrame("Wuwa Rotation Helper Control");
        frame.setUndecorated(true);
        frame.setBackground(new Color(0, 0, 0, 0));
        frame.setAlwaysOnTop(true);
        frame.setFocusableWindowState(false);   // 不抢游戏焦点；鼠标事件仍按光标投递
        frame.setResizable(false);
        frame.setContentPane(panel);

        // 纯文字不带 ▶/⏹：雅黑无这些字形会渲染成方框（浏览器有字体回退，Swing 没有）
        startBtn = new JButton("开始");
        styleButton(startBtn, false, false);
        startBtn.setFocusable(false);
        startBtn.setBorder(BorderFactory.createLineBorder(BTN_BORDER, Math.max(1, s(1))));
        startBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bindButton(startBtn, true);
        panel.add(startBtn);

        stopBtn = new JButton("停止");
        styleButton(stopBtn, false, false);
        stopBtn.setFocusable(false);
        stopBtn.setBorder(BorderFactory.createLineBorder(BTN_BORDER, Math.max(1, s(1))));
        stopBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        bindButton(stopBtn, false);
        panel.add(stopBtn);

        nameLabel = new JLabel("未加载轴");
        nameLabel.setForeground(TEXT_DIM);
        panel.add(nameLabel);

        statusLabel = new JLabel("● 就绪");
        statusLabel.setForeground(ST_INFO);
        panel.add(statusLabel);

        applyLayout();
        frame.pack();

        // 拖拽：按在按钮/标签以外的区域挪窗（组件自身 consume 事件）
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
     * hover 跟随 + 点击分发。isStart=true → 开始，false → 停止。
     */
    private void bindButton(JButton btn, boolean isStart) {
        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                if (isStart) startHover = true;
                else stopHover = true;
                styleAll();
                panel.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (isStart) startHover = false;
                else stopHover = false;
                styleAll();
                panel.repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (isStart) {
                    engine.start();
                } else {
                    engine.stop();
                }
                refreshFromEngine();
            }
        });
    }

    /**
     * 按当前缩放同步尺寸 / 字体 / 组件边界（EDT 内调用）。
     */
    private void applyLayout() {
        panel.setPreferredSize(new Dimension(W, H));
        startBtn.setBounds(startBtnBounds());
        stopBtn.setBounds(stopBtnBounds());
        startBtn.setFont(FONT_BTN);
        stopBtn.setFont(FONT_BTN);
        startBtn.setBorder(BorderFactory.createLineBorder(BTN_BORDER, Math.max(1, s(1))));
        stopBtn.setBorder(BorderFactory.createLineBorder(BTN_BORDER, Math.max(1, s(1))));
        nameLabel.setFont(FONT_STATUS);
        nameLabel.setBounds(PAD, PAD + s(24), W - PAD * 2, s(16));
        statusLabel.setFont(FONT_STATUS);
        statusLabel.setBounds(PAD, PAD + s(42), W - PAD * 2, s(16));
        styleAll();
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

    private void styleButton(JButton btn, boolean disabled, boolean hover) {
        Color bg = disabled ? BTN_BG_DISABLED : (hover ? BTN_BG_HOVER : BTN_BG);
        Color fg = disabled ? BTN_TEXT_DISABLED : (hover ? BTN_TEXT_HOVER : BTN_TEXT);
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setEnabled(!disabled);
    }

    /**
     * 按引擎状态统一刷新两枚按钮的可点性与配色（EDT 内调用）。
     */
    private void styleAll() {
        if (startBtn == null || stopBtn == null) return;
        boolean loaded = engine.getCurrentRotation() != null;
        boolean active = engine.isRunning() || engine.isCountdownActive();
        boolean canStart = loaded && !active;
        boolean canStop = active;
        styleButton(startBtn, !canStart, startHover && canStart);
        styleButton(stopBtn, !canStop, stopHover && canStop);
    }

    /**
     * 从引擎拉一次状态刷新展示（EDT 内调用；Timer 与按钮点击后都走这里）。
     *
     * <p>状态文案与控制台 {@code ConsoleView} 同语义：
     * 未加载 / 就绪 / 倒计时 / 执行中（带角色进度）/ 等待入场 / 已停止 / 已完成。
     */
    private void refreshFromEngine() {
        if (nameLabel == null) return;
        Rotation r = engine.getCurrentRotation();
        int total = engine.getTotalCharacters();
        int ci = engine.getCurrentCharacterIndex();
        int ai = engine.getCurrentActionIndex();

        if (r == null) {
            nameLabel.setText("未加载轴");
            statusLabel.setText("● 请先在配置面板加载轴");
            statusLabel.setForeground(ST_ERR);
        } else {
            nameLabel.setText(truncate(r.getName(), 24));
            nameLabel.setForeground(TEXT);

            String text;
            Color color;
            if (engine.isCountdownActive()) {
                int sec = (int) Math.ceil(engine.getCountdownRemainingMs() / 1000.0);
                // 前缀用 ● 而非 ⏳：思源/雅黑都没有 ⏳ 字形（会画豆腐块），
                // 且与本面板其它状态（● 就绪/● 执行中…）前缀统一
                text = "● 倒计时 " + sec + "s";
                color = ST_BUSY;
            } else if (engine.isRunning()) {
                if (ai == -1) {
                    text = "● 等待入场 · 角色 " + (ci + 1) + "/" + total;
                    color = ST_BUSY;
                } else {
                    text = "● 执行中 · 角色 " + (ci + 1) + "/" + total;
                    color = ST_BUSY;
                }
            } else if (total > 0 && ci >= total) {
                text = "● 已完成";
                color = ST_OK;
            } else if (ci >= 0) {
                text = "● 已停止";
                color = ST_INFO;
            } else {
                text = "● 就绪";
                color = ST_INFO;
            }
            statusLabel.setText(text);
            statusLabel.setForeground(color);
        }
        styleAll();
        panel.repaint();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    // ═══════════════════════════════════════════════
    //  公开方法
    // ═══════════════════════════════════════════════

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

            refreshFromEngine();
            pollTimer.start();   // 可见才轮询，隐藏时不耗电
            panel.repaint();
        });
    }

    public void hide() {
        positionSettings.saveVisible(false);  // 显隐落盘，重启还原
        SwingUtilities.invokeLater(() -> {
            pollTimer.stop();
            frame.setVisible(false);
        });
    }

    public void destroy() {
        pollTimer.stop();
        SwingUtilities.invokeLater(() -> frame.dispose());
    }

    // ═══════════════════════════════════════════════
    //  绘制
    // ═══════════════════════════════════════════════

    private final class Panel extends JPanel {
        private static final long serialVersionUID = 1L;

        Panel() {
            setOpaque(false);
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

            // 标题左侧冰蓝小方点
            g2.setColor(ACCENT);
            g2.fill(new RoundRectangle2D.Double(PAD - s(8), PAD + s(4), s(5), s(5), s(5), s(5)));

            // 标题
            g2.setFont(FONT_TITLE);
            g2.setColor(TEXT);
            g2.drawString("轴控制", PAD, PAD + s(15));

            g2.dispose();
        }
    }
}
