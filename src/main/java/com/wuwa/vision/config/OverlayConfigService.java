package com.wuwa.vision.config;

import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 悬浮窗设置文件（{@code config/overlay-settings.json}）读写与生效服务。
 *
 * <pre>{
 *   "x-offset": 0.65,
 *   "y-offset": 0.75,
 *   "opacity": 0.85,
 *   "visible": true
 * }</pre>
 *
 * <p>启动时把文件值覆盖到 {@link WuwaVisionProperties.OverlayConfig} 同一实例上；
 * 运行期 {@link #save} 仅落盘，内存生效由 API 调用方处理（悬浮窗 applySettings）。
 * 文件的生成/加载/写入规则见 {@link AbstractJsonSettingsService}。
 */
@Slf4j
@Component
public class OverlayConfigService extends AbstractJsonSettingsService {

    /**
     * 允许 API 写入的配置键（点分路径，本文件内扁平结构）。
     */
    private static final Set<String> ALLOWED_KEYS = new HashSet<>(Arrays.asList(
            "x-offset",
            "y-offset",
            "opacity",
            "visible"));

    /**
     * 当前生效配置（启动时把文件值覆盖到其字段上）。
     */
    private final WuwaVisionProperties props;

    @Autowired
    public OverlayConfigService(WuwaVisionProperties props) {
        super("overlay-settings.json");
        this.props = props;
    }

    @Override
    protected String renderSeed() {
        WuwaVisionProperties.OverlayConfig o = props.getOverlay();
        ObjectNode root = MAPPER.createObjectNode();
        root.put("x-offset", o.getXOffset());
        root.put("y-offset", o.getYOffset());
        root.put("opacity", o.getOpacity());
        root.put("visible", o.isVisible());
        try {
            return pretty(root);
        } catch (Exception e) {
            throw new IllegalStateException("渲染种子配置失败", e);
        }
    }

    /**
     * 启动时是否应显示（config 无此键时保持默认 true）。
     */
    public boolean isVisible() {
        return props.getOverlay().isVisible();
    }

    /**
     * 显隐变化时更新内存并落盘（与位置拖拽同一语义）。
     *
     * @param visible true = 显示，false = 隐藏
     */
    public void saveVisible(boolean visible) {
        props.getOverlay().setVisible(visible);
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put("visible", visible);
        try {
            save(updates);
        } catch (IOException e) {
            log.error("悬浮窗显隐落盘失败（内存已生效，重启后会还原）: {}", e.getMessage());
        }
    }

    @Override
    protected void apply(ObjectNode root) {
        WuwaVisionProperties.OverlayConfig o = props.getOverlay();
        Iterator<String> names = root.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (name.startsWith("_")) {
                continue; // _ 前缀 = 备注键
            }
            switch (name) {
                case "x-offset":
                    Double x = doubleOf(root.get(name));
                    if (x == null || x < 0 || x > 1) {
                        log.warn("overlay-settings.json: x-offset 必须是 0.0~1.0 的数值，已跳过");
                    } else {
                        o.setXOffset(x);
                    }
                    break;
                case "y-offset":
                    Double y = doubleOf(root.get(name));
                    if (y == null || y < 0 || y > 1) {
                        log.warn("overlay-settings.json: y-offset 必须是 0.0~1.0 的数值，已跳过");
                    } else {
                        o.setYOffset(y);
                    }
                    break;
                case "opacity":
                    Double op = doubleOf(root.get(name));
                    if (op != null) {
                        o.setOpacity(op);
                    } else {
                        log.warn("overlay-settings.json: opacity 非数值，已跳过");
                    }
                    break;
                case "visible":
                    com.fasterxml.jackson.databind.JsonNode vis = root.get(name);
                    if (vis != null && vis.isBoolean()) {
                        o.setVisible(vis.asBoolean());
                    } else {
                        log.warn("overlay-settings.json: visible 必须是布尔值，已跳过");
                    }
                    break;
                default:
                    log.warn("overlay-settings.json: 未知键 \"{}\"，已跳过", name);
            }
        }
    }

    @Override
    protected boolean isAllowedKey(String dottedKey) {
        return ALLOWED_KEYS.contains(dottedKey);
    }

    private static Double doubleOf(com.fasterxml.jackson.databind.JsonNode node) {
        return node != null && node.isNumber() ? node.asDouble() : null;
    }
}
