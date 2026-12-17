<template>
  <div class="page">
    <header class="page-hero">
      <div class="page-hero-main">
        <div>
          <h4>轴管理</h4>
          <p class="page-sub">{{ heroSub }}</p>
        </div>
      </div>
      <div class="page-hero-actions">
        <n-button secondary @click="rescanRotations()">刷新</n-button>
        <n-button type="primary" @click="showImport = true">导入轴</n-button>
      </div>
    </header>

    <!-- ─── 轴列表 ───────────────────────────────── -->
    <div class="grid-auto">
      <div v-if="rotations === null" class="empty-hint">加载中...</div>
      <div v-else-if="rotations.length === 0" class="empty-hint">
        暂无轴文件，请先导入
      </div>
      <n-card
        v-else
        v-for="r in rotations"
        :key="r.id"
        size="small"
        class="rotation-card"
        @click="showVisual(r.id)"
      >
        <template #header>
          <div class="rotation-card-head">
            <span class="rotation-title">{{ r.name }}</span>
            <span class="rotation-hint">流程可视化</span>
          </div>
        </template>
        <div class="muted small">
          <div>作者: {{ r.author }} | 版本: {{ r.gameVersion }}</div>
          <div>角色: {{ (r.characters || []).join(" / ") || "未指定" }}</div>
          <div>
            角色数: {{ r.characterCount || "-" }} | 步骤数:
            {{ r.stepCount ?? "-" }}
          </div>
          <div>
            创建: {{ formatTimestamp(r.createdAt) }} | 更新:
            {{ formatTimestamp(r.updatedAt) }}
          </div>
        </div>
        <template #footer>
          <n-flex :size="8">
            <n-button
              class="grow"
              tertiary
              type="info"
              @click.stop="showDetail(r.id)"
              >详情</n-button
            >
            <n-button
              class="grow"
              tertiary
              type="warning"
              @click.stop="showVisual(r.id)"
              >可视化</n-button
            >
            <n-button class="grow" type="success" @click.stop="loadDirect(r.id)"
              >加载</n-button
            >
            <n-button
              class="grow"
              tertiary
              type="primary"
              @click.stop="confirmReedit(r.id, r.name)"
              >编辑</n-button
            >
          </n-flex>
        </template>
      </n-card>
    </div>

    <!-- ─── 导入弹窗 ─────────────────────────────── -->
    <n-modal
      v-model:show="showImport"
      preset="card"
      title="导入轴"
      style="width: 640px"
      :bordered="false"
    >
      <n-form label-placement="top">
        <n-form-item label="轴名称（唯一标识）">
          <n-input
            v-model:value="importId"
            placeholder="例如：今汐速切"
            :maxlength="ROTATION_NAME_MAX"
            :allow-input="isRotationNameAllowed"
          />
        </n-form-item>
        <div class="import-hint">
          轴名称即唯一标识，导入后会同步为 JSON 中的 name；同名轴将被覆盖。
        </div>
        <n-form-item label="JSON 内容">
          <n-input
            v-model:value="importJson"
            type="textarea"
            :rows="12"
            placeholder="粘贴轴 JSON ..."
          />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-flex :size="8" justify="end">
          <n-button quaternary @click="showImport = false">取消</n-button>
          <n-button type="primary" @click="importRotation()">导入</n-button>
        </n-flex>
      </template>
    </n-modal>

    <!-- ─── 详情弹窗 ─────────────────────────────── -->
    <n-modal
      v-model:show="showDetailModal"
      preset="card"
      :title="detailTitle"
      style="width: 720px"
      :bordered="false"
    >
      <pre class="json-box">{{ detailJson }}</pre>
      <template #footer>
        <n-flex :size="8" justify="end">
          <n-button quaternary type="error" @click="deleteRotation()"
            >🗑 删除</n-button
          >
          <n-button type="primary" @click="loadToEngine()">加载到引擎</n-button>
        </n-flex>
      </template>
    </n-modal>

    <!-- ─── 流程可视化大框 ───────────────────────── -->
    <n-modal
      v-model:show="showVisualModal"
      preset="card"
      :title="visualTitle"
      class="visual-modal"
      style="width: min(1100px, 94vw)"
      :bordered="false"
    >
      <div class="visual-wrap" v-if="visualData">
        <!-- 元信息 -->
        <div class="visual-meta">
          <div class="meta-cell">
            <div class="meta-label">作者</div>
            <div class="meta-value">{{ visualData.author || "—" }}</div>
          </div>
          <div class="meta-cell">
            <div class="meta-label">游戏版本</div>
            <div class="meta-value">{{ visualData.gameVersion || "—" }}</div>
          </div>
          <div class="meta-cell">
            <div class="meta-label">角色 · 步骤</div>
            <div class="meta-value meta-counts">
              <span>{{ sequences.length }}<em>角色</em></span>
              <span>{{ totalSteps }}<em>步骤</em></span>
            </div>
          </div>
          <div class="meta-cell meta-cell-grow">
            <div class="meta-label">编队</div>
            <div class="meta-value meta-chips">
              <template v-if="formationNames.length">
                <span
                  class="meta-chip"
                  v-for="(n, i) in formationNames"
                  :key="i"
                  >{{ n }}</span
                >
              </template>
              <span v-else class="meta-empty">未指定</span>
            </div>
          </div>
          <div class="meta-cell meta-cell-req" v-if="statReqItems.length">
            <div class="meta-label">达标要求 · 共鸣效率</div>
            <div class="meta-value meta-chips">
              <span
                class="meta-chip meta-chip-req"
                v-for="(r, i) in statReqItems"
                :key="i"
                >{{ r.name }}<b>{{ r.text }}</b></span
              >
            </div>
          </div>
        </div>

        <!-- 流程主体 -->
        <div v-if="sequences.length === 0" class="empty-hint">
          该轴没有角色序列
        </div>
        <div v-else class="flow">
          <template v-for="(seq, si) in sequences" :key="si">
            <div v-if="si > 0" class="stage-arrow">⬇ 切换角色（自动推进）</div>
            <div class="seq-stage">
              <div class="stage-head">
                <n-tag size="small" type="info">#{{ si + 1 }}</n-tag>
                <img
                  v-if="seq.portrait"
                  class="portrait"
                  :src="imageSrc(seq.portrait)"
                  alt=""
                  @error="(e) => (e.target.style.display = 'none')"
                />
                <span class="stage-name">{{ seq.characterName }}</span>
                <n-tag size="small" :bordered="false">
                  [{{ seq.enterKey || "?" }}] 入场
                </n-tag>
                <n-tag
                  size="small"
                  :bordered="false"
                  :type="seq.enterMode === 'INTRO' ? 'warning' : 'default'"
                >
                  {{ seq.enterMode === "INTRO" ? "变奏入场" : "普通入场" }}
                </n-tag>
                <n-tag
                  v-if="statReqBrief(seq.characterName)"
                  size="tiny"
                  :bordered="false"
                  type="error"
                  title="共鸣效率达标要求"
                >
                  共鸣 {{ statReqBrief(seq.characterName) }}
                </n-tag>
                <span
                  v-if="seq.enterTrigger"
                  class="c-chip trig"
                  :title="JSON.stringify(seq.enterTrigger)"
                  >👁 {{ condBrief(seq.enterTrigger, false) }}</span
                >
              </div>

              <div class="action-chain">
                <template v-for="(a, ai) in seq.actions || []" :key="ai">
                  <div
                    class="action-tile"
                    :class="{ active: isActive(si, ai) }"
                    @click.stop="selectAction(si, ai)"
                    :title="a.description || a.name || ''"
                  >
                    <span class="tile-order">{{ ai + 1 }}</span>
                    <div class="tile-icon">
                      <span
                        v-if="!actionIcon(a) || iconFailed(si, ai)"
                        class="icon-fb"
                        >{{ a.key || "?" }}</span
                      >
                      <img
                        v-if="actionIcon(a) && !iconFailed(si, ai)"
                        :src="actionIcon(a)"
                        alt=""
                        @error="onIconError(si, ai)"
                      />
                    </div>
                    <div class="tile-name">{{ a.name || "未命名" }}</div>
                    <div class="tile-sub">
                      <kbd :title="a.key || ''">{{ a.key || "?" }}</kbd>
                      <n-tag size="tiny" :bordered="false">
                        {{ actionTypeLabel(a.actionType) }}
                      </n-tag>
                    </div>
                    <div class="tile-conds">
                      <span
                        v-if="a.ready"
                        class="c-chip ready"
                        :title="JSON.stringify(a.ready)"
                        >✅ {{ condBrief(a.ready, true) }}</span
                      >
                      <span
                        v-if="actionTrigger(a)"
                        class="c-chip trig"
                        :title="JSON.stringify(actionTrigger(a))"
                        >⚡ {{ condBrief(actionTrigger(a), false) }}</span
                      >
                    </div>
                  </div>
                  <span
                    v-if="ai < (seq.actions || []).length - 1"
                    class="chain-arrow"
                    >→</span
                  >
                </template>
                <span
                  v-if="!seq.actions || seq.actions.length === 0"
                  class="muted small"
                  >（无动作）</span
                >
              </div>
            </div>
          </template>
        </div>

        <!-- 选中动作详情 -->
        <div v-if="selectedAction" class="detail-panel">
          <div class="detail-head">
            <n-tag size="small" type="primary">
              动作 #{{ selected.ai + 1 }}
            </n-tag>
            <strong>{{ selectedAction.name || "未命名" }}</strong>
            <kbd>{{ selectedAction.key || "?" }}</kbd>
            <n-tag size="small" :bordered="false">
              {{ actionTypeLabel(selectedAction.actionType) }}
            </n-tag>
            <n-button
              size="tiny"
              quaternary
              @click="selected = null"
              style="margin-left: auto"
              >✕</n-button
            >
          </div>
          <div v-if="selectedAction.description" class="muted small">
            说明: {{ selectedAction.description }}
          </div>
          <div v-if="selectedAction.notes" class="muted small">
            备注: {{ selectedAction.notes }}
          </div>
          <div class="cond-grid">
            <div class="cond-block" v-if="selectedAction.ready">
              <div class="cond-title">✅ 就绪条件（技能可用提示）</div>
              <div
                class="kv"
                v-for="[k, v] in condRows(selectedAction.ready, true)"
                :key="'r' + k"
              >
                <span>{{ k }}</span
                ><span>{{ v }}</span>
              </div>
            </div>
            <div class="cond-block" v-if="actionTrigger(selectedAction)">
              <div class="cond-title">⚡ 触发条件（推进下一步）</div>
              <div
                class="kv"
                v-for="[k, v] in condRows(actionTrigger(selectedAction), false)"
                :key="'t' + k"
              >
                <span>{{ k }}</span
                ><span>{{ v }}</span>
              </div>
            </div>
          </div>
          <div
            v-if="!selectedAction.ready && !actionTrigger(selectedAction)"
            class="muted small"
          >
            该动作没有 ready / trigger 条件
          </div>
        </div>
        <div v-else class="muted small visual-tip">
          💡 点击动作块查看其就绪 / 触发条件详情
        </div>
      </div>
      <div v-else class="empty-hint">加载中...</div>

      <template #footer>
        <n-flex :size="8" justify="end">
          <n-button quaternary @click="showVisualModal = false">关闭</n-button>
          <n-button type="primary" @click="loadFromVisual()"
            >加载到引擎</n-button
          >
        </n-flex>
      </template>
    </n-modal>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from "vue";
