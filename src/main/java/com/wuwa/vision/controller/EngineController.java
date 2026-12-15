package com.wuwa.vision.controller;

import com.wuwa.vision.engine.RotationEngine;
import com.wuwa.vision.engine.model.CharacterAction;
import com.wuwa.vision.engine.model.CharacterSequence;
import com.wuwa.vision.engine.model.Rotation;
import com.wuwa.vision.vo.*;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 轴引擎控制 REST API
 */
@Api(tags = "引擎控制 API")
@RestController
@RequestMapping("/api/engine")
@RequiredArgsConstructor
public class EngineController {

    private final RotationEngine rotationEngine;

    @ApiOperation("获取引擎运行状态")
    @GetMapping("/status")
    public ResponseEntity<EngineStatusVO> status() {
        Rotation rotation = rotationEngine.getCurrentRotation();
        CharacterSequence currentSeq = rotationEngine.getCurrentCharacterSequence();
        CharacterAction currentAction = rotationEngine.getCurrentAction();

        EngineStatusVO vo = new EngineStatusVO()
                .setRunning(rotationEngine.isRunning())
                .setCountdown(rotationEngine.isCountdownActive())
                .setCountdownRemainingMs(rotationEngine.getCountdownRemainingMs())
                .setRotationName(rotation != null ? rotation.getName() : null)
                // 新格式
                .setCurrentCharacterIndex(rotationEngine.getCurrentCharacterIndex())
                .setCurrentActionIndex(rotationEngine.getCurrentActionIndex())
                .setTotalCharacters(rotationEngine.getTotalCharacters());

        // 当前角色
        if (currentSeq != null) {
            vo.setCurrentCharacter(new CharacterSeqVO()
                    .setCharacterName(currentSeq.getCharacterName())
                    .setEnterKey(currentSeq.getEnterKey())
                    .setPortrait(currentSeq.getPortrait())
                    .setActionCount(currentSeq.getActions() != null ? currentSeq.getActions().size() : 0));
        }

        // 当前动作
        if (currentAction != null) {
            vo.setCurrentAction(toActionVO(currentAction));
        }

        // 所有角色序列摘要
        if (rotation != null && rotation.getCharacterSequences() != null) {
            List<CharacterSeqVO> seqs = rotation.getCharacterSequences().stream()
                    .map(seq -> new CharacterSeqVO()
                            .setCharacterName(seq.getCharacterName())
                            .setEnterKey(seq.getEnterKey())
                            .setActionCount(seq.getActions() != null ? seq.getActions().size() : 0)
                            .setActions(seq.getActions() != null
                                    ? seq.getActions().stream()
                                    .map(EngineController::toActionVO)
                                    .collect(Collectors.toList())
                                    : Collections.emptyList()))
                    .collect(Collectors.toList());
            vo.setCharacterSequences(seqs);
        }

        return ResponseEntity.ok(vo);
    }

    /**
     * 动作实体 → 视图（带节点类型）
     */
    private static ActionVO toActionVO(CharacterAction a) {
        return new ActionVO()
                .setId(a.getId())
                .setKey(a.getKey())
                .setName(a.getName())
                .setIcon(a.getIcon())
                .setActionType(a.getActionType() == null ? null : a.getActionType().name())
                .setActionTypeName(a.getActionType() == null ? null : a.getActionType().displayName);
    }

    @ApiOperation("开始执行轴")
    @PostMapping("/start")
    public ResponseEntity<StatusResponse> start() {
        if (rotationEngine.getCurrentRotation() == null) {
            return ResponseEntity.badRequest().body(
                    new StatusResponse().setError("请先加载一个轴"));
        }
        rotationEngine.start();
        return ResponseEntity.ok(new StatusResponse().setStatus("started"));
    }

    @ApiOperation("停止执行轴")
    @PostMapping("/stop")
    public ResponseEntity<StatusResponse> stop() {
        rotationEngine.stop();
        return ResponseEntity.ok(new StatusResponse().setStatus("stopped"));
    }

    @ApiOperation("暂停轴执行")
    @PostMapping("/pause")
    public ResponseEntity<StatusResponse> pause() {
        rotationEngine.pause();
        return ResponseEntity.ok(new StatusResponse().setStatus("paused"));
    }

    @ApiOperation("恢复轴执行")
    @PostMapping("/resume")
    public ResponseEntity<StatusResponse> resume() {
        rotationEngine.resume();
        return ResponseEntity.ok(new StatusResponse().setStatus("resumed"));
    }

    @ApiOperation("跳过当前步骤")
    @PostMapping("/skip")
    public ResponseEntity<StatusResponse> skip() {
        rotationEngine.skipToNext();
        return ResponseEntity.ok(new StatusResponse().setStatus("skipped"));
    }

    @ApiOperation("后退一步")
    @PostMapping("/back")
    public ResponseEntity<StatusResponse> back() {
        rotationEngine.goBack();
        return ResponseEntity.ok(new StatusResponse().setStatus("back"));
    }
}
