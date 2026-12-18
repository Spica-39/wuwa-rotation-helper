package com.wuwa.vision.controller;

import com.wuwa.vision.capture.CaptureRegion;
import com.wuwa.vision.capture.ScreenCapture;
import com.wuwa.vision.config.RegionConfigService;
import com.wuwa.vision.config.WuwaVisionProperties;
import com.wuwa.vision.engine.FormationCheckService;
import com.wuwa.vision.engine.enums.ActionType;
import com.wuwa.vision.engine.model.CharacterFormation;
import com.wuwa.vision.engine.model.FormationCheckResult;
import com.wuwa.vision.recognition.ImageMatcher;
import com.wuwa.vision.recognition.model.MatchResult;
import com.wuwa.vision.vo.DebugFilesVO;
import com.wuwa.vision.vo.DebugMatchVO;
import com.wuwa.vision.vo.DebugPortraitMatchVO;
import com.wuwa.vision.vo.DebugRegionsVO;
import com.wuwa.vision.vo.DebugScreenshotVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 调试 API：手动触发截屏 + 匹配，结果可视化。
 *
 * <pre>
 *   GET /api/debug/match?template=characters/Jinhsi/Jinhsi-E_white.png&region=skill_bar
 *   GET /api/debug/match?template=characters/Jinhsi/Jinhsi-E.png&region=skill_bar   （原图会自动换成 _white.png）
 *   GET /api/debug/match?template=characters/Jinhsi/Jinhsi_Head_BGR.png&region=char_status
 *   GET /api/debug/screenshot?region=char_switch
 *   GET /api/debug/regions
 * </pre>
 */
@Slf4j
@Api(tags = "调试 API")
@RestController
@RequestMapping("/api/debug")
public class DebugController {

    /**
     * 调试截图和匹配结果的输出目录
     */
    private static final String DEBUG_DIR = "debug-output";

    private final ScreenCapture capture;

    private final ImageMatcher matcher;

    private final FormationCheckService formationCheckService;

    private final RegionConfigService regionSettings;

    private final WuwaVisionProperties props;

    public DebugController(ScreenCapture capture, ImageMatcher matcher, FormationCheckService formationCheckService,
                           RegionConfigService regionSettings, WuwaVisionProperties props) {
        this.capture = capture;
        this.matcher = matcher;
        this.formationCheckService = formationCheckService;
        this.regionSettings = regionSettings;
        this.props = props;
        // 调试模式：保存匹配图片到本地，打印每档缩放的置信度
        this.matcher.setDebugSave(true);
        this.matcher.setVerbose(true);
        new File(DEBUG_DIR).mkdirs();
    }

