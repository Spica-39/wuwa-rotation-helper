package com.wuwa.vision.recognition.enums;

import com.wuwa.vision.recognition.model.DetectedColor;
import com.wuwa.vision.recognition.model.HueDistribution;
import lombok.Getter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * 激发态属性颜色枚举。
 *
 * <p>对应游戏中不同角色的属性颜色，用于激发态检测时标识边框颜色。
 * 基于 HSV 色彩空间进行分类，以 Hue（色相）作为主要判断依据。
 *
 * <h3>简化设计</h3>
 * <ul>
 *   <li>Hue 是属性颜色的决定性因素，用于匹配</li>
 *   <li>Saturation/Value 仅做有效性过滤（排除灰色、黑色、白色）</li>
 *   <li>使用简单的色相距离而非复杂的加权评分</li>
 * </ul>
 */
@Getter
public enum ExcitedColor {

    /**
     * 火属性 - 红色系 (H: 0~15)
     */
    FIRE("火", "红色", new int[][]{{0, 15}}),
    
    /**
     * 光属性 - 黄色系 (H: 35~75)
     */
    LIGHT("光", "黄色", new int[][]{{16, 30}}),
    
    /**
     * 风属性 - 绿色系 (H: 75~105)
     */
    WIND("风", "绿色", new int[][]{{72, 90}}),
    
    /**
     * 冰属性 - 蓝色系 (H: 75~105)
     */
    ICE("冰", "蓝色", new int[][]{{91, 109}}),
    
    /**
     * 雷属性 - 紫色系 (H: 135~165)
     */
    THUNDER("雷", "紫色", new int[][]{{130, 140}}),

    /**
     * 未知属性
     */
    UNKNOWN("未知", "未知", new int[][]{});

    // ═══════════════════════════════════════════════
    //  检测阈值（集中定义，方便调参）
    // ═══════════════════════════════════════════════

    /**
     * 最低饱和度：低于此值视为灰色/白色，无效
     */
    private static final double MIN_SATURATION = 60.0;

    /**
     * 最低明度：低于此值视为黑色，无效
     */
    private static final double MIN_VALUE = 80.0;

    /**
     * 最大允许 Hue 距离：超过此值认为不匹配（OpenCV H 范围 0~179）
     */
    private static final double MAX_HUE_DISTANCE = 25.0;

    // ═══════════════════════════════════════════════
    //  实例属性
    // ═══════════════════════════════════════════════

    /**
     * 属性名称（如 "火"、"风"）
     */
    private final String element;

    /**
     * 颜色中文名（如 "红色"、"绿色"）
     */
    private final String colorName;

    /**
     * Hue 范围数组，每个元素为 {min, max}（OpenCV H: 0~179）。
     * <p>支持多段范围，如火属性需要 [0,15] 和 [165,179] 两段。
     */
    private final int[][] hueRanges;

    ExcitedColor(String element, String colorName, int[][] hueRanges) {
        this.element = element;
        this.colorName = colorName;
        this.hueRanges = hueRanges;
    }

    // ═══════════════════════════════════════════════
    //  核心方法
    // ═══════════════════════════════════════════════

    /**
     * 计算给定 Hue 到此属性范围的最小环状距离。
     *
     * <p>返回 0 表示在范围内，值越大表示距离越远。
     * 处理跨 0° 的情况（如火属性的 [165,179] 和 [0,15]）。
     *
     * @param meanH Hue 均值 (0~179)
     * @return 最小环状距离
     */
    public double hueDistance(double meanH) {
        double minDistance = Double.MAX_VALUE;
        for (int[] range : hueRanges) {
            double dist = circularHueDistance(meanH, range[0], range[1]);
            minDistance = Math.min(minDistance, dist);
        }
        return minDistance;
    }

    /**
     * 计算 Hue 的环状距离（处理跨 0° 情况）。
     */
    private static double circularHueDistance(double meanH, int rangeMin, int rangeMax) {
        if (rangeMin <= rangeMax) {
            // 普通范围 [min, max]
            if (meanH >= rangeMin && meanH <= rangeMax) {
                return 0;
            }
            return Math.min(Math.abs(meanH - rangeMin), Math.abs(meanH - rangeMax));
        } else {
            // 跨 0 的范围（如 [165, 179]，实际包含 165~179 和 0~15）
            if (meanH >= rangeMin || meanH <= rangeMax) {
                return 0;
            }
            return Math.min(Math.abs(meanH - rangeMin), Math.abs(meanH - rangeMax));
        }
    }

    // ═══════════════════════════════════════════════
    //  静态检测方法
    // ═══════════════════════════════════════════════

    /**
     * 获取带属性名称的完整标识（如 "红色-火"）。
     */
    public String getDisplayName() {
        return colorName + "-" + element;
    }

    /**
     * 是否为有效属性（非未知）。
     */
    public boolean isKnown() {
        return this != UNKNOWN;
    }

    // ═══════════════════════════════════════════════
    //  多颜色范围聚合检测
    // ═══════════════════════════════════════════════

    /**
     * 最小占比：低于总像素 5% 的颜色团视为噪声
     */
    private static final double MIN_COLOR_RATIO = 0.05;

    /**
     * 策略合并间距：色相范围间距 ≤10 的策略归为同一个颜色团
     */
    private static final int CLUSTER_GAP = 10;

    /**
     * 颜色团：若干相邻策略合并后的聚合单元。
     */
    private static class ColorCluster {
        /**
         * 团内包含的策略
         */
        final List<ExcitedColor> strategies = new ArrayList<>();
        /**
         * 合并后的色相范围列表
         */
        final List<int[]> mergedRanges = new ArrayList<>();

