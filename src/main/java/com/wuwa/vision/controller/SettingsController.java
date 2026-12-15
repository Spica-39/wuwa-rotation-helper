package com.wuwa.vision.controller;

import com.wuwa.vision.config.MatchConfigService;
import com.wuwa.vision.config.OverlayConfigService;
import com.wuwa.vision.config.WuwaVisionProperties;
import com.wuwa.vision.logging.LogBuffer;
import com.wuwa.vision.logging.LogLine;
import com.wuwa.vision.overlay.OverlayWindow;
import com.wuwa.vision.vo.LogsResponse;
import com.wuwa.vision.vo.SettingsVO;
import com.wuwa.vision.vo.StatusResponse;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 设置 REST API。
 *
 * <p>保存流程：内存即时生效 + 落盘到外部 JSON 配置
 * （{@code config/overlay-settings.json} / {@code config/match-settings.json}）。
 * 系统重启后由对应服务重新加载，配置得以保留。文件写入规则见
 * {@link OverlayConfigService} / {@link MatchConfigService}。
 */
@Slf4j
@Api(tags = "设置 API")
@RestController
@RequestMapping("/api/settings")
@RequiredArgsConstructor
public class SettingsController {

    private final OverlayWindow overlay;
    private final WuwaVisionProperties props;
    private final OverlayConfigService overlayConfig;
    private final MatchConfigService matchConfig;

    @ApiOperation("获取当前设置（内存生效值 + 外部配置文件状态）")
    @GetMapping
    public ResponseEntity<SettingsVO> getSettings() {
        WuwaVisionProperties.OverlayConfig o = props.getOverlay();
        WuwaVisionProperties.MatchConfig m = props.getMatch();
        WuwaVisionProperties.MultiScaleConfig ms = m.getMultiScale();
        WuwaVisionProperties.StrategyConfig s = m.getStrategies();

        Map<String, Double> strategies = new TreeMap<>();
        strategies.put("whiteMask", s.getWhiteMask());
        strategies.put("colorMask", s.getColorMask());
        strategies.put("combined", s.getCombined());
        strategies.put("color", s.getColor());
        strategies.put("edge", s.getEdge());
        strategies.put("enhanced", s.getEnhanced());

        Path overlayFile = overlayConfig.getConfigFile();
        Path matchFile = matchConfig.getConfigFile();
        SettingsVO vo = new SettingsVO()
                .setOverlay(new SettingsVO.Overlay()
                        .setXOffset(o.getXOffset())
                        .setYOffset(o.getYOffset())
                        .setOpacity(o.getOpacity()))
                .setRecognition(new SettingsVO.Recognition()
                        .setThreshold(m.getThreshold())
                        .setEarlyExit(m.getEarlyExit()))
                .setMultiScale(new SettingsVO.MultiScale()
                        .setWhiteMask(toProfile(ms.getWhiteMask()))
                        .setColorMask(toProfile(ms.getColorMask()))
                        .setEcho(toProfile(ms.getEcho())))
                .setStrategies(strategies)
                .setOverlayConfigFile(overlayFile.toAbsolutePath().toString())
                .setOverlayConfigFileExists(Files.exists(overlayFile))
                .setMatchConfigFile(matchFile.toAbsolutePath().toString())
                .setMatchConfigFileExists(Files.exists(matchFile));
        return ResponseEntity.ok(vo);
    }

    @ApiOperation("保存悬浮窗设置（实时生效 + 落盘，重启后仍有效）")
    @PutMapping("/overlay")
    public ResponseEntity<StatusResponse> saveOverlaySettings(
            @ApiParam("悬浮窗配置参数") @RequestBody Map<String, Object> body) {
        log.info("悬浮窗设置: {}", body);

        Double xOffset = doubleOf(body.get("xOffset"));
        Double yOffset = doubleOf(body.get("yOffset"));
        Double opacity = doubleOf(body.get("opacity"));
        if (xOffset != null && (xOffset < 0 || xOffset > 1)) {
            return bad("xOffset 必须在 0.0 ~ 1.0 之间");
        }
        if (yOffset != null && (yOffset < 0 || yOffset > 1)) {
            return bad("yOffset 必须在 0.0 ~ 1.0 之间");
        }
        if (opacity != null && (opacity < 0 || opacity > 1)) {
            return bad("opacity 必须在 0.0 ~ 1.0 之间");
        }

        // 1. 落盘（失败直接返回错误，避免"前端提示成功但重启丢失"）
        Map<String, Object> updates = new LinkedHashMap<>();
        if (xOffset != null) updates.put("x-offset", xOffset);
        if (yOffset != null) updates.put("y-offset", yOffset);
        if (opacity != null) updates.put("opacity", opacity);
        ResponseEntity<StatusResponse> err = persist(overlayConfig::save, updates);
        if (err != null) return err;

        // 2. 内存即时生效（applySettings 内部同步修改 props.getOverlay() 同一实例）
        overlay.applySettings(xOffset, yOffset, opacity);
        return ResponseEntity.ok(new StatusResponse().setStatus("saved"));
    }

