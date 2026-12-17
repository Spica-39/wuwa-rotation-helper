package com.wuwa.vision;

import com.wuwa.vision.config.AppProperties;
import com.wuwa.vision.config.WuwaVisionProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.TimeUnit;

/**
 * 鸣潮视觉辅助 — Spring Boot 主入口。
 *
 * <p>启动顺序：
 * <ol>
 *   <li>Spring Boot 启动，加载 REST API + Vue SPA 静态资源</li>
 *   <li>初始化 Swing 悬浮窗（透明置顶，默认鼠标穿透）</li>
 *   <li>初始化轴引擎</li>
 *   <li>系统托盘就绪 → 自动打开浏览器 localhost:18080</li>
 * </ol>
 *
 * <p>桌面组件 Bean 装配见 {@link com.wuwa.vision.config.DesktopConfig}。
 */
@SpringBootApplication
@EnableConfigurationProperties({WuwaVisionProperties.class, AppProperties.class})
public class WuwaRotationHelperApplication {

    private static final Logger log = LoggerFactory.getLogger(WuwaRotationHelperApplication.class);

    /**
     * 临时目录残留的「保质期」：只有超过这个年龄的条目才清。
     *
     * <p>留在 {@code runtime\tmp} 里的东西都是「上一次运行」的产物，正在运行的那份
     * 目录 mtime 一定是新的，所以按年龄删不会误删活着的实例（双开、卡在退出中的
     * 旧进程）。
     */
    private static final long STALE_TMP_MILLIS = TimeUnit.DAYS.toMillis(7);

    public static void main(String[] args) {
        // 必须在任何框架类初始化之前重定向临时目录
        Path tmpDir = redirectTempDirToAppDir();
        // 顺手清掉之前运行留下的垃圾（Tomcat 工作区、JNA 解压目录、字体落盘副本）
        cleanupStaleTempEntries(tmpDir);
        // headless=false: AWT 窗口必需
        System.setProperty("java.awt.headless", "false");
        // DPI 感知
        System.setProperty("sun.java2d.dpiaware", "true");
        // Swing 组件（JLabel/JButton 等）文字统一灰度抗锯齿。
        // Windows 默认 LCD 亚像素渲染按 R/G/B 子像素独立画笔画，纯红字
        // 只有 R 通道发光 → 笔画只剩 1/3 宽、断断续续（托盘"退出"、面板
        // 红色状态行的"失真"即此）。灰度模式所有颜色同一覆盖率，无此问题。
        // 必须在 AWT/Toolkit 初始化（首个组件创建）之前设置才生效。
        System.setProperty("awt.useSystemAAFontSettings", "on");
        // JavaCV 原生库 stdout/stderr → SLF4J
        System.setProperty("org.bytedeco.javacpp.logger", "slf4j");
        // OpenCV 自身日志级别（libpng / iCCP 等警告静默）
        System.setProperty("OPENCV_LOG_LEVEL", "ERROR");
        SpringApplication.run(WuwaRotationHelperApplication.class, args);
    }

    /**
     * 把 {@code java.io.tmpdir} 指到程序目录下的 {@code runtime\tmp}。
     *
     * <p>为什么不能直接用系统 %TEMP%：Tomcat 启动时要在临时目录里建
     * {@code tomcat.<port>.<random>}，JavaCV 也会把 OpenCV 的 dll 解压到
     * 临时目录。分发出去的 exe 在下面这些环境里会失败：
     * <ul>
     *   <li>系统临时目录被安全软件 / 组策略 / 受控文件夹访问限制写入；</li>
     *   <li>从网上下载的包在受限令牌下运行，%TEMP% 不可写。</li>
     * </ul>
     * 失败表现是 Spring 直接抛 {@code Unable to create tempDir} 然后退出，
     * 而 GUI 程序没有控制台，用户只会看到"双击没反应"。
     *
     * <p>放在自己目录下只要求程序目录可写 —— 这本来就是运行条件
     * （config\、logs\ 都写在这里）。
     *
     * <p>注意：Tomcat 的工作目录不在这里靠随机名新建，{@code application.yml}
     * 里 {@code server.tomcat.basedir=runtime/tomcat} 指定了固定位置
     * （见 {@link #cleanupStaleTempEntries(Path)} 的说明）。
     *
     * @return 生效的临时目录；建不出来时返回 {@code null}（已回退系统临时目录）
     */
    private static Path redirectTempDirToAppDir() {
        try {
            Path tmp = Paths.get("").toAbsolutePath()
                    .resolve("runtime").resolve("tmp");
            Files.createDirectories(tmp);
            System.setProperty("java.io.tmpdir", tmp.toString());
            return tmp;
        } catch (Exception e) {
            // 建不出来就保持系统默认，至少不至于因为这里让程序起不来
            System.err.println("[WuwaRotationHelper] 无法创建本地临时目录，回退到系统临时目录: " + e);
            return null;
        }
    }

