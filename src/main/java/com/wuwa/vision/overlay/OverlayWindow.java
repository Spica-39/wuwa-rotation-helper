package com.wuwa.vision.overlay;

import com.wuwa.vision.config.OverlayConfigService;
import com.wuwa.vision.config.WuwaVisionProperties.OverlayConfig;
import com.wuwa.vision.engine.enums.EnterMode;
import com.wuwa.vision.engine.model.CharacterAction;
import com.wuwa.vision.engine.model.CharacterSequence;
import com.wuwa.vision.engine.model.Rotation;
import lombok.extern.slf4j.Slf4j;

import static com.wuwa.vision.overlay.OverlayFonts.drawRuns;
import static com.wuwa.vision.overlay.OverlayFonts.stringWidth;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 游戏悬浮提示窗（Swing/Java2D 实现，无 JavaFX 依赖）。
 *
 * <p>无边框逐像素透明 JFrame + 离屏缓冲绘制。默认鼠标穿透
 * （JNA {@code WS_EX_TRANSPARENT}，见 {@link OverlayNative}），
 * 托盘菜单「允许拖动轴展示面板」可切换回可拖拽模式用于挪位置。
 *
 * <h3>布局</h3>
 * <p>单块「玻璃 HUD 底座」包住全部内容：圆角半透明面板 + 顶部内高光描边，
 * 内部分为上（横向三栏角色卡片）、下（发际线分隔的状态行：状态圆点+文本 / 总体进度条），
 * 顶部可弹出 Toast 通知。
 * 卡片头像绘制角色原图（{@code seq.portrait} 记的是 BGR 处理图，自动找同目录原图；
 * 原图缺失回退 BGR 图，仍缺则回退首字；圆形裁剪），
 * 活跃角色头像外圈带呼吸进度环。切换角色时卡片平滑滑动 (lerp)，
 * 活跃卡片带 2.6s 呼吸辉光。整体透明度在绘制期以 AlphaComposite 施加
 * （Win32 逐像素透明与 Window.setOpacity 互斥，二者不可同用）。
 *
 * <h3>线程</h3>
 * <p>公开方法可从任意线程调用（内部 {@code SwingUtilities.invokeLater} 切到 EDT），
 * 与引擎调度线程 / HTTP 线程 / AWT 托盘线程的调用契约保持一致。
 */
@Slf4j
public class OverlayWindow {

    // ═══════════════════════════════════════════════
    //  辉光动态参数（呼吸动画，代码控制）
    // ═══════════════════════════════════════════════
    private static final double PULSE_PERIOD_S = 2.6;

    // ═══════════════════════════════════════════════
    //  基准常量（1080p 设计稿，缩放逻辑保留）
    // ═══════════════════════════════════════════════
    private static final int REF_SCREEN_W = 1920;
    private static final int REF_SCREEN_H = 1080;

    /** 固定视口宽：窗口/底座不随轴内容伸缩，超宽卡片排由底座圆角裁剪 */
    private static final int BASE_WINDOW_WIDTH = 700;
    private static final int BASE_WINDOW_HEIGHT = 210;
    /**
     * 卡片内容最小宽度（短名字/少按钮时的基准宽）
     */
    private static final int BASE_CARD_WIDTH = 184;
    /**
     * 单卡内容自适应上限：长名字/多步骤按需加宽，最多到此值（1080p 基准）；
     * 还会再受固定视口宽度约束，见 {@code reflow()}
     */
    private static final int BASE_CARD_MAX_WIDTH = 400;
    /**
     * 卡片区到窗口左右边缘的总留白（底座外边距 + 底座内边距）
     */
    private static final int BASE_ROW_PAD = 36;
    private static final int BASE_CARD_HEIGHT = 130;
    private static final int BASE_CARD_GAP = 18;
    private static final int BASE_CARD_Y = 16;
    // ── 一体化玻璃底座（1080p 基准坐标） ──
    private static final int BASE_PANEL_MARGIN = 8;   // 底座左右外边距
    private static final int BASE_PANEL_TOP = 6;      // 底座顶部外边距
    private static final int BASE_PANEL_BOT = 6;      // 底座底部外边距
    private static final int BASE_PANEL_ARC = 18;     // 底座圆角
    private static final int BASE_DIVIDER_Y = 156;    // 底座内部分隔线（卡片区 / 状态行）
    private static final int BASE_STATUS_CY = 178;    // 状态行中心线
    private static final int BASE_ACTION_BTN_SIZE = 30;
    /**
     * 单个动作按钮的最大宽度（长按键如 SPACE/右键/自定义键按文字加宽，但不过度抢位）
     */
    private static final int BASE_ACTION_BTN_MAX_W = 96;
    /**
     * 按钮间距（步骤箭头 › 画在相邻按钮的间隙里，需要足够宽度）
     */
    private static final int BASE_ACTION_BTN_GAP = 12;
    private static final int BASE_PORTRAIT_SIZE = 36;
    private static final int BASE_GLOW_PAD = 8;    // 辉光超出卡片的像素

    private static final int BASE_FONT_CHAR_NAME = 18;
    private static final int BASE_FONT_ACTION_KEY = 17;
    private static final int BASE_FONT_ACTION_KEY_SIDE = 14;
    private static final int BASE_FONT_ACTION_NAME = 16;
    private static final int BASE_FONT_STATUS = 14;
    private static final int BASE_FONT_TOAST = 15;

    // Toast 通知（顶部胶囊，瞬时事件用）
    private static final int BASE_TOAST_H = 36;
    private static final int BASE_TOAST_Y = 8;
    private static final int TOAST_DURATION_MS = 4000;
    private static final int TOAST_FADE_IN_MS = 250;
    private static final int TOAST_FADE_OUT_MS = 400;

    // 圆角（JavaFX background-radius 是半径，Java2D RoundRectangle arc 是直径）
    private static final int BASE_CARD_ARC = 32;
    private static final int BASE_BTN_ARC = 18;
    private static final int BASE_GLOW_ARC = 24;

    // 动画
    private static final double LERP_FACTOR = 0.15;
    /**
     * 动画帧间隔（ms），同时作为样式漂移周期性复查的节拍
     */
    private static final int TICK_MS = 16;
    private static final int STYLE_REASSERT_TICKS = 125; // ≈2s

    // ═══════════════════════════════════════════════
    //  运行时缩放
    // ═══════════════════════════════════════════════
    private static double SCALE = 1.0;
    private static int WINDOW_WIDTH, WINDOW_HEIGHT;
    private static int CARD_HEIGHT, CARD_GAP;
    private static int CENTER_X, CARD_Y;
    private static int PANEL_X, PANEL_Y, PANEL_W, PANEL_H, PANEL_ARC;
    private static int DIVIDER_Y, STATUS_CY;
    /**
     * offset=0 时整排卡片的左起点（组居中；各卡宽度不同，配合 Card.prefixX 使用）
     */
    private static int rowLeft0;
    private static int ACTION_BTN_SIZE, ACTION_BTN_GAP, PORTRAIT_SIZE;
    private static int GLOW_PAD;
    private static int CARD_ARC, BTN_ARC, GLOW_ARC;
    private static int TOAST_H;

    private static Font FONT_CHAR_NAME, FONT_NAME_SIDE;
    private static Font FONT_ACTION_KEY, FONT_ACTION_KEY_SIDE;
    private static Font FONT_ACTION_NAME, FONT_STATUS, FONT_TOAST;
    /**
     * 步骤分隔箭头 ›
     */
    private static Font FONT_STEP_ARROW;

    private static int s(int base) {
        return (int) Math.round(base * SCALE);
    }

    private static float sf(double base) {
        return (float) (base * SCALE);
    }

    private static Font font(int size) {
        return OverlayFonts.font(size, Font.PLAIN);
    }

    private static Font fontBold(int size) {
        return OverlayFonts.font(size, Font.BOLD);
    }

    private static void applyScale(double scale) {
        SCALE = Math.max(0.7, Math.min(2.5, scale));
        WINDOW_WIDTH = s(BASE_WINDOW_WIDTH);
        WINDOW_HEIGHT = s(BASE_WINDOW_HEIGHT);
        CARD_HEIGHT = s(BASE_CARD_HEIGHT);
        CARD_GAP = s(BASE_CARD_GAP);
        CENTER_X = WINDOW_WIDTH / 2;
        CARD_Y = s(BASE_CARD_Y);
        PANEL_X = s(BASE_PANEL_MARGIN);
        PANEL_Y = s(BASE_PANEL_TOP);
        PANEL_W = WINDOW_WIDTH - 2 * PANEL_X;
        PANEL_H = WINDOW_HEIGHT - s(BASE_PANEL_TOP) - s(BASE_PANEL_BOT);
        PANEL_ARC = s(BASE_PANEL_ARC);
        DIVIDER_Y = s(BASE_DIVIDER_Y);
        STATUS_CY = s(BASE_STATUS_CY);
        ACTION_BTN_SIZE = s(BASE_ACTION_BTN_SIZE);
        ACTION_BTN_GAP = s(BASE_ACTION_BTN_GAP);
        PORTRAIT_SIZE = s(BASE_PORTRAIT_SIZE);
        GLOW_PAD = s(BASE_GLOW_PAD);
        CARD_ARC = s(BASE_CARD_ARC);
        BTN_ARC = s(BASE_BTN_ARC);
        GLOW_ARC = s(BASE_GLOW_ARC);
        TOAST_H = s(BASE_TOAST_H);

        FONT_CHAR_NAME = fontBold(s(BASE_FONT_CHAR_NAME));
        FONT_NAME_SIDE = font(s(BASE_FONT_CHAR_NAME));
        FONT_ACTION_KEY = fontBold(s(BASE_FONT_ACTION_KEY));
        FONT_ACTION_KEY_SIDE = font(s(BASE_FONT_ACTION_KEY_SIDE));
        FONT_ACTION_NAME = font(s(BASE_FONT_ACTION_NAME));
        FONT_STATUS = font(s(BASE_FONT_STATUS));
        FONT_TOAST = fontBold(s(BASE_FONT_TOAST));
        FONT_STEP_ARROW = fontBold(s(11));
    }