    @ApiOperation("保存识别设置（实时生效 + 落盘，重启后仍有效）")
    @PutMapping("/recognition")
    public ResponseEntity<StatusResponse> saveRecognitionSettings(
            @ApiParam("识别配置参数：threshold/earlyExit/multiScale/strategies")
            @RequestBody Map<String, Object> body) {
        log.info("识别设置: {}", body);

        Double threshold = doubleOf(body.get("threshold"));
        Double earlyExit = doubleOf(body.get("earlyExit"));
        List<String> rangeErrs = new java.util.ArrayList<>();
        addIfInvalid(rangeErrs, "threshold", threshold);
        addIfInvalid(rangeErrs, "earlyExit", earlyExit);
        if (!rangeErrs.isEmpty()) return bad(String.join("；", rangeErrs));

        // 分策略阈值：{"strategies": {"whiteMask": 0.8, ...}}，键为驼峰策略名
        Map<String, String> strategyKeyToFile = new LinkedHashMap<>();
        strategyKeyToFile.put("whiteMask", "strategies.white-mask");
        strategyKeyToFile.put("colorMask", "strategies.color-mask");
        strategyKeyToFile.put("combined", "strategies.combined");
        strategyKeyToFile.put("color", "strategies.color");
        strategyKeyToFile.put("edge", "strategies.edge");
        strategyKeyToFile.put("enhanced", "strategies.enhanced");

        Map<String, Object> strategyBody = body.get("strategies") instanceof Map
                ? castMap(body.get("strategies")) : null;

        // 多尺度参数：{"multiScale": {"whiteMask": {...}, "colorMask": {...}, "echo": {...}}}
        // 每组 {minScale, maxScale, scaleStep}，键为驼峰
        Map<String, Object> msBody = body.get("multiScale") instanceof Map
                ? castMap(body.get("multiScale")) : null;
        if (msBody != null) {
            List<String> msErrs = new java.util.ArrayList<>();
            for (String group : MS_GROUPS.keySet()) {
                Map<String, Object> g = groupOf(msBody, group);
                if (g == null) continue;
                msErrs.addAll(validateProfile(group,
                        doubleOf(g.get("minScale")), doubleOf(g.get("maxScale")),
                        doubleOf(g.get("scaleStep"))));
            }
            if (!msErrs.isEmpty()) return bad(String.join("；", msErrs));
        }

        // 1. 落盘
        Map<String, Object> updates = new LinkedHashMap<>();
        if (threshold != null) updates.put("threshold", threshold);
        if (earlyExit != null) updates.put("early-exit", earlyExit);
        if (strategyBody != null) {
            for (Map.Entry<String, String> e : strategyKeyToFile.entrySet()) {
                Double v = doubleOf(strategyBody.get(e.getKey()));
                if (v == null) continue;
                if (v < 0 || v > 1) return bad("strategies." + e.getKey() + " 必须在 0.0 ~ 1.0 之间");
                updates.put(e.getValue(), v);
            }
        }
        if (msBody != null) {
            for (Map.Entry<String, String> e : MS_GROUPS.entrySet()) {
                Map<String, Object> g = groupOf(msBody, e.getKey());
                if (g == null) continue;
                putIfPresent(updates, g, "minScale", "multi-scale." + e.getValue() + ".min-scale");
                putIfPresent(updates, g, "maxScale", "multi-scale." + e.getValue() + ".max-scale");
                putIfPresent(updates, g, "scaleStep", "multi-scale." + e.getValue() + ".scale-step");
            }
        }
        ResponseEntity<StatusResponse> err = persist(matchConfig::save, updates);
        if (err != null) return err;

        // 2. 内存即时生效（ImageMatcher 持有的是 props.getMatch() 同一实例，
        //    直接改字段即对后续匹配生效，无需重建 Bean）
        if (threshold != null) props.getMatch().setThreshold(threshold);
        if (earlyExit != null) props.getMatch().setEarlyExit(earlyExit);
        if (strategyBody != null) {
            WuwaVisionProperties.StrategyConfig s = props.getMatch().getStrategies();
            setIfPresent(strategyBody, "whiteMask", s::setWhiteMask);
            setIfPresent(strategyBody, "colorMask", s::setColorMask);
            setIfPresent(strategyBody, "combined", s::setCombined);
            setIfPresent(strategyBody, "color", s::setColor);
            setIfPresent(strategyBody, "edge", s::setEdge);
            setIfPresent(strategyBody, "enhanced", s::setEnhanced);
        }
        if (msBody != null) {
            WuwaVisionProperties.MultiScaleConfig ms = props.getMatch().getMultiScale();
            for (String group : MS_GROUPS.keySet()) {
                Map<String, Object> g = groupOf(msBody, group);
                if (g == null) continue;
                WuwaVisionProperties.MultiScaleConfig.ScaleProfile p = profileOf(ms, group);
                setIfPresent(g, "minScale", p::setMinScale);
                setIfPresent(g, "maxScale", p::setMaxScale);
                setIfPresent(g, "scaleStep", p::setScaleStep);
            }
        }
        return ResponseEntity.ok(new StatusResponse().setStatus("saved"));
    }

