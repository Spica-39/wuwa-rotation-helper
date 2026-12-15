package com.wuwa.vision.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * 识别匹配设置文件（{@code config/match-settings.json}）读写与生效服务。
 *
 * <pre>{
 *   "threshold": 0.78,
 *   "early-exit": 0.8,
 *   "multi-scale": {
 *     "white-mask": { "min-scale": 0.2, "max-scale": 1.0, "scale-step": 0.01 },
 *     "color-mask": { "min-scale": 0.2, "max-scale": 1.0, "scale-step": 0.01 },
 *     "echo":       { "min-scale": 0.2, "max-scale": 1.0, "scale-step": 0.01 }
 *   },
 *   "strategies": {
 *     "white-mask": 0.78,
 *     "color-mask": 0.74,
 *     "combined": 0.78,
 *     "color": 0.78,
 *     "edge": 0.78,
 *     "enhanced": 0.78
 *   }
 * }</pre>
 *
 * <p>multi-scale 三组含义：{@code white-mask} / {@code color-mask} 分别对应两个匹配策略
 * 的缩放范围与步进，{@code echo} 为声骸（大图模板）专用
 * （待匹配链路按模板类型区分后启用，此前声骸沿用 white-mask 组）。
 *
 * <p>启动时把文件值覆盖到 {@link WuwaVisionProperties.MatchConfig} 同一实例上
 * （ImageMatcher 持有该实例，后续匹配即时读到新值）；运行期 {@link #save} 仅落盘，
 * 内存生效由 API 调用方处理。文件的生成/加载/写入规则见
 * {@link AbstractJsonSettingsService}。
 */
@Slf4j
@Component
public class MatchConfigService extends AbstractJsonSettingsService {

    /**
     * 允许 API 写入的配置键（点分路径）。
     */
    private static final Set<String> ALLOWED_KEYS = new HashSet<>(Arrays.asList(
            "threshold",
            "early-exit",
            "multi-scale.white-mask.min-scale",
            "multi-scale.white-mask.max-scale",
            "multi-scale.white-mask.scale-step",
            "multi-scale.color-mask.min-scale",
            "multi-scale.color-mask.max-scale",
            "multi-scale.color-mask.scale-step",
            "multi-scale.echo.min-scale",
            "multi-scale.echo.max-scale",
            "multi-scale.echo.scale-step",
            "strategies.white-mask",
            "strategies.color-mask",
            "strategies.combined",
            "strategies.color",
            "strategies.edge",
            "strategies.enhanced"));

    /**
     * 当前生效配置（启动时把文件值覆盖到其字段上）。
     */
    private final WuwaVisionProperties props;

    @Autowired
    public MatchConfigService(WuwaVisionProperties props) {
        super("match-settings.json");
        this.props = props;
    }

    @Override
    protected String renderSeed() {
        WuwaVisionProperties.MatchConfig m = props.getMatch();
        WuwaVisionProperties.MultiScaleConfig ms = m.getMultiScale();
        WuwaVisionProperties.StrategyConfig s = m.getStrategies();
        ObjectNode root = MAPPER.createObjectNode();
        root.put("threshold", m.getThreshold());
        root.put("early-exit", m.getEarlyExit());
        ObjectNode multiScale = root.putObject("multi-scale");
        renderProfile(multiScale.putObject("white-mask"), ms.getWhiteMask());
        renderProfile(multiScale.putObject("color-mask"), ms.getColorMask());
        renderProfile(multiScale.putObject("echo"), ms.getEcho());
        ObjectNode strategies = root.putObject("strategies");
        strategies.put("white-mask", s.getWhiteMask());
        strategies.put("color-mask", s.getColorMask());
        strategies.put("combined", s.getCombined());
        strategies.put("color", s.getColor());
        strategies.put("edge", s.getEdge());
        strategies.put("enhanced", s.getEnhanced());
        try {
            return pretty(root);
        } catch (Exception e) {
            throw new IllegalStateException("渲染种子配置失败", e);
        }
    }

    /**
     * 渲染单组多尺度参数（种子 JSON）。
     */
    private static void renderProfile(ObjectNode node,
                                      WuwaVisionProperties.MultiScaleConfig.ScaleProfile p) {
        node.put("min-scale", p.getMinScale());
        node.put("max-scale", p.getMaxScale());
        node.put("scale-step", p.getScaleStep());
    }

    @Override
    protected void apply(ObjectNode root) {
        WuwaVisionProperties.MatchConfig m = props.getMatch();
        Iterator<String> names = root.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (name.startsWith("_")) {
                continue; // _ 前缀 = 备注键
            }
            switch (name) {
                case "threshold":
                    setIfNumber(doubleOf(root.get(name)), m::setThreshold, "threshold");
                    break;
                case "early-exit":
                    setIfNumber(doubleOf(root.get(name)), m::setEarlyExit, "early-exit");
                    break;
                case "multi-scale":
                    applyMultiScale(m.getMultiScale(), root.get(name));
                    break;
                case "strategies":
                    applyStrategies(m.getStrategies(), root.get(name));
                    break;
                default:
                    log.warn("match-settings.json: 未知键 \"{}\"，已跳过", name);
            }
        }
    }

    /**
     * 解析 {@code multi-scale} 节：white-mask / color-mask / echo 三组，
     * 每组 {min-scale, max-scale, scale-step}。键缺失保留当前值，非对象 warn + 跳过。
     */
    private void applyMultiScale(WuwaVisionProperties.MultiScaleConfig ms, JsonNode section) {
        if (section == null || !section.isObject()) {
            log.warn("match-settings.json: multi-scale 节不是对象结构，已跳过");
            return;
        }
        Iterator<String> names = section.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (name.startsWith("_")) {
                continue; // _ 前缀 = 备注键
            }
            switch (name) {
                case "white-mask":
                    applyProfile(ms.getWhiteMask(), section.get(name), "white-mask");
                    break;
                case "color-mask":
                    applyProfile(ms.getColorMask(), section.get(name), "color-mask");
                    break;
                case "echo":
                    applyProfile(ms.getEcho(), section.get(name), "echo");
                    break;
                default:
                    log.warn("match-settings.json: 未知 multi-scale 键 \"{}\"，已跳过", name);
            }
        }
    }

    /**
     * 解析单组多尺度参数：键缺失保留当前值。
     * 合法性：min/max > 0（min/max 成对出现时须 max ≥ min）、step > 0
     * （否则匹配循环无法推进）。
     */
    private void applyProfile(WuwaVisionProperties.MultiScaleConfig.ScaleProfile p,
                              JsonNode section, String label) {
        if (section == null || !section.isObject()) {
            log.warn("match-settings.json: multi-scale.{} 不是对象结构，已跳过", label);
            return;
        }
        Double min = doubleOf(section.get("min-scale"));
        Double max = doubleOf(section.get("max-scale"));
        Double step = doubleOf(section.get("scale-step"));
        if (min != null) {
            if (min > 0 && (max == null || max >= min)) {
                p.setMinScale(min);
            } else {
                log.warn("match-settings.json: multi-scale.{}.min-scale 非法（须 > 0 且 max-scale ≥ min-scale），已跳过", label);
            }
        }
        if (max != null) {
            if (max > 0 && (min == null || max >= min)) {
                p.setMaxScale(max);
            } else {
                log.warn("match-settings.json: multi-scale.{}.max-scale 非法（须 > 0 且 ≥ min-scale），已跳过", label);
            }
        }
        if (step != null) {
            if (step > 0) {
                p.setScaleStep(step);
            } else {
                log.warn("match-settings.json: multi-scale.{}.scale-step 非法（须 > 0），已跳过", label);
            }
        }
    }

    /**
     * 解析 {@code strategies} 节：键缺失保留当前值，非对象 warn + 跳过整节。
     */
    private void applyStrategies(WuwaVisionProperties.StrategyConfig s, JsonNode section) {
        if (section == null || !section.isObject()) {
            log.warn("match-settings.json: strategies 节不是对象结构，已跳过");
            return;
        }
        Iterator<String> names = section.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (name.startsWith("_")) {
                continue; // _ 前缀 = 备注键
            }
            Double v = doubleOf(section.get(name));
            switch (name) {
                case "white-mask":
                    setIfNumber(v, s::setWhiteMask, "strategies.white-mask");
                    break;
                case "color-mask":
                    setIfNumber(v, s::setColorMask, "strategies.color-mask");
                    break;
                case "combined":
                    setIfNumber(v, s::setCombined, "strategies.combined");
                    break;
                case "color":
                    setIfNumber(v, s::setColor, "strategies.color");
                    break;
                case "edge":
                    setIfNumber(v, s::setEdge, "strategies.edge");
                    break;
                case "enhanced":
                    setIfNumber(v, s::setEnhanced, "strategies.enhanced");
                    break;
                default:
                    log.warn("match-settings.json: 未知策略键 \"{}\"，已跳过", name);
            }
        }
    }

    @Override
    protected boolean isAllowedKey(String dottedKey) {
        return ALLOWED_KEYS.contains(dottedKey);
    }

    private static void setIfNumber(Double v, java.util.function.Consumer<Double> setter, String key) {
        if (v != null) {
            setter.accept(v);
        } else {
            log.warn("match-settings.json: {} 非数值，已跳过", key);
        }
    }

    private static Double doubleOf(JsonNode node) {
        return node != null && node.isNumber() ? node.asDouble() : null;
    }
}