    /**
     * 截屏 + 模板匹配。
     * <p>region 参数可选值：full, skill_bar, char_status, char_switch, center, left_half, right_half
     */
    @ApiOperation("截屏 + 模板匹配")
    @GetMapping("/match")
    public ResponseEntity<DebugMatchVO> debugMatch(
            @ApiParam("模板路径，可传原图（自动换成对应处理图 _white/_BGR）或已处理好的 _white/_BGR.png")
            @RequestParam String template,
            @ApiParam(value = "截图区域", allowableValues = "full,skill_bar,char_status,char_switch,center,left_half,right_half", defaultValue = "skill_bar") @RequestParam(defaultValue = "skill_bar") String region,
            @ApiParam(value = "匹配策略", allowableValues = "COMBINED,COLOR,COLOR_MASK,WHITE_MASK,EDGE,ENHANCED",
                    defaultValue = "COMBINED") @RequestParam(defaultValue = "COMBINED") String strategy,
            @ApiParam(value = "动作类型（决定多尺度范围组），如 SKILL / ECHO", required = false)
            @RequestParam(required = false) String actionType,
            @ApiParam(value = "mask 蒙版路径，缺省按约定自动查找同名 _mask.png", required = false)
            @RequestParam(required = false) String mask) {

        CaptureRegion cr = CaptureRegion.from(region);
        Dimension screen = capture.getScreenSize();
        Rectangle bounds = regionSettings.resolve(cr, screen);

        DebugMatchVO vo = new DebugMatchVO()
                .setScreen(screen.width + "x" + screen.height)
                .setRegion(cr.name() + " → " + bounds.width + "x" + bounds.height);

        // 截屏
        BufferedImage screenshot = capture.capture(bounds);
        vo.setCaptured(screenshot.getWidth() + "x" + screenshot.getHeight());

        // 存图
        String ts = now();
        try {
            File ssFile = new File(DEBUG_DIR, "debug-" + ts + "-" + cr.name().toLowerCase() + ".png");
            ImageIO.write(screenshot, "png", ssFile);
            vo.setScreenshotFile(ssFile.getAbsolutePath());
        } catch (Exception e) {
            vo.setScreenshotError(e.getMessage());
        }

        // 匹配：与轴执行走同一个 7 参核心入口；template 必须是中间处理图（_white/_BGR）
        String templatePath = resolveTemplatePath(template, strategy);
        if (templatePath == null) {
            vo.setMatchError("找不到处理图：请确认 " + template + " 对应的 _white.png / _BGR.png 已生成");
            return ResponseEntity.badRequest().body(vo);
        }
        String maskPath = resolveMaskPath(templatePath, mask);
        String maskError = maskError(strategy, maskPath, templatePath);
        if (maskError != null) {
            vo.setMatchError(maskError);
            return ResponseEntity.badRequest().body(vo);
        }
        WuwaVisionProperties.MultiScaleConfig ms = props.getMatch().getMultiScale();
        WuwaVisionProperties.MultiScaleConfig.ScaleProfile profile =
                "COLOR_MASK".equalsIgnoreCase(strategy) ? ms.getColorMask()
                        : (ActionType.ECHO == ActionType.fromString(actionType) ? ms.getEcho() : ms.getWhiteMask());
        MatchResult result = matcher.match(screenshot, templatePath, maskPath, true, profile, strategy, null);
        if (result != null) {
            vo.setMatch(new DebugMatchVO.MatchInfoVO()
                    .setConfidence(String.format("%.4f", result.getConfidence()))
                    .setScale(String.format("%.2f", result.getScale()))
                    .setPosition(result.getX() + ", " + result.getY())
                    .setPassed(result.getConfidence() >= matcher.thresholdFor(strategy) ? "YES ✓" : "NO ✗"));
        } else {
            vo.setMatchError("FAILED — 模板未找到或匹配失败");
        }

        log.info("调试匹配: template={} region={} strategy={} mask={} confidence={}",
                templatePath, cr, strategy, maskPath,
                result != null ? String.format("%.3f", result.getConfidence()) : "N/A");
        return ResponseEntity.ok(vo);
    }

