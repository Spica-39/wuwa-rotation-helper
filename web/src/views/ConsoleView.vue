<template>
  <div class="page">
    <!-- ─── 状态卡片 ───────────────────────────────── -->
    <div class="grid-4 mb-4">
      <n-card size="small" class="stat-card">
        <div class="muted small">引擎状态</div>
        <div class="stat-value" :class="statusClass">{{ statusText }}</div>
      </n-card>
      <n-card size="small" class="stat-card">
        <div class="muted small">当前轴</div>
        <div class="stat-value text-primary">
          {{ status?.rotationName || "未加载" }}
        </div>
      </n-card>
      <n-card size="small" class="stat-card">
        <div class="muted small">当前角色</div>
        <div class="stat-value">{{ characterDisplay }}</div>
      </n-card>
      <n-card size="small" class="stat-card">
        <div class="muted small">当前动作</div>
        <div class="stat-value">{{ actionDisplay }}</div>
      </n-card>
    </div>

    <!-- ─── 角色序列详情 ────────────────────────────── -->
    <n-card
      v-if="showDetail"
      class="mb-4"
      size="small"
      :title="'角色序列 — ' + status.characterSequences.length + ' 名角色'"
    >
      <div class="grid-3">
        <div
          class="seq-card"
          :class="seqClass(ci)"
          v-for="(seq, ci) in status.characterSequences"
          :key="ci"
        >
          <div
            class="seq-name"
            :class="{ 'text-primary': ci === status.currentCharacterIndex }"
          >
            {{ ci === status.currentCharacterIndex ? "▶ " : ""
            }}{{ seq.characterName }}
          </div>
          <div class="muted small mb-1">[{{ seq.enterKey }}] 入场</div>
          <div class="seq-actions">
            <template v-for="(a, ai) in seq.actions || []" :key="ai">
              <n-tag
                class="action-badge"
                size="small"
                :type="badgeType(ci, ai)"
                :bordered="badgeBordered(ci, ai)"
                :class="{ 'current-action': isCurrentAction(ci, ai) }"
                >{{ a.key }}</n-tag
              >
              <span
                class="muted small"
                v-if="ai < (seq.actions || []).length - 1"
                >→</span
              >
            </template>
          </div>
        </div>
      </div>

      <template v-if="showActionDetail">
        <n-divider />
        <div class="action-detail">
          <div class="muted mb-1">当前按键</div>
          <div class="mb-3">
            <kbd class="kbd-big">{{ actionKey }}</kbd>
          </div>
          <div class="muted mb-1">动作名</div>
          <div class="action-name">{{ actionName }}</div>
        </div>
      </template>
    </n-card>

    <!-- ─── 控制按钮 ───────────────────────────────── -->
    <!-- 只保留核心的开始/停止；暂停/继续/跳过/后退暂时隐藏（托盘菜单仍有跳过），
         后端 API 未动，恢复时取消注释即可 -->
    <n-flex :size="8" wrap>
      <n-button
        type="success"
        :loading="pending === 'start'"
        :disabled="pending !== null || startDisabled"
        @click="engineAction('start')"
        >▶ 开始</n-button
      >
      <n-button
        type="warning"
        :loading="pending === 'stop'"
        :disabled="pending !== null || stopDisabled"
        @click="engineAction('stop')"
        >⏹ 停止</n-button
      >
      <!-- <n-button tertiary type="warning" @click="engineAction('pause')"
        >⏸ 暂停</n-button
      >
      <n-button tertiary type="info" @click="engineAction('resume')"
        >▶ 继续</n-button
      >
      <n-button quaternary @click="engineAction('skip')">⏭ 跳过</n-button>
      <n-button quaternary @click="engineAction('back')">↩ 后退</n-button> -->
    </n-flex>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from "vue";
import { NCard, NTag, NButton, NFlex, NDivider, useMessage } from "naive-ui";

const message = useMessage();
const status = ref(null);
/** 进行中的请求（'start' | 'stop' | null）——请求期间两个按钮都禁用，防连点 */
const pending = ref(null);
let timer = null;
let fastPoll = false;

// 运行/倒计时中不能再点开始；未运行不能点停止（停止本身幂等，但没意义）
const startDisabled = computed(() => {
  const s = status.value;
  return !!(s && (s.running || s.countdown));
});
const stopDisabled = computed(() => {
  const s = status.value;
  return !s || !(s.running || s.countdown);
});

async function engineAction(action) {
  if (pending.value) return; // 双保险：禁用生效前的极短空隙也拦住
  pending.value = action;
  try {
    const resp = await fetch("/api/engine/" + action, { method: "POST" });
    const data = await resp.json();
    if (!resp.ok) message.error(data.error || "操作失败");
    await refreshStatus(); // 状态刷完再解锁，避免旧状态下按钮闪现可点
  } catch (e) {
    message.error("网络错误，操作失败");
  } finally {
    pending.value = null;
  }
}

