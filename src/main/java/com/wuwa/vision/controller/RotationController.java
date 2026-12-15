package com.wuwa.vision.controller;

import com.wuwa.vision.engine.RotationEngine;
import com.wuwa.vision.engine.model.Rotation;
import com.wuwa.vision.service.RotationService;
import com.wuwa.vision.vo.RotationSummaryVO;
import com.wuwa.vision.vo.StatusResponse;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 轴管理 REST API。
 *
 * <p>轴名称即业务唯一标识；正常保存后，它与存储 key（rotations/{key}.json 的文件名）一致。
 * 历史数据的文件名可能与 JSON 中的 name 不同，因此文件读写接口的路径参数仍称 key。
 */
@Slf4j
@Api(tags = "轴管理 API")
@RestController
@RequestMapping("/api/rotations")
@RequiredArgsConstructor
public class RotationController {

    /**
     * 轴名称即存储文件名：限制长度、字符集并避开 Windows 保留名
     */
    private static final int ROTATION_NAME_MAX = 40;
    private static final Pattern ROTATION_NAME_PATTERN =
            Pattern.compile("^[\\p{L}\\p{N} _-]+$");
    private static final Set<String> RESERVED_NAMES =
            Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
                    "con", "prn", "aux", "nul",
                    "com1", "com2", "com3", "com4", "com5",
                    "com6", "com7", "com8", "com9",
                    "lpt1", "lpt2", "lpt3", "lpt4", "lpt5",
                    "lpt6", "lpt7", "lpt8", "lpt9")));

    private final RotationService rotationService;
    private final RotationEngine rotationEngine;

    @ApiOperation("列出所有轴")
    @GetMapping
    public List<RotationSummaryVO> list() {
        return rotationService.listAll();
    }

    @ApiOperation("获取单个轴详情")
    @GetMapping("/{key}")
    public ResponseEntity<?> get(
            @ApiParam("轴名称 / 存储 key（新数据两者一致，历史数据可能不同）")
            @PathVariable String key) {
        Rotation rotation = rotationService.getByKey(key);
        if (rotation == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(rotation);
    }

    @ApiOperation("导入轴（JSON body）")
    @PostMapping("/{name}")
    public ResponseEntity<StatusResponse> importRotation(
            @ApiParam("轴名称（唯一标识，同时作为存储文件名）") @PathVariable String name,
            @ApiParam("轴定义 JSON") @RequestBody String json) {
        // 名称直接作为存储文件名，必须先校验，避免非法字符与路径穿越
        String key = name == null ? "" : name.trim();
        String nameError = validateRotationName(key);
        if (nameError != null) {
            return ResponseEntity.badRequest().body(
                    new StatusResponse().setError(nameError));
        }
        // Windows 下文件名不区分大小写：大小写变体会写到同一个文件
        String caseKey = rotationService.findKeyIgnoreCase(key);
        if (caseKey != null && !caseKey.equals(key)) {
            return ResponseEntity.badRequest().body(new StatusResponse()
                    .setError("已存在轴「" + caseKey + "」，名称仅大小写不同，请换一个"));
        }
        try {
            Rotation rotation = rotationService.importFromJson(key, json);
            return ResponseEntity.ok(new StatusResponse()
                    .setStatus("ok")
                    .setName(rotation.getName()));
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(
                    new StatusResponse().setError("JSON 格式错误: " + e.getMessage()));
        }
    }

    @ApiOperation("删除轴")
    @DeleteMapping("/{key}")
    public ResponseEntity<StatusResponse> delete(
            @ApiParam("轴名称 / 存储 key") @PathVariable String key) {
        if (rotationService.delete(key)) {
            return ResponseEntity.ok(new StatusResponse().setStatus("deleted"));
        }
        return ResponseEntity.notFound().build();
    }

    @ApiOperation("加载轴到引擎")
    @PostMapping("/{key}/load")
    public ResponseEntity<StatusResponse> load(
            @ApiParam("轴名称 / 存储 key") @PathVariable String key) {
        Rotation rotation = rotationService.getByKey(key);
        if (rotation == null) {
            return ResponseEntity.notFound().build();
        }
        rotationEngine.load(rotation);
        log.info("轴已加载到引擎: {}", rotation.getName());
        return ResponseEntity.ok(new StatusResponse()
                .setStatus("loaded")
                .setName(rotation.getName()));
    }

    @ApiOperation("重新扫描轴目录")
    @PostMapping("/reload")
    public ResponseEntity<StatusResponse> reload() {
        rotationService.reload();
        return ResponseEntity.ok(new StatusResponse()
                .setStatus("reloaded")
                .setCount(rotationService.count()));
    }

    /**
     * 轴名称合法返回 null，否则返回错误文案（与前端 EditorView 的规则一致）
     */
    private String validateRotationName(String name) {
        if (name.isEmpty()) {
            return "轴名称不能为空";
        }
        if (name.codePointCount(0, name.length()) > ROTATION_NAME_MAX) {
            return "轴名称不能超过 " + ROTATION_NAME_MAX + " 个字符";
        }
        if (!ROTATION_NAME_PATTERN.matcher(name).matches()) {
            return "轴名称只能包含中文、字母、数字、空格、-、_";
        }
        if (RESERVED_NAMES.contains(name.toLowerCase(Locale.ROOT))) {
            return "该名称是系统保留名，请换一个";
        }
        return null;
    }
}