    /**
     * 指定模板和场景图片路径 + 策略，直接测试模板匹配。
     * <p>不依赖游戏截屏，用于离线验证模板和策略是否正确。
     */
    @ApiOperation("指定模板和场景图片路径，测试模板匹配")
    @GetMapping("/test-match")
    public ResponseEntity<DebugMatchVO> testMatch(
            @ApiParam("模板路径，可传原图（自动换成对应处理图 _white/_BGR）或已处理好的 _white/_BGR.png")
            @RequestParam String template,
            @ApiParam("场景图片文件路径，如 debug-output/scene.png") @RequestParam String scene,
            @ApiParam(value = "匹配策略", allowableValues = "COMBINED,COLOR,COLOR_MASK,WHITE_MASK,EDGE,ENHANCED",
                    defaultValue = "COMBINED") @RequestParam(defaultValue = "COMBINED") String strategy,
            @ApiParam(value = "颜色过滤（仅 ENHANCED 策略生效），如 FIRE,THUNDER", required = false)
            @RequestParam(required = false) String colorFilter,
            @ApiParam(value = "动作类型（决定多尺度范围组），如 SKILL / ECHO", required = false)
            @RequestParam(required = false) String actionType,
            @ApiParam(value = "mask 蒙版路径，缺省按约定自动查找同名 _mask.png", required = false)
            @RequestParam(required = false) String mask) {

        DebugMatchVO vo = new DebugMatchVO();

        try {
            // 模板必须是中间处理图（_white/_BGR）；传原图时按策略自动换
            String templatePath = resolveTemplatePath(template, strategy);
            if (templatePath == null) {
                vo.setMatchError("找不到处理图：请确认 " + template + " 对应的 _white.png / _BGR.png 已生成");
                return ResponseEntity.badRequest().body(vo);
            }
            // 读取图片（优先 classpath，再查文件系统）
            BufferedImage sceneBuf = readImage(scene);
            BufferedImage templateBuf = readImage(templatePath);
            if (sceneBuf == null || templateBuf == null) {
                vo.setMatchError("图片读取失败，请检查路径是否正确: scene=" + scene + " template=" + templatePath);
                return ResponseEntity.badRequest().body(vo);
            }

            vo.setScreen(sceneBuf.getWidth() + "x" + sceneBuf.getHeight())
                    .setRegion("指定图片")
                    .setCaptured(sceneBuf.getWidth() + "x" + sceneBuf.getHeight());

            // 执行匹配：与轴执行走同一个 7 参核心入口
            String maskPath = resolveMaskPath(templatePath, mask);
            String maskError = maskError(strategy, maskPath, templatePath);
            if (maskError != null) {
                vo.setMatchError(maskError);
                return ResponseEntity.badRequest().body(vo);
            }
            WuwaVisionProperties.MultiScaleConfig ms = props.getMatch().getMultiScale();
            WuwaVisionProperties.MultiScaleConfig.ScaleProfile profile =
                    "COLOR_MASK".equalsIgnoreCase(strategy) ? ms.getColorMask()
                            : (ActionType.ECHO == ActionType.fromString(actionType) ? ms.getEcho() : ms.getWhiteMask());
            MatchResult result = matcher.match(sceneBuf, templatePath, maskPath, true, profile, strategy, colorFilter);

            if (result != null) {
                vo.setMatch(new DebugMatchVO.MatchInfoVO()
                        .setConfidence(String.format("%.4f", result.getConfidence()))
                        .setScale(String.format("%.2f", result.getScale()))
                        .setPosition(result.getX() + ", " + result.getY())
                        .setPassed(result.getConfidence() >= matcher.thresholdFor(strategy) ? "YES ✓" : "NO ✗"));
            } else {
                vo.setMatchError("FAILED — 模板未找到或匹配失败");
            }

            log.info("测试匹配: template={} scene={} strategy={} mask={} colorFilter={} confidence={}",
                    templatePath, scene, strategy, maskPath, colorFilter,
                    result != null ? String.format("%.3f", result.getConfidence()) : "N/A");

        } catch (Exception e) {
            log.error("测试匹配异常", e);
            vo.setMatchError("异常: " + e.getMessage());
            return ResponseEntity.internalServerError().body(vo);
        }

        return ResponseEntity.ok(vo);
    }

    /**
     * 截取对应区域屏幕
     */
    @ApiOperation("截取对应区域屏幕")
    @GetMapping("/screenshot")
    public ResponseEntity<?> debugScreenshot(
            @ApiParam(value = "截图区域", allowableValues = "full,skill_bar,char_status,char_switch,center,left_half,right_half", defaultValue = "full") @RequestParam(defaultValue = "full") String region) {

        CaptureRegion cr = CaptureRegion.from(region);
        Dimension screen = capture.getScreenSize();
        Rectangle bounds = regionSettings.resolve(cr, screen);
        BufferedImage screenshot = capture.capture(bounds);

        String ts = now();
        String filename = "debug-" + ts + "-" + cr.name().toLowerCase() + ".png";
        File file = new File(DEBUG_DIR, filename);
        try {
            ImageIO.write(screenshot, "png", file);
        } catch (Exception e) {
            return ResponseEntity.internalServerError()
                    .body(new DebugScreenshotVO().setError(e.getMessage()));
        }

        DebugScreenshotVO vo = new DebugScreenshotVO()
                .setScreen(screen.width + "x" + screen.height)
                .setRegion(cr.name())
                .setBounds(bounds.width + "x" + bounds.height)
                .setFile(file.getAbsolutePath())
                .setFileSize(file.length() / 1024 + " KB");
        log.info("调试截图: {} → {}", cr, file.getAbsolutePath());
        return ResponseEntity.ok(vo);
    }

