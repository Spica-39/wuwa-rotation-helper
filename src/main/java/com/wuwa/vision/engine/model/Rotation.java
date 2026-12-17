package com.wuwa.vision.engine.model;

import lombok.Data;

import java.util.List;

/**
 * 一个完整的"轴"（输出循环流程）。
 *
 * <p>{@link #characterSequences} 按角色分组动作序列。
 *
 * <p>引擎加载时使用 {@code characterSequences}。
 *
 * <pre>
 *   "name": "今汐-散华-维里奈",
 *   "characterSequences": [
 *     { "characterName": "今汐", "enterKey": "1", "actions": [ ... ] },
 *     ...
 *   ]
 * </pre>
 */
@Data
public class Rotation {

    /**
     * 兼容字段：不参与识别。后端扫描/导入时同步为文件名（去 .json），即轴的唯一标识。
     */
    private String name;

    /**
     * 创建时间（yyyy-MM-dd HH:mm:ss，本地时间，由后端写入）。
     * <p>首次保存/导入时生成，后续更新保持不变。
     */
    private String createdAt;

    /**
     * 最后保存时间（yyyy-MM-dd HH:mm:ss，本地时间，由后端写入）。
     * <p>每次保存都会刷新。
     */
    private String updatedAt;

    /**
     * 作者/创建者
     */
    private String author;

    /**
     * 适配的游戏版本号
     */
    private String gameVersion;

    /**
     * 各角色的属性达标要求（如共鸣效率门槛），每角色一条。
     * <p>纯提示元数据：供使用者核对角色属性是否达标，引擎执行时不读取。
     */
    private List<StatRequirement> statRequirements;

    /**
     * 编队定义（可选）。
     * <p>描述队伍中的角色及其头像模板，引擎在执行轴前通过头像匹配
     * 验证实际编队是否与轴定义一致。
     * <p>为 null 或空时跳过编队检查（兼容旧轴）。
     */
    private List<CharacterFormation> formation;

    /**
     * 启动倒计时（毫秒）：点「开始」后先倒数，到 0 才真正调度执行。
     * <p>编队检查在倒计时<b>之前</b>完成——编队不对立刻报错，不浪费倒数。
     * <p>缺省 {@code 3000}（3 秒）；显式配置为 0 或负数则关闭倒计时。
     */
    private long startCountdownMs = 3000;

    /**
     * 角色动作序列列表。
     * <p>按队伍顺序排列，每个角色包含自己的连招动作。
     */
    private List<CharacterSequence> characterSequences;
}
