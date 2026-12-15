package com.wuwa.vision.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 鸣潮视觉助手 — 自定义配置。
 *
 * <p>绑定 {@code application.yml} 中 {@code wuwa.vision} 前缀下的所有属性。
 * Spring Boot 启动时自动校验并注入，IDE 提供自动补全。
 *
 * <h3>使用方式</h3>
 * <pre>{@code
 *   @Autowired
 *   private WuwaVisionProperties props;
 *
 *   double x = props.getOverlay().getXOffset();  // 悬浮窗距左边缘比例（0~1）
 * }</pre>
 *
 * <p>完整配置项参考 {@code application.yml}。
 */
@Data
@ConfigurationProperties(prefix = "wuwa.vision")
public class WuwaVisionProperties {

    /**
     * 悬浮窗相关配置。
     */
    private OverlayConfig overlay = new OverlayConfig();

    /**
     * 图像匹配相关配置。
     */
    private MatchConfig match = new MatchConfig();

    /**
     * 轴执行引擎相关配置。
     */
    private EngineConfig engine = new EngineConfig();

    // ═══════════════════════════════════════════════
    //  嵌套配置类
    // ═══════════════════════════════════════════════

    @Data
    public static class OverlayConfig {

        /**
         * 悬浮窗左边缘距屏幕左边缘的屏幕比例（0~1，左上角锚点，与 capture-regions 同一套约定）。
         * 默认 0.35，换分辨率保持相对位置。
         */
        private double xOffset = 0.35;

        /**
         * 悬浮窗上边缘距屏幕上边缘的屏幕比例（0~1，左上角锚点）。
         * 默认 0.75，增大则窗口下移。
         */
        private double yOffset = 0.75;

        /**
         * 悬浮窗整体透明度（0.0=全透明，1.0=不透明）。
         *
         * <p>注意：该值当前<b>不再参与绘制</b>。底座已改为完全不透明——半透明像素会被
         * DWM 逐帧重新混合，表现为鼠标进出网页控件时整窗闪一下（见
         * {@code OverlayWindow#renderPanelBase} 的说明）。此字段保留仅为兼容旧配置与 API。
         */
        private double opacity = 0.85;

        /**
         * 启动时是否显示悬浮窗（托盘勾选「轴展示面板」时落盘，重启还原）。默认显示。
         */
        private boolean visible = true;
    }


    @Data
    public static class MatchConfig {

        /**
         * 兜底默认置信度阈值（0.0~1.0）。
         * 策略键缺失、未识别策略或 strategy 为空时使用，0.78 在准确度和召回之间取得平衡。
         */
        private double threshold = 0.78;

        /**
         * 多尺度早停阈值（0.0~1.0）。0 = 关闭早停，遍历全部尺度取全局最佳。
         * 仅影响搜索性能，不影响最终判定。
         */
        private double earlyExit = 0.8;

        /**
         * 多尺度匹配参数（{@code multi-scale.*}，普通图片匹配用）。
         */
        private MultiScaleConfig multiScale = new MultiScaleConfig();

        /**
         * 分策略判定阈值（{@code wuwa.vision.match.strategies.*}）。
         */
        private StrategyConfig strategies = new StrategyConfig();

        /**
         * 按策略名解析置信度阈值。
         *
         * <p>策略名语义与 {@code ImageMatcher#match} 7 参入口（路径直读版）的分发一致：
         * <ul>
         *   <li>null/空/未知 → {@link #threshold}（兜底）</li>
         *   <li>{@code SUPER_ENHANCED} → combined（ImageMatcher 对其无分发，
         *       运行时回退 COMBINED 匹配，阈值跟着走）</li>
         *   <li>大小写不敏感，如 "white_mask" 与 "WHITE_MASK" 等价</li>
         * </ul>
         *
         * <p>注意：不处理连字符形式（如 {@code white-mask}）——那是 yml 键，
         * 绑定期已由 Spring relaxed binding 转换，运行时策略串一律为大写下划线。
         */
        public double thresholdFor(String strategy) {
            if (strategy == null || strategy.trim().isEmpty()) {
                return threshold;
            }
            switch (strategy.trim().toUpperCase()) {
                case "WHITE_MASK":
                    return strategies.getWhiteMask();
                case "COLOR_MASK":
                    return strategies.getColorMask();
                case "COMBINED":
                    return strategies.getCombined();
                case "COLOR":
                    return strategies.getColor();
                case "EDGE":
                    return strategies.getEdge();
                case "ENHANCED":
                    return strategies.getEnhanced();
                case "SUPER_ENHANCED":
                    return strategies.getCombined();
                default:
                    return threshold;
            }
        }
    }

    @Data
    public static class MultiScaleConfig {

        /**
         * WHITE_MASK 策略（技能图标白色遮罩匹配）的多尺度参数。
         */
        private ScaleProfile whiteMask = new ScaleProfile();

        /**
         * COLOR_MASK 策略（头像等带遮罩颜色匹配）的多尺度参数。
         */
        private ScaleProfile colorMask = new ScaleProfile();

