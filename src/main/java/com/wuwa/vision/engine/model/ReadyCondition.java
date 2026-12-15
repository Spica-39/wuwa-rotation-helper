package com.wuwa.vision.engine.model;

import com.wuwa.vision.engine.enums.ReadyType;
import lombok.Data;

/**
 * 技能就绪检测条件。
 *
 * <p>用于检测技能是否可用（ready 状态）。
 * 当此条件满足时，悬浮窗显示该动作的提示。
 *
 * <p>支持的检测方式：
 * <ul>
 *   <li><b>ICON</b> — 图标模板匹配（支持多种策略）</li>
 * </ul>
 *
 * <p>支持的策略（strategy）：
 * <ul>
 *   <li>COLOR / COLOR_MASK — 颜色匹配</li>
 *   <li>WHITE_MASK — 白色遮罩匹配</li>
 *   <li>EDGE — 边缘匹配</li>
 *   <li>ENHANCED / SUPER_ENHANCED — 激发态匹配（需配合 excitedColor 参数）</li>
 * </ul>
 *
 * <pre>
 *   // 普通图标匹配
 *   {
 *     "type": "ICON",
 *     "file": "skill_ready_e.png",
 *     "mask": "skill_ready_e_mask.png",
 *     "region": "skill_bar",
 *     "threshold": 0.75,
 *     "strategy": "WHITE_MASK"
 *   }
 *
 *   // 激发态匹配
 *   {
 *     "type": "ICON",
 *     "file": "skill_ready_e.png",
 *     "mask": "skill_ready_e_mask.png",
 *     "region": "skill_bar",
 *     "threshold": 0.75,
 *     "strategy": "ENHANCED",
 *     "excitedColor": "FIRE"
 *   }
 * </pre>
 *
 * <p>注意：JSON 中出现未定义的字段会直接导致解析失败（fail-fast），便于及早发现拼写错误。
 */
@Data
public class ReadyCondition {

    /**
     * 检测类型
     */
    private ReadyType type;

    /**
     * 模板 BGR 图片文件名，对应 templates/ 下的图片（如 "skill_ready_e.png"）
     */
    private String file;

    /**
     * 模板 mask 蒙版文件名，对应 templates/ 下的黑白遮罩图（如 "skill_ready_e_mask.png"）。
     * <p>可空——EDGE 等不依赖蒙版的策略可以不配。
     */
    private String mask;

    /**
     * 截图区域名，如 "skill_bar"。
     * <p>为 null 时使用引擎当前区域（captureRegion）。
     */
    private String region;

    /**
     * 匹配阈值 (0, 1]。
     * <p>默认 -1 表示未设置，评估时回退到 yml 配置：strategy 对应的
     * {@code wuwa.vision.match.strategies.<策略>}，strategy 为空时用 {@code wuwa.vision.match.threshold}。
     */
    private double threshold = -1;

    /**
     * 匹配策略，如 COLOR_MASK / WHITE_MASK / EDGE / ENHANCED。
     * <p>为 null 或空时由 ImageMatcher 默认走 COMBINED 组合匹配。
     * <p>保持 String 而非枚举：ImageMatcher 接受字符串（含 COMBINED、大小写不敏感、
     * 未知值仅告警回退），改为枚举会让原本可加载的轴文件直接解析失败。
     */
    private String strategy;

    /**
     * 是否开启多尺度匹配，默认 true
     */
    private boolean multiScale = true;

    /**
     * 激发态属性颜色（ENHANCED / SUPER_ENHANCED 策略使用）。
     * <p>取值为 ExcitedColor 枚举名，如 "ICE"、"FIRE"、"THUNDER"。
     * <p>保持 String：引擎当前尚未将其传入匹配器，避免因大小写差异导致解析失败。
     */
    private String excitedColor;
}
