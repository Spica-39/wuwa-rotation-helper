<template>
  <div class="page log-page">
    <header class="page-hero">
      <div class="page-hero-main">
        <div>
          <h4>日志</h4>
          <p class="page-sub">
            仅显示本次启动后的内存日志，最多保留 {{ capacity }} 行
          </p>
        </div>
      </div>
      <div class="page-hero-actions">
        <n-button secondary :loading="loading" @click="reload">刷新</n-button>
      </div>
    </header>

    <!-- 工具栏 + 统计放进同一张卡，和下方日志列表形成两个明确的分区 -->
    <div class="log-panel">
      <div class="log-toolbar">
        <!-- 级别筛选：自绘分段控件，圆点与选中态都取日志行里同一套级别色 -->
        <div class="level-switch" role="group" aria-label="日志级别">
          <button
            v-for="opt in levelOptions"
            :key="opt.value"
            type="button"
            class="level-opt"
            :class="{ active: level === opt.value }"
            :style="{ '--lv': opt.color, '--lv-bg': opt.bg, '--lv-bd': opt.bd }"
            :aria-pressed="level === opt.value"
            @click="setLevel(opt.value)"
          >
            <span class="level-dot" />
            {{ opt.label }}
          </button>
        </div>

        <n-input
          v-model:value="keyword"
          class="log-search"
          size="small"
          clearable
          placeholder="关键字，回车搜索"
          @keydown.enter.prevent="searchNow"
          @clear="searchNow"
        />
        <n-button size="small" type="primary" @click="searchNow">搜索</n-button>

        <div class="log-follow">
          <n-switch v-model:value="autoScroll" size="small" />
          <span class="muted small">
            {{ autoScroll ? "跟随最新" : "已暂停跟随" }}
          </span>
        </div>
      </div>

      <div class="log-stats">
        <span
          >本次启动共 <b>{{ latestSeq }}</b> 行</span
        >
        <span
          >当前显示 <b>{{ lines.length }}</b> 行</span
        >
        <span v-if="isFiltering"
          >匹配 <b>{{ matched }}</b> 条</span
        >
        <span v-if="dropped > 0" class="log-warn">
          缓冲已满，较早的 {{ dropped }} 行已丢弃
        </span>
        <span v-if="error" class="log-error">{{ error }}</span>
        <span v-if="loading" class="muted">读取中…</span>
      </div>
    </div>

    <div class="log-list-wrap">
      <n-virtual-list
        ref="listRef"
        class="log-list"
        :items="lines"
        :item-size="22"
        key-field="seq"
        :on-scroll="handleScroll"
      >
        <template #default="{ item }">
          <div
            class="log-line"
            :class="levelClass(item)"
            :title="item.message"
            @click="copyLine(item)"
          >
            <span class="log-seq">{{ item.seq }}</span>
            <span class="log-time">{{ item.time }}</span>
            <span class="log-level">{{ item.level }}</span>
            <span class="log-logger">{{ shortLogger(item.logger) }}</span>
            <span class="log-msg">{{ item.message }}</span>
          </div>
        </template>
      </n-virtual-list>

      <div v-if="!lines.length" class="log-empty">
        {{ loading ? "读取中…" : emptyText }}
      </div>

      <button
        v-if="!autoScroll && pendingNew > 0"
        class="log-new"
        type="button"
        @click="jumpToLatest"
      >
        ↓ {{ pendingNew }} 条新日志
      </button>
    </div>

    <div class="log-tip">
      只保留本次启动后最近 {{ capacity }} 行；更早的日志请查看 logs
      目录下的文件。点击某一行可复制完整内容。
    </div>
  </div>
</template>

<script setup>
import {
  computed,
  nextTick,
  onMounted,
  onUnmounted,
  ref,
  shallowRef,
  watch,
} from "vue";
import { NButton, NInput, NSwitch, NVirtualList, useMessage } from "naive-ui";

