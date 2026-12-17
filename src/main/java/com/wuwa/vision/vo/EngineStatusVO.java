package com.wuwa.vision.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 引擎状态视图 — {@code GET /api/engine/status} 的完整响应。
 *
 * <p>包含引擎运行状态、当前执行进度、队伍角色序列等全部信息。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
public class EngineStatusVO {

    // ═══════════════════════════════════════════════
    //  基本状态
    // ═══════════════════════════════════════════════

    /**
     * 引擎是否正在执行轴
     */
    private boolean running;

    /**
     * 是否处于启动倒计时（编队检查已过，尚未真正开跑）
     */
    private boolean countdown;

    /**
     * 倒计时剩余毫秒；{@code countdown=false} 时为 0
     */
    private long countdownRemainingMs;

    /**
     * 当前加载的轴文件名（去 .json），未加载时为 null（字段名保留以兼容前端）
     */
    private String rotationName;

    // ═══════════════════════════════════════════════
    //  新格式：角色 / 动作索引
    // ═══════════════════════════════════════════════

    /**
     * 当前角色在队伍中的索引（0-based，-1 表示未开始）
     */
    private int currentCharacterIndex;

    /**
     * 当前角色内的动作索引。
     * <ul>
     *   <li>{@code -2} — 未开始</li>
     *   <li>{@code -1} — 等待入场确认中</li>
     *   <li>{@code >= 0} — 正在执行该索引的动作</li>
     * </ul>
     */
    private int currentActionIndex;

    /**
     * 队伍总角色数
     */
    private int totalCharacters;

    /**
     * 当前正在执行的角色信息，未开始时为 null
     */
    private CharacterSeqVO currentCharacter;

    /**
     * 当前正在执行的动作信息，等待入场或未开始时为 null
     */
    private ActionVO currentAction;

    /**
     * 完整队伍的角色动作序列列表
     */
    private List<CharacterSeqVO> characterSequences;
}
