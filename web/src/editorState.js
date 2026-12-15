import { ref } from "vue";

/**
 * 轴编辑器当前是否有编排内容。
 * <p>模块级共享：轴管理跳转前检查，编辑器内随 characterSequences 同步。
 * 编辑器组件被 keep-alive 缓存，离开页面内容不丢，此标记才可靠。
 */
export const editorHasContent = ref(false);