import { useRouter } from "vue-router";
import {
  NCard,
  NButton,
  NFlex,
  NModal,
  NForm,
  NFormItem,
  NInput,
  NTag,
  useMessage,
  useDialog,
} from "naive-ui";
import { editorHasContent } from "../editorState";
import { resolveActionIcon, resolveActionTrigger } from "../commonActions";

const router = useRouter();

const message = useMessage();
const dialog = useDialog();

/** 后端时间戳已是 yyyy-MM-dd HH:mm:ss（本地时间），直接展示；空值兜底 */
function formatTimestamp(value) {
  return value || "—";
}

const rotations = ref(null); // null=加载中, []=空

// 页头说明：读取中 / 空 / 正常三种文案
const heroSub = computed(() => {
  if (rotations.value === null) return "正在读取轴文件…";
  if (rotations.value.length === 0) return "暂无轴文件，导入 JSON 即可开始";
  return `共 ${rotations.value.length} 条轴 · 点击卡片查看流程可视化，或直接加载 / 编辑`;
});
const currentDetailId = ref(null);
const detailTitle = ref("轴详情");
const detailJson = ref("");
const importId = ref("");
const importJson = ref("");
const showImport = ref(false);
const showDetailModal = ref(false);

// 轴名称即存储文件名，只允许文件名安全的字符
const ROTATION_NAME_MAX = 40;
const ROTATION_NAME_PATTERN = /^[\p{L}\p{N} _-]+$/u;
const ROTATION_RESERVED_NAMES = /^(con|prn|aux|nul|com[1-9]|lpt[1-9])$/i;

