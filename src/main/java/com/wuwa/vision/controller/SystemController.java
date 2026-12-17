package com.wuwa.vision.controller;

import com.wuwa.vision.config.AppProperties;
import com.wuwa.vision.config.DesktopConfig;
import com.wuwa.vision.config.EnvDiagnostics;
import com.wuwa.vision.overlay.OverlayWindow;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.awt.SystemTray;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 程序自身状态与退出。
 *
 * <p>存在的意义：托盘菜单是唯一的退出入口，一旦托盘在当前环境注册失败
 * （受限令牌 / 沙箱会话 / 安全软件拦截，JDK 不会报错，只是图标不显示），
 * 用户就只剩任务管理器一条路。这里提供一个浏览器可访问的兜底出口，
 * 顺带把托盘状态暴露出来便于排查。
 *
 * <p>服务只绑定 127.0.0.1，不对外网开放。
 */
@Api(tags = "程序状态 API")
@RestController
@RequestMapping("/api/system")
@Slf4j
public class SystemController {

    private final OverlayWindow overlay;
    private final DesktopConfig desktopConfig;
    private final AppProperties appProperties;

    public SystemController(OverlayWindow overlay, DesktopConfig desktopConfig, AppProperties appProperties) {
        this.overlay = overlay;
        this.desktopConfig = desktopConfig;
        this.appProperties = appProperties;
    }

    @ApiOperation("程序状态自检（版本、端口、托盘是否注册成功）")
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("app", "Wuwa Rotation Helper");
        body.put("version", appProperties.getVersion());
        body.put("pid", ProcessHandleCompat.pid());
        body.put("workingDir", System.getProperty("user.dir"));
        body.put("javaVersion", System.getProperty("java.version"));
        body.put("tempDir", System.getProperty("java.io.tmpdir"));
        body.put("traySupported", DesktopConfig.isTraySupported());
        body.put("trayRegistered", DesktopConfig.isTrayRegistered());
        body.put("trayIconCount", SystemTray.isSupported()
                ? SystemTray.getSystemTray().getTrayIcons().length : 0);
        body.put("quitUrl", "http://127.0.0.1:18080/api/system/quit");
        // 托盘注册失败多半是进程上下文不对（低完整性 / 在 Job 里 / 跨会话），
        // IDEA 启动与双击 exe 启动的差别就看这三项。
        body.put("integrityLevel", EnvDiagnostics.integrityLevel());
        body.put("inJobObject", EnvDiagnostics.inJobObject());
        body.put("sessionId", EnvDiagnostics.sessionId());
        body.put("lowIntegrity", EnvDiagnostics.isLowIntegrity());
        // 鼠标穿透时悬浮窗收不到任何鼠标事件，右键菜单也就打不开 —— 排查时很有用
        body.put("overlayClickThrough", overlay != null && overlay.isClickThrough());
        if (!DesktopConfig.isTrayRegistered()) {
            boolean low = EnvDiagnostics.isLowIntegrity();
            body.put("trayHint", (low
                    ? "进程以【低完整性(Low)】运行，这种身份无法向任务栏注册图标（系统返回拒绝）。"
                    + "常见原因：jre\\bin\\javaw.exe 带「来自 Internet」标记或 Low 完整性标签。"
                    + "处理：重新解压一次，或双击同目录的「启动.bat」启动"
                    + "（它会先清掉下载标记）。"
                    : "托盘未注册成功：Windows 拒绝了 Shell_NotifyIcon 注册"
                    + "（受限令牌/沙箱会话，或通知区域被组策略关闭）。")
                    + " 程序已自动把悬浮窗切成可点击模式，右键悬浮窗可打开同一套菜单；"
                    + "也可以用 /api/system/quit 退出。");
        }
        return ResponseEntity.ok(body);
    }

    @ApiOperation("重新注册一次托盘图标并回报 Windows 是否接受（排查「托盘没图标」用）")
    @PostMapping("/tray-retry")
    public ResponseEntity<Map<String, Object>> trayRetry() {
        Map<String, Object> body = desktopConfig.retryTrayRegistration();
        log.info("托盘重试: {}", body);
        return ResponseEntity.ok(body);
    }

    @ApiOperation("退出程序（托盘不可用时的兜底出口）")
    @PostMapping("/quit")
    public ResponseEntity<Map<String, Object>> quit() {
        log.info("收到 HTTP 退出请求，程序即将退出");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("message", "Wuwa Rotation Helper 正在退出，可以关闭此页面");
        // 先返回响应，再异步退出，避免连接被强行掐断
        new Thread(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            System.exit(0);
        }, "http-quit").start();
        return ResponseEntity.ok(body);
    }

    /**
     * Java 8 没有 ProcessHandle.current().pid()，用 RuntimeMXBean 拿 pid。
     */
    private static final class ProcessHandleCompat {
        static String pid() {
            String name = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
            int at = name.indexOf('@');
            return at > 0 ? name.substring(0, at) : name;
        }
    }
}