    static {
        applyScale(1.0);
    }

    // ═══════════════════════════════════════════════
    //  调色板（取自原 /css/overlay.css，#RRGGBBAA）
    // ═══════════════════════════════════════════════
    private static Color c(int r, int g, int b, int a) {
        return new Color(r, g, b, a);
    }

    // 主强调色（冰蓝）：只允许出现在小面积——进度条 / 状态点 / 头像环 /
    // 当前动作名 / 活跃按钮 / 静态柔光；其余一律靠白灰明度分层
    private static final Color ACCENT = c(0x7F, 0xB2, 0xFF, 0xFF);
    private static final Color ACCENT_LIGHT = c(0xB6, 0xD1, 0xFF, 0xFF);

    // 入场方式提示色（角色卡片描边 / 头像环 / 入场键文字 / 活跃辉光）：
    // 普通入场 = 主题冰蓝（复用 ACCENT），变奏入场 = 紫——一眼区分配队切入方式
    private static final Color MODE_INTRO = c(0xC9, 0x8B, 0xFF, 0xFF);
    // 卡片（石墨蓝灰；活跃态靠“提亮”区分，不用彩色粗框；
    // 描边颜色不再用固定白，改为按入场方式着色，见 card.modeColor）
    private static final Color CARD_A_TOP = c(0x1C, 0x26, 0x33, 0xC8);
    private static final Color CARD_A_BOT = c(0x11, 0x19, 0x24, 0xDC);
    private static final Color CARD_C_TOP = c(0x15, 0x1A, 0x21, 0x6E);
    private static final Color CARD_C_BOT = c(0x0C, 0x10, 0x15, 0x7C);
    private static final Color BORDER_C = c(0xFF, 0xFF, 0xFF, 0x24);
    private static final Color CARD_U_TOP = c(0x0E, 0x14, 0x1A, 0x64);
    private static final Color CARD_U_BOT = c(0x08, 0x0C, 0x10, 0x73);
    // 底座（一体化面板）：**不透明**——半透明像素在浏览器合成时会逐帧重混，
    // 表现为鼠标进出网页控件时悬浮窗闪一下，详见 renderPanelBase 注释
    private static final Color PANEL_TOP = c(0x16, 0x20, 0x2B, 0xFF);
    private static final Color PANEL_BOT = c(0x0A, 0x11, 0x19, 0xFF);
    private static final Color PANEL_BORDER = c(0xFF, 0xFF, 0xFF, 0x26);
    private static final Color PANEL_HIGHLIGHT = c(0xFF, 0xFF, 0xFF, 0x46);
    // 总体进度条
    private static final Color PROG_TRACK = c(0xFF, 0xFF, 0xFF, 0x18);
    private static final Color PROG_FILL_A = ACCENT;
    private static final Color PROG_FILL_B = ACCENT_LIGHT;
    // 次级文本
    private static final Color TEXT_SECONDARY = c(0xFF, 0xFF, 0xFF, 0x82);
    // 头像（活跃/未开始态的底色与描边按入场方式着色，完成态保持中性灰）
    private static final Color AV_FILL_C = c(0xFF, 0xFF, 0xFF, 0x14);
    private static final Color AV_STROKE_C = c(0xFF, 0xFF, 0xFF, 0x3C);
    private static final Color AV_TEXT = c(0x9F, 0xC3, 0xFF, 0xF5);
    // 文本
    private static final Color TEXT_NAME_ACTIVE = c(0xFF, 0xFF, 0xFF, 0xF5);
    private static final Color TEXT_NAME_SIDE = c(0xFF, 0xFF, 0xFF, 0x82);
    private static final Color TEXT_ENTER = c(0xFF, 0xFF, 0xFF, 0x82);
    private static final Color TEXT_ACTION = c(0x7F, 0xB2, 0xFF, 0xF0);
    private static final Color TEXT_WAITING = c(0xFF, 0xD2, 0x3C, 0xFF);
    private static final Color TEXT_DONE_NAME = c(0xA0, 0xA8, 0xB4, 0xBF);
    // 按钮（活跃 = 冰蓝实底 + 深色字，像一个真正的“主按钮”）
    private static final Color BTN_DONE_FILL = c(0xFF, 0xFF, 0xFF, 0x16);
    private static final Color BTN_DONE_TEXT = c(0x9A, 0xA4, 0xB0, 0xFF);
    private static final Color BTN_ACTIVE_FILL = c(0x7F, 0xB2, 0xFF, 0xE6);
    private static final Color BTN_ACTIVE_STROKE = ACCENT_LIGHT;
    private static final Color BTN_ACTIVE_TEXT = c(0x0B, 0x11, 0x1C, 0xFF);
    private static final Color BTN_PENDING_FILL = c(0xFF, 0xFF, 0xFF, 0x14);
    private static final Color BTN_PENDING_TEXT = c(0xFF, 0xFF, 0xFF, 0x5E);
    // WAITING 中间态（排到但未 ready）：琥珀微底 + 琥珀描边，静态不呼吸——
    // 与 ACTIVE（冰蓝呼吸=可以按了）形成「等待 / 可按」的层级差
    private static final Color BTN_WAITING_FILL = c(0xFF, 0xD2, 0x3C, 0x14);
    private static final Color BTN_WAITING_STROKE = c(0xFF, 0xD2, 0x3C, 0x99);
    private static final Color BTN_WAITING_TEXT = c(0xFF, 0xD2, 0x3C, 0xE6);
    // 状态栏（就绪=安静的中性灰，执行中=冰蓝；等待/暂停/停止保留语义色）
    private static final Color STATUS_READY = c(0xB8, 0xC2, 0xCE, 0xFF);
    private static final Color STATUS_EXECUTING = ACCENT;
    private static final Color STATUS_WAITING = c(0xFF, 0xD2, 0x3C, 0xFF);
    private static final Color STATUS_PAUSED = c(0xFF, 0xFF, 0x64, 0xFF);
    private static final Color STATUS_STOPPED = c(0xFF, 0x96, 0x32, 0xFF);
    private static final Color STATUS_LINE_CLR = c(0xFF, 0xFF, 0xFF, 0x1C);
    // Toast 通知
    private static final Color TOAST_BG = c(0x0A, 0x10, 0x16, 0xF2);
    private static final Color TOAST_TEXT = c(0xFF, 0xFF, 0xFF, 0xF5);
    private static final Color TOAST_ERROR = c(0xFF, 0x5C, 0x5C, 0xFF);
    private static final Color TOAST_WARN = c(0xFF, 0x96, 0x32, 0xFF);
    private static final Color TOAST_SUCCESS = c(0x50, 0xDC, 0x78, 0xFF);
    private static final Color TOAST_INFO = ACCENT;

    // ── 状态类名（与原 CSS class 同名，setStatus 契约不变） ──
    private static final String CLS_READY = "ready";
    private static final String CLS_EXECUTING = "executing";
    private static final String CLS_WAITING = "waiting";
    private static final String CLS_PAUSED = "paused";
    private static final String CLS_STOPPED = "stopped";

    // 缺字回退绘制（pickFont/drawRuns/stringWidth）已收编至 OverlayFonts，与标定面板共用

    // ═══════════════════════════════════════════════
    //  配置 / 窗口
    // ═══════════════════════════════════════════════
    private final OverlayConfig config;

    private final OverlayConfigService settingsService;

    private JFrame frame;
    private OverlayPanel panel;
    private Timer animTimer;
    private boolean clickThrough = true;
    /**
     * 右键菜单（托盘不可用时的替代入口），由 DesktopConfig 注入。
     */
    private volatile TrayMenuWindow contextMenu;
    private int dragOffX, dragOffY;
    private int styleTick;

    private final List<Card> cards = new ArrayList<>();
    private boolean layoutDirty = true;

    private double animOffset;
    private double animTargetOffset;
    private double pulsePhase;
    private long lastFrameNanos;
    private int lastCharIndex = -1;

    // Toast 状态（仅 EDT 读写）
    private String toastText;
    private String toastLevel;
    private long toastStartMs;

    /**
     * 头像图片缓存：文件名 → 图（加载失败缓存 Optional.empty，避免反复 IO）
     */
    private static final Map<String, Optional<BufferedImage>> PORTRAIT_CACHE = new HashMap<>();

