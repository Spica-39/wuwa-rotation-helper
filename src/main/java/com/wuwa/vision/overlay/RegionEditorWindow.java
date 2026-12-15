package com.wuwa.vision.overlay;

import com.wuwa.vision.capture.CaptureRegion;
import com.wuwa.vision.config.RegionConfigService;
import com.wuwa.vision.config.model.RegionConfigInfo;
import lombok.extern.slf4j.Slf4j;

import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.EnumMap;
import java.util.Map;

/**
 * 截取区域可视化编辑器：屏幕上叠加可拖动 / 可缩放的半透明区域框，
 * 松手即把屏幕比例写回 {@code config/capture-regions.json}。
 *
 * <p>只覆盖当前识图实际用到的两个区域（{@link #EDITABLE_REGIONS}）：
 * {@code CHAR_SWITCH} 与 {@code SKILL_BAR}。每个区域是一个独立的
 * 逐像素透明 {@link JWindow}（{@code OverlayNative.applyStyle(false)} 不穿透），
 * 窗口 bounds 即区域像素矩形 —— 所见即所存，避免全屏透明窗口挡住游戏其余部分。
 *
 * <p>交互约定：
 * <ul>
 *   <li>框内拖动 = 移动区域；拖拽离边缘 8px 内 = 缩放（8 方向）</li>
 *   <li>松开鼠标且 bounds 变化才落盘，打开 / 关闭编辑器本身不写文件</li>
 *   <li>说明卡片右上角的 × 关闭编辑器；托盘菜单项再次点击亦可关闭</li>
 * </ul>
 *
 * <p>保存比例沿用 {@link RegionConfigService} 的 4 位小数约定，与
 * {@code RegionSettingsController} 的 REST 写入完全同一条路径。
 */
@Slf4j
public final class RegionEditorWindow {

    /** 目前需要可视化配置的区域（按显示顺序）。 */
    private static final CaptureRegion[] EDITABLE_REGIONS = {
            CaptureRegion.CHAR_SWITCH,
            CaptureRegion.SKILL_BAR
    };

    /** 边缘缩放热区宽度（像素）。 */
    private static final int EDGE = 8;

    private static final int MIN_W = 40;
    private static final int MIN_H = 26;
    private static final int TITLE_H = 22;

    private static final int CONTROL_W = 348;
    private static final int CONTROL_H = 152;
    private static final int CONTROL_MARGIN = 20;

    /** 强调色（与托盘菜单同一套青色）。 */
    private static final Color ACCENT = new Color(0x3C, 0xEB, 0xD7);
    private static final Color TEXT = new Color(0xFF, 0xFF, 0xFF, 0xF2);
    private static final Color TEXT_DIM = new Color(0xB8, 0xC2, 0xCE, 0xF0);
    private static final Color TEXT_FAINT = new Color(0xB8, 0xC2, 0xCE, 0xA0);
    private static final Color OK = new Color(0x50, 0xDC, 0x78, 0xFF);
    private static final Color ERR = new Color(0xFF, 0x5C, 0x5C, 0xFF);
    private static final Color CARD_TOP = new Color(0x16, 0x20, 0x2B, 0xF2);
    private static final Color CARD_BOT = new Color(0x0A, 0x11, 0x19, 0xF6);
    private static final Color CARD_BORDER = new Color(0xFF, 0xFF, 0xFF, 0x26);

    /** 拖拽 / 缩放方向位掩码。 */
    private static final int NORTH = 1;
    private static final int SOUTH = 2;
    private static final int WEST = 4;
    private static final int EAST = 8;

    private final RegionConfigService regionSettings;

    private final Map<CaptureRegion, JWindow> boxes = new EnumMap<>(CaptureRegion.class);
    /** 最近一次成功保存（或刚打开时）的 bounds，用于避免无改动落盘。 */
    private final Map<CaptureRegion, Rectangle> savedBounds = new EnumMap<>(CaptureRegion.class);

    private JWindow control;
    private ControlPanel controlPanel;

    private volatile boolean visible;
    private volatile String statusText = "尚未修改";
    private volatile boolean statusError;

    public RegionEditorWindow(RegionConfigService regionSettings) {
        this.regionSettings = regionSettings;
    }