    /**
     * 清掉之前运行留在 {@code runtime\tmp} 里的残留。
     *
     * <p>为什么要清：这里所有东西都是「每次启动新建、进程退出时删」，而这两种
     * 清理都不可靠 ——
     * <ul>
     *   <li>Tomcat 的工作区靠 {@code File.deleteOnExit()} 删，而它删不掉非空目录
     *       （{@code work\Tomcat\localhost\ROOT} 会让它非空），于是<strong>每次启动
     *       都永久留下一个目录</strong>；</li>
     *   <li>classpath 里的思源黑体每个都是 10MB（见 {@link
     *       com.wuwa.vision.overlay.OverlayFonts}），JDK 用 {@code Font.createFont}
     *       加载时会先落一份 {@code +~JF*.tmp} 到临时目录，只有正常退出才删，
     *       进程被强杀（IDE 停止按钮、任务管理器结束）就漏一份 10MB。</li>
     * </ul>
     * 开发期一天重启十几次，几个月下来就是几千个空目录 + 几百 MB 字体副本，
     * 打包给用户后同样会攒（只是慢得多，用户不会天天重启）。
     *
     * <p>只删 {@link #STALE_TMP_MILLIS} 之前的条目；删不掉（被占用、只读）只记
     * 一行 debug 日志，绝不因为清理失败影响启动。
     *
     * @param tmp {@link #redirectTempDirToAppDir()} 返回的目录，可为 {@code null}
     */
    private static void cleanupStaleTempEntries(Path tmp) {
        if (tmp == null || !Files.isDirectory(tmp)) {
            return;
        }
        long cutoff = System.currentTimeMillis() - STALE_TMP_MILLIS;
        int removed = 0;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(tmp)) {
            for (Path child : children) {
                if (!isDisposableTempEntry(child.getFileName().toString())) {
                    continue;
                }
                try {
                    if (Files.getLastModifiedTime(child).toMillis() > cutoff) {
                        continue;   // 还新鲜：可能属于另一个活着的实例
                    }
                    deleteRecursively(child);
                    removed++;
                } catch (IOException e) {
                    log.debug("清理临时残留失败（忽略）: {} - {}", child, e.toString());
                }
            }
        } catch (IOException e) {
            log.warn("扫描临时目录失败，跳过清理: {}", e.toString());
            return;
        }
        if (removed > 0) {
            log.info("已清理上次运行残留的临时条目 {} 个: {}", removed, tmp);
        }
    }

    /**
     * 判断 {@code runtime\tmp} 下的某个名字是不是「可以随手删」的运行残留。
     *
     * <p>刻意不匹配固定的 {@code tomcat}（{@code server.tomcat.basedir} 的工作目录，
     * 正在用）和 {@code tomcat-\*}、{@code docbase} 之外的东西。
     */
    private static boolean isDisposableTempEntry(String name) {
        return name.startsWith("tomcat.")              // Tomcat 随机工作区 tomcat.<port>.<random>
                || name.startsWith("tomcat-docbase.")  // Spring Boot 给 context 建的临时 docBase
                || name.startsWith("jna--")            // JNA 解压 dll 的目录
                || (name.startsWith("+~JF") && name.endsWith(".tmp")); // 字体落盘副本
    }

    /**
     * 递归删除（Java 8 没有 Files.deleteRecursively，walkFileTree 先删文件后删目录）。
     */
    private static void deleteRecursively(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
