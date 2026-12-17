package com.wuwa.vision.config;

import com.wuwa.vision.capture.ScreenCapture;
import com.wuwa.vision.engine.FormationCheckService;
import com.wuwa.vision.engine.RotationEngine;
import com.wuwa.vision.matchscan.MatchScanApplyService;
import com.wuwa.vision.matchscan.MatchScanService;
import com.wuwa.vision.overlay.CalibrationPanelWindow;
import com.wuwa.vision.overlay.EngineControlPanelWindow;
import com.wuwa.vision.overlay.OverlayWindow;
import com.wuwa.vision.overlay.RegionEditorWindow;
import com.wuwa.vision.overlay.TrayMenuWindow;
import com.wuwa.vision.overlay.TrayMenuWindow.Item;
import com.wuwa.vision.overlay.TrayMenuWindow.ItemIcon;
import com.wuwa.vision.overlay.TrayProbe;
import com.wuwa.vision.recognition.ImageMatcher;
import com.wuwa.vision.vo.MatchScanApplyVO;
import com.wuwa.vision.vo.MatchScanApplyVO.CaseInfo;
import com.wuwa.vision.vo.MatchScanApplyVO.Group;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * 桌面组件装配配置 — 悬浮窗、轴引擎、启动后初始化与系统托盘。
 *
 * <p>由 Spring 启动时扫描加载，与主类 {@code WuwaRotationHelperApplication} 同期生效。
 */
@Slf4j
@Configuration
public class DesktopConfig {

    /**
     * 托盘图标强引用：防止被 GC 后图标莫名消失。
     */
    private TrayIcon trayIcon;

    /**
     * 当前环境是否支持系统托盘（供 /api/system/status 自检）。
     */
    private static volatile boolean traySupported;

    /**
     * 托盘图标是否注册成功（供 /api/system/status 自检）。
     */
    private static volatile boolean trayRegistered;

    public static boolean isTraySupported() {
        return traySupported;
    }

    public static boolean isTrayRegistered() {
        return trayRegistered;
    }

    // ── 桌面组件 ──────────────────────────────────────

    /**
     * 游戏悬浮提示窗 Bean（Swing/Java2D, 逐像素透明 + alwaysOnTop + JNA 鼠标穿透）。
     * <p>构造器内部通过 invokeAndWait 切到 EDT 创建窗口，Spring 主线程可安全调用。
     *
     * @param props         自定义配置（位置、透明度等）
     * @param overlayConfig 依赖其先初始化（保证窗口创建前 JSON 覆盖值已落地），并用于拖拽位置落盘
     */
    @Bean
    public OverlayWindow overlayWindow(WuwaVisionProperties props, OverlayConfigService overlayConfig) {
        return new OverlayWindow(props.getOverlay(), overlayConfig);
    }

    /**
     * 轴执行引擎 Bean。
     * <p>核心组件，负责轴的加载、执行和状态管理。
     * 启动时自动尝试从 classpath 加载演示轴。
     *
     * @param overlay 悬浮窗，用于显示步骤信息
     * @param capture 屏幕截取组件
     */
    @Bean
    public RotationEngine rotationEngine(OverlayWindow overlay, ScreenCapture capture,
                                         ImageMatcher matcher, WuwaVisionProperties props,
                                         FormationCheckService formationCheckService,
                                         RegionConfigService regionSettings) {
        // 注意参数顺序 = RotationEngine final 字段声明顺序（@RequiredArgsConstructor）
        RotationEngine engine = new RotationEngine(overlay, capture, matcher, props, formationCheckService, regionSettings);

        // 启动时尝试加载演示轴
        try {
            engine.loadFromClasspath("rotations/demo-rotation.json");
            log.info("演示轴加载成功");
        } catch (Exception e) {
            log.warn("未找到演示轴文件: {}", e.getMessage());
        }

        return engine;
    }

    // ── 匹配标定面板 ──────────────────────────────────