const MAX_CLIENT_LINES = 5_000;
const POLL_INTERVAL_MS = 2_000;
const DEFAULT_TAIL = 1_000;
const INCREMENT_LIMIT = 500;
const QUERY_LIMIT = 2_000;

const message = useMessage();

// 级别选项自带配色，和日志行里的级别颜色保持一致，切换器因此能直接当图例看
const levelOptions = [
  {
    label: "全部",
    value: "ALL",
    color: "#00c8b4",
    bg: "rgba(0, 200, 180, 0.16)",
    bd: "rgba(0, 200, 180, 0.45)",
  },
  {
    label: "DEBUG",
    value: "DEBUG",
    color: "#8a8f98",
    bg: "rgba(255, 255, 255, 0.09)",
    bd: "rgba(255, 255, 255, 0.2)",
  },
  {
    label: "INFO",
    value: "INFO",
    color: "#4aa8ff",
    bg: "rgba(74, 168, 255, 0.14)",
    bd: "rgba(74, 168, 255, 0.42)",
  },
  {
    label: "WARN",
    value: "WARN",
    color: "#f0a020",
    bg: "rgba(240, 160, 32, 0.14)",
    bd: "rgba(240, 160, 32, 0.42)",
  },
  {
    label: "ERROR",
    value: "ERROR",
    color: "#ff5c5c",
    bg: "rgba(255, 92, 92, 0.14)",
    bd: "rgba(255, 92, 92, 0.42)",
  },
];

const level = ref("ALL");
const keyword = ref("");
const autoScroll = ref(true);

const lines = shallowRef([]);
const latestSeq = ref(0);
const oldestSeq = ref(0);
const capacity = ref(20_000);
const dropped = ref(0);
const matched = ref(0);
const pendingNew = ref(0);
const loading = ref(false);
const error = ref("");

const listRef = ref(null);

const isFiltering = computed(
  () => keyword.value.trim() !== "" || level.value !== "ALL",
);
const emptyText = computed(() =>
  isFiltering.value ? "没有匹配的日志" : "本次启动后暂无日志",
);

let pollTimer = null;
let keywordTimer = null;
let controller = null;
let requestId = 0;
let restarting = false;

function levelClass(item) {
  return "log-" + String(item.level || "info").toLowerCase();
}

function shortLogger(logger) {
  if (!logger) return "-";
  const parts = String(logger).split(".");
  return parts[parts.length - 1] || logger;
}

function buildUrl({ initial }) {
  const params = new URLSearchParams();
  const q = keyword.value.trim();
  if (q) params.set("q", q);
  if (level.value !== "ALL") params.set("level", level.value);

  if (initial) {
    if (q || level.value !== "ALL") {
      params.set("limit", String(QUERY_LIMIT));
    } else {
      params.set("tail", String(DEFAULT_TAIL));
    }
  } else {
    params.set("afterSeq", String(latestSeq.value));
    params.set("limit", String(INCREMENT_LIMIT));
  }

  const suffix = params.toString();
  return suffix ? `/api/logs?${suffix}` : "/api/logs";
}

function resetData() {
  lines.value = [];
  latestSeq.value = 0;
  oldestSeq.value = 0;
  dropped.value = 0;
  matched.value = 0;
  pendingNew.value = 0;
  error.value = "";
}