function isRotationNameAllowed(value) {
  if (value === "") return true;
  return (
    [...value].length <= ROTATION_NAME_MAX && ROTATION_NAME_PATTERN.test(value)
  );
}

// ── 流程可视化状态 ────────────────────────────
const showVisualModal = ref(false);
const visualTitle = ref("轴流程可视化");
const visualId = ref(null);
const visualData = ref(null);
const selected = ref(null); // { si, ai }
const iconFailedMap = reactive({}); // iconKey → true（加载失败，显示按键占位）

// ── 标签映射 ──────────────────────────────────
const ACTION_TYPE_LABELS = {
  BASIC_ATTACK: "平A",
  HEAVY_ATTACK: "重击",
  JUMP: "跳跃",
  DODGE: "闪避",
  SKILL: "技能",
  ULT: "大招",
  ECHO: "声骸",
  CUSTOM: "自定义",
};
const READY_TYPE_LABELS = { ICON: "图标就绪" };
const TRIGGER_TYPE_LABELS = {
  ICON: "图标出现",
  GONE: "图标消失",
  NEXT_READY: "下个就绪",
  DELAY: "延迟",
  ENERGY: "能量",
  KEY_PRESS: "按键(废弃)",
};
const COND_LABELS = {
  type: "类型",
  file: "图标",
  mask: "掩码",
  region: "区域",
  threshold: "阈值",
  strategy: "策略",
  multiScale: "多尺度",
  excitedColor: "激发色",
  ms: "延迟(ms)",
  nextCharacter: "下一角色",
  character: "角色",
  key: "按键",
};