    /**
     * 匹配标定悬浮面板（与提示悬浮窗解耦，托盘控制显隐）。
     *
     * <p>点击「开始标定」后在面板私有单线程里执行：
     * {@link MatchScanService#run}（截屏全尺度扫描）→
     * {@link MatchScanApplyService#apply(boolean) apply(true)}（回填并落盘）→
     * {@link #describeApply} 汇总结果（部分写入/有用例未匹配时如实提示，不吞警告）。
     * 默认不显示，由托盘「标定面板」勾选打开。
     *
     * @param scanService      扫描
     * @param applyService     回填（write=true）
     * @param positionSettings 位置比例（拖拽落盘 / 启动还原）
     */
    @Bean(destroyMethod = "destroy")
    public CalibrationPanelWindow calibrationPanelWindow(MatchScanService scanService,
                                                         MatchScanApplyService applyService,
                                                         CalibrationPanelConfigService positionSettings) {
        CalibrationPanelWindow panel = new CalibrationPanelWindow(positionSettings);
        panel.setTask(() -> {
            scanService.run();
            return describeApply(applyService.apply(true));
        });
        return panel;
    }

    /**
     * 把回填结果整理成面板状态文案：全部组写入且无落空用例 → 绿色成功（单行）；
     * 否则以 {@code △} 开头返回（面板按警告色展示）——
     * <b>首行是给状态行看的紧凑摘要</b>（组名/用例名 + 短原因，面板多行显示），
     * {@code \n} 之后是完整明细（悬停提示 + warn 日志）。
     *
     * <p>判定口径：
     * <ul>
     *   <li>{@code computed=false} 的组 = 整组未写入，原因取该组 warnings（含逐用例明细）；</li>
     *   <li>已写入组里 {@code passed=false} 的 expect=match 用例 = 没匹配上、被剔出范围计算；</li>
     *   <li>组数统计只数 {@code computed=true} 的组（VO 里 groups 恒为 3 项）。</li>
     * </ul>
     */
    private static String describeApply(MatchScanApplyVO vo) {
        List<Group> groups = vo.getGroups() == null ? new ArrayList<>() : vo.getGroups();
        int total = groups.size();
        int written = 0;
        List<String> head = new ArrayList<>();     // 状态行摘要（紧凑，一行放下）
        List<String> detail = new ArrayList<>();   // 完整明细（悬停 / 日志）
        for (Group g : groups) {
            if (g.isComputed()) {
                written++;
                // 组已写入，但组内没匹配上、被剔出范围计算的用例要如实提示
                if (g.getCases() != null) {
                    for (CaseInfo c : g.getCases()) {
                        if (!c.isPassed()) {
                            head.add("用例[" + c.getName() + "]未匹配");
                            detail.add("用例[" + c.getName() + "]未匹配"
                                    + (c.getNote() == null || c.getNote().isEmpty()
                                    ? ""
                                    : "（" + c.getNote() + "）"));
                        }
                    }
                }
            } else {
                String why = shortReason(g.getWarnings());
                head.add(g.getGroup() + "组未写入" + (why.isEmpty() ? "" : "(" + why + ")"));
                List<String> ws = g.getWarnings();
                // 每条 warning 独占一行，不挤成一长串
                detail.add(ws == null || ws.isEmpty()
                        ? "「" + g.getGroup() + "」组未写入"
                        : "「" + g.getGroup() + "」组未写入：\n" + String.join("\n", ws));
            }
        }
        if (head.isEmpty()) {
            return "✓ 已回填 multi-scale（" + written + "/" + total + " 组）";
        }
        String line1 = "△ 部分回填 " + written + "/" + total + " 组：" + String.join("、", head);
        // 摘要与明细之间空一行，层次清楚些
        String full = line1 + "\n\n" + String.join("\n", detail);
        log.warn("匹配标定部分回填:\n{}", full);
        return full;
    }

