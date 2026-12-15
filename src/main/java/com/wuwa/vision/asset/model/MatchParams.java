package com.wuwa.vision.asset.model;

import com.wuwa.vision.recognition.enums.MatchStrategy;
import lombok.Data;

/**
 * 图片资源的推荐匹配参数。
 *
 * <p>记录这张图"怎么匹配最合适"，写在角色档案 JSON 的 {@code match} 字段。
 * 引擎/调试工具可以继承这些参数，轴文件里也可以显式覆盖。
 *
 * <pre>
 *   "match": {
 *     "strategy": "COLOR_MASK",
 *     "confidenceThreshold": 0.75,
 *     "multiScale": false
 *   }
 * </pre>
 *
 * <p>所有字段均可空：为空表示"用全局默认值"。
 */
@Data
public class MatchParams {

    /**
     * 推荐匹配策略（EDGE / COLOR_MASK / WHITE_MASK / ENHANCED 等）。
     * 为空时由匹配器自动选择。
     */
    private MatchStrategy strategy;

    /**
     * 推荐置信度阈值（0.0~1.0）。
     * 为空时使用全局默认阈值。
     */
    private Double confidenceThreshold;

    /**
     * 是否需要多尺度匹配。
     * 为空时按匹配策略的默认行为处理。
     */
    private Boolean multiScale;
}