const sequences = computed(() => visualData.value?.characterSequences || []);
const totalSteps = computed(() =>
  sequences.value.reduce((n, s) => n + ((s.actions || []).length || 0), 0),
);

// ── 属性达标要求展示 ──────────────────────────
const STAT_OP_SYMBOLS = { GTE: "≥", GT: ">", LTE: "≤", LT: "<", EQ: "=" };

function statReqBrief(name) {
  const list = visualData.value?.statRequirements || [];
  const hit = list.find((r) => r.characterName === name);
  if (!hit || hit.value == null) return "";
  return `${STAT_OP_SYMBOLS[hit.op] || "?"}${hit.value}%`;
}

const formationNames = computed(() =>
  (visualData.value?.formation || []).map((f) => f.characterName),
);

const statReqItems = computed(() => {
  const list = visualData.value?.statRequirements || [];
  return list
    .filter((r) => r.value != null)
    .map((r) => ({
      name: r.characterName,
      text: `${STAT_OP_SYMBOLS[r.op] || "?"}${r.value}%`,
    }));
});
const selectedAction = computed(() => {
  if (!selected.value || !visualData.value) return null;
  const seq = sequences.value[selected.value.si];
  return seq?.actions?.[selected.value.ai] ?? null;
});

// ── 加载列表 ──────────────────────────────────
async function reloadRotations() {
  const resp = await fetch("/api/rotations");
  rotations.value = await resp.json();
}

// ── 刷新按钮：先让后端重新扫描 rotations 目录，再拉取列表 ──
async function rescanRotations() {
  try {
    const resp = await fetch("/api/rotations/reload", { method: "POST" });
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok) {
      message.error("刷新失败: " + (data.error || ""));
      return;
    }
    await reloadRotations();
    message.success("已刷新，共 " + data.count + " 个轴");
  } catch (e) {
    message.error("刷新失败: 网络错误");
  }
}

