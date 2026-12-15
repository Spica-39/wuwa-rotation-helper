package com.wuwa.vision.recognition;

import com.wuwa.vision.config.WuwaVisionProperties;
import com.wuwa.vision.recognition.enums.ExcitedColor;
import com.wuwa.vision.recognition.enums.MatchStrategy;
import com.wuwa.vision.recognition.model.DetectedColor;
import com.wuwa.vision.recognition.model.ExcitedColorResult;
import com.wuwa.vision.recognition.model.MatchResult;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacpp.Loader;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Point;
import org.bytedeco.opencv.opencv_core.Scalar;
import org.bytedeco.opencv.opencv_core.Size;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.File;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.bytedeco.opencv.global.opencv_core.*;
import static org.bytedeco.opencv.global.opencv_imgcodecs.imwrite;
import static org.bytedeco.opencv.global.opencv_imgproc.*;

/**
 * 基于 OpenCV 模板匹配的图像识别器。
 *
 * <h3>匹配策略</h3>
 * <pre>
 *   截图 (BufferedImage)
 *     │  {@link MatHelper#bufferedImageToMat} → OpenCV Mat (BGR)
 *     ▼
 *   模板 (classpath 或文件系统 .png)
 *     │  {@link MatHelper#loadTemplate} → OpenCV Mat (BGR)
 *     ▼
 *   三种独立策略，平级分发：
 *   ┌─ 颜色匹配 ─────────────────────────────────
 *   │  场景(BGR) × 模板(BGR)
 *   │    → matchTemplate(TM_CCOEFF_NORMED)
 *   │  有 mask → TM_CCORR_NORMED + mask
 *   └──────────────────────────────────────────
 *   ┌─ 白色形状匹配 ──────────────────────────────
 *   │  场景(BGR) → HSV 二值化 → 亮区白图
 *   │  模板 mask × 场景白图
 *   │    → matchTemplate(TM_CCORR_NORMED)
 *   └──────────────────────────────────────────
 *   ┌─ 边缘匹配 ────────────────────────────────
 *   │  场景(BGR) → {@link EdgeExtractor#toEdges} → 二值边缘图
 *   │  模板(BGR) → 同样处理 → 模板边缘图
 *   │    → matchTemplate(TM_CCOEFF_NORMED)
 *   └──────────────────────────────────────────
 *   COMBINED 策略: 策略1(颜色/白形) + 策略2(边缘) → 取置信度最高的结果
 * </pre>
 *
 * <h3>职责</h3>
 * <p>本类负责匹配编排（策略分发 + 多尺度搜索 + 调试输出），
 * 底层图像转换委托给 {@link MatHelper}，边缘检测委托给 {@link EdgeExtractor}。
 *
 * <h3>Spring 管理</h3>
 * <p>作为原型 Bean（{@code @Scope("prototype")}），每次注入都创建新实例。
 *
 * @see MatchResult
 * @see MatHelper
 * @see EdgeExtractor
 */