    /**
     * 从组级 warnings 里归类出短原因（首行摘要用；完整原文在明细/日志里）。
     * 匹配不到已知关键词时返回空串，不硬凑。
     */
    private static String shortReason(List<String> warnings) {
        if (warnings == null || warnings.isEmpty()) {
            return "";
        }
        String all = String.join(" ", warnings);
        if (all.contains("边界")) {
            return "峰值贴扫描边界";
        }
        if (all.contains("未达阈值") || all.contains("未过阈")) {
            return "峰值未过阈";
        }
        if (all.contains("缺少曲线")) {
            return "缺曲线数据";
        }
        if (all.contains("无可用")) {
            return "无可用用例";
        }
        if (all.contains("不支持")) {
            return "类型/策略不支持";
        }
        return "";
    }

    // ── 轴控制面板 ──────────────────────────────────────

    /**
     * 轴控制悬浮面板（与提示悬浮窗解耦，托盘控制显隐）。
     *
     * <p>极简遥控器：当前轴简略信息 + 开始/停止按钮，可见期间轮询引擎状态。
     * 默认不显示，由托盘「控制面板」勾选打开。
     *
     * @param engine           轴引擎（按钮直调 start/stop，状态轮询读同一实例）
     * @param positionSettings 位置比例（拖拽落盘 / 启动还原）
     */
    @Bean(destroyMethod = "destroy")
    public EngineControlPanelWindow engineControlPanelWindow(RotationEngine engine,
                                                             ControlPanelConfigService positionSettings) {
        return new EngineControlPanelWindow(engine, positionSettings);
    }

    /**
     * 截取区域可视化编辑器（托盘打开）：CHAR_SWITCH / SKILL_BAR 可拖动缩放，
     * 松手即覆盖保存 {@code config/capture-regions.json}。
     *
     * @param regionSettings 区域覆盖配置服务（编辑器直接复用其 put 落盘）
     */
    @Bean(destroyMethod = "destroy")
    public RegionEditorWindow regionEditorWindow(RegionConfigService regionSettings) {
        return new RegionEditorWindow(regionSettings);
    }

    // ── 启动后初始化 ────────────────────────────────────