// ── 重新编辑：确认后跳转轴编辑器（编辑器为空才放行） ──
function confirmReedit(id, name) {
  dialog.warning({
    title: "重新编辑",
    content: `是否将「${name}」加载到轴编辑器重新编辑？`,
    positiveText: "去编辑",
    negativeText: "取消",
    onPositiveClick: () => {
      if (editorHasContent.value) {
        message.warning("轴编辑器中还有未清空的编排，请先清空编辑器再重新编辑");
        return;
      }
      router.push({ path: "/editor", query: { load: id } });
    },
  });
}

// ── 显示详情（JSON） ──────────────────────────
async function showDetail(id) {
  currentDetailId.value = id;
  const resp = await fetch("/api/rotations/" + encodeURIComponent(id));
  const data = await resp.json();
  detailTitle.value = data.name || id;
  detailJson.value = JSON.stringify(data, null, 2);
  showDetailModal.value = true;
}

// ── 流程可视化 ────────────────────────────────
async function showVisual(id) {
  visualId.value = id;
  visualData.value = null;
  selected.value = null;
  for (const k of Object.keys(iconFailedMap)) delete iconFailedMap[k];
  visualTitle.value = "轴流程可视化";
  showVisualModal.value = true;
  const resp = await fetch("/api/rotations/" + encodeURIComponent(id));
  if (!resp.ok) {
    message.error("加载轴详情失败");
    showVisualModal.value = false;
    return;
  }
  const data = await resp.json();
  visualTitle.value = `轴流程 — ${data.name || id}`;
  visualData.value = data;
}

function selectAction(si, ai) {
  if (selected.value && selected.value.si === si && selected.value.ai === ai) {
    selected.value = null; // 再点一次取消选中
  } else {
    selected.value = { si, ai };
  }
}

function isActive(si, ai) {
  return selected.value?.si === si && selected.value?.ai === ai;
}

function iconKey(si, ai) {
  return si + "-" + ai;
}

/** 动作图标：icon 为完整 URL 直接用；为相对路径走资产接口；旧轴 icon 缺失按 actionType 回填通用图标 */
function actionIcon(a) {
  const icon = resolveActionIcon(a);
  if (!icon) return null;
  return icon.startsWith("/") || icon.startsWith("http")
    ? icon
    : imageSrc(icon);
}

/** 动作 trigger：旧轴通用动作缺 trigger 时回填默认 DELAY 供展示 */
function actionTrigger(a) {
  return resolveActionTrigger(a);
}

function iconFailed(si, ai) {
  return !!iconFailedMap[iconKey(si, ai)];
}

function onIconError(si, ai) {
  iconFailedMap[iconKey(si, ai)] = true; // 加载失败 → 隐藏 img，露出按键占位
}

function imageSrc(path) {
  return "/api/assets/image?path=" + encodeURIComponent(path);
}

function actionTypeLabel(t) {
  return ACTION_TYPE_LABELS[t] || t || "—";
}

function condBrief(c, isReady) {
  if (!c) return "";
  if (c.type === "DELAY") return `延迟 ${c.ms ?? 1000}ms`;
  const labels = isReady ? READY_TYPE_LABELS : TRIGGER_TYPE_LABELS;
  let s = labels[c.type] || c.type || "?";
  if (c.strategy) s += " · " + c.strategy;
  return s;
}

function condRows(c, isReady) {
  const rows = [];
  for (const [k, label] of Object.entries(COND_LABELS)) {
    let v = c[k];
    if (v === undefined || v === null || v === "") continue;
    if (k === "threshold" && v < 0) continue;
    if (k === "multiScale") v = v ? "开" : "关";
    if (k === "type") {
      const labels = isReady ? READY_TYPE_LABELS : TRIGGER_TYPE_LABELS;
      v = labels[v] || v;
    }
    rows.push([label, String(v)]);
  }
  return rows;
}

async function loadFromVisual() {
  if (visualId.value) {
    await loadDirect(visualId.value);
    showVisualModal.value = false;
  }
}

