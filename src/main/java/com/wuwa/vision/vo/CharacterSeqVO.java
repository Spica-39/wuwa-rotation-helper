package com.wuwa.vision.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 角色序列视图 — 引擎状态中一个角色及其连招动作的摘要。
 *
 * <p>对应 {@link com.wuwa.vision.engine.model.CharacterSequence} 实体，
 * 仅暴露前端渲染需要的字段。
 *
 * <p>在 {@link EngineStatusVO} 中有两种用途：
 * <ul>
 *   <li>{@link EngineStatusVO#currentCharacter} — 当前正在执行的角色
 *       （此时 {@link #actions} 为 null，仅用 {@link #actionCount} 展示总数）</li>
 *   <li>{@link EngineStatusVO#characterSequences} — 完整队伍的角色列表
 *       （此时包含全部 {@link #actions}）</li>
 * </ul>
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
public class CharacterSeqVO {

    /**
     * 角色名称，如 "今汐"
     */
    private String characterName;

    /**
     * 入场按键，即切换到该角色的快捷键，如 "1"
     */
    private String enterKey;

    /**
     * 角色头像图标文件名，如 "jinxi_portrait.png"。为 null 时前端显示文字
     */
    private String portrait;

    /**
     * 该角色的动作总数
     */
    private int actionCount;

    /**
     * 连招动作列表，按执行顺序排列。仅在队伍列表中出现，当前角色为 null
     */
    private List<ActionVO> actions;
}
