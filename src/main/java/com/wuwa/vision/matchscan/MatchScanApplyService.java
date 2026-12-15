package com.wuwa.vision.matchscan;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wuwa.vision.config.MatchConfigService;
import com.wuwa.vision.config.WuwaVisionProperties;
import com.wuwa.vision.matchscan.model.MatchScanReport;
import com.wuwa.vision.matchscan.model.MatchScanReport.CaseResult;
import com.wuwa.vision.matchscan.model.MatchScanReport.ScalePoint;
import com.wuwa.vision.matchscan.model.MatchScanReport.Suggestion;
import com.wuwa.vision.vo.MatchScanApplyVO;
import com.wuwa.vision.vo.MatchScanApplyVO.CaseInfo;
import com.wuwa.vision.vo.MatchScanApplyVO.Group;
import com.wuwa.vision.vo.MatchScanApplyVO.ReportBrief;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 扫描报告回填服务 —— 读 {@code config/scans/scan-*.json}，按两步规则算出紧凑的
 * multi-scale 范围，回填 {@code config/match-settings.json} 并内存即时生效。
 *
 * <p><b>两步范围规则：</b>
 * <ol>
 *   <li><b>strategies 过滤</b>：逐用例、逐尺度用报告里的 {@code threshold}
 *       （= 扫描时的 {@code thresholdFor(strategy)}，即 strategies 节点值）卡阈值，
 *       取以峰值为中心、连续 conf ≥ 阈值的"过阈平台"；各用例平台取并集。
 *       平台外的尺度运行时必然不过阈，放进范围只会白扫。</li>
 *   <li><b>cap 限宽</b>：平台并集超过 {@code maxSteps}（默认 10 步）时滑窗收紧，
 *       硬约束"所有用例峰值必须落在窗口内"，目标为窗口内过阈置信度总量最大化 ——
 *       纯速度约束，牺牲的只是部分"能命中但非峰值"的尺度。</li>
 * </ol>
 *
 * <p><b>只动 multi-scale 节</b>：threshold / early-exit / strategies 一律不写
 * （落盘走 {@link MatchConfigService#save}，其白名单本就不含这三类键之外的改动，
 * 本服务只提交 multi-scale.* 的 9 个键）。
 *
 * <p><b>不回填的情形：</b>
 * <ul>
 *   <li>峰值触及扫描边界（suggestion.warning 非空）；</li>
 *   <li>expect=match 但峰值未达阈值（passed=false）——低置信度噪声峰不得写入；</li>
 *   <li>组内没有任何过了阈值的 expect=match 用例。</li>
 * </ul>
 */
@Slf4j
@Service
public class MatchScanApplyService {

    /**
     * 扫描报告目录（工作目录下，同 {@link MatchScanService} 的输出目录）。
     */
    private static final Path SCANS_DIR = Paths.get("config", "scans");

    /**
     * 范围宽度上限（静态常量，不开放给调用方）：含首尾的尺度数。
     * 10 步 @ 0.01 = 0.10 的尺度跨度 —— 再宽就明显拖慢逐尺度扫描。
     * 要更紧/更松直接改这里。
     */
    private static final int MAX_STEPS = 10;

    /**
     * 最小尺度下限，与 MatchScanService.SUGGEST_MIN_FLOOR 一致。
     */
    private static final double MIN_SCALE_FLOOR = 0.05;

    /**
     * 分组回填顺序（与 match-settings.json multi-scale 节的键序一致）。
     */
    private static final String[] GROUPS = {"white-mask", "color-mask", "echo"};

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final MatchConfigService matchConfig;
    private final WuwaVisionProperties props;

    @Autowired
    public MatchScanApplyService(MatchConfigService matchConfig, WuwaVisionProperties props) {
        this.matchConfig = matchConfig;
        this.props = props;
    }

    // ═══════════════════════════════════════════════
    //  报告列表
    // ═══════════════════════════════════════════════

    /**
     * 列出 config/scans/ 下可用的扫描报告（按修改时间倒序）。
     */
    public List<ReportBrief> listReports() {
        List<ReportBrief> out = new ArrayList<>();
        if (!Files.isDirectory(SCANS_DIR)) {
            return out;
        }
        try (Stream<Path> stream = Files.list(SCANS_DIR)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
                    .forEach(p -> out.add(toBrief(p)));
        } catch (IOException e) {
            log.warn("列出扫描报告失败: {}", e.getMessage());
        }
        return out;
    }

    private ReportBrief toBrief(Path p) {
        ReportBrief brief = new ReportBrief()
                .setName(p.getFileName().toString())
                .setLastModified(Instant.ofEpochMilli(p.toFile().lastModified()).toString())
                .setSizeBytes(p.toFile().length());
        try {
            JsonNode root = MAPPER.readTree(Files.readAllBytes(p));
            JsonNode t = root.get("scanTime");
            if (t != null && t.isTextual()) {
                brief.setScanTime(t.asText());
            }
        } catch (IOException e) {
            // 解析失败只影响 scanTime 展示，条目仍返回
        }
        return brief;
    }

    // ═══════════════════════════════════════════════
    //  计算 + 回填
    // ═══════════════════════════════════════════════

    /**
     * 按 config/scans/ 下<b>最新</b>的扫描报告计算并（write 时）回填 multi-scale。
     * 报告与宽度上限都不需要调用方指定（见 {@link #MAX_STEPS}）。
     *
     * @param write true = 落盘并内存生效；false（默认）= 仅计算不写
     * @throws IllegalArgumentException 没有报告/报告解析失败
     * @throws IllegalStateException    没有可回填的分组
     * @throws IOException              match-settings.json 写入失败（原文件不被破坏）
     */
    public MatchScanApplyVO apply(boolean write) throws IOException {
        int cap = MAX_STEPS;
        Path reportPath = resolveReport();
        MatchScanReport report = readReport(reportPath);
        double step = report.getScaleStep() > 0 ? report.getScaleStep() : 0.01;

        int rangeLoIdx = toIdx(rangeMin(report), step);
        int rangeHiIdx = toIdx(rangeMax(report), step);

        // 结果按固定分组序组织
        Map<String, List<CaseResult>> byGroup = new LinkedHashMap<>();
        for (String g : GROUPS) {
            byGroup.put(g, new ArrayList<CaseResult>());
        }
        List<String> globalWarnings = new ArrayList<>();
        if (report.getResults() == null || report.getResults().isEmpty()) {
            throw new IllegalArgumentException("扫描报告没有 results: " + reportPath.getFileName());
        }
        for (CaseResult r : report.getResults()) {
            String group = groupOf(r.getType(), r.getStrategy());
            if (group == null) {
                globalWarnings.add("用例 [" + r.getName() + "] 类型/策略不支持: "
                        + r.getType() + "/" + r.getStrategy());
                continue;
            }
            byGroup.get(group).add(r);
        }

        List<Group> groups = new ArrayList<>();
        for (String g : GROUPS) {
            groups.add(computeGroup(g, byGroup.get(g), report, step, cap, rangeLoIdx, rangeHiIdx));
        }
        if (!globalWarnings.isEmpty()) {
            // 全局告警挂到第一个已计算组，保证调用方看得到（无组时直接抛错）
            Group first = groups.stream().filter(Group::isComputed).findFirst().orElse(null);
            if (first != null) {
                first.getWarnings().addAll(globalWarnings);
            } else {
                globalWarnings.forEach(log::warn);
            }
        }

        MatchScanApplyVO vo = new MatchScanApplyVO()
                .setReportFile(reportPath.getFileName().toString())
                .setScanTime(report.getScanTime())
                .setMaxSteps(cap)
                .setGroups(groups);

        if (!write) {
            vo.setStatus("computed").setDryRun(true);
            log.info("扫描报告回填（只算不写）: {} — 计算完成，未落盘", reportPath.getFileName());
            return vo;
        }

        Map<String, Object> updates = new LinkedHashMap<>();
        for (Group g : groups) {
            if (!g.isComputed()) {
                continue;
            }
            updates.put("multi-scale." + g.getGroup() + ".min-scale", g.getNewMin());
            updates.put("multi-scale." + g.getGroup() + ".max-scale", g.getNewMax());
            if (g.getNewStep() != null && g.getNewStep() > 0) {
                updates.put("multi-scale." + g.getGroup() + ".scale-step", g.getNewStep());
            }
        }
        if (updates.isEmpty()) {
            // VO 在抛错时带不走，把各组 warnings 拼进异常消息，调用方/面板才看得到具体原因
            // 每条原因独占一行（面板按 \n 折行展示在结果区）
            String reasons = groups.stream()
                    .flatMap(g -> g.getWarnings() == null
                            ? Stream.<String>empty() : g.getWarnings().stream())
                    .distinct()
                    .collect(Collectors.joining("\n"));
            throw new IllegalStateException("没有可回填的分组"
                    + (reasons.isEmpty() ? "" : "：\n" + reasons));
        }

        // 1. 落盘（白名单校验在 save 内；失败原文件不被破坏）
        matchConfig.save(updates);
        // 2. 内存即时生效（ImageMatcher 持有 props.getMatch() 同一实例）
        for (Group g : groups) {
            if (!g.isComputed()) {
                continue;
            }
            WuwaVisionProperties.MultiScaleConfig.ScaleProfile p = profileOf(g.getGroup());
            p.setMinScale(g.getNewMin());
            p.setMaxScale(g.getNewMax());
            if (g.getNewStep() != null && g.getNewStep() > 0) {
                p.setScaleStep(g.getNewStep());
            }
        }
        vo.setStatus("applied").setDryRun(false);
        log.info("扫描报告回填完成: {} → match-settings.json multi-scale {}",
                reportPath.getFileName(), updates);
        return vo;
    }

    // ═══════════════════════════════════════════════
    //  单组计算：strategies 平台并集 + cap 滑窗
    // ═══════════════════════════════════════════════

    /**
     * 计算单个分组的回填范围。
     *
     * @param group      分组键（white-mask / color-mask / echo）
     * @param results    该组的扫描结果
     * @param report     报告（用于读 suggestion 边界警示）
     * @param step       扫描步进
     * @param cap        宽度上限（步数，含首尾）
     * @param rangeLoIdx 扫描范围下界（步进索引）
     * @param rangeHiIdx 扫描范围上界（步进索引）
     */
    private Group computeGroup(String group, List<CaseResult> results, MatchScanReport report,
                               double step, int cap, int rangeLoIdx, int rangeHiIdx) {
        Group g = new Group()
                .setGroup(group)
                .setTargetConfig(targetConfigOf(group));
        WuwaVisionProperties.MultiScaleConfig.ScaleProfile old = profileOf(group);
        g.setOldMin(old.getMinScale()).setOldMax(old.getMaxScale()).setOldStep(old.getScaleStep());

        List<String> warnings = new ArrayList<>();
        g.setWarnings(warnings);
        List<CaseInfo> caseInfos = new ArrayList<>();
        g.setCases(caseInfos);

        List<CaseBand> bands = new ArrayList<>();
        boolean blocked = false;

        for (CaseResult r : results) {
            String expect = r.getExpect() == null ? "" : r.getExpect().trim().toLowerCase(Locale.ROOT);
            if ("no-match".equals(expect)) {
                warnings.add("用例 [" + r.getName() + "] expect=no-match，不参与范围计算");
                continue;
            }
            if (!expect.isEmpty() && !"match".equals(expect)) {
                warnings.add("用例 [" + r.getName() + "] expect 值非法: " + r.getExpect());
                continue;
            }
            if (r.getCurve() == null || r.getCurve().isEmpty() || r.getBest() == null) {
                warnings.add("用例 [" + r.getName() + "] 缺少曲线数据，无法覆盖其峰值");
                blocked = true;
                continue;
            }

            // 峰值触及扫描边界的组不可信（真实峰值可能在范围外）
            Suggestion sug = suggestionOf(report, r.getType(), r.getStrategy());
            if (sug != null && sug.getWarning() != null && !sug.getWarning().trim().isEmpty()) {
                warnings.add("用例 [" + r.getName() + "] " + sug.getWarning());
                blocked = true;
            }

            // 阈值与运行时同源：报告里记的就是扫描时的 thresholdFor(strategy)
            double threshold = r.getThreshold() > 0
                    ? r.getThreshold()
                    : props.getMatch().thresholdFor(r.getStrategy());

            CaseBand band = buildBand(r, threshold, step);

            CaseInfo info = new CaseInfo()
                    .setName(band.name)
                    .setType(band.type)
                    .setStrategy(band.strategy)
                    .setPassed(band.passed)
                    .setThreshold(band.threshold)
                    .setPeakScale(band.peakScale)
                    .setPeakConfidence(band.peakConf)
                    .setPlateauMin(scaleAt(band.loIdx, step))
                    .setPlateauMax(scaleAt(band.hiIdx, step))
                    .setNote(band.note);
            caseInfos.add(info);

            // expect=match 但峰值未过阈（passed=false）：曲线最高点都到不了运行时阈值，
            // 说明截图/模板对不上或场景不对——该点不能当真实峰值写进 multi-scale，
            // 否则会把噪声峰回填成范围（历史问题：低置信度报告也曾落盘）。
            if (band.peakConf < threshold || !band.passed) {
                warnings.add(String.format(Locale.ROOT,
                        "用例 [%s] 峰值 %.4f 未达阈值 %.2f（passed=false），不参与回填",
                        r.getName(), band.peakConf, threshold));
                continue;
            }
            bands.add(band);
        }

        if (bands.isEmpty()) {
            warnings.add(caseInfos.isEmpty()
                    ? "组内无可用的 expect=match 用例"
                    : "组内 expect=match 用例峰值均未达阈值，不回填（范围不可信）");
            return g;
        }

        // ── 第 1 步：平台并集（strategies 过滤后的原始范围）──
        int unionLo = Integer.MAX_VALUE;
        int unionHi = Integer.MIN_VALUE;
        int peakLo = Integer.MAX_VALUE;
        int peakHi = Integer.MIN_VALUE;
        for (CaseBand b : bands) {
            unionLo = Math.min(unionLo, b.loIdx);
            unionHi = Math.max(unionHi, b.hiIdx);
            peakLo = Math.min(peakLo, b.peakIdx);
            peakHi = Math.max(peakHi, b.peakIdx);
        }
        int unionSteps = unionHi - unionLo + 1;
        g.setPlateauMin(scaleAt(unionLo, step))
                .setPlateauMax(scaleAt(unionHi, step))
                .setPlateauSteps(unionSteps);

        // ── 第 2 步：cap 限宽 ──
        int finalLo;
        int finalHi;
        boolean capped = false;
        if (unionSteps <= cap) {
            finalLo = unionLo;
            finalHi = unionHi;
        } else if (peakHi - peakLo + 1 > cap) {
            // 峰值跨度本身超上限 → 退化为峰值并集，保命中优先
            finalLo = peakLo;
            finalHi = peakHi;
            capped = true;
            warnings.add("峰值跨度 " + (peakHi - peakLo + 1) + " 步超过上限 " + cap
                    + " 步，无法收紧，仅保留峰值并集 [" + scaleAt(finalLo, step) + ", "
                    + scaleAt(finalHi, step) + "]");
        } else {
            finalLo = slideWindow(bands, peakLo, peakHi, cap, rangeLoIdx, rangeHiIdx, step);
            finalHi = finalLo + cap - 1;
            capped = true;
            warnings.add("平台并集 " + unionSteps + " 步超过上限 " + cap + " 步，已滑窗收紧为 ["
                    + scaleAt(finalLo, step) + ", " + scaleAt(finalHi, step)
                    + "]（丢弃平台内 " + countOutside(unionLo, unionHi, finalLo, finalHi)
                    + " 个非必要尺度，全部用例峰值仍保留）");
        }

        // 下限地板 + 范围钳制
        finalLo = Math.max(finalLo, toIdx(MIN_SCALE_FLOOR, step));
        finalLo = Math.max(finalLo, rangeLoIdx);
        finalHi = Math.min(finalHi, rangeHiIdx);
        if (finalHi < finalLo) {
            warnings.add("扫描范围与下限冲突，无法给出有效区间");
            return g;
        }

        double newMin = scaleAt(finalLo, step);
        double newMax = scaleAt(finalHi, step);
        g.setNewMin(newMin)
                .setNewMax(newMax)
                .setNewStep(reportStep(report))
                .setSteps(finalHi - finalLo + 1)
                .setCapped(capped);
        // blocked（边界警示等）时 new* 仍给出供参考，但 computed=false 不回填
        g.setComputed(!blocked);
        if (blocked) {
            warnings.add("该组不回填（范围不可信），请扩大 match-cases.json 的 scaleRange 后重扫");
        }
        return g;
    }

    /**
     * 单用例：找以峰值为中心、连续 conf ≥ threshold 的过阈平台。
     * 峰值本身不过阈（passed=false）时平台退化为峰值单点，仅保峰值。
     */
    private CaseBand buildBand(CaseResult r, double threshold, double step) {
        List<ScalePoint> curve = r.getCurve();
        int bestIdx = 0;
        for (int i = 1; i < curve.size(); i++) {
            if (curve.get(i).getConfidence() > curve.get(bestIdx).getConfidence()) {
                bestIdx = i;
            }
        }
        ScalePoint best = curve.get(bestIdx);
        double peakConf = best.getConfidence();

        CaseBand b = new CaseBand();
        b.name = r.getName();
        b.type = r.getType();
        b.strategy = r.getStrategy();
        b.passed = r.isPassed();
        b.threshold = threshold;
        b.peakScale = best.getScale();
        b.peakConf = peakConf;
        b.peakIdx = toIdx(best.getScale(), step);

        if (peakConf < threshold) {
            b.loIdx = b.peakIdx;
            b.hiIdx = b.peakIdx;
            b.bandPoints.add(best);
            b.note = "峰值 " + String.format(Locale.ROOT, "%.4f", peakConf)
                    + " 低于阈值 " + String.format(Locale.ROOT, "%.2f", threshold)
                    + "（未过阈），不参与回填";
            return b;
        }

        int lo = bestIdx;
        int hi = bestIdx;
        while (lo > 0 && curve.get(lo - 1).getConfidence() >= threshold) {
            lo--;
        }
        while (hi < curve.size() - 1 && curve.get(hi + 1).getConfidence() >= threshold) {
            hi++;
        }
        b.loIdx = toIdx(curve.get(lo).getScale(), step);
        b.hiIdx = toIdx(curve.get(hi).getScale(), step);
        b.bandPoints.addAll(curve.subList(lo, hi + 1));
        return b;
    }

    /**
     * cap 滑窗：在"窗口必须罩住全部峰值、不越扫描范围"的候选里，
     * 取窗口内过阈置信度总量最大的窗口；并列时取窗口中心最贴近峰值中点者。
     *
     * @return 窗口下界（步进索引），窗口 = [返回值, 返回值 + cap - 1]
     */
    private int slideWindow(List<CaseBand> bands, int peakLo, int peakHi,
                            int cap, int rangeLoIdx, int rangeHiIdx, double step) {
        int span = cap - 1;
        int loMin = Math.max(rangeLoIdx, peakHi - span);
        int loMax = Math.min(peakLo, rangeHiIdx - span);
        if (loMin > loMax) {
            // 钳制后无合法窗口（极端：峰值贴扫描边界）→ 直接用峰值并集
            return peakLo;
        }
        double peakMid = (peakLo + peakHi) / 2.0;
        int bestLo = loMin;
        double bestScore = -1;
        double bestDist = Double.MAX_VALUE;
        for (int lo = loMin; lo <= loMax; lo++) {
            int hi = lo + span;
            double score = 0;
            for (CaseBand b : bands) {
                for (ScalePoint p : b.bandPoints) {
                    int idx = toIdx(p.getScale(), step);
                    if (idx >= lo && idx <= hi) {
                        score += p.getConfidence();
                    }
                }
            }
            double dist = Math.abs((lo + hi) / 2.0 - peakMid);
            if (score > bestScore + 1e-9 || (Math.abs(score - bestScore) <= 1e-9 && dist < bestDist)) {
                bestScore = score;
                bestDist = dist;
                bestLo = lo;
            }
        }
        return bestLo;
    }

    private static int countOutside(int unionLo, int unionHi, int winLo, int winHi) {
        int total = unionHi - unionLo + 1;
        int inside = Math.max(0, Math.min(unionHi, winHi) - Math.max(unionLo, winLo) + 1);
        return total - inside;
    }

    // ═══════════════════════════════════════════════
    //  工具
    // ═══════════════════════════════════════════════

    /**
     * 用例 → 回填分组：ECHO 单独一组；其余按策略走 white-mask / color-mask。
     * 与报告 suggestion.targetConfig 的分组语义一致。
     */
    private static String groupOf(String type, String strategy) {
        String t = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        String s = strategy == null ? "" : strategy.trim().toUpperCase(Locale.ROOT);
        if ("ECHO".equals(t)) {
            return "echo";
        }
        if ("WHITE_MASK".equals(s)) {
            return "white-mask";
        }
        if ("COLOR_MASK".equals(s)) {
            return "color-mask";
        }
        return null;
    }

    private static String targetConfigOf(String group) {
        return "multi-scale." + group + ".min-scale / multi-scale." + group + ".max-scale";
    }

    private static Suggestion suggestionOf(MatchScanReport report, String type, String strategy) {
        if (report.getSuggestion() == null || type == null || strategy == null) {
            return null;
        }
        Map<String, Suggestion> byStrategy = report.getSuggestion().get(
                type.trim().toUpperCase(Locale.ROOT));
        if (byStrategy == null) {
            return null;
        }
        return byStrategy.get(strategy.trim().toUpperCase(Locale.ROOT));
    }

    private WuwaVisionProperties.MultiScaleConfig.ScaleProfile profileOf(String group) {
        WuwaVisionProperties.MultiScaleConfig ms = props.getMatch().getMultiScale();
        if ("color-mask".equals(group)) {
            return ms.getColorMask();
        }
        if ("echo".equals(group)) {
            return ms.getEcho();
        }
        return ms.getWhiteMask();
    }

    /**
     * 取 config/scans/ 下修改时间最新的报告；目录缺失/没有报告直接抛 400 语义的异常。
     */
    private Path resolveReport() {
        if (!Files.isDirectory(SCANS_DIR)) {
            throw new IllegalArgumentException("扫描报告目录不存在: " + SCANS_DIR.toAbsolutePath());
        }
        Path latest;
        try (Stream<Path> stream = Files.list(SCANS_DIR)) {
            latest = stream
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .max(Comparator.comparingLong((Path p) -> p.toFile().lastModified()))
                    .orElse(null);
        } catch (IOException e) {
            throw new IllegalArgumentException("扫描报告目录读取失败: " + e.getMessage());
        }
        if (latest == null) {
            throw new IllegalArgumentException("config/scans/ 下没有扫描报告，请先执行标定扫描");
        }
        return latest;
    }

    private MatchScanReport readReport(Path p) {
        try {
            return MAPPER.readValue(Files.readAllBytes(p), MatchScanReport.class);
        } catch (IOException e) {
            throw new IllegalArgumentException("扫描报告解析失败: " + p.getFileName()
                    + " — " + e.getMessage());
        }
    }

    private static double rangeMin(MatchScanReport report) {
        return report.getScaleRange() != null && report.getScaleRange().getMinScale() > 0
                ? report.getScaleRange().getMinScale() : 0.2;
    }

    private static double rangeMax(MatchScanReport report) {
        return report.getScaleRange() != null && report.getScaleRange().getMaxScale() > 0
                ? report.getScaleRange().getMaxScale() : 1.0;
    }

    private static double reportStep(MatchScanReport report) {
        return report.getScaleStep() > 0 ? round4(report.getScaleStep()) : 0.01;
    }

    /**
     * 尺度 → 步进索引（0.01 步进下 0.34 → 34），四舍五入消浮点误差。
     */
    private static int toIdx(double scale, double step) {
        double s = step > 0 ? step : 0.01;
        return (int) Math.round(scale / s);
    }

    /**
     * 步进索引 → 尺度值（回到 0.01 网格）。
     */
    private static double scaleAt(int idx, double step) {
        double s = step > 0 ? step : 0.01;
        return round4(idx * s);
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    /**
     * 单用例的平台信息（平台在步进索引域表达，便于窗口滑动与钳制）。
     */
    private static final class CaseBand {
        String name;
        String type;
        String strategy;
        boolean passed;
        double threshold;
        double peakScale;
        double peakConf;
        int peakIdx;
        /**
         * 过阈平台下界（索引）；峰值不过阈时 = peakIdx。
         */
        int loIdx;
        /**
         * 过阈平台上界（索引）；峰值不过阈时 = peakIdx。
         */
        int hiIdx;
        String note;
        /**
         * 平台内的尺度点（滑窗打分用）；峰值不过阈时为包含峰值的单点。
         */
        List<ScalePoint> bandPoints = new ArrayList<>();
    }
}