// ── 状态刷新（原 index.html refreshStatus 逻辑 1:1） ──
async function refreshStatus() {
  try {
    const resp = await fetch("/api/engine/status");
    status.value = await resp.json();
  } catch (e) {
    console.error("状态刷新失败", e);
  }
}

// 引擎状态文案与配色
const statusText = computed(() => {
  const s = status.value;
  if (!s) return "● 就绪";
  if (s.countdown) {
    const sec = Math.ceil((s.countdownRemainingMs || 0) / 1000);
    return "⏳ 倒计时 " + sec + "s";
  }
  if (s.running) return "● 运行中";
  if (s.rotationName) return "● 已加载";
  return "● 就绪";
});

const statusClass = computed(() => {
  const s = status.value;
  if (!s) return "muted";
  if (s.countdown) return "text-primary";
  if (s.running) return "text-success";
  if (s.rotationName) return "text-primary";
  return "muted";
});

// 有角色序列才显示详情卡片
const showDetail = computed(
  () =>
    !!(
      status.value &&
      status.value.characterSequences &&
      status.value.characterSequences.length > 0
    ),
);

function isCurrentAction(ci, ai) {
  return (
    ci === status.value.currentCharacterIndex &&
    ai === status.value.currentActionIndex
  );
}

// 角色卡片状态：当前=高亮描边，已完成=淡色，未开始=默认
function seqClass(ci) {
  const s = status.value;
  if (ci === s.currentCharacterIndex) return "current";
  if (ci < s.currentCharacterIndex) return "done";
  return "";
}

// 动作徽章配色：已完成/当前=实底，未到=描边
function badgeType(ci, ai) {
  const s = status.value;
  if (ci < s.currentCharacterIndex) return "success";
  if (ci === s.currentCharacterIndex) {
    if (ai < s.currentActionIndex) return "success";
    if (ai === s.currentActionIndex) return "info";
  }
  return "default";
}

function badgeBordered(ci, ai) {
  const s = status.value;
  if (ci < s.currentCharacterIndex) return false;
  if (ci === s.currentCharacterIndex) {
    if (ai <= s.currentActionIndex) return false;
  }
  return true;
}

// 当前动作详情区（入场等待 / 具体动作 / 隐藏）
const showActionDetail = computed(() => {
  const s = status.value;
  if (!showDetail.value) return false;
  if (s.currentActionIndex === -1) return true;
  return !!s.currentAction;
});

const actionKey = computed(() => {
  const s = status.value;
  if (s.currentActionIndex === -1) return "⏳";
  return (s.currentAction && s.currentAction.key) || "-";
});

const actionName = computed(() => {
  const s = status.value;
  if (s.currentActionIndex === -1) return "等待入场确认...";
  return (s.currentAction && s.currentAction.name) || "-";
});

const characterDisplay = computed(() => {
  const s = status.value;
  if (!showDetail.value) return "-";
  return s.currentCharacterIndex >= 0 && s.currentCharacter
    ? s.currentCharacter.characterName
    : "-";
});

const actionDisplay = computed(() => {
  const s = status.value;
  if (!showDetail.value) return "- / -";
  return s.currentActionIndex >= 0 && s.currentCharacter
    ? s.currentActionIndex + 1 + " / " + s.currentCharacter.totalActions
    : "- / -";
});

onMounted(() => {
  refreshStatus();
  // 倒计时期间半秒刷新（秒数跳动更跟手），其余 2s 轮询
  timer = setInterval(() => {
    refreshStatus();
    const wantFast = !!(status.value && status.value.countdown);
    if (wantFast !== fastPoll) {
      fastPoll = wantFast;
      clearInterval(timer);
      timer = setInterval(refreshStatus, wantFast ? 500 : 2000);
    }
  }, 500);
});

onUnmounted(() => clearInterval(timer));
</script>

<style scoped>
.stat-card {
  text-align: center;
}
.stat-card :deep(.n-card__content) {
  padding: 16px 12px;
}
.stat-value {
  font-size: 20px;
  font-weight: 700;
  margin-top: 4px;
}
.text-primary {
  color: var(--wv-primary);
}

.seq-card {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid var(--wv-border);
  border-radius: 10px;
  padding: 12px;
  text-align: center;
  transition:
    border-color 0.2s,
    opacity 0.2s;
}
.seq-card.current {
  background: rgba(0, 200, 180, 0.08);
  border-color: var(--wv-primary);
}
.seq-card.done {
  background: rgba(99, 230, 190, 0.06);
  border-color: rgba(99, 230, 190, 0.3);
}
.seq-card:not(.current) {
  opacity: 0.55;
}
.seq-name {
  font-weight: 700;
  margin-bottom: 4px;
}
.seq-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
  justify-content: center;
}
.current-action {
  animation: pulse 1s infinite;
}
.action-name {
  font-size: 17px;
}
</style>
