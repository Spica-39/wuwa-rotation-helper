package com.wuwa.vision.matchscan;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wuwa.vision.capture.CaptureRegion;
import com.wuwa.vision.capture.ScreenCapture;
import com.wuwa.vision.config.RegionConfigService;
import com.wuwa.vision.config.WuwaVisionProperties;
import com.wuwa.vision.matchscan.model.MatchScanCase;
import com.wuwa.vision.matchscan.model.MatchScanCases;
import com.wuwa.vision.matchscan.model.MatchScanReport;
import com.wuwa.vision.matchscan.model.MatchScanReport.CasePeak;
import com.wuwa.vision.matchscan.model.MatchScanReport.CaseResult;
import com.wuwa.vision.matchscan.model.MatchScanReport.ScalePoint;
import com.wuwa.vision.matchscan.model.MatchScanReport.Suggestion;
import com.wuwa.vision.recognition.ImageMatcher;
import com.wuwa.vision.recognition.MatHelper;
import com.wuwa.vision.recognition.model.MatchResult;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Size;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.bytedeco.opencv.global.opencv_imgcodecs.imwrite;
import static org.bytedeco.opencv.global.opencv_imgproc.INTER_NEAREST;
import static org.bytedeco.opencv.global.opencv_imgproc.resize;

/**
 * 匹配标定服务 —— 自动截屏做全尺度扫描，产出"尺度 → 匹配度"曲线，
 * 用于确定 WHITE_MASK / COLOR_MASK 的 multi-scale 范围。
 *
 * <p><b>不动现有匹配逻辑：</b>每个尺度把模板/蒙版预缩放后落盘为临时 PNG，
 * 再调用 {@link ImageMatcher} 的 7 参核心入口（multiScale=false）匹配 —— 与引擎运行时逐尺度的计算完全一致
 * （模板走 BGR、蒙版 INTER_NEAREST，见 {@code ImageMatcher#matchMultiScale}）。
 *
 * <p><b>输入：</b>{@code config/match-cases.json}（格式见 {@link MatchScanCases}）。
 * 按用例里出现的 region 自动截屏（每个区域只截一次），
 * 区域截图存 {@code config/scans/scan-<时间戳>-<区域>.png}。
 * <b>输出：</b>{@code config/scans/scan-<时间戳>.json}（格式见 {@link MatchScanReport}），
 * 建议按模板类型（SKILL / ECHO / HEAD）× 策略分组（ECHO 回写 multi-scale.echo 组，
 * SKILL / HEAD 按策略回写 multi-scale.white-mask / color-mask 组），
 * 仅供参考，不自动写回 match-settings.json。
 */
@Slf4j
@Service
public class MatchScanService {

    /**
     * 用例文件所在目录（工作目录下）。
     */
    private static final Path CASES_DIR = Paths.get("config");

    /**
     * 报告输出目录。
     */
    private static final Path SCANS_DIR = Paths.get("config", "scans");

    /**
     * 模板资源目录前缀（与 RotationEngine 的模板路径约定一致）。
     */
    private static final String TEMPLATE_DIR = "templates/";

    /**
     * 扫描步进 —— 始终取最小 0.01，保证峰值定位精度（不开放配置）。
     */
    private static final double SCAN_SCALE_STEP = 0.01;

    /**
     * 范围建议的外扩裕量：峰值尺度 ± 此值。
     */
    private static final double SUGGEST_MARGIN = 0.03;

    /**
     * 范围建议的下限（低于此值的尺度基本意味着模板截图来源不一致，不建议使用）。
     */
    private static final double SUGGEST_MIN_FLOOR = 0.05;

    /**
     * 允许的匹配策略（其余策略本工具不扫描）。
     */
    private static final String[] ALLOWED_STRATEGIES = {"WHITE_MASK", "COLOR_MASK"};

