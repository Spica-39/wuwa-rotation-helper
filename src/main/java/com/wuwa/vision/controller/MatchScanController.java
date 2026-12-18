package com.wuwa.vision.controller;

import com.wuwa.vision.matchscan.MatchScanApplyService;
import com.wuwa.vision.matchscan.MatchScanService;
import com.wuwa.vision.matchscan.model.MatchScanReport;
import com.wuwa.vision.vo.MatchScanApplyVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * 匹配标定 API：自动截屏 + 全尺度扫描模板匹配度，确定 multi-scale 范围；
 * 扫描完成后可按报告把范围回填到 match-settings.json。
 *
 * <pre>
 *   GET  /api/match-scan/run     — 无参数；按 config/match-cases.json 里的 region 自动截屏并扫描
 *   GET  /api/match-scan/reports — 列出 config/scans/ 下可用扫描报告
 *   POST /api/match-scan/apply   — 按报告计算并回填 multi-scale（默认不落盘，write=true 才写）
 * </pre>
 *
 * <p>区域截图与结果 JSON 均写入 {@code config/scans/}；
 * 回填只改 {@code match-settings.json} 的 multi-scale 节
 * （threshold / early-exit / strategies 不动），规则见 {@link MatchScanApplyService}。
 */
@Slf4j
@Api(tags = "匹配标定")
@RestController
@RequestMapping("/api/match-scan")
public class MatchScanController {

    private final MatchScanService matchScanService;
    private final MatchScanApplyService matchScanApplyService;

    public MatchScanController(MatchScanService matchScanService,
                               MatchScanApplyService matchScanApplyService) {
        this.matchScanService = matchScanService;
        this.matchScanApplyService = matchScanApplyService;
    }

    /**
     * 执行一次多尺度标定扫描（自动截屏，无参数）。
     */
    @ApiOperation("执行多尺度标定扫描（自动截屏）")
    @GetMapping("/run")
    public ResponseEntity<?> run() {
        try {
            MatchScanReport report = matchScanService.run();
            return ResponseEntity.ok(report);
        } catch (IllegalArgumentException | IllegalStateException e) {
            log.warn("匹配标定失败: {}", e.getMessage(), e);
            return ResponseEntity.badRequest().body(Collections.singletonMap("error", e.getMessage()));
        } catch (Exception e) {
            log.error("匹配标定异常", e);
            return ResponseEntity.internalServerError()
                    .body(Collections.singletonMap("error", e.getMessage()));
        }
    }

    /**
     * 列出可用扫描报告。
     */
    @ApiOperation("列出可用扫描报告（config/scans/ 下，按修改时间倒序）")
    @GetMapping("/reports")
    public ResponseEntity<?> reports() {
        try {
            List<MatchScanApplyVO.ReportBrief> list = matchScanApplyService.listReports();
            return ResponseEntity.ok(Collections.singletonMap("reports", list));
        } catch (Exception e) {
            log.error("列出扫描报告异常", e);
            return ResponseEntity.internalServerError()
                    .body(Collections.singletonMap("error", e.getMessage()));
        }
    }

    /**
     * 按最新扫描报告计算并回填 multi-scale。
     *
     * <p>报告自动取 {@code config/scans/} 下修改时间最新的一份，宽度上限为内部常量，
     * 均无需入参。唯一参数 {@code write}（query param）：
     * <b>缺省 false（只算不落盘），显式传 true 才写盘 + 内存生效</b>。
     * 即 {@code POST /api/match-scan/apply?write=true} 完成回填。
     */
    @ApiOperation("按最新扫描报告回填 multi-scale（默认只算不写，write=true 才落盘）")
    @PostMapping("/apply")
    public ResponseEntity<?> apply(
            @ApiParam(value = "是否落盘并内存生效；缺省 false 只算不写", allowableValues = "true,false")
            @RequestParam(value = "write", defaultValue = "false") boolean write) {
        try {
            MatchScanApplyVO vo = matchScanApplyService.apply(write);
            return ResponseEntity.ok(vo);
        } catch (IllegalArgumentException | IllegalStateException e) {
            log.warn("multi-scale 回填失败: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Collections.singletonMap("error", e.getMessage()));
        } catch (IOException e) {
            log.error("multi-scale 回填落盘失败", e);
            return ResponseEntity.internalServerError()
                    .body(Collections.singletonMap("error", "配置文件写入失败: " + e.getMessage()));
        } catch (Exception e) {
            log.error("multi-scale 回填异常", e);
            return ResponseEntity.internalServerError()
                    .body(Collections.singletonMap("error", e.getMessage()));
        }
    }
}