    // ═══════════════════════════════════════════════
    //  状态
    // ═══════════════════════════════════════════════
    private volatile Rotation rotation;
    private volatile int currentCharIndex = -1;
    private volatile int currentActionIndex = -1;
    /**
     * 当前动作是否已识别到 ready（引擎两阶段检测的阶段 2 入口）。
     * <p>false = 当前动作已排到但技能未亮（按钮 WAITING 琥珀描边）；
     * true = 可以按了（按钮 ACTIVE 冰蓝呼吸高亮）。
     * 随 action 索引推进 / 回退由引擎重置。
     */
    private volatile boolean actionReady = false;
    private volatile String statusText = "● 就绪";
    private volatile String statusCls = CLS_READY;
    private volatile boolean complete = false;
    /**
     * 引擎是否在执行（辉光呼吸动效的播放开关）。
     * <p>必须在停止/暂停/完成后置 false：否则 onTick 的 glowActive 恒真，
     * 悬浮窗会以 60fps 无限重绘上传分层窗口（白烧 CPU，还增加与浏览器
     * GPU 合成撞帧的概率）。
     */
    private volatile boolean engineActive = false;

    // ═══════════════════════════════════════════════
    //  构造函数
    // ═══════════════════════════════════════════════

    /**
     * @param config          悬浮窗位置和外观配置（由 Spring 绑定 + 外部 JSON 覆盖）
     * @param settingsService 拖拽松手后位置比例落盘用（写 overlay-settings.json）
     */
    public OverlayWindow(OverlayConfig config, OverlayConfigService settingsService) {
        this.config = config;
        this.settingsService = settingsService;
        if (SwingUtilities.isEventDispatchThread()) {
            initUi();
        } else {
            try {
                SwingUtilities.invokeAndWait(this::initUi);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (InvocationTargetException e) {
                log.error("悬浮窗初始化失败", e.getCause());
            }
        }
    }

    private void initUi() {
        panel = new OverlayPanel();
        frame = new JFrame("Wuwa Rotation Helper");
        frame.setUndecorated(true);            // 必须先于 addNotify
        frame.setBackground(new Color(0, 0, 0, 0)); // 逐像素透明，必须先于 addNotify
        frame.setAlwaysOnTop(true);
        frame.setFocusableWindowState(false);   // 不抢焦点（鼠标事件按光标位置投递，拖拽不受影响）
        frame.setResizable(false);
        frame.setContentPane(panel);

        // 拖拽（仅在非穿透模式下生效；穿透时 WS_EX_TRANSPARENT 使事件根本不会到达）
        MouseAdapter drag = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (clickThrough) return;
                dragOffX = e.getXOnScreen() - frame.getX();
                dragOffY = e.getYOnScreen() - frame.getY();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (clickThrough) return;
                frame.setLocation(e.getXOnScreen() - dragOffX, e.getYOnScreen() - dragOffY);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (clickThrough) return;
                // 右键 = 托盘菜单的替代入口（托盘被系统拒绝时唯一能操作的地方）
                TrayMenuWindow menu = contextMenu;
                if (menu != null && (e.isPopupTrigger() || e.getButton() == MouseEvent.BUTTON3)) {
                    menu.showAt(e.getLocationOnScreen());
                    return;
                }
                // 写回配置并落盘，避免「隐藏→显示」/重启后窗口弹回原位
                // （左上角锚点：窗口坐标 ÷ 屏幕尺寸 = 比例）
                Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
                double x = ratio(frame.getX(), screen.width);
                double y = ratio(frame.getY(), screen.height);
                config.setXOffset(x);
                config.setYOffset(y);
                Map<String, Object> updates = new LinkedHashMap<>();
                updates.put("x-offset", x);
                updates.put("y-offset", y);
                try {
                    settingsService.save(updates);
                } catch (IOException io) {
                    log.error("拖拽位置落盘失败（内存已生效，重启后会还原）: {}", io.getMessage());
                }
            }
        };
        panel.addMouseListener(drag);
        panel.addMouseMotionListener(drag);