// ── 加载到引擎 ────────────────────────────────
async function loadDirect(id) {
  const resp = await fetch(
    "/api/rotations/" + encodeURIComponent(id) + "/load",
    {
      method: "POST",
    },
  );
  const data = await resp.json();
  if (resp.ok) message.success("已加载: " + data.name);
  else message.error("加载失败: " + (data.error || ""));
}

async function loadToEngine() {
  if (currentDetailId.value) {
    await loadDirect(currentDetailId.value);
    showDetailModal.value = false;
  }
}

// ── 删除 ──────────────────────────────────────
function deleteRotation() {
  dialog.warning({
    title: "删除轴",
    content: "确定删除此轴？",
    positiveText: "删除",
    negativeText: "取消",
    onPositiveClick: async () => {
      const resp = await fetch(
        "/api/rotations/" + encodeURIComponent(currentDetailId.value),
        {
          method: "DELETE",
        },
      );
      if (resp.ok) {
        showDetailModal.value = false;
        reloadRotations();
      } else {
        message.error("删除失败");
      }
    },
  });
}

// ── 导入 ──────────────────────────────────────
async function importRotation() {
  const id = importId.value.trim();
  const json = importJson.value.trim();
  if (!id || !json) {
    message.warning("请填写轴名称和 JSON");
    return;
  }
  if (!ROTATION_NAME_PATTERN.test(id)) {
    message.warning("轴名称只能包含中文、字母、数字、空格、-、_");
    return;
  }
  if ([...id].length > ROTATION_NAME_MAX) {
    message.warning(`轴名称不能超过 ${ROTATION_NAME_MAX} 个字符`);
    return;
  }
  if (ROTATION_RESERVED_NAMES.test(id)) {
    message.warning("该名称是系统保留名，请换一个");
    return;
  }
  const resp = await fetch("/api/rotations/" + encodeURIComponent(id), {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: json,
  });
  const data = await resp.json();
  if (resp.ok) {
    message.success("导入成功: " + (data.name || id));
    showImport.value = false;
    reloadRotations();
  } else {
    message.error("导入失败: " + (data.error || ""));
  }
}

onMounted(reloadRotations);
</script>

<style scoped>
.import-hint {
  margin: -14px 0 14px;
  font-size: 12px;
  line-height: 1.5;
  color: #888;
}
.rotation-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-width: 0;
}
.rotation-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--wv-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.rotation-hint {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--wv-text-2);
}
.rotation-card {
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    transform 0.15s ease;
}
.rotation-card:hover {
  border-color: var(--wv-primary);
  transform: translateY(-2px);
}

/* ── 可视化大框 ─────────────────────────────── */
.visual-wrap {
  max-height: 72vh;
  overflow-y: auto;
  padding-right: 4px;
}
/* 顶部信息格：等高的弹性栅格，每格内部是「标签在上、数值在下」的两段式 */
.visual-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: stretch;
  gap: 8px;
  margin-bottom: 14px;
}
.meta-cell {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 5px;
  flex: 1 1 108px;
  min-width: 0;
  padding: 9px 13px 10px;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid var(--wv-border);
  border-radius: 10px;
}
.meta-cell-grow {
  flex: 1.6 1 170px;
}
.meta-cell-req {
  flex: 2.6 1 300px;
}
.meta-label {
  font-size: 11px;
  line-height: 1.4;
  color: var(--wv-text-2);
  letter-spacing: 0.06em;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.meta-value {
  font-size: 15px;
  line-height: 1.25;
  font-weight: 600;
  color: rgba(255, 255, 255, 0.9);
  font-variant-numeric: tabular-nums;
}
/* 数字 + 单位：数字用大号，单位用次要小字，避免「4 / 26」被读成进度 */
.meta-counts {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 10px;
}
.meta-counts em {
  margin-left: 3px;
  font-style: normal;
  font-size: 11px;
  font-weight: 500;
  color: var(--wv-text-2);
}
.meta-chips {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  font-weight: 500;
}
.meta-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 8px;
  border-radius: 999px;
  font-size: 11px;
  line-height: 1.6;
  font-weight: 500;
  color: rgba(255, 255, 255, 0.88);
  background: rgba(0, 200, 180, 0.12);
  border: 1px solid rgba(0, 200, 180, 0.26);
}
.meta-chip-req {
  background: rgba(224, 82, 82, 0.12);
  border-color: rgba(224, 82, 82, 0.3);
}
.meta-chip-req b {
  font-weight: 600;
  color: #ff9a9a;
}
.meta-empty {
  font-size: 12px;
  font-weight: 400;
  color: var(--wv-text-2);
}
.visual-tip {
  margin-top: 12px;
}