    /**
     * 应用启动完成后执行的初始化逻辑。
     * <p>按顺序执行：悬浮窗显示 → 系统托盘注册 → JVM 关闭钩子注册。
     *
     * @param overlay         悬浮窗 Bean
     * @param engine          轴引擎 Bean
     * @param calibPanel      标定面板 Bean
     * @param controlPanel    轴控制面板 Bean
     * @param regionEditor    截取区域编辑器 Bean
     * @param overlaySettings 悬浮窗显隐/位置配置
     * @param calibSettings   标定面板显隐/位置配置
     * @param controlSettings 控制面板显隐/位置配置
     * @param appProperties   应用元信息配置（版本号来源 pom.xml）
     */
    @Bean
    public CommandLineRunner onStartup(OverlayWindow overlay, RotationEngine engine,
                                       CalibrationPanelWindow calibPanel,
                                       EngineControlPanelWindow controlPanel,
                                       RegionEditorWindow regionEditor,
                                       OverlayConfigService overlaySettings,
                                       CalibrationPanelConfigService calibSettings,
                                       ControlPanelConfigService controlSettings,
                                       AppProperties appProperties) {
        return args -> {
            // 0. 菜单只建一次：托盘右键与悬浮窗右键共用同一套菜单项
            //    勾选初值 = config 显隐（首次启动 config 无此键 → 默认 true 全部展示）
            TrayMenuWindow menu = buildTrayMenu(overlay, engine, calibPanel, controlPanel, regionEditor,
                    overlaySettings, calibSettings, controlSettings);
            overlay.setContextMenu(menu);

            // 0.5 运行环境：托盘注册成败常取决于进程上下文（完整性级别 / Job / 会话），
            //     IDE 启动与双击 exe 启动的差异就体现在这一行里，排查时先对比它。
            log.info("运行环境: {}", EnvDiagnostics.describe());
            if (EnvDiagnostics.isLowIntegrity()) {
                // 低完整性 = 被降权启动，托盘必然注册不上（日志里会看到 Windows 接受注册: false）
                log.warn("检测到进程以【低完整性】运行：这种身份无法向任务栏注册托盘图标。"
                        + "常见原因：jre\\bin\\javaw.exe 带「来自 Internet」标记或 Low 完整性标签，"
                        + "或启动它的父进程本身就是低权限。"
                        + "处理办法：重新解压一次，或双击同目录的「启动.bat」启动"
                        + "（它会先清掉下载标记）。");
            }

            // 1. 按 config 恢复各窗口显隐（方法内部自动切到 EDT）
            //    config.visible=true → show；false → 不调用（保持隐藏，且不覆写 config）
            if (overlaySettings.isVisible()) {
                overlay.show();
            }
            overlay.setStatus("● 就绪", "ready");
            if (controlSettings.isVisible()) {
                controlPanel.show();
            }
            if (calibSettings.isVisible()) {
                calibPanel.show();
            }

            // 2. 系统托盘（含标定面板显隐）
            boolean trayOk = setupSystemTray(overlay, engine, calibPanel, menu);
            if (!trayOk) {
                // 托盘不可用时给一个看得见的提示，避免用户以为程序卡死
                overlay.setStatus("● 托盘不可用（右键悬浮窗）", "error");
                // 悬浮窗默认穿透、收不到鼠标；托盘点不了就彻底没有操作入口了，
                // 这里切成可点击，让右键菜单成为兜底入口。
                overlay.setClickThrough(false);
            }

            // 3. JVM 关闭时清理
            Runtime.getRuntime().addShutdownHook(new Thread(engine::stop));

            // 4. 打印访问地址
            log.info("========================================");
            log.info("  Wuwa Rotation Helper v{} 已启动", appProperties.getVersion());
            log.info("  配置面板: http://localhost:18080");
            log.info("  接口测试面板: http://localhost:18080/doc.html");
            log.info("  纯视觉识图模式（无键盘监听）");
            if (!trayOk) {
                log.warn("  系统托盘不可用，退出程序请访问: http://127.0.0.1:18080/api/system/quit");
            }
            log.info("========================================");
        };
    }

    // ── 系统托盘 ──────────────────────────────────────────

