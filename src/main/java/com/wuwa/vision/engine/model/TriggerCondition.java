package com.wuwa.vision.engine.model;

import com.wuwa.vision.engine.enums.TriggerType;
import lombok.Data;

/**
 * 触发条件。
 *
 * <p>用于检测技能是否已使用（触发状态）。
 * 当此条件满足时，推进到下一个动作。
 *
 * <p>支持的检测方式：
 * <ul>
 *   <li><b>ICON</b> — 图标模板匹配（图标出现，支持多种策略包括 ENHANCED）</li>
 *   <li><b>GONE</b> — 图标消失检测</li>
 *   <li><b>NEXT_READY</b> — 下一个节点就绪</li>
 *   <li><b>DELAY</b> — 延时触发</li>
 * </ul>
 *
 * <pre>
 *   // 图标匹配
 *   {
 *     "type": "ICON",
 *     "file": "sanhua_portrait.png",
 *     "mask": "sanhua_portrait_mask.png",
 *     "region": "skill_bar",
 *     "threshold": 0.75,
 *     "strategy": "EDGE",
 *     "multiScale": false
 *   }
 *
 *   // 延时触发
 *   { "type": "DELAY", "ms": 500 }
 * </pre>
 *
 * <p>注意：JSON 中出现未定义的字段会直接导致解析失败（fail-fast），便于及早发现拼写错误。
 */
@Data
public class TriggerCondition {

    /**
     * 检测类型
     */
    private TriggerType type;

    /**
     * 模板 BGR 图片文件名（ICON / GONE 使用），对应 templates/ 下的图片
     */
    private String file;

    /**
     * 模板 mask 蒙版文件名（ICON / GONE 使用），对应 templates/ 下的黑白遮罩图。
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

    /**
     * DELAY 触发的延时毫秒数，默认 1000
     */
    private long ms = 1000;

    /**
     * NEXT_READY 需要检测的下一个角色名
     */
    private String nextCharacter;

    /**
     * ENERGY（预留）需要检测的角色名
     */
    private String character;

    /**
     * KEY_PRESS 遗留确认键。
     *
     * @deprecated 已废弃不再生效，仅为兼容旧轴文件保留，避免解析失败
     */
    @Deprecated
    private String key;
}