        void addStrategy(ExcitedColor ec) {
            strategies.add(ec);
            for (int[] range : ec.getHueRanges()) {
                mergedRanges.add(range);
            }
        }

        /**
         * 判断一个策略的范围是否与本团有重叠或间距 ≤ gap
         */
        boolean overlapsWith(ExcitedColor ec, int gap) {
            for (int[] newRange : ec.getHueRanges()) {
                for (int[] existing : mergedRanges) {
                    if (rangesOverlapOrClose(existing, newRange, gap)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean rangesOverlapOrClose(int[] a, int[] b, int gap) {
            int overlap = Math.min(a[1], b[1]) - Math.max(a[0], b[0]);
            return overlap >= -gap;
        }
    }

    /**
     * 基于直方图的多颜色范围聚合检测。
     *
     * <p>流程：
     * <ol>
     *   <li>将策略按色相范围聚类（范围重叠或间距 ≤10 的归为一团）</li>
     *   <li>遍历 180 bin，每个 bin 归入最近的策略所属颜色团</li>
     *   <li>每个颜色团计算总像素占比、加权平均色相</li>
     *   <li>占比 ≥5% 的团作为结果返回</li>
     * </ol>
     *
     * @param dist   Hue 直方图数据
     * @param filter 限定的颜色策略集合，null 或空表示匹配所有策略
     * @return 按像素占比降序排列的检测结果；无有效团则返回空列表
     */
    public static List<DetectedColor> detectMulti(HueDistribution dist, Set<ExcitedColor> filter) {
        if (dist == null || dist.getTotalPixels() == 0) {
            return Collections.emptyList();
        }

        // 有效性检查：饱和度（排除灰色/白色）
        if (dist.getMeanS() < MIN_SATURATION) {
            return Collections.emptyList();
        }

        // 有效性检查：明度（排除黑色）
        if (dist.getMeanV() < MIN_VALUE) {
            return Collections.emptyList();
        }

        // ── 第 1 步：构建颜色团 ──
        boolean hasFilter = filter != null && !filter.isEmpty();
        List<ColorCluster> clusters = buildClusters(hasFilter ? filter : null);

        // ── 第 2 步：遍历 bin，分配到颜色团并聚合 ──
        int[] hHist = dist.getHistogram();
        int totalPixels = dist.getTotalPixels();

        // 每个团的聚合数据：{总像素, 加权色相和}
        long[] clusterPixels = new long[clusters.size()];
        double[] clusterHueSum = new double[clusters.size()];

        for (int h = 0; h < 180; h++) {
            int pixels = hHist[h];
            if (pixels == 0) continue;

            // 找最近的策略（受限于 filter）
            ExcitedColor bestColor = UNKNOWN;
            double bestDist = Double.MAX_VALUE;
            for (ExcitedColor ec : values()) {
                if (ec == UNKNOWN) continue;
                if (hasFilter && !filter.contains(ec)) continue;
                double d = ec.hueDistance(h);
                if (d < bestDist) {
                    bestDist = d;
                    bestColor = ec;
                }
            }

            // 距离 > MAX_HUE_DISTANCE 的 bin 视为噪声，跳过
            if (bestDist > MAX_HUE_DISTANCE) continue;

            // 找该策略所属的颜色团
            for (int ci = 0; ci < clusters.size(); ci++) {
                if (clusters.get(ci).strategies.contains(bestColor)) {
                    clusterPixels[ci] += pixels;
                    clusterHueSum[ci] += (double) h * pixels;
                    break;
                }
            }
        }

        // ── 第 3 步：生成结果 ──
        List<DetectedColor> results = new ArrayList<>();
        for (int ci = 0; ci < clusters.size(); ci++) {
            double ratio = (double) clusterPixels[ci] / totalPixels;
            if (ratio < MIN_COLOR_RATIO) continue;

            ColorCluster cluster = clusters.get(ci);
            double meanH = clusterHueSum[ci] / clusterPixels[ci];

            // 代表策略：团内像素最多的那个
            ExcitedColor representative = cluster.strategies.get(0);
            long bestPixels = 0;
            for (ExcitedColor ec : cluster.strategies) {
                long ecPixels = 0;
                for (int[] range : ec.getHueRanges()) {
                    for (int h = range[0]; h <= Math.min(range[1], 179); h++) {
                        ecPixels += hHist[h];
                    }
                }
                if (ecPixels > bestPixels) {
                    bestPixels = ecPixels;
                    representative = ec;
                }
            }

            results.add(new DetectedColor(representative, meanH, ratio, 1.0));
        }

        // 按占比降序
        results.sort((a, b) -> Double.compare(b.getRatio(), a.getRatio()));
        return results;
    }

    /**
     * 将策略按色相范围聚类：范围重叠或间距 ≤ CLUSTER_GAP 的归为同一个颜色团。
     *
     * @param filter 限定的策略集合，null 表示不限制
     */
    private static List<ColorCluster> buildClusters(Set<ExcitedColor> filter) {
        List<ColorCluster> clusters = new ArrayList<>();
        for (ExcitedColor ec : values()) {
            if (ec == UNKNOWN || ec.hueRanges.length == 0) continue;
            if (filter != null && !filter.contains(ec)) continue;

            boolean merged = false;
            for (ColorCluster cluster : clusters) {
                if (cluster.overlapsWith(ec, CLUSTER_GAP)) {
                    cluster.addStrategy(ec);
                    merged = true;
                    break;
                }
            }
            if (!merged) {
                ColorCluster newCluster = new ColorCluster();
                newCluster.addStrategy(ec);
                clusters.add(newCluster);
            }
        }
        return clusters;
    }
}