function applyData(data, replace) {
  // 后端重启后 seq 会归零：清空并重新拉一次首屏，避免把新实例日志接到旧序号后面。
  if (latestSeq.value > 0 && data.latestSeq < latestSeq.value) {
    if (restarting) return;
    restarting = true;
    resetData();
    loadInitial().finally(() => {
      restarting = false;
    });
    return;
  }

  latestSeq.value = data.latestSeq || 0;
  oldestSeq.value = data.oldestSeq || 0;
  capacity.value = data.capacity || capacity.value;
  dropped.value = data.dropped || 0;

  const incoming = Array.isArray(data.lines) ? data.lines : [];
  if (replace) {
    lines.value = incoming.slice(-MAX_CLIENT_LINES);
    matched.value = data.matched || incoming.length;
    pendingNew.value = 0;
  } else {
    if (isFiltering.value && incoming.length) {
      matched.value += incoming.length;
    }
    if (!incoming.length) return;
    const merged = lines.value.concat(incoming);
    lines.value =
      merged.length > MAX_CLIENT_LINES
        ? merged.slice(merged.length - MAX_CLIENT_LINES)
        : merged;
    if (!autoScroll.value) pendingNew.value += incoming.length;
  }

  if (autoScroll.value) scrollToBottom();
}

async function request(url, replace) {
  const id = ++requestId;
  if (controller) controller.abort();
  controller = new AbortController();
  loading.value = true;
  error.value = "";

  try {
    const resp = await fetch(url, { signal: controller.signal });
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    const data = await resp.json();
    if (id !== requestId) return;
    applyData(data, replace);
  } catch (e) {
    if (e && e.name === "AbortError") return;
    if (id !== requestId) return;
    error.value = e && e.message ? `加载失败：${e.message}` : "加载失败";
  } finally {
    if (id === requestId) loading.value = false;
  }
}

function loadInitial() {
  return request(buildUrl({ initial: true }), true);
}

function poll() {
  if (document.hidden || loading.value) return;
  request(buildUrl({ initial: false }), false);
}

async function scrollToBottom() {
  await nextTick();
  listRef.value?.scrollTo({ position: "bottom" });
}

function handleScroll(e) {
  const el = e && e.target;
  if (!el) return;
  const atBottom = el.scrollHeight - el.scrollTop - el.clientHeight <= 24;
  if (atBottom) {
    if (!autoScroll.value) autoScroll.value = true;
    pendingNew.value = 0;
  } else if (autoScroll.value) {
    autoScroll.value = false;
  }
}

function searchNow() {
  if (keywordTimer) {
    clearTimeout(keywordTimer);
    keywordTimer = null;
  }
  applyFilter();
}

function setLevel(value) {
  if (level.value === value) return;
  level.value = value;
  applyFilter();
}

function applyFilter() {
  if (keywordTimer) {
    clearTimeout(keywordTimer);
    keywordTimer = null;
  }
  resetData();
  loadInitial();
}

function reload() {
  resetData();
  loadInitial();
}

function jumpToLatest() {
  autoScroll.value = true;
  pendingNew.value = 0;
  scrollToBottom();
}

async function copyLine(item) {
  try {
    const text = `${item.time} [${item.thread}] ${item.level} ${item.logger} - ${item.message}`;
    await navigator.clipboard.writeText(text);
    message.success("已复制日志内容");
  } catch {
    message.warning("复制失败，请手动选中文本");
  }
}

watch(keyword, () => {
  if (keywordTimer) clearTimeout(keywordTimer);
  keywordTimer = setTimeout(applyFilter, 300);
});

watch(autoScroll, (value) => {
  if (value) jumpToLatest();
});

function onVisibilityChange() {
  if (!document.hidden) poll();
}

onMounted(() => {
  loadInitial();
  pollTimer = setInterval(poll, POLL_INTERVAL_MS);
  document.addEventListener("visibilitychange", onVisibilityChange);
});

onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer);
  if (keywordTimer) clearTimeout(keywordTimer);
  if (controller) controller.abort();
  document.removeEventListener("visibilitychange", onVisibilityChange);
});
</script>

<style scoped>
/* .page 是 content-box（max-width 只约束内容，含 padding 实际 1240px）；
   这里为了做整屏 flex 高度用了 border-box，所以 max-width 要补上左右 padding，
   才能和其他页面一样得到 1200px 的内容宽度。 */
.log-page {
  display: flex;
  flex-direction: column;
  max-width: 1240px;
  height: calc(100vh - 54px);
  padding: 24px 20px 12px;
  box-sizing: border-box;
}