    /**
     * 允许的模板类型：ECHO = 声骸（原图较大），SKILL = 技能图标，HEAD = 角色头像。
     */
    private static final String[] ALLOWED_TYPES = {"ECHO", "SKILL", "HEAD"};

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final ImageMatcher matcher;
    private final ScreenCapture capture;
    private final RegionConfigService regionSettings;
    private final WuwaVisionProperties props;

    public MatchScanService(ImageMatcher matcher, ScreenCapture capture,
                            RegionConfigService regionSettings, WuwaVisionProperties props) {
        this.matcher = matcher;
        this.capture = capture;
        this.regionSettings = regionSettings;
        this.props = props;
    }

    /**
     * 执行一次标定（用例文件 {@code config/match-cases.json}）。
     *
     * <p>按用例里出现的 region 自动截屏（每个区域只截一次），
     * 区域截图保存到 {@code config/scans/scan-<时间戳>-<区域>.png}。
     *
     * @return 标定报告（同时写入 config/scans/scan-<时间戳>.json）
     * @throws IllegalArgumentException 用例文件缺失/内容非法、模板或蒙版加载失败
     * @throws IllegalStateException    截屏失败
     */
    public synchronized MatchScanReport run() {
        MatchScanCases cases = loadCases("match-cases.json");
        MatchScanCases.ScaleRange range = normalizeScaleRange(cases.getScaleRange());
        String runTs = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));

        log.info("匹配标定开始: 用例 {} 个, 尺度 {}~{} 步进 {}",
                cases.getCases().size(), range.getMinScale(), range.getMaxScale(), SCAN_SCALE_STEP);
        Map<CaptureRegion, BufferedImage> regionImages = prepareRegionImages(cases);
        Map<String, String> savedImages = saveRegionImages(regionImages, runTs);

        List<CaseResult> results = new ArrayList<>();
        for (MatchScanCase c : cases.getCases()) {
            results.add(scanCase(c, range, regionImages));
        }

        MatchScanReport report = buildReport(range, savedImages, results);
        writeReport(report, runTs);
        log.info("匹配标定完成: 报告已写入 {}", report.getReportFile());
        return report;
    }

    // ═══════════════════════════════════════════════
    //  用例扫描
    // ═══════════════════════════════════════════════

    /**
     * 扫描单个用例：对范围内每个尺度执行一次匹配，收集"尺度 → 匹配度"曲线。
     */
    private CaseResult scanCase(MatchScanCase c, MatchScanCases.ScaleRange range,
                                Map<CaptureRegion, BufferedImage> regionImages) {
        validateCase(c);
        String strategy = c.getStrategy().trim().toUpperCase(Locale.ROOT);
        double threshold = c.getThreshold() != null
                ? c.getThreshold()
                : matcher.thresholdFor(strategy);

        CaptureRegion region = parseRegion(c.getRegion(), c.getName());
        BufferedImage scene = regionImages.get(region);
        String tplPath = TEMPLATE_DIR + c.getFile();
        String maskPath = TEMPLATE_DIR + c.getMask();

        Mat templateRaw = MatHelper.loadTemplate(tplPath);
        if (MatHelper.isInvalid(templateRaw)) {
            throw new IllegalArgumentException("模板加载失败: " + c.getFile());
        }
        Mat maskRaw = MatHelper.loadMask(maskPath);
        if (MatHelper.isInvalid(maskRaw)) {
            throw new IllegalArgumentException("蒙版加载失败: " + c.getMask());
        }
        Mat template = MatHelper.toBgr(templateRaw);
        try {
            return collectCurve(c, range, scene, strategy, threshold, template, maskRaw);
        } finally {
            MatHelper.release(templateRaw);
            MatHelper.release(template);
            MatHelper.release(maskRaw);
        }
    }

    /**
     * 逐尺度匹配并收集曲线，再挑出最佳点、判定是否符合预期。
     */
    private CaseResult collectCurve(MatchScanCase c, MatchScanCases.ScaleRange range,
                                    BufferedImage scene, String strategy, double threshold,
                                    Mat template, Mat mask) {
        int tplW = template.cols();
        int tplH = template.rows();

        List<ScalePoint> curve = new ArrayList<>();
        // 缩放尺寸去重：相邻 step 取整后 (w,h) 相同则复用同一次匹配结果
        Map<Long, SizedMatch> cache = new HashMap<>();

        int steps = (int) Math.floor((range.getMaxScale() - range.getMinScale())
                / SCAN_SCALE_STEP + 1e-9);
        for (int i = 0; i <= steps; i++) {
            double s = round3(range.getMinScale() + i * SCAN_SCALE_STEP);
            int nw = (int) (tplW * s);
            int nh = (int) (tplH * s);
            // 与 ImageMatcher#matchMultiScale 一致：缩放后太小（< 6px）跳过
            if (nw < 6 || nh < 6) {
                continue;
            }

            long key = (((long) nw) << 32) | (nh & 0xFFFFFFFFL);
            SizedMatch sized = cache.get(key);
            long ms;
            if (sized == null) {
                sized = matchAtSize(scene, template, mask,
                        profileForType(c.getType().trim().toUpperCase(Locale.ROOT)), strategy, nw, nh);
                cache.put(key, sized);
                ms = sized.ms;
            } else {
                ms = 0;
            }

            ScalePoint point = new ScalePoint();
            point.setScale(s);
            point.setW(nw);
            point.setH(nh);
            point.setMs(ms);
            if (sized.result != null) {
                point.setConfidence(sized.result.getConfidence());
                point.setX(sized.result.getX());
                point.setY(sized.result.getY());
            }
            curve.add(point);
        }

        ScalePoint best = pickBest(curve);
        boolean passed = judgeExpect(c, threshold, best);

        CaseResult r = new CaseResult();
        r.setName(c.getName());
        r.setType(c.getType().trim().toUpperCase(Locale.ROOT));
        r.setFile(c.getFile());
        r.setMask(c.getMask());
        r.setStrategy(strategy);
        r.setRegion(c.getRegion());
        r.setExpect(c.getExpect() == null || c.getExpect().trim().isEmpty()
                ? "match" : c.getExpect().trim().toLowerCase(Locale.ROOT));
        r.setThreshold(threshold);
        r.setTemplateWidth(tplW);
        r.setTemplateHeight(tplH);
        r.setPassed(passed);
        r.setCurve(curve);
        r.setBest(best);
        r.setTotalMs(curve.stream().mapToLong(ScalePoint::getMs).sum());

        log.info("用例 [{}] {} {} 尺度={} 匹配度={} 判定={} ({} 档, {}ms)",
                r.getName(), r.getType(), strategy,
                best != null ? String.format("%.2f", best.getScale()) : "N/A",
                best != null ? String.format("%.4f", best.getConfidence()) : "N/A",
                passed ? "✓" : "✗", curve.size(), r.getTotalMs());
        return r;
    }

    /**
     * 对指定缩放尺寸执行一次匹配（模板/蒙版预缩放后走现有 match 方法，multiScale=false）。
     */
    private SizedMatch matchAtSize(BufferedImage scene, Mat template, Mat mask,
                                   WuwaVisionProperties.MultiScaleConfig.ScaleProfile profile,
                                   String strategy, int nw, int nh) {
        Mat scaledTemplate = new Mat();
        Mat scaledMask = null;
        Path tplTmp = null;
        Path maskTmp = null;
        try {
            resize(template, scaledTemplate, new Size(nw, nh));
            tplTmp = Files.createTempFile("match-scan-tpl-", ".png");
            if (!imwrite(tplTmp.toString(), scaledTemplate)) {
                throw new IllegalStateException("缩放模板写盘失败: " + tplTmp);
            }

            String maskPath = null;
            if (!MatHelper.isInvalid(mask)) {
                scaledMask = new Mat();
                // 与 ImageMatcher#matchMultiScale 一致：蒙版 INTER_NEAREST 保持 0/255
                resize(mask, scaledMask, new Size(nw, nh), 0, 0, INTER_NEAREST);
                maskTmp = Files.createTempFile("match-scan-mask-", ".png");
                if (!imwrite(maskTmp.toString(), scaledMask)) {
                    throw new IllegalStateException("缩放蒙版写盘失败: " + maskTmp);
                }
                maskPath = maskTmp.toString();
            }

            long t0 = System.nanoTime();
            MatchResult result = matcher.match(scene, tplTmp.toString(), maskPath,
                    false, profile, strategy, null);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            return new SizedMatch(result, ms);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("缩放临时文件创建失败", e);
        } finally {
            MatHelper.release(scaledTemplate);
            MatHelper.release(scaledMask);
            deleteQuietly(tplTmp);
            deleteQuietly(maskTmp);
        }
    }

    /**
     * 按模板类型选择多尺度范围组（与建议回写目标一致）：
     * ECHO → echo 组，HEAD → color-mask 组，SKILL → white-mask 组。
     */
    private WuwaVisionProperties.MultiScaleConfig.ScaleProfile profileForType(String type) {
        WuwaVisionProperties.MultiScaleConfig ms = props.getMatch().getMultiScale();
        if ("ECHO".equals(type)) {
            return ms.getEcho();
        }
        if ("HEAD".equals(type)) {
            return ms.getColorMask();
        }
        return ms.getWhiteMask();
    }

    /**
     * 取曲线中匹配度最高的数据点。
     */
    private ScalePoint pickBest(List<ScalePoint> curve) {
        return curve.stream()
                .max(Comparator.comparingDouble(ScalePoint::getConfidence))
                .orElse(null);
    }

    /**
     * 判定扫描结果是否符合用例预期：
     * expect=match 时最佳匹配度须达阈值；expect=no-match 时须低于阈值。
     */
    private boolean judgeExpect(MatchScanCase c, double threshold, ScalePoint best) {
        boolean expectMatch = c.getExpect() == null
                || c.getExpect().trim().isEmpty()
                || "match".equalsIgnoreCase(c.getExpect().trim());
        boolean hit = best != null && best.getConfidence() >= threshold;
        return expectMatch == hit;
    }

    // ═══════════════════════════════════════════════
    //  范围建议
    // ═══════════════════════════════════════════════

    /**
     * 按模板类型 × 策略汇总多尺度范围建议：取 expect=match 用例的峰值尺度，
     * [min-0.03, max+0.03] 向外对齐到 0.01 网格。
     *
     * <p>SKILL 组的建议回写 {@code multi-scale.min-scale / max-scale}，
     * ECHO 组回写 {@code multi-scale.echo-min-scale / echo-max-scale}。
     */
    private Map<String, Map<String, Suggestion>> buildSuggestion(List<CaseResult> results,
                                                                 MatchScanCases.ScaleRange range) {
        // 按 (类型, 策略) 分组
        Map<String, Map<String, List<CaseResult>>> grouped = new LinkedHashMap<>();
        for (CaseResult r : results) {
            if (!"match".equals(r.getExpect()) || r.getBest() == null) {
                continue;
            }
            grouped.computeIfAbsent(r.getType(), t -> new LinkedHashMap<>())
                    .computeIfAbsent(r.getStrategy(), s -> new ArrayList<>())
                    .add(r);
        }

        Map<String, Map<String, Suggestion>> suggestion = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, List<CaseResult>>> typeEntry : grouped.entrySet()) {
            String type = typeEntry.getKey();
            Map<String, Suggestion> byStrategy = new LinkedHashMap<>();
            for (Map.Entry<String, List<CaseResult>> strategyEntry : typeEntry.getValue().entrySet()) {
                byStrategy.put(strategyEntry.getKey(),
                        buildOneSuggestion(type, strategyEntry.getKey(), strategyEntry.getValue(), range));
            }
            suggestion.put(type, byStrategy);
        }
        return suggestion;
    }

    /**
     * 单个 (类型, 策略) 组的范围建议。
     */
    private Suggestion buildOneSuggestion(String type, String strategy,
                                          List<CaseResult> group, MatchScanCases.ScaleRange range) {
        List<CasePeak> peaks = new ArrayList<>();
        for (CaseResult r : group) {
            CasePeak p = new CasePeak();
            p.setName(r.getName());
            p.setPeakScale(r.getBest().getScale());
            p.setPeakConfidence(r.getBest().getConfidence());
            peaks.add(p);
        }
        double minPeak = peaks.stream().mapToDouble(CasePeak::getPeakScale).min().orElse(0);
        double maxPeak = peaks.stream().mapToDouble(CasePeak::getPeakScale).max().orElse(0);

        Suggestion s = new Suggestion();
        s.setType(type);
        s.setStrategy(strategy);
        s.setTargetConfig("ECHO".equals(type)
                ? "multi-scale.echo.min-scale / multi-scale.echo.max-scale"
                : "WHITE_MASK".equals(strategy)
                ? "multi-scale.white-mask.min-scale / multi-scale.white-mask.max-scale"
                : "multi-scale.color-mask.min-scale / multi-scale.color-mask.max-scale");
        s.setMinPeak(round3(minPeak));
        s.setMaxPeak(round3(maxPeak));
        s.setSuggestMinScale(round3(Math.max(SUGGEST_MIN_FLOOR,
                Math.floor((minPeak - SUGGEST_MARGIN) / SCAN_SCALE_STEP) * SCAN_SCALE_STEP)));
        s.setSuggestMaxScale(round3(Math.ceil((maxPeak + SUGGEST_MARGIN) / SCAN_SCALE_STEP) * SCAN_SCALE_STEP));
        s.setSuggestScaleStep(SCAN_SCALE_STEP);
        s.setCasePeaks(peaks);
        if (minPeak <= range.getMinScale() + 1e-6 || maxPeak >= range.getMaxScale() - 1e-6) {
            s.setWarning("峰值触及扫描边界，真实峰值可能在范围外，建议扩大扫描范围后重跑");
        }
        return s;
    }

    // ═══════════════════════════════════════════════
    //  输入加载 / 校验
    // ═══════════════════════════════════════════════

    /**
     * 加载并解析用例文件。
     */
    private MatchScanCases loadCases(String casesFileName) {
        Path file = CASES_DIR.resolve(casesFileName);
        if (!Files.exists(file)) {
            throw new IllegalArgumentException("用例文件不存在: " + file.toAbsolutePath()
                    + "（参考 config/match-cases.json 格式）");
        }
        try {
            MatchScanCases cases = MAPPER.readValue(file.toFile(), MatchScanCases.class);
            if (cases.getCases() == null || cases.getCases().isEmpty()) {
                throw new IllegalArgumentException("用例文件缺少 cases: " + file.toAbsolutePath());
            }
            return cases;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("用例文件解析失败: " + file.toAbsolutePath()
                    + " — " + e.getMessage(), e);
        }
    }

    /**
     * 校验单个用例：类型/策略白名单、模板/蒙版必填、预期值合法、区域与类型配对。
     */
    private void validateCase(MatchScanCase c) {
        if (c.getFile() == null || c.getFile().trim().isEmpty()) {
            throw new IllegalArgumentException("用例缺少 file: " + c.getName());
        }
        if (c.getMask() == null || c.getMask().trim().isEmpty()) {
            throw new IllegalArgumentException("用例缺少 mask（WHITE_MASK/COLOR_MASK 均需蒙版）: "
                    + c.getName());
        }
        if (!isAllowed(ALLOWED_TYPES, c.getType())) {
            throw new IllegalArgumentException("用例类型仅支持 ECHO / SKILL / HEAD，实际为 '"
                    + c.getType() + "': " + c.getName());
        }
        if (!isAllowed(ALLOWED_STRATEGIES, c.getStrategy())) {
            throw new IllegalArgumentException("用例策略仅支持 WHITE_MASK / COLOR_MASK，实际为 '"
                    + c.getStrategy() + "': " + c.getName());
        }
        String expect = c.getExpect() == null ? "" : c.getExpect().trim().toLowerCase(Locale.ROOT);
        if (!expect.isEmpty() && !"match".equals(expect) && !"no-match".equals(expect)) {
            throw new IllegalArgumentException("用例 expect 仅支持 match / no-match，实际为 '"
                    + c.getExpect() + "': " + c.getName());
        }
        validateRegionType(c);
    }

    /**
     * 校验区域与类型的配对（按游戏界面实际布局）：
     * {@code skill_bar} 只出现 ECHO / SKILL，{@code char_switch} 只出现 HEAD，
     * 其余区域不限制。
     */
    private void validateRegionType(MatchScanCase c) {
        String region = c.getRegion() == null
                ? ""
                : c.getRegion().trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        String type = c.getType().trim().toUpperCase(Locale.ROOT);
        if ("SKILL_BAR".equals(region) && !"ECHO".equals(type) && !"SKILL".equals(type)) {
            throw new IllegalArgumentException("skill_bar 区域的用例类型只能是 ECHO / SKILL，实际为 '"
                    + c.getType() + "': " + c.getName());
        }
        if ("CHAR_SWITCH".equals(region) && !"HEAD".equals(type)) {
            throw new IllegalArgumentException("char_switch 区域的用例类型只能是 HEAD，实际为 '"
                    + c.getType() + "': " + c.getName());
        }
    }

    /**
     * 大小写不敏感的白名单匹配（null/空白不通过）。
     */
    private boolean isAllowed(String[] allowed, String value) {
        if (value == null) {
            return false;
        }
        String n = value.trim().toUpperCase(Locale.ROOT);
        for (String a : allowed) {
            if (a.equals(n)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 校验并补齐尺度范围（步进固定 {@link #SCAN_SCALE_STEP}）。
     */
    private MatchScanCases.ScaleRange normalizeScaleRange(MatchScanCases.ScaleRange range) {
        MatchScanCases.ScaleRange r = range != null ? range : new MatchScanCases.ScaleRange();
        if (r.getMinScale() <= 0 || r.getMaxScale() <= 0 || r.getMaxScale() < r.getMinScale()) {
            throw new IllegalArgumentException("尺度范围非法（须 > 0 且 max-scale ≥ min-scale）");
        }
        return r;
    }

    /**
     * 按区域分组准备匹配输入：每个区域只自动截屏一次，同区域用例共用这张区域图。
     * 先校验全部用例（fail-fast），再逐区域截屏。
     */
    private Map<CaptureRegion, BufferedImage> prepareRegionImages(MatchScanCases cases) {
        for (MatchScanCase c : cases.getCases()) {
            validateCase(c);
            parseRegion(c.getRegion(), c.getName());
        }
        Map<CaptureRegion, BufferedImage> images = new LinkedHashMap<>();
        for (MatchScanCase c : cases.getCases()) {
            CaptureRegion region = parseRegion(c.getRegion(), c.getName());
            if (images.containsKey(region)) {
                continue;
            }
            BufferedImage image = captureRegion(region);
            log.info("区域 {} 截屏完成: {}x{}", region.getKey(),
                    image.getWidth(), image.getHeight());
            images.put(region, image);
        }
        return images;
    }

    /**
     * 实时截屏指定区域。
     */
    private BufferedImage captureRegion(CaptureRegion region) {
        Dimension screen = capture.getScreenSize();
        Rectangle bounds = regionSettings.resolve(region, screen);
        BufferedImage image = capture.capture(bounds);
        if (image == null) {
            throw new IllegalStateException("截屏失败: " + region.getKey());
        }
        return image;
    }

    /**
     * 解析并严格校验区域名（大小写不敏感，支持连字符/空格写法）。
     * 不能直接用 {@code CaptureRegion.from} —— 未知值它会静默回退全屏，
     * 标定工具必须对拼写错误 fail-fast。
     */
    private CaptureRegion parseRegion(String value, String caseName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("用例缺少 region: " + caseName);
        }
        String n = value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        for (CaptureRegion r : CaptureRegion.values()) {
            if (r.getKey().equalsIgnoreCase(n)) {
                return r;
            }
        }
        throw new IllegalArgumentException("未知 region '" + value
                + "'（可选值: FULL/SKILL_BAR/CHAR_STATUS/CHAR_SWITCH/CENTER/LEFT_HALF/RIGHT_HALF）: "
                + caseName);
    }

    // ═══════════════════════════════════════════════
    //  报告输出
    // ═══════════════════════════════════════════════

    /**
     * 区域截图保存到 config/scans/scan-<时间戳>-<区域>.png。
     *
     * @return 区域标识（如 SKILL_BAR）→ 截图文件路径
     */
    private Map<String, String> saveRegionImages(Map<CaptureRegion, BufferedImage> regionImages,
                                                 String runTs) {
        try {
            Files.createDirectories(SCANS_DIR);
            Map<String, String> saved = new LinkedHashMap<>();
            for (Map.Entry<CaptureRegion, BufferedImage> entry : regionImages.entrySet()) {
                Path file = SCANS_DIR.resolve(
                        "scan-" + runTs + "-" + entry.getKey().getKey() + ".png");
                ImageIO.write(entry.getValue(), "png", file.toFile());
                saved.put(entry.getKey().getKey(), file.toAbsolutePath().toString());
                log.info("区域截图已保存: {}", file);
            }
            return saved;
        } catch (Exception e) {
            throw new IllegalStateException("区域截图保存失败: " + e.getMessage(), e);
        }
    }

    /**
     * 组装报告。
     */
    private MatchScanReport buildReport(MatchScanCases.ScaleRange range,
                                        Map<String, String> savedImages, List<CaseResult> results) {
        Dimension screen = capture.getScreenSize();
        MatchScanReport report = new MatchScanReport();
        report.setScanTime(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        report.setScreenWidth(screen.width);
        report.setScreenHeight(screen.height);
        report.setScaleRange(range);
        report.setScaleStep(SCAN_SCALE_STEP);
        report.setRegionImages(savedImages);
        report.setResults(results);
        report.setSuggestion(buildSuggestion(results, range));
        return report;
    }

    /**
     * 报告写入 config/scans/scan-<时间戳>.json（与区域截图同一时间戳前缀）。
     */
    private void writeReport(MatchScanReport report, String runTs) {
        try {
            Files.createDirectories(SCANS_DIR);
            Path file = SCANS_DIR.resolve("scan-" + runTs + ".json");
            report.setReportFile(file.toAbsolutePath().toString());
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), report);
        } catch (Exception e) {
            throw new IllegalStateException("报告写入失败: " + e.getMessage(), e);
        }
    }

    /**
     * 删除临时文件（失败不影响扫描结果）。
     */
    private void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (Exception e) {
            log.debug("临时文件清理失败: {}", file, e);
        }
    }

    /**
     * 保留 3 位小数（消除浮点步进累积误差）。
     */
    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    /**
     * 单个缩放尺寸的匹配结果与耗时（同尺寸去重复用）。
     */
    private static class SizedMatch {
        final MatchResult result;
        final long ms;

        SizedMatch(MatchResult result, long ms) {
            this.result = result;
            this.ms = ms;
        }
    }
}
