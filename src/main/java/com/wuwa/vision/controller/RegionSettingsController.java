package com.wuwa.vision.controller;

import com.wuwa.vision.capture.CaptureRegion;
import com.wuwa.vision.capture.ScreenCapture;
import com.wuwa.vision.config.RegionConfigService;
import com.wuwa.vision.config.model.RegionConfigInfo;
import com.wuwa.vision.vo.RegionSettingsVO;
import com.wuwa.vision.vo.StatusResponse;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 截取区域覆盖 REST API（{@code config/capture-regions.json}）。
 *
 * <pre>
 *   GET    /api/settings/regions                 列出全部区域（生效边界 + 来源 + 覆盖详情）
 *   PUT    /api/settings/regions/{key}           写入覆盖（实时生效 + 落盘）
 *   DELETE /api/settings/regions/{key}           删除覆盖，恢复自动计算
 * </pre>
 *
 * <p>保存流程与 {@link SettingsController} 一致：先落盘后生效——
 * {@code RegionConfigService.put/remove} 内部为 persist-then-swap，
 * 文件写失败时内存不变，controller 无需再做内存步骤。
 */
@Slf4j
@Api(tags = "区域设置 API")
@RestController
@RequestMapping("/api/settings")
@RequiredArgsConstructor
public class RegionSettingsController {

    private final RegionConfigService regionSettings;
    private final ScreenCapture capture;

    @ApiOperation("列出全部截取区域（当前生效边界 + 来源 AUTO/OVERRIDE + 覆盖详情）")
    @GetMapping("/regions")
    public ResponseEntity<RegionSettingsVO> listRegions() {
        Dimension screen = capture.getScreenSize();
        List<RegionSettingsVO.RegionInfo> list = new ArrayList<>();
        for (CaptureRegion r : CaptureRegion.values()) {
            Rectangle b = regionSettings.resolve(r, screen);
            RegionSettingsVO.Rect effective = new RegionSettingsVO.Rect()
                    .setX(b.x).setY(b.y).setW(b.width).setH(b.height);

            list.add(new RegionSettingsVO.RegionInfo()
                    .setKey(r.getKey())
                    .setDisplayName(r.getDisplayName())
                    .setOverridable(r != CaptureRegion.FULL_SCREEN)
                    .setSource(regionSettings.sourceOf(r))
                    .setEffective(effective)
                    // RegionConfigInfo 自带 x/y/w/h getter，Jackson 直接序列化，无需中间 VO
                    .setOverride(regionSettings.getOverride(r)));
        }
        RegionSettingsVO vo = new RegionSettingsVO()
                .setScreen(screen.width + "x" + screen.height)
                .setConfigFile(regionSettings.getConfigFile().toAbsolutePath().toString())
                .setRegions(list);
        return ResponseEntity.ok(vo);
    }

    @ApiOperation("写入/更新截取区域覆盖（实时生效 + 落盘，重启后仍有效）")
    @PutMapping("/regions/{key}")
    public ResponseEntity<StatusResponse> putRegion(
            @ApiParam("区域键：skill_bar / char_status / char_switch / center / left_half / right_half（大小写、连字符不敏感）")
            @PathVariable String key,
            @ApiParam("覆盖值：{\"x\":0.6,\"y\":0.78,\"w\":0.4,\"h\":0.22}（0~1 屏幕比例）") @RequestBody Map<String, Object> body) {
        log.info("区域覆盖写入: {} ← {}", key, body);

        // FULL_SCREEN 的拦截在 RegionConfigService.put 内（IAE → 下方 catch → 400），此处不重复检查
        CaptureRegion region = RegionConfigService.parseKey(key);
        if (region == null) {
            return bad("未知区域: " + key);
        }

        Double x = asNumber(body.get("x"));
        Double y = asNumber(body.get("y"));
        Double w = asNumber(body.get("w"));
        Double h = asNumber(body.get("h"));
        if (x == null || y == null || w == null || h == null) {
            return bad("缺少参数: x/y/w/h（必须为 0~1 的数值）");
        }

        RegionConfigInfo override;
        try {
            override = RegionConfigInfo.of(x, y, w, h);
        } catch (IllegalArgumentException e) {
            return bad(e.getMessage());
        }

        try {
            regionSettings.put(region, override);
        } catch (IllegalArgumentException e) {
            return bad(e.getMessage());
        } catch (IOException e) {
            log.error("区域配置落盘失败", e);
            return ResponseEntity.status(500)
                    .body(new StatusResponse().setStatus("error")
                            .setError("配置文件写入失败: " + e.getMessage()));
        }
        return ResponseEntity.ok(new StatusResponse().setStatus("saved"));
    }

    @ApiOperation("删除截取区域覆盖，恢复自动计算（幂等）")
    @DeleteMapping("/regions/{key}")
    public ResponseEntity<StatusResponse> deleteRegion(
            @ApiParam("区域键（同 PUT）") @PathVariable String key) {
        log.info("区域覆盖删除: {}", key);

        CaptureRegion region = RegionConfigService.parseKey(key);
        if (region == null) {
            return bad("未知区域: " + key);
        }
        try {
            regionSettings.remove(region);
        } catch (IllegalArgumentException e) {
            return bad(e.getMessage());
        } catch (IOException e) {
            log.error("区域配置落盘失败", e);
            return ResponseEntity.status(500)
                    .body(new StatusResponse().setStatus("error")
                            .setError("配置文件写入失败: " + e.getMessage()));
        }
        return ResponseEntity.ok(new StatusResponse().setStatus("auto"));
    }

    private static ResponseEntity<StatusResponse> bad(String error) {
        return ResponseEntity.badRequest().body(new StatusResponse().setError(error));
    }

    private static Double asNumber(Object v) {
        return v instanceof Number ? ((Number) v).doubleValue() : null;
    }
}