.log-panel {
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 10px;
  padding: 10px 12px;
  border: 1px solid var(--wv-border);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
}

.log-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

/* 级别切换：分段控件，圆点用日志行同一套级别色，选中态填该色的低透明度底 */
.level-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  border: 1px solid var(--wv-border);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.025);
}

.level-opt {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 22px;
  padding: 0 10px 0 9px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  font-family: inherit;
  font-size: 12px;
  line-height: 1;
  letter-spacing: 0.02em;
  color: rgba(255, 255, 255, 0.5);
  cursor: pointer;
  transition:
    color 0.16s ease,
    background 0.16s ease,
    border-color 0.16s ease;
}

.level-opt:hover {
  color: rgba(255, 255, 255, 0.82);
  background: rgba(255, 255, 255, 0.05);
}

.level-opt:focus-visible {
  outline: 1px solid var(--lv-bd);
  outline-offset: 1px;
}

.level-opt.active,
.level-opt.active:hover {
  color: var(--lv);
  background: var(--lv-bg);
  border-color: var(--lv-bd);
}

.level-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--lv);
  opacity: 0.58;
  transition:
    opacity 0.16s ease,
    box-shadow 0.16s ease;
}

.level-opt.active .level-dot {
  opacity: 1;
  box-shadow: 0 0 7px var(--lv);
}

.log-search {
  width: 260px;
}

.log-follow {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-left: auto;
}

.log-stats {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  padding-top: 8px;
  border-top: 1px dashed rgba(255, 255, 255, 0.07);
  font-size: 12px;
  color: var(--wv-text-2);
}

.log-stats b {
  color: rgba(255, 255, 255, 0.86);
  font-weight: 600;
}

.log-warn {
  color: #f0a020;
}

.log-error {
  color: #ff5c5c;
}

.log-list-wrap {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow: hidden;
  border: 1px solid var(--wv-border);
  border-radius: 8px;
  background: #0b0b0f;
}

.log-list {
  height: 100%;
}

.log-line {
  display: grid;
  grid-template-columns: 70px 92px 48px 150px minmax(0, 1fr);
  align-items: center;
  box-sizing: border-box;
  height: 22px;
  padding: 0 10px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.03);
  font-family: Consolas, "Cascadia Mono", monospace;
  font-size: 12px;
  line-height: 22px;
  white-space: nowrap;
  overflow: hidden;
  cursor: copy;
}

.log-line:hover {
  background: rgba(255, 255, 255, 0.04);
}

.log-seq {
  padding-right: 10px;
  color: rgba(255, 255, 255, 0.28);
  text-align: right;
}

.log-time {
  color: rgba(255, 255, 255, 0.45);
}

.log-level {
  font-weight: 700;
}

.log-logger {
  padding-right: 8px;
  overflow: hidden;
  color: rgba(255, 255, 255, 0.4);
  text-overflow: ellipsis;
}

.log-msg {
  overflow: hidden;
  color: rgba(255, 255, 255, 0.82);
  text-overflow: ellipsis;
}

.log-debug .log-level {
  color: #8a8f98;
}

.log-info .log-level {
  color: #4aa8ff;
}

.log-warn .log-level {
  color: #f0a020;
}

.log-error .log-level {
  color: #ff5c5c;
}

.log-error .log-msg {
  color: #ffb3b3;
}

.log-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--wv-text-2);
  font-size: 13px;
  pointer-events: none;
}

.log-new {
  position: absolute;
  left: 50%;
  bottom: 14px;
  padding: 4px 12px;
  border: 1px solid rgba(0, 200, 180, 0.45);
  border-radius: 999px;
  background: rgba(16, 16, 20, 0.94);
  color: var(--wv-primary);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  transform: translateX(-50%);
}

.log-tip {
  margin-top: 8px;
  color: var(--wv-text-2);
  font-size: 12px;
}
</style>
