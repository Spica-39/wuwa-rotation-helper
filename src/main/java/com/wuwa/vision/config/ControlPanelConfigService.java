package com.wuwa.vision.config;

import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 轴控制面板位置文件（{@code config/control-panel-settings.json}）读写服务。
 *
 * <pre>{
 *   "x-offset": 0.0125,
 *   "y-offset": 0.0444,
 *   "visible": true
 * }</pre>
 *
 * <p>与主悬浮窗 {@link OverlayConfigService} 同规则：比例坐标（距屏幕左上角 0~1），
 * 拖拽松手 {@link #savePosition} 落盘，启动时 {@link AbstractJsonSettingsService#loadOrCreate}
 * 还原。文件生成/加载/写入规则见 {@link AbstractJsonSettingsService}。
 *
 * <p>默认值 = 原面板默认位（1080p 下距左 24px、距上 48px）。
 */
@Slf4j
@Component
public class ControlPanelConfigService extends AbstractJsonSettingsService {

    /**
     * 允许写入的配置键。
     */
    private static final Set<String> ALLOWED_KEYS = new HashSet<>(Arrays.asList(
            "x-offset",
            "y-offset",
            "visible"));

    /**
     * 默认位置：1080p 设计稿左上角（s(24), s(48)）换算成比例
     */
    private static final double DEFAULT_X = 24 / 1920.0;   // ≈ 0.0125
    private static final double DEFAULT_Y = 48 / 1080.0;   // ≈ 0.0444

    /**
     * 当前生效位置比例（启动时被文件值覆盖）。
     */
    private volatile double xOffset = DEFAULT_X;
    private volatile double yOffset = DEFAULT_Y;

    /**
     * 启动时是否显示（种子默认 true = 首次启动全部展示）。
     */
    private volatile boolean visible = true;

    public ControlPanelConfigService() {
        super("control-panel-settings.json");
    }

    public double getXOffset() {
        return xOffset;
    }

    public double getYOffset() {
        return yOffset;
    }

    public boolean isVisible() {
        return visible;
    }

    /**
     * 显隐变化时更新内存并落盘（与位置拖拽同一语义）。
     *
     * @param visible true = 显示，false = 隐藏
     */
    public void saveVisible(boolean visible) {
        this.visible = visible;
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put("visible", visible);
        try {
            save(updates);
        } catch (IOException e) {
            log.error("控制面板显隐落盘失败（内存已生效，重启后会还原）: {}", e.getMessage());
        }
    }

    /**
     * 拖拽松手：更新内存比例并落盘（与主悬浮窗拖拽同一语义）。
     *
     * @param x 距屏幕左边缘比例 0~1
     * @param y 距屏幕上边缘比例 0~1
     */
    public void savePosition(double x, double y) {
        this.xOffset = x;
        this.yOffset = y;
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put("x-offset", x);
        updates.put("y-offset", y);
        try {
            save(updates);
        } catch (IOException e) {
            log.error("控制面板位置落盘失败（内存已生效，重启后会还原）: {}", e.getMessage());
        }
    }

    @Override
    protected String renderSeed() {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("x-offset", xOffset);
        root.put("y-offset", yOffset);
        root.put("visible", visible);
        try {
            return pretty(root);
        } catch (Exception e) {
            throw new IllegalStateException("渲染种子配置失败", e);
        }
    }

    @Override
    protected void apply(ObjectNode root) {
        Double x = doubleOf(root.get("x-offset"));
        if (x == null || x < 0 || x > 1) {
            if (root.has("x-offset")) {
                log.warn("control-panel-settings.json: x-offset 必须是 0.0~1.0 的数值，已跳过");
            }
        } else {
            xOffset = x;
        }

        Double y = doubleOf(root.get("y-offset"));
        if (y == null || y < 0 || y > 1) {
            if (root.has("y-offset")) {
                log.warn("control-panel-settings.json: y-offset 必须是 0.0~1.0 的数值，已跳过");
            }
        } else {
            yOffset = y;
        }

        com.fasterxml.jackson.databind.JsonNode vis = root.get("visible");
        if (vis != null && vis.isBoolean()) {
            visible = vis.asBoolean();
        } else if (vis != null) {
            log.warn("control-panel-settings.json: visible 必须是布尔值，已跳过");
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