    /**
     * 列出所有可用截取区域及其在当前屏幕上的像素尺寸。
     */
    @ApiOperation("列出所有可用截取区域及其像素尺寸")
    @GetMapping("/regions")
    public ResponseEntity<DebugRegionsVO> listRegions() {
        Dimension screen = capture.getScreenSize();
        List<DebugRegionsVO.RegionInfo> list = Arrays.stream(CaptureRegion.values())
                .map(r -> {
                    Rectangle b = regionSettings.resolve(r, screen);
                    return new DebugRegionsVO.RegionInfo()
                            .setName(r.name())
                            .setBounds(b.width + "x" + b.height + " @(" + b.x + "," + b.y + ")")
                            .setSource(regionSettings.sourceOf(r));
                }).collect(Collectors.toList());

        DebugRegionsVO vo = new DebugRegionsVO()
                .setScreen(screen.width + "x" + screen.height)
                .setRegions(list);
        return ResponseEntity.ok(vo);
    }

    /**
     * 测试头像匹配 + 出战角色判定。
     *
     * <p>传入 CHAR_SWITCH 区域截图路径和本地头像模板路径，
     * 返回匹配结果（置信度、位置、缩放）和出战角色判定（白色切换按钮检测）。
     *
     * <p>复用 {@link FormationCheckService} 的白像素检测逻辑。
     */
    @ApiOperation("测试头像匹配 + 出战角色判定")
    @GetMapping("/test-portrait-match")
    public ResponseEntity<DebugPortraitMatchVO> testPortraitMatch(
            @ApiParam("CHAR_SWITCH 区域截图路径") @RequestParam String switchImage,
            @ApiParam("头像模板路径，可传原图（自动换成 _BGR 处理图）或已处理好的 _BGR.png")
            @RequestParam String portrait,
            @ApiParam(value = "mask 蒙版路径，缺省按约定自动查找同名 _mask.png", required = false)
            @RequestParam(required = false) String mask) {

        DebugPortraitMatchVO vo = new DebugPortraitMatchVO();

        try {
            // 头像模板必须是中间处理图（_BGR.png）；传原图时自动换
            String portraitPath = resolveTemplatePath(portrait, "COLOR_MASK");
            if (portraitPath == null) {
                vo.setError("找不到头像处理图：请确认 " + portrait + " 对应的 _BGR.png 已生成");
                return ResponseEntity.badRequest().body(vo);
            }
            BufferedImage switchBuf = readImage(switchImage);
            BufferedImage portraitBuf = readImage(portraitPath);

            if (switchBuf == null) {
                vo.setError("CHAR_SWITCH 截图读取失败: " + switchImage);
                return ResponseEntity.badRequest().body(vo);
            }
            if (portraitBuf == null) {
                vo.setError("头像模板读取失败: " + portraitPath);
                return ResponseEntity.badRequest().body(vo);
            }

            // 头像统一走 COLOR_MASK 核心路径：模板 BGR + 独立 _mask.png
            String maskPath = resolveMaskPath(portraitPath, mask);
            String maskError = maskError("COLOR_MASK", maskPath, portraitPath);
            if (maskError != null) {
                vo.setError(maskError);
                return ResponseEntity.badRequest().body(vo);
            }
            MatchResult result = matcher.match(switchBuf, portraitPath, maskPath, true,
                    props.getMatch().getMultiScale().getColorMask(), "COLOR_MASK", null);

            if (result == null) {
                vo.setMatched(false)
                        .setWhiteRatio("N/A")
                        .setActive(false)
                        .setError("匹配失败 — 模板未找到");
                return ResponseEntity.ok(vo);
            }

            int scaledW = (int) (portraitBuf.getWidth() * result.getScale());
            int scaledH = (int) (portraitBuf.getHeight() * result.getScale());

            boolean matched = result.getConfidence() >= matcher.thresholdFor("COLOR_MASK");

            vo.setConfidence(String.format("%.4f", result.getConfidence()))
                    .setScale(String.format("%.2f", result.getScale()))
                    .setPosition(result.getX() + ", " + result.getY())
                    .setScaledSize(scaledW + "x" + scaledH)
                    .setMatched(matched);

            // 出战角色判定：仅在匹配成功时检测白色切换按钮
            double whiteRatio = FormationCheckService.calculateSwitchWhiteRatio(
                    switchBuf, result.getX(), result.getY(), scaledW, scaledH);

            boolean active = matched && whiteRatio < FormationCheckService.ACTIVE_WHITE_RATIO;
            vo.setWhiteRatio(String.format("%.1f%%", whiteRatio * 100))
                    .setActive(active)
                    .setActiveRule(String.format("matched=%b && 白色占比 %.1f%% < %.0f%% → active=%b",
                            matched, whiteRatio * 100, FormationCheckService.ACTIVE_WHITE_RATIO * 100, active));

            log.info("头像调试匹配: portrait={} confidence={} whiteRatio={}",
                    portraitPath,
                    String.format("%.3f", result.getConfidence()),
                    String.format("%.1f%%", whiteRatio * 100));

        } catch (Exception e) {
            log.error("头像匹配调试异常", e);
            vo.setError("异常: " + e.getMessage());
            return ResponseEntity.internalServerError().body(vo);
        }

        return ResponseEntity.ok(vo);
    }

