/**
 * 通用动作（普攻/重击/跳跃/声骸/自定义）共享定义。
 * icon 为 templates/common/ 下的相对路径，写进轴 JSON 的 icon 字段；
 * 显示时经 iconSrc 走 /api/assets/image 接口。
 */

/** actionType → 默认图标相对路径（旧轴 icon 为空时按此回填） */
export const COMMON_ACTION_ICONS = {
  BASIC_ATTACK: "common/attack_normal.png",
  HEAVY_ATTACK: "common/attack_heavy.png",
  JUMP: "common/jump.png",
  ECHO: "common/echo.png",
  CUSTOM: "common/custom_action.png",
};

/** icon 字段 → 可显示 URL：已是完整 URL（资产图）直接用；相对路径走资产接口 */
export function iconSrc(icon) {
  if (!icon) return null;
  return icon.startsWith("/") || icon.startsWith("http")
    ? icon
    : "/api/assets/image?path=" + encodeURIComponent(icon);
}

/** 动作的显示图标：优先自身 icon，缺失时按 actionType 回填通用图标 */
export function resolveActionIcon(action) {
  if (action.icon) return action.icon;
  return COMMON_ACTION_ICONS[action.actionType] || null;
}

/** 通用动作默认推进延迟（ms）：画面无可检测变化，按固定延时推进 */
export const COMMON_ACTION_DELAY_MS = 500;

/** 只靠固定延时推进的类型（没有可识别图标变化） */
const TIMED_ACTION_TYPES = new Set([
  "BASIC_ATTACK",
  "HEAVY_ATTACK",
  "JUMP",
  "CUSTOM",
]);

/**
 * 动作的推进 trigger：优先自身配置；通用动作（普攻/重击/跳跃/声骸/自定义）
 * 缺失时回填默认 DELAY，避免旧轴/漏配时立即跳过。
 */
export function resolveActionTrigger(action) {
  if (action.trigger) return action.trigger;
  if (
    COMMON_ACTION_ICONS[action.actionType] ||
    TIMED_ACTION_TYPES.has(action.actionType)
  ) {
    return { type: "DELAY", ms: COMMON_ACTION_DELAY_MS };
  }
  return null;
}