    /**
     * 注册系统托盘图标，右键（或左键）在光标处弹出菜单。
     *
     * <p>菜单用 {@link TrayMenuWindow} 自绘窗口，不用 AWT 原生 {@code PopupMenu}
     * （file.encoding=UTF-8 时中文变方框）也不用 {@code JPopupMenu}
     * （点窗外不自动收起）。自绘窗口可获焦点：点游戏 / 桌面 / 其他窗口即失焦收起。
     */
    private boolean setupSystemTray(OverlayWindow overlay, RotationEngine engine,
                                    CalibrationPanelWindow calibPanel, TrayMenuWindow menu) {
        // 注意：SystemTray.isSupported() 为 false 时旧代码直接静默 return，
        // 日志里完全看不出托盘没起来，排查非常困难 —— 这里必须留痕。
        traySupported = SystemTray.isSupported();
        log.info("系统托盘支持: {}", traySupported);
        if (!traySupported) {
            log.warn("当前环境不支持系统托盘，托盘菜单不可用（右键悬浮窗可代替）");
            return false;
        }

        try {
            TrayIcon icon = new TrayIcon(createTrayImage(), "Wuwa Rotation Helper");
            icon.setImageAutoSize(true);
            icon.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!e.isPopupTrigger() && e.getButton() != MouseEvent.BUTTON1) {
                        return;
                    }
                    // TrayIcon 鼠标事件坐标是图标内相对坐标，菜单按屏幕坐标弹出
                    menu.showAt(MouseInfo.getPointerInfo().getLocation());
                }
            });

            SystemTray.getSystemTray().add(icon);
            // 持有强引用，避免图标被回收后从托盘消失
            this.trayIcon = icon;

            int count = SystemTray.getSystemTray().getTrayIcons().length;
            // Java 侧的图标列表只说明 add() 没抛异常，不代表 Windows 真收下了 —— 自己问一次
            boolean shellOk = TrayProbe.shellAcceptsIcon("Wuwa Rotation Helper");
            trayRegistered = count > 0 && shellOk;
            log.info("系统托盘图标已注册（Java 侧图标数: {}，Windows 接受注册: {}）", count, shellOk);
            if (!trayRegistered) {
                log.warn("托盘图标注册未被系统接受：任务栏不会出现图标，右键悬浮窗可操作");
            }
            // 说明：JDK 不检查 Shell_NotifyIcon 的返回值，
            // 受限令牌/沙箱会话里注册会被系统拒绝而 Java 侧不报错，
            // 表现为「日志说成功但托盘里看不到」——见 /api/system/status。
            return trayRegistered;

        } catch (Exception e) {
            log.error("系统托盘初始化失败（程序仍可使用，退出请访问 http://127.0.0.1:18080/api/system/quit）", e);
            return false;
        }
    }

    /**
     * 排查用：重新注册一次托盘图标，并回报 Windows 到底收不收。
     *
     * <p>有些环境是"启动那一刻"注册失败（例如资源管理器还没就绪），
     * 手动重试一次就能恢复；再不行就说明是令牌/会话层面的限制。
     * 这里加一个临时图标再移除，不会影响已经注册的正式图标。
     *
     * @return 诊断结果（probe = Windows 是否接受注册）
     */
    public synchronized Map<String, Object> retryTrayRegistration() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            if (!SystemTray.isSupported()) {
                r.put("supported", false);
                return r;
            }
            SystemTray tray = SystemTray.getSystemTray();
            TrayIcon probe = new TrayIcon(createTrayImage(), "Wuwa Rotation Helper (probe)");
            probe.setImageAutoSize(true);
            try {
                tray.add(probe);
                r.put("addThrew", false);
            } catch (Throwable t) {
                r.put("addThrew", true);
                r.put("addError", t.toString());
            }
            r.put("count", tray.getTrayIcons().length);
            r.put("shellAccepts", TrayProbe.shellAcceptsIcon("Wuwa Rotation Helper retry"));
            tray.remove(probe);
            r.put("env", EnvDiagnostics.describe());
        } catch (Throwable t) {
            r.put("error", t.toString());
        }
        return r;
    }

    /**
     * 组装托盘菜单项（列表顺序即展示顺序）。勾选初值来自 config 显隐。
     *
     * <p>「轴展示面板」= 主悬浮窗（执行轴时逐张展示技能的提示窗）。
     * 它的显隐做成一勾选项而非「显示 / 隐藏」两条命令：两条命令的语义其实就是
     * 一个开关，分开写还会出现「已经显示着，却还能点显示」的无效状态；勾选项
     * 与标定面板 / 轴控制面板三项并列，勾上即显示、取消即隐藏。
     */
    private TrayMenuWindow buildTrayMenu(OverlayWindow overlay, RotationEngine engine,
                                         CalibrationPanelWindow calibPanel,
                                         EngineControlPanelWindow controlPanel,
                                         RegionEditorWindow regionEditor,
                                         OverlayConfigService overlaySettings,
                                         CalibrationPanelConfigService calibSettings,
                                         ControlPanelConfigService controlSettings) {
        // 引擎控制不在托盘重复放：开始/停止走「轴控制面板」
        return new TrayMenuWindow(Arrays.asList(
                // 截取区域编辑器：CHAR_SWITCH / SKILL_BAR 可视化拖动，松手写回 capture-regions.json
                Item.command(ItemIcon.REGION, "截取区域编辑器", regionEditor::toggle),
                // 匹配标定面板：与提示悬浮窗解耦，显隐按 config 还原
                Item.toggle(ItemIcon.TARGET, "标定面板", calibSettings.isVisible(),
                        checked -> {
                            if (checked) {
                                calibPanel.show();
                            } else {
                                calibPanel.hide();
                            }
                        }),
                // 允许拖动轴展示面板：默认关（= 鼠标穿透，不挡游戏操作）；勾选后可拖拽挪位置
                Item.toggle(ItemIcon.DRAG, "允许拖动轴展示面板", false,
                        checked -> overlay.setClickThrough(!checked)),
                Item.toggle(ItemIcon.EYE, "轴展示面板", overlaySettings.isVisible(),
                        checked -> {
                            if (checked) {
                                overlay.show();
                            } else {
                                overlay.hide();
                            }
                        }),
                // 轴控制面板：极简开始/停止遥控器，显隐按 config 还原
                Item.toggle(ItemIcon.CONSOLE, "轴控制面板", controlSettings.isVisible(),
                        checked -> {
                            if (checked) {
                                controlPanel.show();
                            } else {
                                controlPanel.hide();
                            }
                        }),
                Item.separator(),
                Item.command(ItemIcon.SLIDERS, "打开网页控制台", this::openConfigPanel),
                Item.separator(),
                Item.danger(ItemIcon.POWER, "退出", () -> {
                    engine.stop();
                    overlay.destroy();
                    calibPanel.destroy();
                    controlPanel.destroy();
                    regionEditor.destroy();
                    System.exit(0);
                })));
    }

    /**
     * 在系统浏览器打开网页控制台。
     */
    private void openConfigPanel() {
        try {
            Desktop.getDesktop().browse(
                    java.net.URI.create("http://localhost:18080"));
        } catch (Exception e) {
            log.error("无法打开浏览器", e);
        }
    }

    /**
     * 托盘图标资源：由品牌母图预渲染，经前端构建复制进 static 后随 jar 打包。
     */
    private static final String TRAY_ICON_RESOURCE = "/static/icon-tray.png";

    /**
     * 托盘图标：优先用品牌图（深色圆角底板 + 徽记），资源缺失时回退为代码绘制。
     *
     * <p>Windows 托盘实际只显示 16px（150% 缩放为 24px），这里给 32px 预渲染图，
     * 由 {@code TrayIcon.setImageAutoSize(true)} 缩到系统尺寸，比直接缩母图干净。
     */
    private BufferedImage createTrayImage() {
        try (InputStream in = DesktopConfig.class.getResourceAsStream(TRAY_ICON_RESOURCE)) {
            if (in != null) {
                BufferedImage img = ImageIO.read(in);
                if (img != null) {
                    return img;
                }
            }
            log.warn("托盘图标资源不可用（{}），回退为内置绘制图标", TRAY_ICON_RESOURCE);
        } catch (Exception e) {
            log.warn("读取托盘图标资源失败（{}），回退为内置绘制图标", TRAY_ICON_RESOURCE, e);
        }
        return drawFallbackTrayImage();
    }

    /**
     * 兜底托盘图标：潮汐节拍（三段式脉冲）。资源缺失时保证托盘仍有图标。
     */
    private BufferedImage drawFallbackTrayImage() {
        final int size = 16;
        final int scale = 4;

        BufferedImage highRes = new BufferedImage(
                size * scale, size * scale,
                BufferedImage.TYPE_INT_ARGB);

        Graphics2D g = highRes.createGraphics();
        g.scale(scale, scale);

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);

        // 青绿色背景（方形圆角，原来是正圆）
        g.setColor(new Color(0, 190, 175));
        g.fillRoundRect(1, 1, 14, 14, 4, 4);

        // 三条竖向脉冲线
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(
                1.5f,
                BasicStroke.CAP_ROUND,
                BasicStroke.JOIN_ROUND));

        // 左侧短脉冲
        g.drawLine(5, 6, 5, 10);

        // 中间主脉冲
        g.drawLine(8, 4, 8, 12);

        // 右侧次脉冲
        g.drawLine(11, 5, 11, 11);

        g.dispose();

        // 高分辨率缩放至 16×16
        BufferedImage result = new BufferedImage(
                size, size, BufferedImage.TYPE_INT_ARGB);

        Graphics2D g2 = result.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.drawImage(highRes, 0, 0, size, size, null);
        g2.dispose();

        return result;
    }
}