@Slf4j
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class ImageMatcher {

    // ── 多尺度参数 ─────────────────────────────────
    // 由 config/match-settings.json 的 multi-scale 节配置
    // （WuwaVisionProperties.MatchConfig.multiScale）：white-mask / color-mask / echo
    // 三组各自 min/max/step，由调用方按 actionType / 策略选好组后传入（ScaleProfile）

    private static final String EDGE = "EDGE";

    private static final String WHITE_MASK = "WHITE_MASK";
    
    private static final String COLOR_MASK = "COLOR_MASK";

    private static final String COLOR = "COLOR";

    private static final String COMBINED = "COMBINED";

    private static final String ENHANCED = "ENHANCED";

    // ── 实例状态 ────────────────────────────────────

    /**
     * 匹配置信度配置（兜底阈值 / 分策略阈值 / 早停阈值）。
     * 由 {@link WuwaVisionProperties#getMatch()} 注入，经 {@code wuwa.vision.match.*} 绑定。
     */
    private final WuwaVisionProperties.MatchConfig match;

    /**
     * 是否开启调试存图。开启后每次匹配会将截图和模板保存到 {@code debug-output/} 目录。
     */
    private boolean debugSave;

    /**
     * 是否开启逐级日志。开启后打印每个缩放级别的匹配分数，方便调参。
     */
    private boolean verbose;

    // ── 静态初始化 ──────────────────────────────────

    static {
        // 加载 OpenCV native 库（.dll / .so / .dylib）
        // 必须在任何 OpenCV 函数调用之前执行，否则会 UnsatisfiedLinkError
        Loader.load(org.bytedeco.opencv.global.opencv_core.class);
    }

    /**
     * Spring 构造函数。
     *
     * @param props 自定义配置（阈值由 {@code wuwa.vision.match.threshold}、
     *              {@code wuwa.vision.match.strategies.*}、{@code wuwa.vision.match.early-exit} 控制）
     */
    public ImageMatcher(WuwaVisionProperties props) {
        this.match = props.getMatch();
        log.info("ImageMatcher 就绪，默认阈值: {}, 早停阈值: {}",
                match.getThreshold(), match.getEarlyExit());
    }

    /**
     * 按策略返回判定阈值。解析逻辑见 {@link WuwaVisionProperties.MatchConfig#thresholdFor(String)}。
     *
     * @param strategy 策略名（如 "WHITE_MASK"），null/空/未知 → 兜底默认阈值
     * @return 置信度阈值（0.0~1.0）
     */
    public double thresholdFor(String strategy) {
        return match.thresholdFor(strategy);
    }

    /**
     * 兜底默认判定阈值（{@code wuwa.vision.match.threshold}）。
     */
    public double defaultThreshold() {
        return match.getThreshold();
    }

    /**
     * 多尺度早停阈值（{@code wuwa.vision.match.early-exit}，0=关闭）。
     */
    public double earlyExitThreshold() {
        return match.getEarlyExit();
    }

    // ═══════════════════════════════════════════════
    //  调试开关
    // ═══════════════════════════════════════════════

    /**
     * 开启/关闭调试存图。开启后每次匹配将截图和模板保存到本地文件。
     *
     * @param on true 开启，false 关闭
     */
    public void setDebugSave(boolean on) {
        this.debugSave = on;
    }

    /**
     * 开启/关闭逐级日志。开启后在多尺度匹配时打印每一档缩放的置信度。
     *
     * @param on true 开启，false 关闭
     */
    public void setVerbose(boolean on) {
        this.verbose = on;
    }

    // ═══════════════════════════════════════════════
    //  公开 API
    // ═══════════════════════════════════════════════

    /**
     * 按指定策略匹配（<b>路径直读版</b>）：模板 BGR 图与 mask 蒙版分别从独立文件路径读取，
     * 不再从模板 alpha 通道计算 mask。
     *
     * <p>适用于模板与蒙版已经离线预处理好（如 {@code TemplateAssetProcessor} 产出的
     * {@code _white.png} + {@code _mask.png}）的场景。策略语义与其他匹配入口一致。
     *
     * @param screenshot   游戏截图
     * @param templatePath 模板 BGR 图或者模版 White 路径
     * @param maskPath     蒙版图路径，null 或空表示无蒙版
     * @param multiScale   是否开启多尺度匹配
     * @param profile      多尺度范围组（white-mask / color-mask / echo），multiScale=false 时不使用
     * @param strategy     策略名，null 或空字符串默认 COMBINED
     * @param colorFilter  颜色过滤，如 "FIRE,THUNDER"，null 表示不过滤
     * @return 匹配结果，未找到则返回 {@code null}
     */
    public MatchResult match(BufferedImage screenshot, String templatePath, String maskPath,
                             boolean multiScale, WuwaVisionProperties.MultiScaleConfig.ScaleProfile profile,
                             String strategy, String colorFilter) {
        if (strategy == null || strategy.isEmpty() || COMBINED.equalsIgnoreCase(strategy)) {
            return withTemplate(screenshot, templatePath, maskPath,
                    (scene, template, mask) -> doMatchCombined(scene, template, mask, templatePath, multiScale, profile, 0));
        }
        Set<ExcitedColor> filter = parseColorFilter(colorFilter);
        switch (strategy.toUpperCase()) {
            case COLOR:
                return withTemplate(screenshot, templatePath, maskPath,
                        (scene, template, mask) -> doMatch(scene, template, mask, templatePath, multiScale, profile, MatchStrategy.COLOR, 0, null));
            case COLOR_MASK:
                return withTemplate(screenshot, templatePath, maskPath,
                        (scene, template, mask) -> doMatch(scene, template, mask, templatePath, multiScale, profile, MatchStrategy.COLOR_MASK, match.getEarlyExit(), null));
            case WHITE_MASK:
                return withTemplate(screenshot, templatePath, maskPath,
                        (scene, template, mask) -> doMatch(scene, template, mask, templatePath, multiScale, profile, MatchStrategy.WHITE_MASK, match.getEarlyExit(), null));
            case EDGE:
                return withTemplate(screenshot, templatePath, maskPath,
                        (scene, template, mask) -> doMatch(scene, template, mask, templatePath, multiScale, profile, MatchStrategy.EDGE, 0, null));
            case ENHANCED:
                return withTemplate(screenshot, templatePath, maskPath,
                        (scene, template, mask) -> doMatch(scene, template, mask, templatePath, multiScale, profile, MatchStrategy.ENHANCED, match.getEarlyExit(), filter));
            default:
                log.warn("未知匹配策略 '{}'，回退到 COMBINED", strategy);
                return withTemplate(screenshot, templatePath, maskPath,
                        (scene, template, mask) -> doMatchCombined(scene, template, mask, templatePath, multiScale, profile, 0));
        }
    }

    /**
     * 解析颜色过滤字符串为 ExcitedColor 集合。
     *
     * @param colorFilter 逗号分隔的颜色名（如 "FIRE,THUNDER"），null 或空返回 null
     * @return 解析后的集合，null 表示不过滤
     */
    private Set<ExcitedColor> parseColorFilter(String colorFilter) {
        if (colorFilter == null || colorFilter.trim().isEmpty()) {
            return null;
        }
        Set<ExcitedColor> filter = Stream.of(colorFilter.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return ExcitedColor.valueOf(s.toUpperCase());
                    } catch (IllegalArgumentException e) {
                        log.warn("未知颜色策略 '{}'，忽略", s);
                        return null;
                    }
                })
                .filter(ec -> ec != null && ec != ExcitedColor.UNKNOWN)
                .collect(Collectors.toSet());
        return filter.isEmpty() ? null : filter;
    }

    // ═══════════════════════════════════════════════
    //  模板匹配核心
    // ═══════════════════════════════════════════════

    /**
     * <b>路径直读</b>版本：
     * 模板 BGR 图与 mask 蒙版分别从独立文件路径直接读取，
     * 不再从模板 alpha 通道计算 mask。
     *
     * <p>直接按读取结果构建 {@link PreparedTemplate}，offsetX / offsetY 暂不使用（留空为 0）。
     *
     * @param screenshot   游戏截图
     * @param templatePath 模板 BGR 图路径
     * @param maskPath     蒙版图路径，null 或空表示无蒙版
     * @param matcher      实际匹配逻辑，接收 (scene, template, mask) 三个 Mat，返回 MatchResult
     * @return 匹配结果，模板或蒙版加载失败时返回 {@code null}
     */
    private MatchResult withTemplate(BufferedImage screenshot, String templatePath, String maskPath,
                                     TemplateMatcher matcher) {
        Mat scene = MatHelper.bufferedImageToMat(screenshot);
        Mat template = MatHelper.loadTemplate(templatePath);
        if (MatHelper.isInvalid(template)) {
            MatHelper.release(scene);
            log.warn("模板加载失败: {}", templatePath);
            return null;
        }
        // 读取 mask 蒙版文件（可选）
        Mat mask = null;
        if (maskPath != null && !maskPath.trim().isEmpty()) {
            mask = MatHelper.loadMask(maskPath);
            if (MatHelper.isInvalid(mask)) {
                MatHelper.release(scene);
                MatHelper.release(template);
                log.warn("mask 加载失败: {}", maskPath);
                return null;
            }
        }
        // 直接构建模版预处理信息（offsetX / offsetY 暂留空）
        PreparedTemplate prepared = new PreparedTemplate(MatHelper.toBgr(template), mask, 0, 0);
        // 释放资源
        MatHelper.release(template);
        try {
            return matcher.apply(scene, prepared.getImage(), prepared.getMask());
        } finally {
            MatHelper.release(scene);
            prepared.release();
        }
    }

    /**
     * 核心匹配分派：根据参数选择单尺度或多尺度，透传策略。
     *
     * @param scene              场景 Mat（截图），调用方负责释放
     * @param template           模板 Mat，调用方负责释放
     * @param mask               模板掩码（alpha 通道）
     * @param name               模板名（用于日志和 MatchResult 标识）
     * @param multiScale         true=多尺度匹配（0.6x~1.0x），false=原始尺寸单次匹配
     * @param strategy           匹配策略
     * @param earlyExitThreshold 多尺度早停阈值，&lt;=0 表示遍历所有尺度取最佳
     * @return 匹配结果，未匹配返回 {@code null}
     */
    private MatchResult doMatch(Mat scene, Mat template, Mat mask, String name,
                                boolean multiScale, WuwaVisionProperties.MultiScaleConfig.ScaleProfile profile,
                                MatchStrategy strategy, double earlyExitThreshold,
                                Set<ExcitedColor> colorFilter) {
        return multiScale
                ? matchMultiScale(scene, template, mask, name, profile, strategy, earlyExitThreshold, colorFilter)
                : matchSingle(scene, template, mask, name, 1.0, strategy, colorFilter);
    }

    /**
     * 双路径组合匹配：先颜色/白形策略，再边缘策略，返回置信度最高的结果。
     *
     * <p>颜色/白形匹配擅长识别颜色特征明显的图标（如金色边框），
     * 边缘匹配擅长识别形状特征明显的图标（如角色头像），两者互补。
     *
     * <p>当 {@code earlyExitThreshold > 0} 时启用早停：颜色/白形策略达标则直接返回，
     * 跳过边缘匹配；多尺度搜索中任一度量达标也立即返回。
     *
     * @param scene              场景 Mat
     * @param template           模板 Mat
     * @param mask               模板掩码
     * @param name               模板名（用于日志和结果标识）
     * @param multiScale         是否开启多尺度搜索
     * @param earlyExitThreshold 早停阈值（0.0~1.0），&lt;=0 表示遍历所有尺度取最佳
     * @return 两种策略中置信度最高的匹配结果，均未匹配则返回 {@code null}
     */
    private MatchResult doMatchCombined(Mat scene, Mat template, Mat mask,
                                        String name, boolean multiScale,
                                        WuwaVisionProperties.MultiScaleConfig.ScaleProfile profile,
                                        double earlyExitThreshold) {
        if (verbose) {
            log.info("━━ 开始匹配: {} (截图 {}x{} vs 模板 {}x{}) ━━",
                    MatHelper.shortName(name),
                    scene.cols(), scene.rows(), template.cols(), template.rows());
        }

        // 根据 mask 存在与否决定"颜色区"使用哪个策略
        MatchStrategy colorStrategy = !MatHelper.isInvalid(mask)
                ? MatchStrategy.COLOR_MASK
                : MatchStrategy.COLOR;

        MatchResult best = null;
        String bestMode = "无";

        // 路径1: 颜色/白形策略 —— 有 mask 走白色形状匹配，无 mask 走纯颜色匹配
        if (verbose) log.info("  --- {}匹配 ---", colorStrategy.displayName);
        MatchResult colorR = doMatch(scene, template, mask, name, multiScale, profile, colorStrategy, earlyExitThreshold, null);
        if (colorR != null) {
            best = colorR;
            bestMode = colorStrategy.displayName;
            // 早停：颜色/白形匹配已达标，跳过边缘匹配
            if (earlyExitThreshold > 0 && colorR.getConfidence() >= earlyExitThreshold) {
                if (verbose) log.info("  ⚡ {}匹配已达标({} >= {})，跳过边缘匹配",
                        colorStrategy.displayName,
                        String.format("%.4f", colorR.getConfidence()),
                        String.format("%.2f", earlyExitThreshold));
                return best;
            }
        }

        // 路径2: 边缘策略 —— 只比对形状轮廓，对颜色/亮度变化不敏感
        if (verbose) log.info("  --- {}匹配 ---", MatchStrategy.EDGE.displayName);
        MatchResult edgeR = doMatch(scene, template, mask, name, multiScale, profile, MatchStrategy.EDGE, earlyExitThreshold, null);
        if (edgeR != null && (best == null || edgeR.getConfidence() > best.getConfidence())) {
            best = edgeR;
            bestMode = MatchStrategy.EDGE.displayName;
        }

        if (best != null) {
            String msg = String.format("匹配 [%s] %s模式 最佳=%.4f scale=%.2f pos=(%d,%d)", MatHelper.shortName(name), bestMode, best.getConfidence(), best.getScale(), best.getX(), best.getY());
            if (verbose) log.info("  → {}", msg);
            else log.debug("{}", msg);
        } else if (verbose) {
            log.info("  → 未找到匹配");
        }
        return best;
    }


    /**
     * 单尺度模板匹配 —— 根据策略分派到对应的匹配方法。
     *
     * @param scene    场景 Mat
     * @param template 模板 Mat
     * @param mask     模板掩码（alpha 通道）
     * @param name     模板名
     * @param scale    缩放比例
     * @param strategy 匹配策略（颜色/白色形状/边缘）
     */
    private MatchResult matchSingle(Mat scene, Mat template, Mat mask, String name,
                                    double scale, MatchStrategy strategy,
                                    Set<ExcitedColor> colorFilter) {
        // 模板不能比场景大 —— 否则无法进行滑动窗口匹配
        if (template.cols() > scene.cols() || template.rows() > scene.rows()) {
            return null;
        }

        switch (strategy) {
            case EDGE:
                return matchWithEdges(scene, template, mask, name, scale);
            case WHITE_MASK:
                return matchWithWhiteMask(scene, mask, name, scale);
            case COLOR_MASK:
                return matchWithColorMask(scene, template, mask, name, scale);
            case COLOR:
                return matchWithColor(scene, template, name, scale);
            case ENHANCED:
                return matchWithExcited(scene, template, mask, name, scale, colorFilter);
            default:
                return null;
        }
    }

    /**
     * 清洗 matchTemplate 结果矩阵中的非法分数，再做 minMaxLoc。
     *
     * <p>当场景某个滑动窗口在 mask 区域内是常量（如截图内容基本为空/纯色）时，
     * TM_CCOEFF_NORMED / TM_CCORR_NORMED 的归一化分母（标准差乘积）为 0：
     * <ul>
     *   <li>0 / 0 → NaN（{@code patchNaNs} 可处理）</li>
     *   <li>非 0 / 0 → ±Infinity（{@code patchNaNs} 处理不了，
     *       会被 minMaxLoc 当成最高分，产生置信度为 Infinity 的假阳性）</li>
     * </ul>
     *
     * <p>归一化匹配分数的有效范围是 [-1.0, 1.0]，因此把 NaN 替换为 0、
     * 把超出 [-1.5, 1.5] 的 ±Inf / 数值爆炸位置清零，
     * 保证 minMaxLoc 取到的是真实有效的最高分。
     */
    private void sanitizeMatchScores(Mat result) {
        patchNaNs(result, 0.0);
        threshold(result, result, 1.5, 0.0, THRESH_TOZERO_INV);
        threshold(result, result, -1.5, 0.0, THRESH_TOZERO);
    }

    /**
     * 边缘匹配策略：对场景和模板分别做 Canny 边缘检测，在边缘图上做 TM_CCOEFF_NORMED 匹配。
     *
     * <p>适合颜色容易变化但轮廓不变的图标（如角色头像、buff 图标）。
     * 对截图和模板之间的亮度差异不敏感。
     *
     * <p>改进点：
     * <ul>
     *   <li>使用 mask 进行边界约束，只在 mask 区域内匹配</li>
     *   <li>对边缘进行形态学处理，增强鲁棒性</li>
     *   <li>结合多种匹配方法取最佳结果</li>
     * </ul>
     */
    /**
     * 边缘匹配策略：对场景和模板分别做 Canny 边缘检测，在边缘图上做 TM_CCOEFF_NORMED 匹配。
     *
     * <p>适合颜色容易变化但轮廓不变的图标（如角色头像、buff 图标）。
     * 对截图和模板之间的亮度差异不敏感。
     *
     * <p>改进点：
     * <ul>
     *   <li>使用 mask 进行边界约束，只在 mask 区域内匹配</li>
     *   <li>对边缘进行形态学处理，增强鲁棒性</li>
     *   <li>结合多种匹配方法取最佳结果</li>
     * </ul>
     */
    private MatchResult matchWithEdges(Mat scene, Mat template, Mat mask, String name, double scale) {
        Mat edgeScene = EdgeExtractor.toEdges(scene);
        Mat edgeTemplate = EdgeExtractor.toEdges(template);
        // 待匹配的原图矩阵
        debugSaveMat(edgeScene, "edgeScene", "edgeScene", "");
        // RGB的模版矩阵
        debugSaveMat(edgeTemplate, "edgeTemplate", "edgeTemplate", "");
        // Alpah通道的模版矩阵，可以作为蒙版mask
        debugSaveMat(mask, "mask", "mask", "");
        try {
            int rw = edgeScene.cols() - edgeTemplate.cols() + 1;
            int rh = edgeScene.rows() - edgeTemplate.rows() + 1;
            if (rw <= 0 || rh <= 0) return null;

            Mat result = new Mat(rh, rw, CV_32FC1);
            matchTemplate(edgeScene, edgeTemplate, result, TM_CCOEFF_NORMED);
            sanitizeMatchScores(result);

            Point maxPt = new Point();
            double[] maxVal = new double[1];
            minMaxLoc(result, null, maxVal, null, maxPt, null);
            MatHelper.release(result);
            return new MatchResult(name, maxPt.x(), maxPt.y(), maxVal[0], scale);
        } finally {
            MatHelper.release(edgeScene);
            MatHelper.release(edgeTemplate);
        }
    }

    /**
     * 白色遮罩匹配策略：将场景中的白色/亮色区域提取为二值图，
     * 以 alpha mask 为模板做 TM_CCORR_NORMED 匹配。
     *
     * <p>适合带透明通道的 PNG 模板——mask 精确描述图标形状，
     * 场景经 HSV 阈值提取白色区域后进行形状比对。
     */
    private MatchResult matchWithWhiteMask(Mat scene, Mat mask, String name, double scale) {
        // 转换为黑白矩阵（HSV 方案）
        Mat sceneWhiteShape = toWhiteShapeByRGB(scene, 240);
        debugSaveMat(sceneWhiteShape, "sceneWhiteShape", "sceneWhiteShape", "");
        debugSaveMat(mask, "mask", "mask", "");
        try {
            // 待匹配图片-蒙版宽度+1，计算出蒙版能在图片上滑动匹配的范围坐标
            // 模板匹配就是用一个小图片（模板/mask） 在大图片（scene）上滑动
            int rw = sceneWhiteShape.cols() - mask.cols() + 1;
            int rh = sceneWhiteShape.rows() - mask.rows() + 1;
            // 判断模板是否比截图还大
            if (rw <= 0 || rh <= 0) {
                return null;
            }
            // 用于存储模板在截图中每个可滑动位置的匹配分数。
            // result 的每个元素对应模板左上角放置在某个坐标时的相似度。
            Mat result = new Mat(rh, rw, CV_32FC1);
            // 在整个截图上滑动模板(mask)，计算每个位置的相似度，结果写入 result。
            // TM_CCORR_NORMED：归一化互相关匹配，相似度越接近 1 越相似，越接近 0 越不相似。
            matchTemplate(sceneWhiteShape, mask, result, TM_CCORR_NORMED);
            // 清洗 NaN / ±Inf 等非法分数（空场景/常量窗口会导致除零），
            // 避免后续 minMaxLoc 等操作受到异常值影响。
            sanitizeMatchScores(result);

            Point maxPt = new Point();
            double[] maxVal = new double[1];
            // 将result矩阵中的最大值，取出最大的值和最大值的坐标
            minMaxLoc(result, null, maxVal, null, maxPt, null);
            // 释放result
            MatHelper.release(result);
            // 构建返回
            return new MatchResult(name, maxPt.x(), maxPt.y(), maxVal[0], scale);
        } finally {
            // 释放资源
            MatHelper.release(sceneWhiteShape);
        }
    }

    /**
     * 纯颜色匹配策略：BGR 直接 matchTemplate(TM_CCOEFF_NORMED)，不使用 mask。
     *
     * <p>适合无透明通道、颜色特征明显的模板。
     */
    private MatchResult matchWithColor(Mat scene, Mat template, String name, double scale) {
        int rw = scene.cols() - template.cols() + 1;
        int rh = scene.rows() - template.rows() + 1;
        if (rw <= 0 || rh <= 0) {
            return null;
        }
        Mat result = new Mat(rh, rw, CV_32FC1);
        matchTemplate(scene, template, result, TM_CCOEFF_NORMED);
        sanitizeMatchScores(result);

        Point maxPt = new Point();
        double[] maxVal = new double[1];
        minMaxLoc(result, null, maxVal, null, maxPt, null);
        MatHelper.release(result);
        return new MatchResult(name, maxPt.x(), maxPt.y(), maxVal[0], scale);
    }


    /**
     * 颜色遮罩匹配策略（BGR + alpha mask + 双方法兜底）。
     *
     * <p>核心思路：在 BGR 色彩空间做模板匹配，采用两级策略：
     * <ol>
     *   <li>优先使用 TM_CCOEFF_NORMED + mask（减均值，结构相似度），
     *       对假阳性（颜色相似但内容不同）有很好的区分力</li>
     *   <li>若 CCOEFF 分数偏低（Java 端因 ImageIO alpha 加载差异导致真阳性分数下降），
     *       回退到 TM_CCORR_NORMED + mask（不减均值，像素亮度相关性），
     *       用更高阈值兜底验证</li>
     * </ol>
     *
     * <p>为什么需要兜底？
     * Java ImageIO.read() 加载 PNG alpha 的方式与 Python cv2.imread() 不同，
     * 导致 CCOEFF 分数从 Python 端的 0.85-0.95 下降到 Java 端的 0.54-0.78。
     * CCORR 对像素值差异更鲁棒，但容易在无关图上产生假阳性，
     * 因此仅在 CCOEFF 分数不足时作为高阈值兜底使用。
     *
     * @param scene    场景 Mat（BGR）
     * @param template 模板 Mat（BGR），由 prepareTemplateAlphaFiltered 预处理
     * @param mask     模板掩码（alpha 通道），由 prepareTemplateAlphaFiltered 生成，始终有效
     * @param name     模板名
     * @param scale    当前缩放比例
     * @return 匹配结果，未匹配返回 null
     */
    private MatchResult matchWithColorMask(Mat scene, Mat template, Mat mask, String name, double scale) {
        debugSaveMat(scene, "scene", "scene", "");
        debugSaveMat(template, "template", "template", "");
        debugSaveMat(mask, "mask", "mask", "");

        int rw = scene.cols() - template.cols() + 1;
        int rh = scene.rows() - template.rows() + 1;
        if (rw <= 0 || rh <= 0) {
            return null;
        }

        // ── 第一级：TM_CCOEFF_NORMED + mask（减均值，结构相似度） ──
        Mat result = new Mat(rh, rw, CV_32FC1);
        Point ccoeffPt = new Point();
        double[] ccoeffVal = new double[1];
        try {
            matchTemplate(scene, template, result, TM_CCOEFF_NORMED, mask);
            sanitizeMatchScores(result);
            minMaxLoc(result, null, ccoeffVal, null, ccoeffPt, null);
        } finally {
            MatHelper.release(result);
        }

        if (verbose) {
            log.info("  BGR_CCOEFF匹配: score={} pos=({},{}) scale={}",
                    String.format("%.4f", ccoeffVal[0]), ccoeffPt.x(), ccoeffPt.y(),
                    String.format("%.2f", scale));
        }

        // CCOEFF 分数足够高，直接返回
        if (ccoeffVal[0] >= 0.65) {
            return new MatchResult(name, ccoeffPt.x(), ccoeffPt.y(), ccoeffVal[0], scale);
        }

//        // 如果上方判断置信度较低就走第二个匹配逻辑
//        // ── 第二级：TM_CCORR_NORMED + mask 兜底（不减均值，高阈值验证） ──
//        Mat result2 = new Mat(rh, rw, CV_32FC1);
//        Point ccorrPt = new Point();
//        double[] ccorrVal = new double[1];
//        try {
//            matchTemplate(scene, template, result2, TM_CCORR_NORMED, mask);
//            patchNaNs(result2, 0.0);
//            minMaxLoc(result2, null, ccorrVal, null, ccorrPt, null);
//        } finally {
//            MatHelper.release(result2);
//        }
//
//        if (verbose) {
//            log.info("  BGR_CCORR兜底: score={} pos=({},{}) scale={} (CCOEFF={} 不足, 尝试CCORR)",
//                    String.format("%.4f", ccorrVal[0]), ccorrPt.x(), ccorrPt.y(),
//                    String.format("%.2f", scale),
//                    String.format("%.4f", ccoeffVal[0]));
//        }
//
//        // CCORR 分数足够高（≥0.95），且位置与 CCOEFF 一致 → 兜底通过
//        if (ccorrVal[0] >= 0.95
//                && Math.abs(ccorrPt.x() - ccoeffPt.x()) <= 5
//                && Math.abs(ccorrPt.y() - ccoeffPt.y()) <= 5) {
//            if (verbose) {
//                log.info("  ✅ CCORR兜底通过: score={} >= 0.95, 位置一致", String.format("%.4f", ccorrVal[0]));
//            }
//            return new MatchResult(name, ccorrPt.x(), ccorrPt.y(), ccorrVal[0], scale);
//        }
//
//        // 两级都不达标，返回 CCOEFF 结果（分数较低，调用方会判定为未匹配）
//        if (verbose) {
//            log.info("  ❌ 两级均不达标: CCOEFF={} CCORR={}",
//                    String.format("%.4f", ccoeffVal[0]), String.format("%.4f", ccorrVal[0]));
//        }
        return new MatchResult(name, ccoeffPt.x(), ccoeffPt.y(), ccoeffVal[0], scale);
    }

    /**
     * 多尺度模板匹配。
     *
     * <p>在 {@code multi-scale.min-scale} ~ {@code max-scale} 范围内按 {@code scale-step}
     * 步长缩放模板（见 {@link WuwaVisionProperties.MultiScaleConfig}），
     * 每个尺度跑一次 {@link #matchSingle}，取所有尺度中置信度最高的结果。
     *
     * <p><b>为什么需要多尺度？</b>
     * <ul>
     *   <li>游戏分辨率不同（1080p vs 2K vs 4K）导致 UI 元素像素大小不同</li>
     *   <li>窗口模式 vs 全屏模式下的渲染缩放</li>
     *   <li>模板可能是从一种分辨率截的，用户在用另一种分辨率玩</li>
     * </ul>
     *
     * <p><b>早停优化：</b>当 {@code earlyExitThreshold > 0} 时，一旦某个尺度的置信度
     * 达到该阈值立即返回，不再检查剩余尺度。适合 {@code exists()} 这类"是否匹配"
     * 的判断场景——够好就行，不需要全局最优。设为 0（或负数）则遍历所有尺度取最佳。
     *
     * @param scene              场景 Mat
     * @param template           模板 Mat（原始尺寸）
     * @param mask               模板掩码（alpha 通道）
     * @param name               模板名（用于结果标识）
     * @param strategy           匹配策略
     * @param earlyExitThreshold 早停阈值（0.0~1.0），&lt;=0 表示不早停、遍历所有尺度
     * @return 所有尺度中最佳匹配结果（早停模式下为第一个达标的匹配结果）
     */
    private MatchResult matchMultiScale(Mat scene, Mat template, Mat mask, String name,
                                        WuwaVisionProperties.MultiScaleConfig.ScaleProfile profile,
                                        MatchStrategy strategy, double earlyExitThreshold,
                                        Set<ExcitedColor> colorFilter) {
        MatchResult best = null;
        String mode = strategy.displayName;

        // 从最小到最大缩放模板，步进搜索（范围/步进来自配置，运行期读取即时生效）
        double minScale = profile.getMinScale();
        double maxScale = profile.getMaxScale();
        double scaleStep = profile.getScaleStep();
        for (double s = minScale; s <= maxScale + 0.0001; s += scaleStep) {
            // 缩放的宽度
            int nw = (int) (template.cols() * s);
            // 缩放的长度
            int nh = (int) (template.rows() * s);
            // 缩放后太小（< 6px）没有意义，跳过
            if (nw < 6 || nh < 6) continue;

            // 新的缩放版模版矩阵，需要手动释放
            Mat scaledTemplate = new Mat();
            // resize根据现有模版进行缩放
            resize(template, scaledTemplate, new Size(nw, nh));
            // 新的缩放版蒙版矩阵（仅白色形状策略需要）
            Mat scaledMask = null;
            if (!MatHelper.isInvalid(mask)) {
                scaledMask = new Mat();
                // 使用INTER_NEAREST，保证缩放后蒙版只存在0或者255
                resize(mask, scaledMask, new Size(nw, nh), 0, 0, INTER_NEAREST);
            }
            // 具体匹配逻辑
            MatchResult matchResult = matchSingle(scene, scaledTemplate, scaledMask, name, s, strategy, colorFilter);
            // 手动释放
            MatHelper.release(scaledTemplate);
            MatHelper.release(scaledMask);

            // 逐级日志：打印每个尺度的分数，用 ★ 标记当前最佳
            if (verbose && matchResult != null) {
                log.info("    scale={} → {}x{} 置信度={} {}",
                        String.format("%.2f", s), nw, nh,
                        String.format("%.4f", matchResult.getConfidence()),
                        best != null && matchResult.getConfidence() > best.getConfidence() ? "★" : "");
            }

            if (matchResult != null) {
                if (best == null || matchResult.getConfidence() > best.getConfidence()) {
                    best = matchResult;
                }
                // 早停：置信度达标则立即返回，跳过剩余尺度
                if (earlyExitThreshold > 0 && matchResult.getConfidence() >= earlyExitThreshold) {
                    if (verbose) log.info("    ⚡ 置信度已达阈值({})，早停，跳过剩余 {} 个尺度",
                            String.format("%.2f", earlyExitThreshold),
                            (int) ((maxScale - s) / scaleStep));
                    return best;
                }
            }
        }
        return best;
    }

    // ═══════════════════════════════════════════════
    //  激发态匹配
    // ═══════════════════════════════════════════════

    /**
     * 激发态匹配策略：先用白色遮罩定位图标，再检测边框属性颜色。
     *
     * <p>激发态特征：
     * <ul>
     *   <li>图标本体仍为白色（与 Ready 状态相同）</li>
     *   <li>圆形边框变为属性颜色（如火属性红色、雷属性紫色等）</li>
     * </ul>
     */
    private MatchResult matchWithExcited(Mat scene, Mat template, Mat mask, String name, double scale,
                                         Set<ExcitedColor> colorFilter) {
        // Step 1: 使用白色遮罩定位图标
        MatchResult location = matchWithWhiteMask(scene, mask, name, scale);
        if (location == null) {
            return null;
        }

        // 校验位置置信度（激发态管线经 ENHANCED 分发到达，闸门由 enhanced 策略键控制）
        if (location.getConfidence() < thresholdFor(ENHANCED)) {
            return null;
        }

        int x = location.getX();
        int y = location.getY();
        int w = template.cols();
        int h = template.rows();

        // 确保区域在场景范围内
        x = Math.max(0, Math.min(x, scene.cols() - w));
        y = Math.max(0, Math.min(y, scene.rows() - h));

        // Step 2: 提取边框环形区域（比图标大一圈）
        int borderWidth = Math.max(3, Math.min(w, h) / 4);
        int bx = Math.max(0, x - borderWidth);
        int by = Math.max(0, y - borderWidth);
        int bw = Math.min(scene.cols() - bx, w + 2 * borderWidth);
        int bh = Math.min(scene.rows() - by, h + 2 * borderWidth);
        Mat sceneCutAndExpandBorder = new Mat(scene, new org.bytedeco.opencv.opencv_core.Rect(bx, by, bw, bh));

        try {
            // Step 3: 创建环形 mask，只统计圆环区域（排除图标本体和矩形四角）
            // 圆心相对于 borderRegion 的坐标
            double centerX = (x - bx) + w / 2.0;
            double centerY = (y - by) + h / 2.0;
            // 内圆半径：图标内切圆半径（图标区域不参与统计）
            double innerRadius = Math.min(w, h) / 2.0;
            // 外圆半径：内圆 + 边框宽度
            double outerRadius = innerRadius + borderWidth;
            // ringMask为纯几何圆环（只管形状，不管颜色）
            Mat ringMask = createRingMask(bw, bh, centerX, centerY, innerRadius, outerRadius);
            // 分析边框颜色
            Mat hsv = new Mat();
            cvtColor(sceneCutAndExpandBorder, hsv, COLOR_BGR2HSV);
            Mat colorMask = new Mat();
            // 提取高饱和度区域（S > 31%, V > 39%）为 colorMask，即整个矩形中的"彩色像素"
            Mat lower = new Mat(hsv.size(), hsv.type(), new Scalar(toOpenCV_H(0), toOpenCV_SV(31), toOpenCV_SV(39), 0));
            Mat upper = new Mat(hsv.size(), hsv.type(), new Scalar(toOpenCV_H(360), toOpenCV_SV(100), toOpenCV_SV(100), 0));
            inRange(hsv, lower, upper, colorMask);
            debugSaveMat(colorMask, "colorMask", "", "");
            debugSaveMat(hsv, "hsv", "", "");
            // 用环形 mask 过滤，只保留圆环内的高饱和度像素
            Mat ringColorMask = new Mat();
            // 通过ringMask + colorMask，计算出ringColorMask
            bitwise_and(colorMask, ringMask, ringColorMask);
            debugSaveMat(ringColorMask, "ringColorMask", "", "");
            // 统计圆环区域内的高饱和度像素比例
            int ringPixels = countNonZero(ringMask);
            int colorPixels = countNonZero(ringColorMask);
            double colorRatio = ringPixels > 0 ? (double) colorPixels / ringPixels : 0;

            // 释放临时资源（ringMask 已用完，提前释放）
            MatHelper.release(hsv);
            MatHelper.release(colorMask);
            MatHelper.release(lower);
            MatHelper.release(upper);
            MatHelper.release(ringMask);

            // Step 4: 判断是否为激发态
            // 高饱和度像素比例 < 5%，认为没有属性颜色边框
            if (colorRatio < 0.05) {
                if (verbose) {
                    log.info("  激发态匹配：位置({}, {}) 颜色比例过低({}%)，非激发态",
                            x, y, String.format("%.1f", colorRatio * 100));
                }
                MatHelper.release(ringColorMask);
                return null;
            }

            // 检测边框的具体属性颜色（仅在圆环彩色像素内计算）
            ExcitedColorResult colorResult = detectExcitedColor(sceneCutAndExpandBorder, ringColorMask, colorFilter, colorPixels);
            MatHelper.release(ringColorMask);

            // 计算激发态置信度（匹配像素 / 边框总像素）
            double confidence = colorResult.getPrimaryConfidence();

            if (verbose) {
                log.info("  激发态匹配：位置({}, {}) 颜色比例={} {}",
                        x, y, String.format("%.1f%%", colorRatio * 100),
                        colorResult.toDebugString());
            }

            return new MatchResult(name, x, y, confidence, scale);
        } finally {
            MatHelper.release(sceneCutAndExpandBorder);
        }
    }

    /**
     * 检测边框区域的属性颜色（仅在 mask 区域内计算）。
     *
     * <p>基于直方图范围聚合方案：算圆环内 H 通道直方图，
     * 按策略定义的色相范围聚合像素，支持多属性混合判定。
     *
     * @param sceneCutAndExpandBorder 裁切之后的图片 Mat
     * @param ringColorMask           圆环内的彩色像素 mask
     * @param colorFilter             限定的颜色策略集合，null 表示匹配所有
     * @param totalColorPixels        圆环内彩色像素总数（用于计算置信度）
     * @return 包含检测结果和调试信息的 {@link ExcitedColorResult}
     */
    private ExcitedColorResult detectExcitedColor(Mat sceneCutAndExpandBorder, Mat ringColorMask,
                                                  Set<ExcitedColor> colorFilter, int totalColorPixels) {
        HSVStatistics stats = HSVStatisticsCalculator.calculate(sceneCutAndExpandBorder, ringColorMask);

        if (verbose) {
            log.info("  HSV 统计: {}", stats);
        }

        List<DetectedColor> multi = ExcitedColor.detectMulti(stats.getHueDistribution(), colorFilter);
        ExcitedColorResult result = ExcitedColorResult.ofMulti(multi, stats);

        // 计算置信度：匹配像素 / 彩色像素总数
        // detectedColors[i].ratio = 匹配像素 / totalPixels（即 colorPixels）
        // 所以 detectedRatio 本身就是匹配像素占彩色像素的比例
        double detectedRatio = multi.stream().mapToDouble(DetectedColor::getRatio).sum();
        result.setPrimaryConfidence(Math.min(detectedRatio, 1.0));

        return result;
    }

    /**
     * 创建环形 mask。
     * 只有圆环区域为白色(255)，其余为黑色(0)。
     *
     * @param width       mask 宽度
     * @param height      mask 高度
     * @param centerX     圆心 X（相对于 mask）
     * @param centerY     圆心 Y（相对于 mask）
     * @param innerRadius 内圆半径（图标区域）
     * @param outerRadius 外圆半径（内圆 + 边框宽度）
     * @return 环形 mask Mat
     */
    private Mat createRingMask(int width, int height, double centerX, double centerY,
                               double innerRadius, double outerRadius) {
        Mat mask = Mat.zeros(height, width, CV_8UC1).asMat();

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double dx = x - centerX;
                double dy = y - centerY;
                double dist = Math.sqrt(dx * dx + dy * dy);
                if (dist >= innerRadius && dist <= outerRadius) {
                    mask.ptr(y, x).put((byte) 255);
                }
            }
        }
        return mask;
    }

    // ── 直观 HSV ↔ OpenCV HSV 转换 ──────────────────────
    // OpenCV 范围: H [0,179]  S [0,255]  V [0,255]
    // 直观 范围:   H [0,360]  S [0,100]  V [0,100]

    /**
     * 直观 H (0~360) → OpenCV H (0~179)
     */
    private static double toOpenCV_H(double h) {
        return h / 2.0;
    }

    /**
     * 直观 S/V (0~100) → OpenCV S/V (0~255)
     */
    private static double toOpenCV_SV(double sv) {
        return sv * 255.0 / 100.0;
    }


    private Mat toWhiteShapeByHSV(Mat bgr) {
        Mat hsv = new Mat();
        Mat shape = new Mat();
        cvtColor(bgr, hsv, COLOR_BGR2HSV);

        // ── 直观 HSV 阈值（H: 0~360°, S: 0~100%, V: 0~100%）──
        // 提取白色/浅灰：低饱和度 + 高亮度
        //   H: 不限颜色，0° ~ 360°
        //   S: 0% ~ 45%（低饱和度 = 偏白/灰）
        //   V: 61% ~ 100%（高亮度 = 亮的区域）
        Mat lower = new Mat(hsv.size(), hsv.type(), new Scalar(toOpenCV_H(0), toOpenCV_SV(0), toOpenCV_SV(70), 0));
        Mat upper = new Mat(hsv.size(), hsv.type(), new Scalar(toOpenCV_H(300), toOpenCV_SV(1), toOpenCV_SV(100), 0));

        inRange(hsv, lower, upper, shape);
        MatHelper.release(hsv);
        MatHelper.release(lower);
        MatHelper.release(upper);
        return shape;
    }

    /**
     * 将白色像素提取为白色，其余为黑色（基于 BGR 三通道阈值）。
     *
     * <p>不经过 HSV 转换，直接在 BGR 空间判断：
     * B、G、R 三个通道的值都 ≥ threshold 时视为白色像素(255)，否则为黑色(0)。
     *
     * <p>与 {@link #toWhiteShapeByHSV(Mat)} 的区别：
     * <ul>
     *   <li>HSV 方案：提取"低饱和度+高亮度"，会包含浅灰色</li>
     *   <li>本方案：只提取"三个通道都高"的纯白色，更严格</li>
     * </ul>
     *
     * @param bgr       输入 BGR 图像（不会被修改）
     * @param threshold 白色阈值（0~255），推荐 200~220
     * @return 二值化后的单通道 Mat（白色区域 255，其余 0）
     */
    private Mat toWhiteShapeByRGB(Mat bgr, int threshold) {
        // BGR 各通道下界：三个通道都 >= threshold 才算白色
        Mat lower = new Mat(bgr.size(), bgr.type(),
                new Scalar(threshold, threshold, threshold, 0));
        // BGR 各通道上界：最大值 255
        Mat upper = new Mat(bgr.size(), bgr.type(),
                new Scalar(255, 255, 255, 0));

        Mat shape = new Mat();
        inRange(bgr, lower, upper, shape);
        MatHelper.release(lower);
        MatHelper.release(upper);
        return shape;
    }

    private interface TemplateMatcher {
        MatchResult apply(Mat scene, Mat template, Mat mask);
    }

    /**
     * 调试：保存 Mat 到本地文件（带自定义后缀）。
     *
     * @param mat    要保存的 Mat
     * @param prefix 文件名前缀
     * @param suffix 自定义后缀（如 "gray", "mask"）
     * @param name   模板名称
     */
    private void debugSaveMat(Mat mat, String prefix, String suffix, String name) {
        if (!debugSave || mat == null || mat.empty()) {
            return;
        }
        try {
            String dir = "debug-output";
            new File(dir).mkdirs();

            String timestamp = LocalDateTime.now().format(
                    DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            String fileName = String.format("%s/%s_%s_%s.png",
                    dir, prefix, suffix, timestamp);

            imwrite(fileName, mat);
            if (verbose) {
                log.info("  调试保存：{} ({}) -> {}", prefix, suffix, fileName);
            }
        } catch (Exception e) {
            log.warn("调试保存失败: {}", e.getMessage());
        }
    }

    /**
     * 调试：保存 Mat 到本地文件，文件名使用 UTC+8 时间戳。
     *
     * @param mat    要保存的 Mat
     * @param prefix 文件名前缀（如 "sceneWhiteShape_byRGB"）
     */
    private void debugSaveMatUTC8(Mat mat, String prefix) {
        if (!debugSave || mat == null || mat.empty()) {
            return;
        }
        try {
            String dir = "debug-output";
            new File(dir).mkdirs();

            String timestamp = ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            String fileName = String.format("%s/%s_%s.png", dir, prefix, timestamp);

            imwrite(fileName, mat);
            if (verbose) {
                log.info("  调试保存(UTC+8)：{} -> {}", prefix, fileName);
            }
        } catch (Exception e) {
            log.warn("调试保存失败: {}", e.getMessage());
        }
    }

}