    @ApiOperation("列出调试截图目录中的所有文件")
    @GetMapping("/files")
    public ResponseEntity<DebugFilesVO> listFiles() {
        File dir = new File(DEBUG_DIR);
        File[] files = dir.listFiles();
        List<String> names = new java.util.ArrayList<>();
        if (files != null) {
            Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File f : files) {
                names.add(f.getName() + " (" + (f.length() / 1024) + " KB)");
            }
        }
        DebugFilesVO vo = new DebugFilesVO()
                .setDir(dir.getAbsolutePath())
                .setCount(names.size())
                .setFiles(names);
        return ResponseEntity.ok(vo);
    }

    /**
     * 测试编队检查（使用本地图片）。
     *
     * <p>传入 CHAR_SWITCH 区域截图路径和最多 3 个头像模板路径（按编队顺序），
     * 复用 {@link FormationCheckService#checkWithImage} 的完整编队校验逻辑：
     * 逐个匹配头像、按 Y 坐标排序、检测出战角色。
     *
     * <p>示例：
     * <pre>
     *   GET /api/debug/test-formation-check
     *     ?switchImage=D:/screenshots/switch.png
     *     &amp;portrait1=jinxi_portrait.png
     *     &amp;portraitMask1=jinxi_portrait_mask.png
     *     &amp;portrait2=sanhua_portrait.png
     *     &amp;portraitMask2=sanhua_portrait_mask.png
     *     &amp;portrait3=weilinai_portrait.png
     *     &amp;portraitMask3=weilinai_portrait_mask.png
     * </pre>
     */
    @ApiOperation("测试编队检查（本地图片）")
    @GetMapping("/test-formation-check")
    public ResponseEntity<FormationCheckResult> testFormationCheck(
            @ApiParam("CHAR_SWITCH 区域截图路径") @RequestParam String switchImage,
            @ApiParam("第 1 个角色头像模板路径") @RequestParam String portrait1,
            @ApiParam("第 1 个角色头像 mask 路径") @RequestParam(required = false) String portraitMask1,
            @ApiParam("第 2 个角色头像模板路径") @RequestParam(required = false) String portrait2,
            @ApiParam("第 2 个角色头像 mask 路径") @RequestParam(required = false) String portraitMask2,
            @ApiParam("第 3 个角色头像模板路径") @RequestParam(required = false) String portrait3,
            @ApiParam("第 3 个角色头像 mask 路径") @RequestParam(required = false) String portraitMask3) {

        try {
            BufferedImage switchBuf = readImage(switchImage);
            if (switchBuf == null) {
                FormationCheckResult err = new FormationCheckResult();
                err.setPassed(false);
                err.setMessage("CHAR_SWITCH 截图读取失败: " + switchImage);
                return ResponseEntity.badRequest().body(err);
            }

            // 按顺序构建 CharacterFormation 列表
            List<CharacterFormation> formation = new java.util.ArrayList<>();
            buildFormation(formation, portrait1, portraitMask1);
            if (portrait2 != null && !portrait2.isEmpty()) {
                buildFormation(formation, portrait2, portraitMask2);
            }
            if (portrait3 != null && !portrait3.isEmpty()) {
                buildFormation(formation, portrait3, portraitMask3);
            }

            log.info("编队检查调试: switchImage={} portraits=[{}, {}, {}]",
                    switchImage, portrait1,
                    portrait2 != null ? portrait2 : "-",
                    portrait3 != null ? portrait3 : "-");

            FormationCheckResult result = formationCheckService.checkWithImage(formation, switchBuf);
            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("编队检查调试异常", e);
            FormationCheckResult err = new FormationCheckResult();
            err.setPassed(false);
            err.setMessage("异常: " + e.getMessage());
            return ResponseEntity.internalServerError().body(err);
        }
    }

    /**
     * 从模板路径提取文件名作为角色名，构建 CharacterFormation。
     */
    private void buildFormation(List<CharacterFormation> formation, String templatePath, String maskPath) {
        CharacterFormation cf = new CharacterFormation();
        String fileName = templatePath;
        int lastSlash = Math.max(templatePath.lastIndexOf('/'), templatePath.lastIndexOf('\\'));
        if (lastSlash >= 0) {
            fileName = templatePath.substring(lastSlash + 1);
        }
        int dotIdx = fileName.lastIndexOf('.');
        cf.setCharacterName(dotIdx > 0 ? fileName.substring(0, dotIdx) : fileName);
        cf.setPortrait(templatePath);
        cf.setPortraitMask(maskPath);
        formation.add(cf);
    }

    /**
     * 加载图片，优先查文件系统，再查 classpath。
     * 与 {@link com.wuwa.vision.recognition.MatHelper#loadTemplate} 逻辑对齐。
     */
    private BufferedImage readImage(String path) throws IOException {
        // 1) 文件系统绝对/相对路径（必须先于 classpath：fat jar 的类加载器遇到
        //    带盘符的绝对路径会抛 IllegalArgumentException("name")）
        File f = new File(path);
        if (f.exists()) return ImageIO.read(f);
        // 2) classpath
        if (!f.isAbsolute()) {
            try {
                java.net.URL url = getClass().getClassLoader().getResource(normalizeResource(path));
                if (url != null) {
                    try {
                        File cf = new File(url.toURI());
                        if (cf.exists()) return ImageIO.read(cf);
                    } catch (Exception ignored) {
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }

    /** 把文件系统风格路径归一化成 ClassLoader 资源名（正斜杠、无前导斜杠）。 */
    private static String normalizeResource(String path) {
        String resource = path.replace('\\', '/');
        while (resource.startsWith("/")) resource = resource.substring(1);
        return resource;
    }

    /**
     * 把调用方传入的模板路径归一化为“中间处理图”路径 —— {@code ImageMatcher#match} 的
     * template 参数必须是处理图，不能直接传原图：
     * <ul>
     *   <li>已带 {@code _white.png} / {@code _BGR.png} 后缀：原样返回；</li>
     *   <li>传原图：WHITE_MASK / ENHANCED 换成 {@code 图片名_white.png}，
     *       其余策略（COLOR / COLOR_MASK / EDGE / COMBINED）换成 {@code 图片名_BGR.png}；</li>
     *   <li>首选后缀不存在时回退另一种处理图。</li>
     * </ul>
     *
     * @return 可用的处理图路径；两种处理图都不存在时返回 null
     */
    private String resolveTemplatePath(String templatePath, String strategy) {
        String lower = templatePath.toLowerCase();
        if (lower.endsWith("_white.png") || lower.endsWith("_bgr.png")) {
            return resolveExisting(templatePath);
        }
        String base = baseName(templatePath);
        String s = strategy == null ? "" : strategy.trim().toUpperCase();
        boolean preferWhite = "WHITE_MASK".equals(s) || "ENHANCED".equals(s);
        String[] candidates = {
                base + (preferWhite ? "_white.png" : "_BGR.png"),
                base + (preferWhite ? "_BGR.png" : "_white.png")
        };
        for (String candidate : candidates) {
            String resolved = resolveExisting(candidate);
            if (resolved != null) {
                return resolved;
            }
        }
        return null;
    }

    /**
     * 查找路径对应的实际资源：先按原样找，相对路径再补 {@code templates/} 前缀找一次，
     * 与轴文件里“相对 templates/ 的路径”写法保持一致。
     *
     * @return 实际可用的路径；找不到返回 null
     */
    private String resolveExisting(String path) {
        if (resourceExists(path)) {
            return path;
        }
        boolean absolute = path.startsWith("/") || path.startsWith("\\")
                || (path.length() > 1 && path.charAt(1) == ':');
        if (!absolute && !path.startsWith("templates/")) {
            String prefixed = "templates/" + path;
            if (resourceExists(prefixed)) {
                return prefixed;
            }
        }
        return null;
    }

    /**
     * 去掉扩展名与 {@code _white} / {@code _BGR} / {@code _mask} 派生后缀（大小写不敏感），
     * 保留目录部分。
     */
    private String baseName(String path) {
        String p = path;
        int lastSlash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        int dotIdx = p.lastIndexOf('.');
        if (dotIdx > lastSlash) {
            p = p.substring(0, dotIdx);
        }
        for (String suffix : new String[]{"_white", "_bgr", "_mask"}) {
            int len = suffix.length();
            if (p.length() > len && p.regionMatches(true, p.length() - len, suffix, 0, len)) {
                return p.substring(0, p.length() - len);
            }
        }
        return p;
    }

    /**
     * 解析模板对应的 mask 路径：显式传入优先；否则按模板命名约定找同名 {@code _mask.png}
     * （{@code _white.png} / {@code _BGR.png} 先还原为基名）。
     *
     * @return 可用的 mask 路径；约定文件不存在时返回 null
     */
    private String resolveMaskPath(String templatePath, String explicitMask) {
        if (explicitMask != null && !explicitMask.trim().isEmpty()) {
            return resolveExisting(explicitMask.trim());
        }
        String candidate = baseName(templatePath) + "_mask.png";
        return resolveExisting(candidate);
    }

    /**
     * 校验当前策略是否有可用的 mask；需要且缺失时返回错误信息，否则返回 null。
     */
    private String maskError(String strategy, String maskPath, String templatePath) {
        String s = strategy == null ? "" : strategy.trim().toUpperCase();
        boolean needsMask = "WHITE_MASK".equals(s) || "COLOR_MASK".equals(s) || "ENHANCED".equals(s);
        if (!needsMask) {
            return null;
        }
        if (maskPath != null && resourceExists(maskPath)) {
            return null;
        }
        String reason = maskPath == null
                ? "未按约定找到同名 _mask.png"
                : "mask 文件不存在: " + maskPath;
        return "策略 " + s + " 需要 mask，" + reason + "；请显式传 mask 参数（模板 " + templatePath + "）";
    }

    /**
     * 判断资源是否存在：先文件系统，再 classpath，与 {@link #readImage} 的查找顺序一致。
     */
    private boolean resourceExists(String path) {
        File f = new File(path);
        if (f.exists()) return true;
        if (!f.isAbsolute()) {
            try {
                java.net.URL url = getClass().getClassLoader().getResource(normalizeResource(path));
                if (url != null) {
                    try {
                        if (new File(url.toURI()).exists()) return true;
                    } catch (Exception ignored) {
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        return false;
    }

    private static String now() {
        return DateTimeFormatter.ofPattern("HHmmss").format(LocalDateTime.now());
    }
}