        /**
         * 声骸（echo）模板的多尺度参数。声骸原图较大（如 256x256），
         * 缩放范围与普通模板分开配置。
         * 注意：匹配入口暂不携带模板类型，此组目前仅存配置；
         * 待匹配链路支持按模板类型区分后启用（此前声骸沿用 white-mask 组的范围）。
         */
        private ScaleProfile echo = new ScaleProfile();

        /**
         * 单组多尺度参数：搜索范围 [minScale, maxScale]，按 scaleStep 逐级缩放。
         */
        @Data
        public static class ScaleProfile {

            /**
             * 最小缩放比例。模板从该比例开始逐级放大搜索。
             */
            private double minScale = 0.2;

            /**
             * 最大缩放比例。
             */
            private double maxScale = 1.0;

            /**
             * 缩放步长。在精度和性能之间折中（0.01 = 每级放大 1%）。
             * 必须 > 0，否则匹配循环无法推进。
             */
            private double scaleStep = 0.01;
        }
    }

    @Data
    public static class StrategyConfig {

        /**
         * WHITE_MASK — 技能图标（白色遮罩）的判定阈值。
         */
        private double whiteMask = 0.78;

        /**
         * COLOR_MASK — 头像 / 编队检查的判定阈值。
         */
        private double colorMask = 0.74;

        /**
         * COMBINED — 组合匹配（颜色/白形 + 边缘取最优）的判定阈值。
         */
        private double combined = 0.78;

        /**
         * COLOR — 纯颜色匹配的判定阈值。
         */
        private double color = 0.78;

        /**
         * EDGE — 边缘匹配的判定阈值。
         */
        private double edge = 0.78;

        /**
         * ENHANCED — 激发态匹配的判定阈值。
         */
        private double enhanced = 0.78;
    }

    /**
     * 轴执行引擎配置（{@code wuwa.vision.engine.*}）。
     */
    @Data
    public static class EngineConfig {

        /**
         * tick 间隔（毫秒），默认 80。
         *
         * <p>引擎每拍做一次「截屏 + 一次匹配 + 一次状态推进」，相邻两拍之间等这么久。
         * 调度语义是 fixedDelay（上一拍跑完再等），所以
         * <b>实际周期 = 本值 + 单拍耗时</b>：
         * <ul>
         *   <li>技能 trigger 阶段单拍约 50ms → 周期约 130ms</li>
         *   <li>入场确认阶段单拍 150~600ms → 周期 230~680ms（此时本值影响很小）</li>
         * </ul>
         *
         * <p>调小能提升识别灵敏度，但匹配线程 CPU 占用按比例上升；调大会让每次状态跃迁
         * （ready → trigger）多等一拍。可调范围 [20, 1000]，超出会被
         * {@code RotationEngine} 夹紧并在日志中告警。改动在下次「开始执行轴」时生效。
         */
        private long tickIntervalMs = 80;

        /**
         * GONE 触发器需要连续确认的次数，默认 2（夹紧到 1~5）。
         *
         * <p>GONE 的语义是「图标看不见了 = 技能已释放」，但技能图标本身有渲染动画：
         * 出现时约 19 帧的渐显、随后约 20 帧的包裹光效，期间置信度会掉到阈值以下。
         * 单帧判定会把这种瞬态当成「已释放」，导致动作被提前推进、技能实际没按出去。
         *
         * <p>设为 2 表示：必须连续两次采样都判定「消失」，且两次间隔不小于
         * {@link #goneConfirmGapMs} 才推进；中间任意一帧重新匹配上就清零重数。
         * 代价是真实按键后多等约一拍（80~150ms）。设为 1 即恢复原来的单帧判定。
         */
        private int goneConfirmSamples = 2;

        /**
         * GONE 两次计入之间的最小间隔（毫秒），默认 100（夹紧到 0~1000）。
         *
         * <p>防止 tick 间隔调得很小时，两帧都落在同一个渲染瞬态里被当成两次确认；
         * 真实按键造成的图标消失通常持续数百毫秒，不受影响。
         */
        private long goneConfirmGapMs = 100;

        /**
         * 就绪后的 GONE 观察期（毫秒），默认 500（夹紧到 0~2000）。
         *
         * <p>技能图标从出现到画面稳定有一段渲染过程：先几帧渐显（此时已能被识别、ready 会通过），
         * 随后约 51 帧（120fps，约 425ms）被包裹光效逐渐覆盖再散开，期间置信度会从 0.8 掉到 0.3 左右。
         * 这段时间里「被光效盖住」和「技能真的被用掉」在画面上无法区分，因此就绪后
         * 本值时间内一律不做 GONE 判定（只采样、只打日志），等画面稳定后再开始消抖。
         *
         * <p>代价：真实按键若发生在观察期内，推进最多晚这么久；设为 0 关闭观察期。
         */
        private long goneGuardMs = 500;
    }
}