        animTimer = new Timer(TICK_MS, e -> onTick());
        animTimer.setCoalesce(true);
        lastFrameNanos = System.nanoTime();
    }

    // ═══════════════════════════════════════════════
    //  公开方法
    // ═══════════════════════════════════════════════

    public void show() {
        settingsService.saveVisible(true);   // 显隐落盘，重启还原
        SwingUtilities.invokeLater(() -> {
            Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
            double sc = Math.min(
                    (double) screen.width / REF_SCREEN_W,
                    (double) screen.height / REF_SCREEN_H);
            applyScale(sc);
            layoutDirty = true;
            reflow();   // 按内容布局卡片（窗口宽度固定，须在 setSize 之前拿到布局）

            frame.setSize(WINDOW_WIDTH, WINDOW_HEIGHT);
            // 窗口定位：距屏幕左上角比例由配置控制
            positionFromConfig(screen);

            if (!frame.isDisplayable()) frame.addNotify();
            OverlayNative.applyStyle(frame, clickThrough); // 首显前应用，避免任务栏闪现
            frame.setVisible(true);
            OverlayNative.applyStyle(frame, clickThrough); // 幂等复核

            lastFrameNanos = System.nanoTime();
            animTimer.start();
        });
    }

    public void hide() {
        settingsService.saveVisible(false);  // 显隐落盘，重启还原
        SwingUtilities.invokeLater(() -> {
            animTimer.stop();
            frame.setVisible(false);
        });
    }

    public void destroy() {
        SwingUtilities.invokeLater(() -> {
            animTimer.stop();
            frame.dispose();
        });
    }

    public void updateProgress(Rotation rotation, int charIdx, int actionIdx) {
        SwingUtilities.invokeLater(() -> {
            boolean rotationChanged = (this.rotation != rotation);
            this.rotation = rotation;
            this.complete = false;

            if (rotationChanged) {
                rebuildCards();
                lastCharIndex = charIdx;
                animTargetOffset = slideTargetFor(charIdx);
                animOffset = animTargetOffset;
            } else if (charIdx != lastCharIndex) {
                animTargetOffset = slideTargetFor(charIdx);
                lastCharIndex = charIdx;
            }
            this.currentCharIndex = charIdx;
            this.currentActionIndex = actionIdx;

            if (actionIdx == -1) {
                // 等待提示按当前角色的入场方式区分：变奏入场 / 普通入场
                this.statusText = waitingEntryText(rotation, charIdx);
                this.statusCls = CLS_WAITING;
            } else {
                this.statusText = "● 执行中";
                this.statusCls = CLS_EXECUTING;
            }
            panel.repaint();
        });
    }

    /**
     * 等待入场时的状态栏文案：按该角色入场方式区分（变奏入场 / 普通入场）。
     * <p>角色索引越界或轴数据缺失时回退普通入场文案。
     */
    private static String waitingEntryText(Rotation rotation, int charIdx) {
        boolean intro = false;
        if (rotation != null && rotation.getCharacterSequences() != null
                && charIdx >= 0 && charIdx < rotation.getCharacterSequences().size()) {
            CharacterSequence seq = rotation.getCharacterSequences().get(charIdx);
            intro = seq.getEnterMode() == EnterMode.INTRO;
        }
        return intro ? "⏳ 等待变奏入场..." : "⏳ 等待入场...";
    }

    public void showComplete() {
        SwingUtilities.invokeLater(() -> {
            this.complete = true;
            this.engineActive = false;
            this.statusText = "● 完成 — GG!";
            this.statusCls = CLS_READY;
            toastNow("轴执行完成 — GG!", "success");
            panel.repaint();
        });
    }

    /**
     * 当前动作 ready 状态同步（引擎 tryMarkReady 置位 / 推进时重置）。
     * <p>与 {@link #updateProgress} 独立：ready 可在动作索引不变时翻转。
     *
     * @param ready true = 技能已亮可以按（按钮 ACTIVE），false = 还在等（按钮 WAITING）
     */
    public void setActionReady(boolean ready) {
        SwingUtilities.invokeLater(() -> {
            this.actionReady = ready;
            panel.repaint();
        });
    }

    /**
     * 引擎运行状态开关：辉光呼吸动效只在运行期间播放并驱动重绘。
     * 停止 / 暂停置 false 后，动画静止、onTick 不再触发重绘。
     *
     * @param active true = 执行中（开始 / 恢复），false = 停止 / 暂停 / 完成
     */
    public void setEngineActive(boolean active) {
        SwingUtilities.invokeLater(() -> {
            this.engineActive = active;
            panel.repaint();   // 切换瞬间刷一帧：熄灭或恢复辉光
        });
    }

    public void setStatus(String text, String styleClass) {
        SwingUtilities.invokeLater(() -> {
            this.statusText = text;
            this.statusCls = toStatusCls(styleClass);
            panel.repaint();
        });
    }

    /**
     * 弹出瞬时 Toast 通知（窗口顶部胶囊，滑入后几秒自动淡出）。
     * <p>用于错误 / 成功等瞬时事件；常态展示仍走 {@link #setStatus}。
     *
     * @param text  通知文本
     * @param level 级别：{@code error | warn | success | info}
     */
    public void toast(String text, String level) {
        SwingUtilities.invokeLater(() -> {
            toastNow(text, level);
            panel.repaint();
        });
    }

    /**
     * EDT 内部版本：重置计时器并触发重绘由调用方负责。
     */
    private void toastNow(String text, String level) {
        this.toastText = text;
        this.toastLevel = level;
        this.toastStartMs = System.currentTimeMillis();
    }

    private static String toStatusCls(String s) {
        switch (s) {
            case "ready":
                return CLS_READY;
            case "waiting":
                return CLS_WAITING;
            case "paused":
                return CLS_PAUSED;
            case "stopped":
                return CLS_STOPPED;
            case "executing":
                return CLS_EXECUTING;
            default:
                return CLS_READY;
        }
    }

    public void setPosition(int x, int y) {
        SwingUtilities.invokeLater(() -> frame.setLocation(x, y));
    }

    /**
     * 运行时应用悬浮窗设置（设置页实时生效）。
     * <p>内存态：只改 {@link OverlayConfig} 实例，不落盘；重启后仍以配置文件为准。
     *
     * @param xOffset 窗口左边缘距屏幕左边缘比例 0~1（null = 不变）
     * @param yOffset 窗口上边缘距屏幕上边缘比例 0~1（null = 不变）
     * @param opacity 整体不透明度 0~1（null = 不变，绘制期生效）
     */
    public void applySettings(Double xOffset, Double yOffset, Double opacity) {
        SwingUtilities.invokeLater(() -> {
            if (xOffset != null) config.setXOffset(xOffset);
            if (yOffset != null) config.setYOffset(yOffset);
            if (opacity != null) config.setOpacity(Math.max(0d, Math.min(1d, opacity)));

            if (frame.isShowing()) {
                Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
                applyScale(Math.min(
                        (double) screen.width / REF_SCREEN_W,
                        (double) screen.height / REF_SCREEN_H));
                layoutDirty = true;
                reflow();
                frame.setSize(WINDOW_WIDTH, WINDOW_HEIGHT);
                positionFromConfig(screen);
                panel.repaint();
            }
        });
    }

    /**
     * 切换鼠标穿透（托盘「允许拖动轴展示面板」）。
     *
     * @param clickThrough true = 穿透（默认），false = 可拖拽
     */
    public void setClickThrough(boolean clickThrough) {
        SwingUtilities.invokeLater(() -> {
            this.clickThrough = clickThrough;
            OverlayNative.applyStyle(frame, clickThrough);
        });
    }

    /**
     * 绑定右键菜单（系统托盘不可用时的替代入口）。
     * <p>只在非穿透模式下有效：穿透时窗口收不到任何鼠标事件。
     *
     * @param menu 与托盘共用同一个菜单窗口，null 表示不提供
     */
    public void setContextMenu(TrayMenuWindow menu) {
        this.contextMenu = menu;
    }

    /**
     * 当前是否鼠标穿透。
     */
    public boolean isClickThrough() {
        return clickThrough;
    }

    /**
     * 让第 {@code charIdx} 张卡片滑到窗口中心所需的横向偏移（轮播）。
     * 各卡宽度不等，位置 = 组左起点 + 前缀和，故不能再用 {@code -idx * SLOT}。
     */
    private int slideTargetFor(int charIdx) {
        if (charIdx < 0 || charIdx >= cards.size()) {
            return (int) Math.round(animTargetOffset);   // -1（等待入场等）：保持原位
        }
        Card c = cards.get(charIdx);
        double center0 = rowLeft0 + c.prefixX + c.width / 2.0;
        return (int) Math.round(CENTER_X - center0);
    }

    // ═══════════════════════════════════════════════
    //  卡片构建 / 状态
    // ═══════════════════════════════════════════════

    private void rebuildCards() {
        cards.clear();
        if (rotation == null || rotation.getCharacterSequences() == null) {
            reflow();
            return;
        }
        for (int i = 0; i < rotation.getCharacterSequences().size(); i++) {
            cards.add(new Card(rotation.getCharacterSequences().get(i), i));
        }
        layoutDirty = true;
        reflow();
    }

    /**
     * 按内容重算各卡宽度与前缀布局（EDT 内调用，须在 {@link #applyScale} 之后）。
     *
     * <p>每张卡<b>各自</b>按自身内容定宽（长名卡宽、短名卡窄，互不拖累），
     * 封顶 {@code BASE_CARD_MAX_WIDTH} 且受固定视口宽度约束；<b>窗口/底座宽度固定</b>，
     * 不随整排卡片总宽变化。位置用前缀和表达，超出视口的部分由底座圆角裁剪，
     * 配合 {@link #slideTargetFor(int)} 做不等宽轮播。
     */
    private void reflow() {
        // 单卡上限 = 美观上限 ∩ 固定视口可用宽度（窗口宽度只在 applyScale 时变化）
        int maxPerCard = Math.max(s(BASE_CARD_WIDTH),
                Math.min(s(BASE_CARD_MAX_WIDTH), WINDOW_WIDTH - 2 * s(BASE_ROW_PAD)));

        // 1) 逐卡定宽
        int rowW = 0;
        if (!cards.isEmpty()) {
            BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D pg = probe.createGraphics();
            try {
                for (Card c : cards) {
                    int need = c.desiredWidth(pg);
                    c.width = Math.min(Math.max(need, s(BASE_CARD_WIDTH)), maxPerCard);
                    rowW += c.width;
                }
            } finally {
                pg.dispose();
            }
            rowW += (cards.size() - 1) * CARD_GAP;
        }

        // 2) 视口固定：窗口宽度不随整排卡片总宽变化，宽排由底座裁剪
        CENTER_X = WINDOW_WIDTH / 2;
        PANEL_W = WINDOW_WIDTH - 2 * PANEL_X;

        // 3) 整排组居中（offset=0 基准）+ 各卡前缀和
        rowLeft0 = (WINDOW_WIDTH - rowW) / 2;
        int p = 0;
        for (Card c : cards) {
            c.prefixX = p;
            p += c.width + CARD_GAP;
        }
        layoutDirty = true;
        // 布局变了，滑动目标按新卡片宽度重算（重建路径会在随后用最新 charIdx 再算一次）
        animTargetOffset = slideTargetFor(currentCharIndex);
    }

    /**
     * 按配置比例定位窗口（左上角锚点，钳制在屏幕内）。
     * <p>须在 {@code frame.setSize} 之后调用（钳制需要最终窗口尺寸）。
     */
    private void positionFromConfig(Dimension screen) {
        int x = (int) Math.round(config.getXOffset() * screen.width);
        int y = (int) Math.round(config.getYOffset() * screen.height);
        x = Math.max(0, Math.min(x, screen.width - WINDOW_WIDTH));
        y = Math.max(0, Math.min(y, screen.height - WINDOW_HEIGHT));
        frame.setLocation(x, y);
    }

    /**
     * 像素 → 4 位小数比例（与 RegionConfigService 同精度，round 可精确还原）。
     */
    private static double ratio(int px, int total) {
        return Math.round(px * 10000.0 / total) / 10000.0;
    }

    private boolean windowVisible() {
        return frame != null && frame.isDisplayable() && frame.isVisible();
    }

    private enum CardState {ACTIVE, COMPLETED, UPCOMING}

    private enum BtnState {DONE, ACTIVE, WAITING, PENDING}

    private CardState stateFor(int i) {
        if (i < currentCharIndex) return CardState.COMPLETED;
        if (i == currentCharIndex && !complete) return CardState.ACTIVE;
        return CardState.UPCOMING;
    }

    private BtnState btnStateFor(CardState cs, int a) {
        if (cs == CardState.COMPLETED) return BtnState.DONE;
        if (cs == CardState.UPCOMING) return BtnState.PENDING;
        if (currentActionIndex < 0) return BtnState.PENDING;   // 等待入场：全部未点亮
        if (a < currentActionIndex) return BtnState.DONE;
        if (a == currentActionIndex) {
            // 当前动作两阶段：排到但未 ready = WAITING，ready 后才 ACTIVE
            return actionReady ? BtnState.ACTIVE : BtnState.WAITING;
        }
        return BtnState.PENDING;
    }

    /**
     * 根据按钮数量与本卡宽度反算合适的按钮尺寸（不超过基准值，不小于 22px）
     */
    private static int calculateBtnSize(int count, int cardWidth) {
        if (count <= 3) return ACTION_BTN_SIZE;
        int available = cardWidth - 20;
        int totalGap = (count - 1) * ACTION_BTN_GAP;
        return Math.max(22, Math.min(ACTION_BTN_SIZE, (available - totalGap) / count));
    }

    // ═══════════════════════════════════════════════
    //  渲染（全部在离屏 BufferedImage 上，由 OverlayPanel 调用）
    // ═══════════════════════════════════════════════

    private void renderCards(Graphics2D g) {
        if (cards.isEmpty()) return;
        double pulse = (Math.sin(pulsePhase) + 1.0) / 2.0;

        for (Card card : cards) {
            CharacterSequence seq = card.seq;
            CardState st = stateFor(card.index);
            int x = rowLeft0 + card.prefixX + (int) Math.round(animOffset);
            int y = CARD_Y;

            // 1) 活跃辉光（最底层；仅引擎执行中播放，停止/暂停即静止）
            //    辉光颜色跟随入场方式：普通=冰蓝 / 变奏=紫
            if (st == CardState.ACTIVE && !complete && engineActive) {
                drawGlow(g, x, y, card.width, card.modeColor);
            }
            // 2) 卡片底 + 边框（边框按入场方式着色作提示，完成态保持灰）
            Color top, bot, border;
            float borderWidth;
            if (st == CardState.ACTIVE) {
                top = CARD_A_TOP;
                bot = CARD_A_BOT;
                border = withAlpha(card.modeColor, 0.60f);
                borderWidth = sf(1);     // 发丝描边（活跃卡不再用粗彩色框）
            } else if (st == CardState.COMPLETED) {
                top = CARD_C_TOP;
                bot = CARD_C_BOT;
                border = BORDER_C;
                borderWidth = s(1);
            } else {
                top = CARD_U_TOP;
                bot = CARD_U_BOT;
                border = withAlpha(card.modeColor, 0.35f);
                borderWidth = s(1);
            }
            RoundRectangle2D cardRect = new RoundRectangle2D.Double(
                    x, y, card.width, CARD_HEIGHT, CARD_ARC, CARD_ARC);
            g.setPaint(new GradientPaint(0, y, top, 0, y + CARD_HEIGHT, bot));
            g.fill(cardRect);
            g.setColor(border);
            g.setStroke(new BasicStroke(borderWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(cardRect);

            // 4) 头像圆（真实头像图，缺图回退首字）+ 活跃进度环
            //    底色/描边同样按入场方式着色，完成态保持灰
            Color avFill, avStroke;
            if (st == CardState.ACTIVE) {
                avFill = withAlpha(card.modeColor, 0.18f);
                avStroke = withAlpha(card.modeColor, 0.88f);
            } else if (st == CardState.COMPLETED) {
                avFill = AV_FILL_C;
                avStroke = AV_STROKE_C;
            } else {
                avFill = withAlpha(card.modeColor, 0.07f);
                avStroke = withAlpha(card.modeColor, 0.35f);
            }
            double avCx = x + 12 + PORTRAIT_SIZE / 2.0;
            double avCy = y + 12 + PORTRAIT_SIZE / 2.0;
            Ellipse2D avCircle = new Ellipse2D.Double(
                    avCx - PORTRAIT_SIZE / 2.0, avCy - PORTRAIT_SIZE / 2.0,
                    PORTRAIT_SIZE, PORTRAIT_SIZE);
            g.setColor(avFill);
            g.fill(avCircle);
            if (card.portrait != null) {
                drawClippedPortrait(g, card.portrait, avCx, avCy, PORTRAIT_SIZE);
            }
            g.setColor(avStroke);
            g.setStroke(new BasicStroke(sf(1.2)));
            g.draw(avCircle);

            // 活跃角色：头像外圈呼吸进度环（已完成动作占比），弧色跟随入场方式
            if (st == CardState.ACTIVE && !complete) {
                drawAvatarProgress(g, seq, avCx, avCy, pulse, card.modeColor);
            }

            FontMetrics fm;
            // 首字（仅无头像图时居中于头像圆）
            if (card.portrait == null) {
                fm = g.getFontMetrics(FONT_CHAR_NAME);
                drawCenteredInBox(g, firstChar(seq.getCharacterName()),
                        (int) avCx, (int) avCy, FONT_CHAR_NAME, fm, AV_TEXT);
            }

            // 5) 角色名（与入场键同行，共用基线）。
            //    超宽处理：先给入场键预留空间，名字截断加省略号，保证两者都不越界。
            String name = seq.getCharacterName() != null ? seq.getCharacterName() : "";
            boolean activeCard = st == CardState.ACTIVE;
            Font nameFont = activeCard ? FONT_CHAR_NAME : FONT_NAME_SIDE;
            Color nameClr = activeCard ? TEXT_NAME_ACTIVE : TEXT_NAME_SIDE;
            fm = g.getFontMetrics(nameFont);
            int textX = x + 12 + PORTRAIT_SIZE + 10;
            int nameBaseline = y + 12 + PORTRAIT_SIZE / 2 - 10 + fm.getAscent();

            String enterText = (st != CardState.COMPLETED && seq.getEnterKey() != null)
                    ? "[" + seq.getEnterKey() + "] 入场" : null;
            int enterW = enterText != null ? stringWidth(g, enterText, FONT_ACTION_NAME) : 0;
            int textSpan = card.width - (12 + PORTRAIT_SIZE + 10) - 12; // 卡内文本可用宽度
            int nameAvail = textSpan - (enterText != null ? enterW + 8 : 0);
            name = truncateToWidth(g, name, nameFont, nameAvail);
            int nameW = stringWidth(g, name, nameFont);
            drawRuns(g, name, textX, nameBaseline, nameFont, nameClr);

            // 6) 入场键：紧跟名字（空间已预留；再留一道越界保险）
            //    文字颜色跟随入场方式作提示，完成态不显示
            if (enterText != null) {
                int enterX = textX + nameW + 8;
                if (enterX + enterW <= x + card.width - 12) {
                    drawRuns(g, enterText, enterX, nameBaseline, FONT_ACTION_NAME,
                            st == CardState.UPCOMING
                                    ? withAlpha(card.modeColor, 0.55f)
                                    : withAlpha(card.modeColor, 0.95f));
                }
            }

            // 7) 当前动作名（按钮行上方）
            String actionName = null;
            Color actionClr = null;
            if (st == CardState.COMPLETED) {
                actionName = "✓ 完成";
                actionClr = TEXT_DONE_NAME;
            } else if (st == CardState.ACTIVE) {
                List<CharacterAction> acts = seq.getActions();
                if (currentActionIndex == -1) {
                    // 等待提示按入场方式区分：变奏入场 / 普通入场
                    actionName = seq.getEnterMode() == EnterMode.INTRO
                            ? "⏳ 等待变奏入场..." : "⏳ 等待入场...";
                    actionClr = TEXT_WAITING;
                } else if (acts != null && currentActionIndex >= 0 && currentActionIndex < acts.size()) {
                    String n = acts.get(currentActionIndex).getName();
                    actionName = n != null ? n : "";
                    // 与按钮同语义：未 ready 琥珀（等待），ready 冰蓝（可按）
                    actionClr = actionReady ? TEXT_ACTION : TEXT_WAITING;
                }
            }
            if (actionName != null && !actionName.isEmpty()) {
                int nameMaxW = Math.max(s(20), card.width - s(16));
                Font actionFont = fitFontForWidth(g, actionName, FONT_ACTION_NAME,
                        nameMaxW, Math.max(10f, sf(12)));
                String nameLabel = truncateToWidth(g, actionName, actionFont, nameMaxW);
                fm = g.getFontMetrics(actionFont);
                int w = stringWidth(g, nameLabel, actionFont);
                // 贴在按钮行上方 10px 处（原 -20 偏移会压进按钮行），
                // 且与上方角色名行保持 ≥4px 间距；按钮换行顶上来放不下时放弃此行，
                // 宁可不显示也不重叠。
                int actionBaseline = y + card.btnRowTop - 10 - fm.getDescent();
                if (actionBaseline - fm.getAscent() >= y + s(54)) {
                    drawRuns(g, nameLabel,
                            x + (card.width - w) / 2,
                            actionBaseline, actionFont, actionClr);
                }
            }

            // 8) 动作按钮（同行相邻步骤之间画分隔箭头 ›，便于分辨先后）
            List<CharacterAction> acts = seq.getActions();
            if (acts != null) {
                for (int a = 0; a < acts.size() && a < card.btnKeys.length; a++) {
                    if (a > 0 && card.btnY[a] == card.btnY[a - 1]) {
                        int midX = x + (card.btnX[a - 1] + card.btnW[a - 1] + card.btnX[a]) / 2;
                        int midY = y + card.btnY[a] + card.btnSize / 2;
                        drawCenteredInBox(g, "›", midX, midY, FONT_STEP_ARROW,
                                g.getFontMetrics(FONT_STEP_ARROW), TEXT_ENTER);
                    }
                    drawButton(g, card, a, x, y, st, pulse);
                }
            }
        }
    }

    private void drawButton(Graphics2D g, Card card, int a, int x, int y,
                            CardState st, double pulse) {
        BtnState bs = btnStateFor(st, a);
        int bx = x + card.btnX[a];
        int by = y + card.btnY[a];
        int bw = card.btnW[a];
        RoundRectangle2D rect = new RoundRectangle2D.Double(
                bx, by, bw, card.btnSize, BTN_ARC, BTN_ARC);

        Color fill, textColor;
        switch (bs) {
            case DONE:
                fill = BTN_DONE_FILL;
                textColor = BTN_DONE_TEXT;
                break;
            case ACTIVE:
                // 呼吸：0.7 + 0.3 * pulse（原 FX bg.opacity 脉冲）
                fill = withAlpha(BTN_ACTIVE_FILL, (float) (0.7 + 0.3 * pulse));
                textColor = BTN_ACTIVE_TEXT;
                break;
            case WAITING:
                // 中间态：静态琥珀，不呼吸——呼吸只留给「可以按了」
                fill = BTN_WAITING_FILL;
                textColor = BTN_WAITING_TEXT;
                break;
            default:
                fill = BTN_PENDING_FILL;
                textColor = BTN_PENDING_TEXT;
                break;
        }

        g.setColor(fill);
        g.fill(rect);
        if (bs == BtnState.ACTIVE) {
            g.setColor(BTN_ACTIVE_STROKE);
            g.setStroke(new BasicStroke(sf(1.5), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(rect);
        } else if (bs == BtnState.WAITING) {
            g.setColor(BTN_WAITING_STROKE);
            g.setStroke(new BasicStroke(sf(1.2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(rect);
        }

        Font f = card.btnSize >= ACTION_BTN_SIZE ? FONT_ACTION_KEY : FONT_ACTION_KEY_SIDE;
        int maxTextW = Math.max(s(4), bw - s(8));
        String label = card.btnKeys[a];
        if (stringWidth(g, label, f) > maxTextW) {
            f = fitFontForWidth(g, label, f, maxTextW, Math.max(10f, sf(10)));
            label = truncateToWidth(g, label, f, maxTextW);
        }
        FontMetrics fm = g.getFontMetrics(f);
        int cx = bx + bw / 2;
        int cy = by + card.btnSize / 2;
        drawCenteredInBox(g, label, cx, cy, f, fm, textColor);
    }

    /**
     * 活跃卡静态柔光：固定低透明度的外晕，<b>不呼吸不闪烁</b>。
     * <p>替代原先的粗呼吸闪框——当前角色的区分交给“卡片提亮 + 发丝描边 +
     * 头像进度环”，柔光只提供一层安静的存在感。
     *
     * @param clr 晕光颜色，跟随卡片入场方式（普通=冰蓝 / 变奏=紫）
     */
    private void drawGlow(Graphics2D g, int x, int y, int cardWidth, Color clr) {
        double r = 24;
        int alphaBase = 52;   // 内圈峰值 ≈ 0.20，很轻
        double gx = x - GLOW_PAD, gy = y - GLOW_PAD;
        double gw = cardWidth + GLOW_PAD * 2.0, gh = CARD_HEIGHT + GLOW_PAD * 2.0;
        float[][] steps = {{0.4f, 0.5f}, {0.7f, 0.3f}, {1.0f, 0.2f}};
        for (float[] step : steps) {
            int alpha = (int) (alphaBase * step[1]);
            g.setColor(new Color(clr.getRed(), clr.getGreen(), clr.getBlue(), alpha));
            g.setStroke(new BasicStroke(sf(r * step[0]),
                    BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new RoundRectangle2D.Double(gx, gy, gw, gh, GLOW_ARC, GLOW_ARC));
        }
    }

    /**
     * 实心底座：上浅下深不透明渐变 → 顶部内高光 → 1px 内描边。
     * <p><b>为什么必须完全不透明</b>：窗口用逐像素透明（WS_EX_LAYERED +
     * UpdateLayeredWindow）上屏，当底下是 Chromium（DirectComposition）页面时，
     * 页面每提交一帧，DWM 会把上面的窗口重新混合一次，两条混合路径的取整/预乘
     * 不完全一致，于是**每个半透明像素**在那一帧都会有一个亮度台阶——鼠标进出
     * 网页按钮时看到的“闪一下”就是它。像素只有 0/255 时不存在混合误差，
     * 所以底座做成实心，只保留圆角处 1px 抗锯齿。
     * <p>外阴影也一并去掉：它画在窗口的透明边距上，同样是半透明像素，会重新
     * 引入闪烁。质感改用内描边 + 顶部高光补偿。
     */
    private void renderPanelBase(Graphics2D g) {
        int x = PANEL_X, y = PANEL_Y, w = PANEL_W, h = PANEL_H;

        // 实心底：上浅下深
        g.setPaint(new GradientPaint(x, y, PANEL_TOP, x, y + h, PANEL_BOT));
        g.fill(new RoundRectangle2D.Double(x, y, w, h, PANEL_ARC, PANEL_ARC));

        // 顶部内高光（上边缘一条渐隐亮线，玻璃质感的关键）
        g.setColor(PANEL_HIGHLIGHT);
        g.setStroke(new BasicStroke(sf(1.4), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x + PANEL_ARC * 0.6, y + 1, x + w - PANEL_ARC * 0.6, y + 1));

        // 内描边（内缩 1.5px，整条线都落在不透明底色上）
        g.setColor(PANEL_BORDER);
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Double(x + 1.5, y + 1.5, w - 3, h - 3, PANEL_ARC, PANEL_ARC));
    }

    /**
     * 总体进度：已完成动作数 / 全轴动作总数。
     * 等待入场（currentActionIndex=-1）时只计已完整走完的角色。
     */
    private double overallProgress() {
        if (cards.isEmpty()) return complete ? 1.0 : 0.0;
        int total = 0, done = 0;
        for (int i = 0; i < cards.size(); i++) {
            List<CharacterAction> acts = cards.get(i).seq.getActions();
            int n = acts == null ? 0 : acts.size();
            total += n;
            if (i < currentCharIndex) {
                done += n;
            } else if (i == currentCharIndex && currentActionIndex > 0) {
                done += Math.min(currentActionIndex, n);
            }
        }
        if (complete) return 1.0;
        if (total == 0) return 0.0;
        return Math.min(1.0, done / (double) total);
    }

    private void renderStatusBar(Graphics2D g) {
        // 发际线分隔：底座内部卡片区 / 状态行
        g.setColor(STATUS_LINE_CLR);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(PANEL_X + s(16), DIVIDER_Y, PANEL_X + PANEL_W - s(16), DIVIDER_Y);

        Color clr = statusColor(statusCls);
        FontMetrics fm = g.getFontMetrics(FONT_STATUS);
        int baseline = (int) Math.round(STATUS_CY + (fm.getAscent() - fm.getDescent()) / 2.0);

        // 左：状态圆点 + 文本（附当前角色名）
        String label = stripLeadingSymbol(statusText);
        if (currentCharIndex >= 0 && currentCharIndex < cards.size()) {
            String name = cards.get(currentCharIndex).seq.getCharacterName();
            if (name != null && !name.isEmpty()) {
                label = label + " · " + name;
            }
        }
        double dotR = Math.max(2, s(3));
        int leftX = PANEL_X + s(16);
        g.setColor(clr);
        g.fill(new Ellipse2D.Double(leftX, STATUS_CY - dotR, dotR * 2, dotR * 2));
        drawRuns(g, label, (int) (leftX + dotR * 2 + s(8)), baseline, FONT_STATUS, clr);

        // 右：总体进度条 + 百分比
        double frac = overallProgress();
        int rightX = PANEL_X + PANEL_W - s(16);
        String pct = Math.round(frac * 100) + "%";
        int pctW = stringWidth(g, pct, FONT_STATUS);
        drawRuns(g, pct, rightX - pctW, baseline, FONT_STATUS, TEXT_SECONDARY);

        int barW = s(110), barH = s(6);
        int barX = rightX - pctW - s(10) - barW;
        RoundRectangle2D track = new RoundRectangle2D.Double(
                barX, STATUS_CY - barH / 2.0, barW, barH, barH, barH);
        g.setColor(PROG_TRACK);
        g.fill(track);
        if (frac > 0) {
            g.setPaint(new GradientPaint(barX, 0, PROG_FILL_A, barX + barW, 0, PROG_FILL_B));
            g.fill(new RoundRectangle2D.Double(
                    barX, STATUS_CY - barH / 2.0, Math.max(barH, barW * frac), barH, barH, barH));
        }
    }

    /**
     * Toast 通知绘制（最顶层）：滑入 + 淡入淡出，超时自动清除。
     */
    private void renderToast(Graphics2D g) {
        if (toastText == null || toastText.isEmpty()) return;
        long age = System.currentTimeMillis() - toastStartMs;
        if (age >= TOAST_DURATION_MS) {
            toastText = null;
            return;
        }

        float alpha;
        if (age < TOAST_FADE_IN_MS) {
            alpha = age / (float) TOAST_FADE_IN_MS;
        } else if (age > TOAST_DURATION_MS - TOAST_FADE_OUT_MS) {
            alpha = (TOAST_DURATION_MS - age) / (float) TOAST_FADE_OUT_MS;
        } else {
            alpha = 1f;
        }
        // ease-out 滑入：t=0 在窗口顶上方一个胶囊高度，t=1 到位
        double t = Math.min(1.0, age / (double) TOAST_FADE_IN_MS);
        double offsetY = -Math.pow(1 - t, 3) * TOAST_H;

        Color levelClr = toastColor(toastLevel);
        String icon = toastIcon(toastLevel);
        FontMetrics fm = g.getFontMetrics(FONT_TOAST);
        int padX = s(16), gap = s(8);
        int iconW = stringWidth(g, icon, FONT_TOAST);
        int textW = stringWidth(g, toastText, FONT_TOAST);
        int w = Math.min(WINDOW_WIDTH - s(24), padX + iconW + gap + textW + padX);
        int x = (WINDOW_WIDTH - w) / 2;
        double y = s(BASE_TOAST_Y) + offsetY;
        RoundRectangle2D pill = new RoundRectangle2D.Double(
                x, y, w, TOAST_H, TOAST_H / 2.0, TOAST_H / 2.0);

        Composite oldComp = g.getComposite();
        Shape oldClip = g.getClip();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        // 阴影 + 底 + 级别色边框
        g.setColor(new Color(0, 0, 0, 80));
        g.setStroke(new BasicStroke(sf(4), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(pill);
        g.setColor(TOAST_BG);
        g.fill(pill);
        g.setColor(withAlpha(levelClr, 0.55f));
        g.setStroke(new BasicStroke(sf(1.4)));
        g.draw(pill);

        // 图标 + 文本（超长时裁剪到胶囊内）
        g.clip(pill);
        int baseline = (int) (y + (TOAST_H - (fm.getAscent() + fm.getDescent())) / 2 + fm.getAscent());
        drawRuns(g, icon, x + padX, baseline, FONT_TOAST, levelClr);
        drawRuns(g, toastText, x + padX + iconW + gap, baseline, FONT_TOAST, TOAST_TEXT);
        g.setClip(oldClip);
        g.setComposite(oldComp);
    }

    private static Color toastColor(String level) {
        if (level == null) return TOAST_INFO;
        switch (level) {
            case "error":
                return TOAST_ERROR;
            case "warn":
                return TOAST_WARN;
            case "success":
                return TOAST_SUCCESS;
            default:
                return TOAST_INFO;
        }
    }

    private static String toastIcon(String level) {
        if (level == null) return "●";
        switch (level) {
            case "error":
            case "warn":
                // ⚠(U+26A0) 在微软雅黑里无字形（canDisplay=false），会显示成豆腐块，换 △
                return "△";
            case "success":
                return "✓";
            default:
                return "●";
        }
    }

    private static Color statusColor(String cls) {
        if (cls == null) return STATUS_READY;
        switch (cls) {
            case CLS_EXECUTING:
                return STATUS_EXECUTING;
            case CLS_WAITING:
                return STATUS_WAITING;
            case CLS_PAUSED:
                return STATUS_PAUSED;
            case CLS_STOPPED:
                return STATUS_STOPPED;
            default:
                return STATUS_READY;
        }
    }

    private static Color withAlpha(Color base, float factor) {
        int a = (int) (base.getAlpha() * Math.max(0f, Math.min(1f, factor)));
        return new Color(base.getRed(), base.getGreen(), base.getBlue(), a);
    }

    // ═══════════════════════════════════════════════
    //  文字绘制（缺字回退三件套已收编 OverlayFonts：drawRuns/stringWidth 静态导入）
    // ═══════════════════════════════════════════════

    /**
     * 文本超宽时按字符截断并追加省略号「…」，保证结果宽度 ≤ maxW。
     * 已放得下或没有可用宽度（maxW ≤ 0）时原样返回 / 返回空串。
     */
    private static String truncateToWidth(Graphics2D g, String text, Font base, int maxW) {
        if (text == null || text.isEmpty() || maxW <= 0) return "";
        if (stringWidth(g, text, base) <= maxW) return text;
        String ell = "…";
        int ellW = stringWidth(g, ell, base);
        StringBuilder sb = new StringBuilder();
        int acc = 0;
        for (int i = 0; i < text.length(); i++) {
            int cw = stringWidth(g, String.valueOf(text.charAt(i)), base);
            if (acc + cw + ellW > maxW) break;
            sb.append(text.charAt(i));
            acc += cw;
        }
        return sb.append(ell).toString();
    }

    /**
     * 文本超宽时逐级缩小字号（不低于 minSize），仍超宽再由调用方截断。
     * 仅用于必须完整显示在固定格子里的短文本，避免一上来就丢字。
     */
    private static Font fitFontForWidth(Graphics2D g, String text, Font base,
                                       int maxW, float minSize) {
        Font f = base;
        float size = base.getSize2D();
        while (size > minSize && stringWidth(g, text, f) > maxW) {
            size = Math.max(minSize, size - 1f);
            f = base.deriveFont(size);
        }
        return f;
    }

    /**
     * 视觉中心对齐绘制（cx/cy 为文本视觉中心，非基线）
     */
    private static void drawCenteredInBox(Graphics2D g, String text, int cx, int cy,
                                          Font f, FontMetrics fm, Color color) {
        if (text == null || text.isEmpty()) return;
        int w = stringWidth(g, text, f);
        int baseline = cy + (fm.getAscent() - fm.getDescent()) / 2;
        drawRuns(g, text, cx - w / 2, baseline, f, color);
    }

    // ═══════════════════════════════════════════════
    //  动画（javax.swing.Timer，EDT）
    // ═══════════════════════════════════════════════

    private void onTick() {
        long now = System.nanoTime();
        double dt = (now - lastFrameNanos) / 1_000_000_000.0;
        lastFrameNanos = now;
        if (dt <= 0 || dt > 0.1) dt = 0.016;

        // 滑动 lerp
        animOffset += (animTargetOffset - animOffset) * Math.min(LERP_FACTOR * dt * 60, 1.0);
        if (Math.abs(animTargetOffset - animOffset) < 0.2) {
            animOffset = animTargetOffset;
        }

        // 脉冲相位
        pulsePhase += dt * 2 * Math.PI / PULSE_PERIOD_S;
        if (pulsePhase > Math.PI * 2) pulsePhase -= Math.PI * 2;

        // 样式漂移防护：周期性幂等复查原生扩展样式
        if (++styleTick >= STYLE_REASSERT_TICKS) {
            styleTick = 0;
            OverlayNative.applyStyle(frame, clickThrough);
        }

        // 只在有动画（滑动 / 活跃辉光 / Toast 存续）时驱动重绘；引擎完成后不空转 CPU
        boolean sliding = animOffset != animTargetOffset;
        // 辉光重绘仅在引擎执行中：停止/暂停后恒假，悬浮窗归于全静止
        boolean glowActive = engineActive && rotation != null && !complete
                && currentCharIndex >= 0 && currentCharIndex < cards.size();
        if (sliding || glowActive || toastText != null) {
            panel.repaint();
        }
    }

    // ═══════════════════════════════════════════════
    //  辅助
    // ═══════════════════════════════════════════════

    private static String firstChar(String s) {
        return s != null && !s.isEmpty() ? s.substring(0, 1) : "?";
    }

    /**
     * 去掉状态文本自带的前导符号（●⏸⏳ 等），由胶囊的圆点接管语义。
     */
    private static String stripLeadingSymbol(String s) {
        if (s == null || s.isEmpty()) return s;
        return "●⏸⏳✓⚠✔".indexOf(s.charAt(0)) >= 0 ? s.substring(1).trim() : s;
    }

    /**
     * 解析头像显示图（带缓存）：优先同目录「原图」，缺失时回退 BGR 处理图。
     *
     * @param bgrFile seq.portrait 的 BGR 文件名，null/未配置返回 null
     */
    private static BufferedImage resolvePortrait(String bgrFile) {
        if (bgrFile == null || bgrFile.isEmpty()) return null;
        return PORTRAIT_CACHE.computeIfAbsent(bgrFile, OverlayWindow::loadPortraitImage)
                .orElse(null);
    }

    /**
     * 加载显示用头像：轴里只记 BGR 处理图（如 {@code Calcharo_Head_BGR.png}），
     * 悬浮窗优先显示同目录原图（{@code Calcharo_Head.png}）；原图缺失（老档案）
     * 时回退 BGR 图，两者都没有返回 empty（调用方回退首字）。
     */
    private static Optional<BufferedImage> loadPortraitImage(String bgrFile) {
        String originFile = originPortraitName(bgrFile);
        if (originFile != null) {
            Optional<BufferedImage> origin = loadImage(originFile);
            if (origin.isPresent()) return origin;
        }
        return loadImage(bgrFile);
    }

    /**
     * BGR 处理图文件名 → 同目录原图文件名（去掉 {@code _BGR} 后缀）。
     *
     * @return 不符合 {@code *_BGR.*} 命名时返回 null
     */
    private static String originPortraitName(String file) {
        int dot = file.lastIndexOf('.');
        if (dot <= 0) return null;
        String base = file.substring(0, dot);
        int mark = base.length() - 4;
        if (mark < 0 || !base.regionMatches(true, mark, "_BGR", 0, 4)) return null;
        return base.substring(0, mark) + file.substring(dot);
    }

    /** 从 classpath {@code templates/} 或工作目录 {@code templates/} 读一张头像图。 */
    private static Optional<BufferedImage> loadImage(String file) {
        // 1) classpath
        try (InputStream is = OverlayWindow.class.getClassLoader()
                .getResourceAsStream("templates/" + file)) {
            if (is != null) {
                BufferedImage img = ImageIO.read(is);
                if (img != null) return Optional.of(img);
            }
        } catch (IOException e) {
            log.debug("读取头像失败(classpath): {}", file, e);
        }
        // 2) 外部目录 {user.dir}/templates/（用户可直接放图覆盖）
        try {
            Path p = Paths.get("templates", file);
            if (Files.isRegularFile(p)) {
                BufferedImage img = ImageIO.read(p.toFile());
                if (img != null) return Optional.of(img);
            }
        } catch (IOException e) {
            log.debug("读取头像失败(文件): {}", file, e);
        }
        log.debug("头像不存在，回退首字: {}", file);
        return Optional.empty();
    }

    /**
     * 圆形裁剪绘制头像：按短边铺满、居中裁切。
     */
    private static void drawClippedPortrait(Graphics2D g, BufferedImage img,
                                            double cx, double cy, int size) {
        Shape oldClip = g.getClip();
        g.clip(new Ellipse2D.Double(cx - size / 2.0, cy - size / 2.0, size, size));
        double scale = Math.max((double) size / img.getWidth(),
                (double) size / img.getHeight());
        int w = (int) Math.ceil(img.getWidth() * scale);
        int h = (int) Math.ceil(img.getHeight() * scale);
        g.drawImage(img, (int) Math.round(cx - w / 2.0), (int) Math.round(cy - h / 2.0),
                w, h, null);
        g.setClip(oldClip);
    }

    /**
     * 活跃头像外圈进度环：暗底环 + 已完成动作占比的呼吸进度弧。
     *
     * @param arcClr 进度弧颜色，跟随卡片入场方式（普通=冰蓝 / 变奏=紫）
     */
    private void drawAvatarProgress(Graphics2D g, CharacterSequence seq,
                                    double cx, double cy, double pulse, Color arcClr) {
        List<CharacterAction> acts = seq.getActions();
        int total = acts != null ? acts.size() : 0;
        double frac = (currentActionIndex >= 0 && total > 0)
                ? Math.min(1.0, currentActionIndex / (double) total) : 0;
        double r = PORTRAIT_SIZE / 2.0 + s(4);

        g.setStroke(new BasicStroke(sf(2.2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(c(0xFF, 0xFF, 0xFF, 0x1C));
        g.draw(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
        if (frac > 0) {
            // 进度弧，呼吸幅度收窄（0.70~1.0）——小面积保留一点生命感
            int alpha = (int) (255 * (0.70 + 0.30 * pulse));
            g.setColor(new Color(arcClr.getRed(), arcClr.getGreen(), arcClr.getBlue(),
                    Math.min(255, alpha)));
            g.draw(new Arc2D.Double(cx - r, cy - r, r * 2, r * 2,
                    -90, 360 * frac, Arc2D.OPEN));
        }
    }

    /**
     * 卡片视图数据：动作按钮的网格布局（card-local 坐标），构造时按当前缩放计算
     */
    private static class Card {
        final CharacterSequence seq;
        final int index;
        /**
         * 显示用头像图（优先 seq.portrait 对应的原图，缺失回退 BGR），加载失败/未配置为 null（回退首字）
         */
        final BufferedImage portrait;
        /**
         * 入场方式提示色：普通=主题冰蓝，变奏=紫（卡片描边/头像环/入场文字/辉光共用）
         */
        final Color modeColor;
        /**
         * 本卡内容自适应宽度（reflow 逐卡计算，卡与卡可不同宽）
         */
        int width;
        /**
         * 在整排卡片中的前缀位移（Σ前卡宽 + 间距；reflow 计算）
         */
        int prefixX;
        int btnSize;
        int[] btnX = new int[0];
        int[] btnY = new int[0];
        /**
         * 每个按钮的宽度：随按键文字自适应（SPACE / 右键 / 自定义长键不再挤在方块里）
         */
        int[] btnW = new int[0];
        int btnRowTop;
        String[] btnKeys = new String[0];

        Card(CharacterSequence seq, int index) {
            this.seq = seq;
            this.index = index;
            this.portrait = resolvePortrait(seq.getPortrait());
            this.modeColor = seq.getEnterMode() == EnterMode.INTRO ? MODE_INTRO : ACCENT;
            this.width = s(BASE_CARD_WIDTH);   // 兜底基准宽；reflow 后按内容重算并重排
            layout();
        }

        /**
         * 本卡内容所需宽度（供 {@code reflow()} 取全局最大值）：
         * 文本行（角色名 / 同行入场键）、按钮单行、动作名，三者取最宽。
         *
         * <p>名字用活跃卡粗体实测（最宽情况）；入场键按「未完成态会显示」估最坏；
         * 按钮按单行不换行估。{@code mg} 仅用于取 FontMetrics。
         */
        int desiredWidth(Graphics2D mg) {
            int textX = 12 + PORTRAIT_SIZE + 10;
            String name = seq.getCharacterName() != null ? seq.getCharacterName() : "";
            int nameW = stringWidth(mg, name, FONT_CHAR_NAME);
            int need = textX + nameW + 12;

            if (seq.getEnterKey() != null) {
                String enterText = "[" + seq.getEnterKey() + "] 入场";
                int enterW = stringWidth(mg, enterText, FONT_ACTION_NAME);
                need = Math.max(need, textX + nameW + 8 + enterW + 12);
            }

            List<CharacterAction> acts = seq.getActions();
            if (acts != null && !acts.isEmpty()) {
                int n = acts.size();
                // 按钮宽度随按键文字增长，长键（SPACE/右键/自定义）不会被压回方块
                int buttonsW = 0;
                for (CharacterAction a : acts) {
                    String k = a.getKey();
                    buttonsW += preferredBtnWidth(mg, k != null ? k : "?", ACTION_BTN_SIZE);
                }
                buttonsW += (n - 1) * ACTION_BTN_GAP + 16;
                need = Math.max(need, buttonsW);
                for (CharacterAction a : acts) {
                    String an = a.getName();
                    if (an != null && !an.isEmpty()) {
                        need = Math.max(need, stringWidth(mg, an, FONT_ACTION_NAME) + 16);
                    }
                }
            }
            return need;
        }

        /**
         * 按钮首选宽度：至少一个基准方块，按键文字越长越宽，封顶 {@code BASE_ACTION_BTN_MAX_W}。
         */
        private static int preferredBtnWidth(Graphics2D g, String key, int baseSize) {
            int textW = stringWidth(g, key, FONT_ACTION_KEY);
            int w = Math.max(baseSize, textW + s(10));
            return Math.min(w, s(BASE_ACTION_BTN_MAX_W));
        }

        /**
         * FlowPane(CENTER, wrap=本卡宽-16) 的等价换行 + 行居中布局
         */
        void layout() {
            List<CharacterAction> actions = seq.getActions();
            int n = actions != null ? actions.size() : 0;
            btnSize = calculateBtnSize(n, width);
            btnKeys = new String[n];
            btnX = new int[n];
            btnY = new int[n];
            btnW = new int[n];

            if (n == 0) {
                btnRowTop = CARD_HEIGHT - s(10);
                return;
            }
            for (int i = 0; i < n; i++) {
                String k = actions.get(i).getKey();
                btnKeys[i] = k != null ? k : "?";
            }

            // 按键文字越长，按钮越宽（长键不再压进 30px 方块）；封顶避免单键抢满整行
            int wrapW = width - 16;
            int btnMaxW = Math.max(btnSize, Math.min(s(BASE_ACTION_BTN_MAX_W), wrapW));
            Font keyFont = btnSize >= ACTION_BTN_SIZE ? FONT_ACTION_KEY : FONT_ACTION_KEY_SIDE;
            BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D pg = probe.createGraphics();
            try {
                for (int i = 0; i < n; i++) {
                    int want = Math.max(btnSize,
                            stringWidth(pg, btnKeys[i], keyFont) + s(10));
                    btnW[i] = Math.min(want, btnMaxW);
                }
            } finally {
                pg.dispose();
            }

            int rowGap = Math.max(2, ACTION_BTN_GAP / 2);

            // 贪心分行
            List<List<Integer>> rows = new ArrayList<>();
            List<Integer> cur = new ArrayList<>();
            int curW = 0;
            for (int i = 0; i < n; i++) {
                int addW = cur.isEmpty() ? btnW[i] : ACTION_BTN_GAP + btnW[i];
                if (!cur.isEmpty() && curW + addW > wrapW) {
                    rows.add(cur);
                    cur = new ArrayList<>();
                    curW = 0;
                    addW = btnW[i];
                }
                cur.add(i);
                curW += addW;
            }
            rows.add(cur);

            int y = 0;
            for (List<Integer> row : rows) {
                int rowW = 0;
                for (int idx : row) rowW += btnW[idx];
                rowW += (row.size() - 1) * ACTION_BTN_GAP;
                int startX = 8 + Math.max(0, (wrapW - rowW) / 2);
                int cursorX = startX;
                for (int pos = 0; pos < row.size(); pos++) {
                    int idx = row.get(pos);
                    btnX[idx] = cursorX;
                    btnY[idx] = y;
                    cursorX += btnW[idx] + ACTION_BTN_GAP;
                }
                y += btnSize + rowGap;
            }
            int rowsH = rows.size() * btnSize + (rows.size() - 1) * rowGap;
            btnRowTop = CARD_HEIGHT - rowsH - s(10);
            // btnY 统一为 card-local 绝对坐标：行内偏移 + 按钮行整体偏移
            for (int i = 0; i < n; i++) {
                btnY[i] += btnRowTop;
            }
        }
    }

    /**
     * 离屏缓冲绘制面板：内容全量画入 BufferedImage，最后按 config.opacity 一次性合成
     */
    private class OverlayPanel extends JPanel {
        private BufferedImage back;

        OverlayPanel() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                int w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                if (back == null || back.getWidth() != w || back.getHeight() != h) {
                    back = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                }

                Graphics2D bg = back.createGraphics();
                try {
                    bg.setComposite(AlphaComposite.Clear);
                    bg.fillRect(0, 0, w, h);
                    bg.setComposite(AlphaComposite.SrcOver);
                    bg.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                            RenderingHints.VALUE_ANTIALIAS_ON);
                    bg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                            RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    bg.setRenderingHint(RenderingHints.KEY_RENDERING,
                            RenderingHints.VALUE_RENDER_QUALITY);

                    if (layoutDirty) {
                        for (Card c : cards) c.layout();
                        layoutDirty = false;
                    }
                    renderPanelBase(bg);   // 底座实心无外阴影，须在设裁剪之前
                    // 卡片/状态行裁剪到底座圆角内：轮播滑动时两侧卡片的“尾巴”
                    // 干净地切在框边，不会悬在底座与窗口边缘之间的空地上
                    Shape prevClip = bg.getClip();
                    bg.clip(new RoundRectangle2D.Double(
                            PANEL_X + 1, PANEL_Y + 1, PANEL_W - 2, PANEL_H - 2,
                            PANEL_ARC, PANEL_ARC));
                    renderCards(bg);
                    renderStatusBar(bg);
                    bg.setClip(prevClip);
                    renderToast(bg);       // Toast 是浮层，保持不裁剪
                } finally {
                    bg.dispose();
                }

                // 整窗按 Src 原样贴图：逐像素透明窗口里的半透明像素会被 DWM
                // 逐帧重混、出现一帧亮度台阶（浏览器上表现为闪一下），
                // 所以不再乘 config.opacity —— 见 renderPanelBase 的说明
                g2.setComposite(AlphaComposite.Clear);
                g2.fillRect(0, 0, w, h);
                g2.setComposite(AlphaComposite.Src);
                g2.drawImage(back, 0, 0, null);
            } finally {
                g2.dispose();
            }
        }
    }
}