.flow {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.stage-arrow {
  text-align: center;
  color: var(--wv-text-2);
  font-size: 12px;
  padding: 2px 0;
}
.seq-stage {
  border: 1px solid var(--wv-border);
  border-radius: 8px;
  padding: 10px 12px;
  background: rgba(255, 255, 255, 0.02);
}
.stage-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}
.stage-head .portrait {
  width: 28px;
  height: 28px;
  object-fit: cover;
  border-radius: 50%;
  border: 1px solid var(--wv-border);
}
.stage-name {
  font-weight: 600;
  font-size: 14px;
}

.action-chain {
  display: flex;
  align-items: stretch;
  flex-wrap: wrap;
  gap: 6px;
}
.chain-arrow {
  align-self: center;
  color: var(--wv-text-2);
}
.action-tile {
  position: relative;
  width: 118px;
  padding: 8px 6px 6px;
  border: 1px solid var(--wv-border);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.03);
  text-align: center;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    background 0.15s ease;
}
.action-tile:hover {
  border-color: var(--wv-primary);
}
.action-tile.active {
  border-color: var(--wv-primary);
  background: rgba(0, 200, 180, 0.1);
  box-shadow: 0 0 0 1px var(--wv-primary);
}
.tile-order {
  position: absolute;
  top: 3px;
  left: 5px;
  font-size: 10px;
  color: var(--wv-text-2);
}
.tile-icon {
  position: relative;
  width: 36px;
  height: 36px;
  margin: 4px auto 4px;
}
.tile-icon img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: contain;
  border-radius: 6px;
}
.icon-fb {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 2px;
  overflow: hidden;
  font-size: 11px;
  font-weight: 700;
  color: var(--wv-text-2);
  background: rgba(255, 255, 255, 0.05);
  border-radius: 6px;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.tile-name {
  font-size: 12px;
  font-weight: 600;
  line-height: 1.3;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.tile-sub {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 4px;
  margin-top: 4px;
  min-width: 0;
}
.tile-sub kbd {
  flex: 0 1 auto;
  min-width: 0;
  max-width: 100%;
  overflow-wrap: anywhere;
  word-break: break-all;
  white-space: normal;
  text-align: center;
  line-height: 1.35;
  font-size: 11px;
}
.tile-sub :deep(.n-tag) {
  flex: 0 0 auto;
  white-space: nowrap;
}
.tile-conds {
  display: flex;
  flex-direction: column;
  gap: 3px;
  margin-top: 6px;
}
.c-chip {
  display: inline-block;
  font-size: 10px;
  line-height: 1.4;
  padding: 1px 6px;
  border-radius: 999px;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.c-chip.ready {
  background: rgba(0, 200, 180, 0.15);
  color: var(--wv-primary);
}
.c-chip.trig {
  background: rgba(255, 180, 0, 0.15);
  color: #ffb400;
}

/* ── 动作详情面板 ───────────────────────────── */
.detail-panel {
  margin-top: 14px;
  padding: 10px 12px;
  border: 1px solid var(--wv-border);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.03);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.detail-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.cond-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 10px;
  margin-top: 4px;
}
.cond-block {
  border: 1px solid var(--wv-border);
  border-radius: 6px;
  padding: 8px 10px;
}
.cond-title {
  font-size: 12px;
  font-weight: 600;
  margin-bottom: 6px;
  color: var(--wv-primary);
}
.kv {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
  padding: 2px 0;
}
.kv span:first-child {
  color: var(--wv-text-2);
  flex-shrink: 0;
}
.kv span:last-child {
  text-align: right;
  word-break: break-all;
}
</style>
