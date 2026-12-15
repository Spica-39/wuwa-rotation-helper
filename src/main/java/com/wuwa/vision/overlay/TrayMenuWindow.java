package com.wuwa.vision.overlay;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import lombok.Getter;

import javax.swing.JComponent;
import javax.swing.JWindow;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 托盘右键菜单窗口 —— 深色圆角卡片 + 矢量图标，失焦 / ESC / 点击项自动收起。
 *
 * <p>为什么不用现成组件：
 * <ul>
 *   <li>AWT 原生 {@code PopupMenu}：file.encoding=UTF-8 时中文变方框（转码问题）；</li>
 *   <li>Swing {@code JPopupMenu}：invoker=null 弹出时点击窗口外部不会自动收起。</li>
 * </ul>
 * 这里用<b>可获焦点</b>的逐像素透明窗口自绘菜单：点击游戏、桌面等窗外区域时
 * 窗口失焦 → 自动收起，ESC 同理。视觉沿用悬浮窗调色板（雅黑 + 主题青）。
 *
 * <h3>线程</h3>
 * 构造器内部切到 EDT 创建窗口；{@link #showAt(Point)} / {@link #hide()} 线程安全。
 */
public class TrayMenuWindow {

    // ── 尺寸 ──────────────────────────────────────────
    private static final int SHADOW_PAD = 12;   // 卡片四周留白（画阴影用）
    private static final int CARD_W = 236;
    private static final int CARD_ARC = 12;
    private static final int PAD_V = 8;         // 卡片上下内边距
    private static final int ROW_INSET_X = 8;   // 行左右内缩
    private static final int ROW_H = 36;
    private static final int ROW_ARC = 8;
    private static final int SEP_H = 10;
    private static final int ICON_SIZE = 16;
    /**
     * 点托盘图标收起后，短时间内不再弹出（视作“再点一次图标=收起”）。
     */
    private static final long RESHOW_SUPPRESS_MS = 400;

    // ── 调色板（与 OverlayWindow 同源） ─────────────────
    private static Color c(int r, int g, int b, int a) {
        return new Color(r, g, b, a);
    }

    private static final Color CARD_TOP = c(0x14, 0x1E, 0x28, 0xF2);
    private static final Color CARD_BOT = c(0x0A, 0x12, 0x1A, 0xF6);
    private static final Color CARD_BORDER = c(0xFF, 0xFF, 0xFF, 0x22);
    private static final Color TEXT = c(0xFF, 0xFF, 0xFF, 0xF0);
    private static final Color TEXT_DANGER = c(0xFF, 0x8A, 0x80, 0xFF);
    private static final Color ICON = c(0x3C, 0xEB, 0xD7, 0xCC);
    private static final Color HOVER_BG = c(0xFF, 0xFF, 0xFF, 0x14);
    private static final Color HOVER_BG_DANGER = c(0xFF, 0x5C, 0x5C, 0x26);
    private static final Color SEPARATOR = c(0xFF, 0xFF, 0xFF, 0x1E);
    private static final Color CHECK_FILL = c(0x00, 0xD2, 0xB9, 0xFF);
    private static final Color CHECK_BORDER = c(0xFF, 0xFF, 0xFF, 0x5E);
    private static final Color CHECK_MARK = c(0x0A, 0x12, 0x1A, 0xFF);

    private static Font font(int size) {
        return OverlayFonts.font(size, Font.PLAIN);
    }

    private static final Font FONT_LABEL = font(15);

    // ── 菜单项模型 ────────────────────────────────────

    /**
     * 菜单项：普通项 / 危险项 / 勾选项 / 分隔线。
     */
    @Getter
    public static final class Item {
        private final ItemIcon icon;
        private final String label;
        private final boolean separator;
        private final boolean danger;
        private final boolean checkable;
        private final Runnable action;
        private final Consumer<Boolean> onToggle;
        private boolean checked;

        private Item(ItemIcon icon, String label, boolean separator, boolean danger,
                     boolean checkable, Runnable action, Consumer<Boolean> onToggle, boolean checked) {
            this.icon = icon;
            this.label = label;
            this.separator = separator;
            this.danger = danger;
            this.checkable = checkable;
            this.action = action;
            this.onToggle = onToggle;
            this.checked = checked;
        }

        /**
         * 普通菜单项：点击执行并收起。
         */
        public static Item command(ItemIcon icon, String label, Runnable action) {
            return new Item(icon, label, false, false, false, action, null, false);
        }

        /**
         * 危险菜单项（如“退出”）：红色高亮。
         */
        public static Item danger(ItemIcon icon, String label, Runnable action) {
            return new Item(icon, label, false, true, false, action, null, false);
        }

        /**
         * 勾选菜单项：点击翻转勾选并回调新状态。
         */
        public static Item toggle(ItemIcon icon, String label, boolean checked, Consumer<Boolean> onToggle) {
            return new Item(icon, label, false, false, true, null, onToggle, checked);
        }

        /**
         * 分隔线。
         */
        public static Item separator() {
            return new Item(null, null, true, false, false, null, null, false);
        }

        /**
         * 翻转勾选状态并通知。
         */
        void toggleChecked() {
            checked = !checked;
            if (onToggle != null) {
                onToggle.accept(checked);
            }
        }
    }

    /**
     * 菜单项矢量图标（16×16，描边风格）。
     */
    public enum ItemIcon {
        PLAY {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.fillPolygon(new int[]{x + 4, x + 13, x + 4}, new int[]{y + 2, y + 8, y + 14}, 3);
            }
        },
        STOP {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.fill(new RoundRectangle2D.Double(x + 3, y + 3, 10, 10, 3, 3));
            }
        },
        SKIP {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.fillPolygon(new int[]{x + 2, x + 10, x + 2}, new int[]{y + 3, y + 8, y + 13}, 3);
                g.fill(new RoundRectangle2D.Double(x + 12, y + 3, 2.5, 10, 1, 1));
            }
        },
        EYE {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.draw(new RoundRectangle2D.Double(x + 1, y + 4.5, 14, 7, 7, 7));
                g.fill(new RoundRectangle2D.Double(x + 5.5, y + 5.5, 5, 5, 5, 5));
            }
        },
        EYE_OFF {
            @Override
            void paint(Graphics2D g, int x, int y) {
                EYE.paint(g, x, y);
                g.draw(new Line2D.Double(x + 2, y + 2, x + 14, y + 14));
            }
        },
        DRAG {
            @Override
            void paint(Graphics2D g, int x, int y) {
                // 拖拽手柄：2 列 × 3 行圆点
                for (int col = 0; col < 2; col++) {
                    for (int row = 0; row < 3; row++) {
                        g.fill(new RoundRectangle2D.Double(
                                x + 4 + col * 6, y + 3.5 + row * 4.5, 3, 3, 3, 3));
                    }
                }
            }
        },
        SLIDERS {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.draw(new Line2D.Double(x + 2, y + 5, x + 14, y + 5));
                g.fill(new RoundRectangle2D.Double(x + 8, y + 2.5, 5, 5, 5, 5));
                g.draw(new Line2D.Double(x + 2, y + 11, x + 14, y + 11));
                g.fill(new RoundRectangle2D.Double(x + 4, y + 8.5, 5, 5, 5, 5));
            }
        },
        POWER {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.draw(new java.awt.geom.Arc2D.Double(
                        x + 3.5, y + 3.5, 9, 9, -55, 310, java.awt.geom.Arc2D.OPEN));
                g.draw(new Line2D.Double(x + 8, y + 2, x + 8, y + 7));
            }
        },
        /**
         * 标定面板：准星（圆 + 十字）。
         */
        TARGET {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.draw(new java.awt.geom.Ellipse2D.Double(x + 3, y + 3, 10, 10));
                g.draw(new Line2D.Double(x + 8, y + 1, x + 8, y + 5));
                g.draw(new Line2D.Double(x + 8, y + 11, x + 8, y + 15));
                g.draw(new Line2D.Double(x + 1, y + 8, x + 5, y + 8));
                g.draw(new Line2D.Double(x + 11, y + 8, x + 15, y + 8));
            }
        },
        /**
         * 轴控制面板：小窗 + 播放三角。
         */
        CONSOLE {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.draw(new RoundRectangle2D.Double(x + 1, y + 3, 14, 10, 2, 2));
                g.fillPolygon(new int[]{x + 6, x + 6, x + 10}, new int[]{y + 6, y + 10, y + 8}, 3);
            }
        },
        /**
         * 截取区域编辑器：取景框（四角 + 内点）。
         */
        REGION {
            @Override
            void paint(Graphics2D g, int x, int y) {
                g.draw(new Line2D.Double(x + 2, y + 5, x + 2, y + 2));
                g.draw(new Line2D.Double(x + 2, y + 2, x + 5, y + 2));
                g.draw(new Line2D.Double(x + 14, y + 5, x + 14, y + 2));
                g.draw(new Line2D.Double(x + 14, y + 2, x + 11, y + 2));
                g.draw(new Line2D.Double(x + 2, y + 11, x + 2, y + 14));
                g.draw(new Line2D.Double(x + 2, y + 14, x + 5, y + 14));
                g.draw(new Line2D.Double(x + 14, y + 11, x + 14, y + 14));
                g.draw(new Line2D.Double(x + 14, y + 14, x + 11, y + 14));
                g.fillRect(x + 7, y + 7, 2, 2);
            }
        };

        abstract void paint(Graphics2D g, int x, int y);
    }

    // ── 窗口 ──────────────────────────────────────────

    private final List<Item> items;
    private final Rectangle[] rowBounds;
    private final int cardHeight;

    private JWindow window;
    private MenuPanel panel;
    private int hoverIndex = -1;
    private long hiddenAtMs;
    private Timer foregroundWatchdog;
    private HWND foregroundAtShow;

    public TrayMenuWindow(List<Item> items) {
        this.items = items;
        this.rowBounds = new Rectangle[items.size()];
        this.cardHeight = layoutRows();

        if (SwingUtilities.isEventDispatchThread()) {
            initUi();
        } else {
            try {
                SwingUtilities.invokeAndWait(this::initUi);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (InvocationTargetException e) {
                throw new IllegalStateException("托盘菜单窗口初始化失败", e);
            }
        }
    }

    /**
     * 预计算每行的位置；返回卡片内容总高。
     */
    private int layoutRows() {
        int y = PAD_V;
        for (int i = 0; i < items.size(); i++) {
            int h = items.get(i).isSeparator() ? SEP_H : ROW_H;
            rowBounds[i] = new Rectangle(SHADOW_PAD + ROW_INSET_X, SHADOW_PAD + y,
                    CARD_W - 2 * ROW_INSET_X, h);
            y += h;
        }
        return y + PAD_V;
    }

    private void initUi() {
        panel = new MenuPanel();
        panel.setPreferredSize(new Dimension(CARD_W + 2 * SHADOW_PAD, cardHeight + 2 * SHADOW_PAD));

        window = new JWindow();                      // JWindow 天生无边框
        window.setBackground(new Color(0, 0, 0, 0)); // 逐像素透明，必须先于 addNotify
        window.setAlwaysOnTop(true);
        window.setFocusableWindowState(true);        // 需要焦点：失焦即收起
        window.setContentPane(panel);
        window.pack();                               // 按面板首选尺寸定窗口大小（否则 0×0 不可见）

        // 失焦收起：点游戏 / 桌面 / 其他窗口时触发
        window.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent e) {
                hideOnFocusLoss();
            }
        });

        // ESC 收起
        window.getRootPane().registerKeyboardAction(e -> hide(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        installRowMouseHandling();

        // 前台窗口看门狗：兜底“点窗外收起”。窗口抢不到焦点时收不到失焦事件，
        // 于是轮询前台窗口句柄（纯读取，不碰输入系统），一旦变成别的程序就收起。
        foregroundWatchdog = new Timer(150, e -> checkForegroundUnchanged());
        foregroundWatchdog.setRepeats(true);
    }

    /**
     * 前台窗口已不是弹出时的那个 = 用户点了别处 → 收起。
     */
    private void checkForegroundUnchanged() {
        if (!window.isVisible()) {
            return;
        }
        HWND foregroundNow = User32.INSTANCE.GetForegroundWindow();
        if (Objects.equals(foregroundNow, foregroundAtShow)) {
            return;
        }
        if (window.isActive()) {
            // 前台变化只是“用户点了菜单自身”（如点击菜单项），重新基线，保持展开
            foregroundAtShow = foregroundNow;
            return;
        }
        hideOnFocusLoss();
    }

    private void installRowMouseHandling() {
        panel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseExited(MouseEvent e) {
                setHover(-1);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                activateRow(rowAt(e.getPoint()));
            }
        });
        panel.addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int idx = rowAt(e.getPoint());
                setHover(idx);
                panel.setCursor(idx >= 0 && !items.get(idx).isSeparator()
                        ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                        : Cursor.getDefaultCursor());
            }
        });
    }

    // ── 公开方法 ──────────────────────────────────────

    /**
     * 在光标处弹出菜单。
     * 菜单已展开 = 再点一次收起；若刚因失焦自动收起（{@value #RESHOW_SUPPRESS_MS}ms 内），
     * 视作“再次点击托盘图标=收起”，不再弹出。
     */
    public void showAt(Point cursor) {
        SwingUtilities.invokeLater(() -> {
            if (window.isVisible()) {
                hideNow();
                return;
            }
            if (System.currentTimeMillis() - hiddenAtMs < RESHOW_SUPPRESS_MS) {
                hiddenAtMs = 0;
                return;
            }
            Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
            int w = window.getWidth();
            int h = window.getHeight();
            // 贴着光标弹出；下方放不下（托盘在屏幕底部）则翻到光标上方
            int x = clamp(cursor.x, 4, screen.width - w - 4);
            int y = cursor.y + 8;
            if (y + h > screen.height - 4) {
                y = cursor.y - h - 8;
            }
            y = clamp(y, 4, screen.height - h - 4);
            window.setLocation(x, y);
            window.setVisible(true);
            window.toFront();
            window.requestFocus();
            foregroundAtShow = User32.INSTANCE.GetForegroundWindow();
            foregroundWatchdog.start();
        });
    }

    /**
     * 收起菜单。
     */
    public void hide() {
        SwingUtilities.invokeLater(this::hideNow);
    }

    /**
     * 菜单是否展开。
     */
    public boolean isVisible() {
        return window != null && window.isVisible();
    }

    private void hideNow() {
        if (foregroundWatchdog != null) {
            foregroundWatchdog.stop();
        }
        if (window != null && window.isVisible()) {
            window.setVisible(false);
        }
    }

    /**
     * 失焦收起：记录时间，供“再点托盘图标=收起”判定。
     */
    private void hideOnFocusLoss() {
        hiddenAtMs = System.currentTimeMillis();
        hideNow();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ── 行为 ──────────────────────────────────────────

    private int rowAt(Point p) {
        for (int i = 0; i < rowBounds.length; i++) {
            if (rowBounds[i].contains(p)) {
                return i;
            }
        }
        return -1;
    }

    private void setHover(int idx) {
        if (idx != hoverIndex) {
            hoverIndex = idx;
            panel.repaint();
        }
    }

    private void activateRow(int idx) {
        if (idx < 0) {
            return;
        }
        Item item = items.get(idx);
        if (item.isSeparator()) {
            return;
        }
        // 按下时同步高亮到该行（点哪行哪行亮，与视觉一致）
        setHover(idx);
        if (item.isCheckable()) {
            item.toggleChecked();
        } else if (item.getAction() != null) {
            item.getAction().run();
        }
        // 立即重绘：勾选状态必须随点击刷新。
        // 此前只在鼠标移入/移出（hover 变化）时重绘，点完不动鼠标画面就不更新，
        // 会导致"点行内文字没反应、只有点 checkbox 后移开才看到勾选"的错觉。
        panel.repaint();
        // 刻意不收起：点击菜单项后保持展开，便于连续操作；
        // 只有失焦（点窗外）/ ESC / 再点托盘图标才收起
    }

    // ── 绘制 ──────────────────────────────────────────

    private class MenuPanel extends JComponent {
        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            // 与其它悬浮窗一致：文字强制灰度抗锯齿。缺这行会落回 Swing 默认的
            // LCD 亚像素模式，纯红字（"退出"）笔画会断续——见 WuwaRotationHelperApplication 的说明。
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int x = SHADOW_PAD, y = SHADOW_PAD;
            paintShadow(g2, x, y, CARD_W, cardHeight);
            paintCard(g2, x, y);
            paintRows(g2);

            g2.dispose();
        }
    }

    /**
     * 卡片外圈柔和阴影（叠描边实现，同悬浮窗卡片阴影）。
     */
    private void paintShadow(Graphics2D g, int x, int y, int w, int h) {
        float[] widths = {5.5f, 3.5f, 2.0f, 1.2f};
        float[] alphas = {0.10f, 0.16f, 0.22f, 0.30f};
        for (int i = 0; i < widths.length; i++) {
            g.setColor(new Color(0, 0, 0, (int) (255 * alphas[i])));
            g.setStroke(new BasicStroke(widths[i], BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new RoundRectangle2D.Double(x, y, w, h, CARD_ARC, CARD_ARC));
        }
    }

    private void paintCard(Graphics2D g, int x, int y) {
        g.setPaint(new GradientPaint(x, y, CARD_TOP, x, y + cardHeight, CARD_BOT));
        g.fill(new RoundRectangle2D.Double(x, y, CARD_W, cardHeight, CARD_ARC, CARD_ARC));
        g.setColor(CARD_BORDER);
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Double(x + 0.5, y + 0.5, CARD_W - 1, cardHeight - 1, CARD_ARC, CARD_ARC));
    }

    private void paintRows(Graphics2D g) {
        g.setFont(FONT_LABEL);
        FontMetrics fm = g.getFontMetrics();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            Rectangle r = rowBounds[i];
            if (item.isSeparator()) {
                g.setColor(SEPARATOR);
                g.setStroke(new BasicStroke(1f));
                double lineY = r.y + r.height / 2.0;
                g.draw(new Line2D.Double(r.x + 14, lineY, r.x + r.width - 14, lineY));
                continue;
            }
            boolean hover = (i == hoverIndex);
            if (hover) {
                g.setColor(item.isDanger() ? HOVER_BG_DANGER : HOVER_BG);
                g.fill(new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, ROW_ARC, ROW_ARC));
            }
            int iconX = r.x + 12;
            int iconY = r.y + (r.height - ICON_SIZE) / 2;
            if (item.isCheckable()) {
                paintCheckbox(g, iconX, iconY, item.isChecked());
            } else if (item.getIcon() != null) {
                g.setColor(item.isDanger() ? TEXT_DANGER : ICON);
                item.getIcon().paint(g, iconX, iconY);
            }
            g.setColor(item.isDanger() ? TEXT_DANGER : TEXT);
            int textY = r.y + (r.height - fm.getHeight()) / 2 + fm.getAscent();
            g.drawString(item.getLabel(), iconX + ICON_SIZE + 10, textY);
        }
    }

    private void paintCheckbox(Graphics2D g, int x, int y, boolean checked) {
        RoundRectangle2D box = new RoundRectangle2D.Double(x, y, 16, 16, 5, 5);
        if (checked) {
            g.setColor(CHECK_FILL);
            g.fill(box);
            g.setColor(CHECK_MARK);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(x + 4, y + 8.5, x + 7, y + 11.5));
            g.draw(new Line2D.Double(x + 7, y + 11.5, x + 12.5, y + 5));
        } else {
            g.setColor(CHECK_BORDER);
            g.setStroke(new BasicStroke(1.2f));
            g.draw(box);
        }
    }
}