    // ── 公开方法 ──────────────────────────────────────

    /**
     * 打开 / 关闭编辑器（托盘菜单项语义）。可在任意线程调用。
     */
    public void toggle() {
        SwingUtilities.invokeLater(() -> {
            if (visible) {
                hide();
            } else {
                show();
            }
        });
    }

    /**
     * 显示两个区域框与说明卡片；已显示则什么都不做。
     */
    public void show() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::show);
            return;
        }
        if (visible) {
            return;
        }

        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        for (CaptureRegion region : EDITABLE_REGIONS) {
            JWindow box = boxes.get(region);
            if (box == null) {
                box = createBox(region);
                boxes.put(region, box);
            }
            Rectangle b = clampRect(regionSettings.resolve(region, screen), screen);
            box.setBounds(b);
            if (!box.isDisplayable()) {
                box.addNotify();
            }
            OverlayNative.applyStyle(box, false);
            box.setVisible(true);
            box.toFront();
            OverlayNative.applyStyle(box, false);
            savedBounds.put(region, new Rectangle(b));
            ((EditorBox) box.getContentPane()).onShown();
        }

        if (control == null) {
            control = new JWindow();
            control.setBackground(new Color(0, 0, 0, 0));
            control.setAlwaysOnTop(true);
            control.setFocusableWindowState(false);
            controlPanel = new ControlPanel();
            control.setContentPane(controlPanel);
        }
        control.pack();
        control.setLocation(CONTROL_MARGIN, CONTROL_MARGIN);
        if (!control.isDisplayable()) {
            control.addNotify();
        }
        OverlayNative.applyStyle(control, false);
        control.setVisible(true);
        control.toFront();
        OverlayNative.applyStyle(control, false);

        visible = true;
        log.info("截取区域编辑器已打开（{} 个区域）", EDITABLE_REGIONS.length);
    }

    /**
     * 关闭编辑器；关闭前把仍在拖动中未落盘的改动补写一次。
     */
    public void hide() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::hide);
            return;
        }
        if (!visible) {
            return;
        }
        for (CaptureRegion region : EDITABLE_REGIONS) {
            JWindow box = boxes.get(region);
            if (box != null) {
                persistIfChanged(region, box);
                box.setVisible(false);
            }
        }
        if (control != null) {
            control.setVisible(false);
        }
        visible = false;
        log.info("截取区域编辑器已关闭");
    }

    public boolean isVisible() {
        return visible;
    }

    /**
     * 退出程序时释放窗口。
     */
    public void destroy() {
        Runnable task = () -> {
            for (JWindow box : boxes.values()) {
                box.dispose();
            }
            boxes.clear();
            savedBounds.clear();
            if (control != null) {
                control.dispose();
                control = null;
                controlPanel = null;
            }
            visible = false;
        };
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }

    // ── 区域框 ────────────────────────────────────────

    private JWindow createBox(CaptureRegion region) {
        JWindow window = new JWindow();
        window.setBackground(new Color(0, 0, 0, 0)); // 逐像素透明，必须先于 addNotify
        window.setAlwaysOnTop(true);
        window.setFocusableWindowState(false);       // 不抢游戏焦点，鼠标事件仍按光标投递
        EditorBox box = new EditorBox(region);
        box.attach(window);
        window.setContentPane(box);
        return window;
    }

    /**
     * 一个区域框：drawFill 半透明填充 + 标题条 + 8 向缩放手柄。
     * 窗口 bounds 就是截图区域的像素矩形。
     */
    private final class EditorBox extends JPanel {

        private final CaptureRegion region;
        private final Font titleFont;
        private final Font dimFont;
        private JWindow window;

        // 拖拽状态
        private int dragMode;
        private Point pressScreen;
        private Rectangle pressBounds;
        private boolean dragged;

        EditorBox(CaptureRegion region) {
            this.region = region;
            double scale = uiScale();
            this.titleFont = OverlayFonts.font(Math.max(10, (int) Math.round(12 * scale)), Font.BOLD);
            this.dimFont = OverlayFonts.font(Math.max(9, (int) Math.round(11 * scale)), Font.PLAIN);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            installMouseHandling();
        }

        void attach(JWindow window) {
            this.window = window;
        }

        void onShown() {
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                        RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setComposite(AlphaComposite.SrcOver);

                int w = getWidth();
                int h = getHeight();
                if (w <= 0 || h <= 0) {
                    return;
                }

                // 半透明底：能看清游戏画面，又足够分辨框体
                g2.setColor(new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 34));
                g2.fillRect(0, 0, w, h);

                // 标题条
                int titleH = Math.min(TITLE_H, h);
                g2.setColor(new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 220));
                g2.fillRect(0, 0, w, titleH);

                // 2px 描边（内描边，不越界）
                g2.setColor(new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 235));
                g2.setStroke(new BasicStroke(2f));
                g2.drawRect(1, 1, Math.max(0, w - 2), Math.max(0, h - 2));

                // 标题：区域中文名（放不下时只画名字），右侧显示实时像素尺寸
                g2.setColor(new Color(0x0A, 0x12, 0x1A, 0xFF));
                int baseline = Math.min(titleH - 6, titleH - 2);
                OverlayFonts.drawRuns(g2, region.getDisplayName(), 7, Math.max(11, baseline),
                        titleFont, new Color(0x0A, 0x12, 0x1A, 0xFF));

                String size = w + " x " + h;
                int sizeW = OverlayFonts.stringWidth(g2, size, dimFont);
                if (w > sizeW + 92) {
                    OverlayFonts.drawRuns(g2, size, w - sizeW - 7, Math.max(11, baseline),
                            dimFont, new Color(0x0A, 0x12, 0x1A, 0xE0));
                }

                // 8 个缩放手柄（视觉提示，实际热区是整条边）
                if (w > 3 * EDGE && h > 3 * EDGE) {
                    g2.setColor(new Color(0xFF, 0xFF, 0xFF, 0xE6));
                    int s = 5;
                    int[][] pts = {
                            {3, 3}, {w - s - 3, 3}, {3, h - s - 3}, {w - s - 3, h - s - 3},
                            {w / 2 - s / 2, 3}, {w / 2 - s / 2, h - s - 3},
                            {3, h / 2 - s / 2}, {w - s - 3, h / 2 - s / 2}
                    };
                    for (int[] p : pts) {
                        g2.fillRect(p[0], p[1], s, s);
                    }
                }
            } finally {
                g2.dispose();
            }
        }

        private void installMouseHandling() {
            MouseAdapter handler = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }
                    pressScreen = e.getLocationOnScreen();
                    pressBounds = window.getBounds();
                    dragMode = hitTest(e.getPoint());
                    dragged = false;
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (pressScreen == null || pressBounds == null) {
                        return;
                    }
                    int dx = e.getXOnScreen() - pressScreen.x;
                    int dy = e.getYOnScreen() - pressScreen.y;
                    if (dx == 0 && dy == 0) {
                        return;
                    }
                    dragged = true;
                    Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
                    window.setBounds(computeBounds(dx, dy, screen));
                    window.validate();
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (pressScreen == null) {
                        return;
                    }
                    if (dragged && window != null) {
                        saveRegion(region, window.getBounds());
                    }
                    dragMode = 0;
                    pressScreen = null;
                    pressBounds = null;
                    dragged = false;
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    int mode = hitTest(e.getPoint());
                    setCursor(Cursor.getPredefinedCursor(cursorFor(mode)));
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (dragMode == 0) {
                        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    }
                }
            };
            addMouseListener(handler);
            addMouseMotionListener(handler);
        }

        /**
         * 光标位置对应的缩放方向；框内部返回 0（= 整体移动）。
         */
        private int hitTest(Point p) {
            int mode = 0;
            if (p.x <= EDGE) {
                mode |= WEST;
            } else if (p.x >= getWidth() - EDGE) {
                mode |= EAST;
            }
            if (p.y <= EDGE) {
                mode |= NORTH;
            } else if (p.y >= getHeight() - EDGE) {
                mode |= SOUTH;
            }
            return mode;
        }

        private Rectangle computeBounds(int dx, int dy, Dimension screen) {
            Rectangle s = pressBounds;
            if (dragMode == 0) {
                return new Rectangle(
                        clamp(s.x + dx, 0, Math.max(0, screen.width - s.width)),
                        clamp(s.y + dy, 0, Math.max(0, screen.height - s.height)),
                        s.width, s.height);
            }

            int left = s.x;
            int top = s.y;
            int right = s.x + s.width;
            int bottom = s.y + s.height;

            if ((dragMode & WEST) != 0) {
                left = clamp(s.x + dx, 0, right - MIN_W);
            }
            if ((dragMode & EAST) != 0) {
                right = clamp(s.x + s.width + dx, left + MIN_W, screen.width);
            }
            if ((dragMode & NORTH) != 0) {
                top = clamp(s.y + dy, 0, bottom - MIN_H);
            }
            if ((dragMode & SOUTH) != 0) {
                bottom = clamp(s.y + s.height + dy, top + MIN_H, screen.height);
            }
            return new Rectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
        }

        private int cursorFor(int mode) {
            switch (mode) {
                case NORTH:
                    return Cursor.N_RESIZE_CURSOR;
                case SOUTH:
                    return Cursor.S_RESIZE_CURSOR;
                case WEST:
                    return Cursor.W_RESIZE_CURSOR;
                case EAST:
                    return Cursor.E_RESIZE_CURSOR;
                case NORTH | WEST:
                    return Cursor.NW_RESIZE_CURSOR;
                case NORTH | EAST:
                    return Cursor.NE_RESIZE_CURSOR;
                case SOUTH | WEST:
                    return Cursor.SW_RESIZE_CURSOR;
                case SOUTH | EAST:
                    return Cursor.SE_RESIZE_CURSOR;
                default:
                    return Cursor.MOVE_CURSOR;
            }
        }
    }

    // ── 说明卡片 ──────────────────────────────────────

    /**
     * 编辑器说明卡片：拖动卡片可挪位，右上角 × 关闭；底部显示最近一次保存结果。
     */
    private final class ControlPanel extends JPanel {

        private final Font titleFont;
        private final Font bodyFont;
        private final Font statusFont;

        private final Rectangle closeBounds = new Rectangle(CONTROL_W - 34, 8, 26, 26);
        private boolean closeHover;

        private Point pressScreen;
        private Point pressLocation;

        ControlPanel() {
            double scale = uiScale();
            titleFont = OverlayFonts.font(Math.max(11, (int) Math.round(13 * scale)), Font.BOLD);
            bodyFont = OverlayFonts.font(Math.max(10, (int) Math.round(11 * scale)), Font.PLAIN);
            statusFont = OverlayFonts.font(Math.max(10, (int) Math.round(11 * scale)), Font.BOLD);
            setOpaque(false);
            setPreferredSize(new Dimension(CONTROL_W, CONTROL_H));
            installMouseHandling();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                        RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                int w = getWidth();
                int h = getHeight();
                RoundRectangle2D card = new RoundRectangle2D.Double(
                        0.5, 0.5, Math.max(1, w - 1), Math.max(1, h - 1), 14, 14);
                g2.setPaint(new java.awt.GradientPaint(0, 0, CARD_TOP, 0, h, CARD_BOT));
                g2.fill(card);
                g2.setColor(CARD_BORDER);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(card);

                // 左侧强调条
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Double(0, 12, 3, h - 24, 3, 3));

                int x = 18;
                OverlayFonts.drawRuns(g2, "截取区域编辑器", x, 30, titleFont, TEXT);
                OverlayFonts.drawRuns(g2, "拖动框体移动，拖拽边缘调整大小", x, 58, bodyFont, TEXT);
                OverlayFonts.drawRuns(g2, "松开鼠标即覆盖保存 capture-regions.json", x, 78, bodyFont, TEXT_DIM);

                // 分隔线
                g2.setColor(new Color(0xFF, 0xFF, 0xFF, 0x1E));
                g2.drawLine(x, 94, w - 18, 94);

                g2.setColor(statusError ? ERR : OK);
                g2.fillOval(x, 108, 7, 7);
                OverlayFonts.drawRuns(g2, statusText, x + 14, 117, statusFont,
                        statusError ? ERR : OK);

                String file = "config\\capture-regions.json";
                OverlayFonts.drawRuns(g2, file, x, 140, bodyFont, TEXT_FAINT);

                // 关闭按钮
                g2.setColor(closeHover ? new Color(0xFF, 0x5C, 0x5C, 0x38)
                        : new Color(0xFF, 0xFF, 0xFF, 0x10));
                g2.fill(new RoundRectangle2D.Double(closeBounds.x, closeBounds.y,
                        closeBounds.width, closeBounds.height, 8, 8));
                g2.setColor(closeHover ? ERR : TEXT_DIM);
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = closeBounds.x + 9;
                int cy = closeBounds.y + 9;
                g2.drawLine(cx, cy, cx + 8, cy + 8);
                g2.drawLine(cx + 8, cy, cx, cy + 8);
            } finally {
                g2.dispose();
            }
        }

        private void installMouseHandling() {
            MouseAdapter handler = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }
                    if (closeBounds.contains(e.getPoint())) {
                        // 必须限定外部类：JPanel 继承了已废弃的 Component.hide()，
                        // 直接写 hide() 会解析成隐藏面板本身而不是关闭编辑器。
                        RegionEditorWindow.this.hide();
                        return;
                    }
                    pressScreen = e.getLocationOnScreen();
                    pressLocation = control.getLocation();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (pressScreen == null || pressLocation == null) {
                        return;
                    }
                    control.setLocation(pressLocation.x + e.getXOnScreen() - pressScreen.x,
                            pressLocation.y + e.getYOnScreen() - pressScreen.y);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    pressScreen = null;
                    pressLocation = null;
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    boolean hover = closeBounds.contains(e.getPoint());
                    if (hover != closeHover) {
                        closeHover = hover;
                        repaint();
                    }
                    setCursor(Cursor.getPredefinedCursor(
                            hover ? Cursor.HAND_CURSOR : Cursor.MOVE_CURSOR));
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (closeHover) {
                        closeHover = false;
                        repaint();
                    }
                }
            };
            addMouseListener(handler);
            addMouseMotionListener(handler);
        }
    }

    // ── 保存 ──────────────────────────────────────────

    /**
     * 把窗口当前 bounds 换算成屏幕比例并落盘。
     */
    private void saveRegion(CaptureRegion region, Rectangle b) {
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        try {
            RegionConfigInfo info = RegionConfigInfo.of(
                    ratio(b.x, screen.width), ratio(b.y, screen.height),
                    ratio(b.width, screen.width), ratio(b.height, screen.height));
            regionSettings.put(region, info);
            savedBounds.put(region, new Rectangle(b));
            setStatus("已保存 " + region.getDisplayName() + " · " + b.width + " x " + b.height, false);
            log.info("截取区域已更新: {} = {}x{} at ({},{})",
                    region.getKey(), b.width, b.height, b.x, b.y);
        } catch (Exception ex) {
            setStatus("保存失败: " + ex.getMessage(), true);
            log.warn("保存截取区域 {} 失败: {}", region.getKey(), ex.getMessage(), ex);
        }
    }

    /**
     * 关闭 / 隐藏时补写未落盘的拖动结果（正常情况下 mouseReleased 已经保存过）。
     */
    private void persistIfChanged(CaptureRegion region, JWindow box) {
        Rectangle saved = savedBounds.get(region);
        if (saved != null && saved.equals(box.getBounds())) {
            return;
        }
        saveRegion(region, box.getBounds());
    }

    private void setStatus(String text, boolean error) {
        statusText = text;
        statusError = error;
        if (controlPanel != null) {
            controlPanel.repaint();
        }
    }

    // ── 工具 ──────────────────────────────────────────

    private static Rectangle clampRect(Rectangle r, Dimension screen) {
        int w = Math.min(Math.max(1, r.width), screen.width);
        int h = Math.min(Math.max(1, r.height), screen.height);
        int x = clamp(r.x, 0, Math.max(0, screen.width - w));
        int y = clamp(r.y, 0, Math.max(0, screen.height - h));
        return new Rectangle(x, y, w, h);
    }

    private static int clamp(int v, int min, int max) {
        if (max < min) {
            return min;
        }
        return Math.max(min, Math.min(max, v));
    }

    private static double ratio(int px, int total) {
        return Math.round(px * 10000.0 / total) / 10000.0;
    }

    private static double uiScale() {
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        double scale = Math.min(screen.width / 1920.0, screen.height / 1080.0);
        return Math.max(0.85, Math.min(2.0, scale));
    }
}