    /**
     * 多尺度参数分组：body 驼峰键 → 文件 kebab 键（multi-scale.<值>.*）。
     */
    private static final Map<String, String> MS_GROUPS = new LinkedHashMap<>();

    static {
        MS_GROUPS.put("whiteMask", "white-mask");
        MS_GROUPS.put("colorMask", "color-mask");
        MS_GROUPS.put("echo", "echo");
    }

    /**
     * body 里该分组的子对象（缺省/非对象返回 null）。
     */
    private static Map<String, Object> groupOf(Map<String, Object> msBody, String group) {
        return msBody.get(group) instanceof Map ? castMap(msBody.get(group)) : null;
    }

    /**
     * 分组名 → 内存中的 ScaleProfile 实例。
     */
    private static WuwaVisionProperties.MultiScaleConfig.ScaleProfile profileOf(
            WuwaVisionProperties.MultiScaleConfig ms, String group) {
        switch (group) {
            case "colorMask":
                return ms.getColorMask();
            case "echo":
                return ms.getEcho();
            default:
                return ms.getWhiteMask();
        }
    }

    /**
     * 内存 ScaleProfile → 接口输出 Profile。
     */
    private static SettingsVO.MultiScale.Profile toProfile(
            WuwaVisionProperties.MultiScaleConfig.ScaleProfile p) {
        return new SettingsVO.MultiScale.Profile()
                .setMinScale(p.getMinScale())
                .setMaxScale(p.getMaxScale())
                .setScaleStep(p.getScaleStep());
    }

    /**
     * 校验单组多尺度参数（null = 未提供，跳过）：
     * min/max 须 > 0，step 须 > 0（否则匹配循环无法推进）；min 与 max 成对出现时须 max ≥ min。
     */
    private static List<String> validateProfile(String group, Double min, Double max, Double step) {
        List<String> errs = new java.util.ArrayList<>();
        if (min != null && min <= 0) errs.add("multiScale." + group + ".minScale 必须 > 0");
        if (max != null && max <= 0) errs.add("multiScale." + group + ".maxScale 必须 > 0");
        if (min != null && max != null && max < min) {
            errs.add("multiScale." + group + ".maxScale 不能小于 minScale");
        }
        if (step != null && step <= 0) errs.add("multiScale." + group + ".scaleStep 必须 > 0");
        return errs;
    }

    /**
     * body 中该键为有效数字时写入落盘 map（键为驼峰 → 文件点分路径）。
     */
    private static void putIfPresent(Map<String, Object> updates, Map<String, Object> body,
                                     String bodyKey, String fileKey) {
        Double v = doubleOf(body.get(bodyKey));
        if (v != null) {
            updates.put(fileKey, v);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object v) {
        return (Map<String, Object>) v;
    }

    /**
     * 仅当 body 中该键为有效数字时调用 setter（0 是合法值，不能用 != null 判空跳过）。
     */
    private static void setIfPresent(Map<String, Object> body, String key,
                                     java.util.function.Consumer<Double> setter) {
        Double v = doubleOf(body.get(key));
        if (v != null) setter.accept(v);
    }

    /**
     * 调用落盘服务；失败时返回非 null 的错误响应，成功返回 null。
     */
    private ResponseEntity<StatusResponse> persist(ConfigWriter writer, Map<String, Object> updates) {
        if (updates.isEmpty()) {
            return bad("没有可保存的配置项");
        }
        try {
            writer.save(updates);
            return null;
        } catch (IllegalArgumentException e) {
            return bad(e.getMessage());
        } catch (IOException e) {
            log.error("配置落盘失败", e);
            return ResponseEntity.status(500)
                    .body(new StatusResponse().setStatus("error")
                            .setError("配置文件写入失败: " + e.getMessage()));
        }
    }

    /**
     * 落盘服务抽象（{@link OverlayConfigService} / {@link MatchConfigService} 同构）。
     */
    @FunctionalInterface
    private interface ConfigWriter {
        void save(Map<String, Object> values) throws IOException;
    }

    private static ResponseEntity<StatusResponse> bad(String error) {
        return ResponseEntity.badRequest().body(new StatusResponse().setError(error));
    }

    /**
     * 值不在 [0,1] 时把错误文案加入列表（null 视为未提供，跳过）。
     */
    private static void addIfInvalid(List<String> errs, String name, Double v) {
        if (v != null && (v < 0 || v > 1)) {
            errs.add(name + " 必须在 0.0 ~ 1.0 之间");
        }
    }

    private static Double doubleOf(Object v) {
        return v instanceof Number ? ((Number) v).doubleValue() : null;
    }

    @ApiOperation("获取本次启动后最近 100 行日志")
    @GetMapping("/logs")
    public ResponseEntity<LogsResponse> getLogs() {
        List<String> recent = new ArrayList<>();
        for (LogLine line : LogBuffer.getInstance().tail(100).getLines()) {
            recent.add(line.toDisplayLine());
        }
        if (recent.isEmpty()) {
            recent.add("本次启动后暂无日志");
        }
        return ResponseEntity.ok(new LogsResponse().setLines(recent));
    }
}
