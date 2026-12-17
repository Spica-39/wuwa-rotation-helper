<template>
  <div class="page">
    <header class="page-hero">
      <div class="page-hero-main">
        <div>
          <h4>资源管理</h4>
          <p class="page-sub">{{ heroSub }}</p>
        </div>
      </div>
      <div class="page-hero-actions">
        <n-button secondary type="warning" @click="validateAssets()"
          >校验</n-button
        >
        <!-- 暂时隐藏：只重新加载内存中的资源档案索引，对识别没有影响
        <n-button secondary @click="reloadAssets()">重新扫描</n-button>
        -->
      </div>
    </header>

    <!-- ─── 角色列表（含头像） ────────────────────── -->
    <div class="block-head">
      <span class="block-title">角色列表</span>
      <span v-if="characters !== null" class="block-count"
        >{{ characters.length }} 个</span
      >
    </div>
    <div class="grid-auto">
      <div v-if="characters === null" class="empty-hint">加载中...</div>
      <div v-else-if="characters.length === 0" class="empty-hint">
        暂无角色档案（templates/meta/characters/*.json）
      </div>
      <n-card v-else v-for="c in characters" :key="c.id" size="small">
        <div class="char-row">
          <img
            v-if="portraitSrc(c) && !portraitFailed[c.id]"
            class="portrait-img"
            :src="portraitSrc(c)"
            :alt="c.nameCn"
            @error="onPortraitError($event, c)"
          />
          <div class="img-placeholder" v-else>无头像</div>
          <div class="grow">
            <div class="char-name mb-1">
              {{ c.nameCn }}
              <n-tag size="small" :color="elementTagColor(c.element)">
                {{ c.elementName || c.element || "" }}
              </n-tag>
            </div>
            <div class="muted small">
              <div>ID: {{ c.id }} | {{ c.nameEn || "" }}</div>
              <div>图片 {{ c.assetCount }} 张（技能 {{ c.skillCount }}）</div>
            </div>
          </div>
        </div>
        <template #footer>
          <n-button block tertiary type="info" @click="showDetail(c.id)">
            ⚔ 查看技能信息
          </n-button>
        </template>
      </n-card>
    </div>

    <!-- ─── 校验结果弹窗 ─────────────────────────── -->
    <n-modal
      v-model:show="showValidate"
      preset="card"
      title="资源校验结果"
      style="width: 640px"
      :bordered="false"
    >
      <ul class="validate-list">
        <li v-if="validateProblems.length === 0" class="text-success">
          ✔ 全部资源档案正常
        </li>
        <li
          v-else
          v-for="(p, i) in validateProblems"
          :key="i"
          class="text-warning"
        >
          {{ p }}
        </li>
      </ul>
    </n-modal>

    <!-- ─── 角色详情弹窗（技能信息） ──────────────── -->
    <n-modal
      v-model:show="showDetailModal"
      preset="card"
      :title="detailTitle"
      style="width: 1000px; max-width: 95vw"
      :bordered="false"
    >
      <div class="detail-body">
        <!-- 角色概要 -->
        <div class="char-row mb-3">
          <img
            v-if="detailPortraitSrc && !detailPortraitFailed"
            class="portrait-img"
            :src="detailPortraitSrc"
            alt=""
            @error="onDetailPortraitError"
          />
          <div class="img-placeholder" v-else>无头像</div>
          <div class="grow">
            <div class="char-name mb-1">
              {{ detail.nameCn }}
              <span class="muted small">{{ detail.nameEn || "" }}</span>
              <n-tag size="small" :color="elementTagColor(detail.element)">
                {{ detail.elementName || detail.element || "" }}
              </n-tag>
            </div>
            <div class="muted small">
              共 {{ (detail.assets || []).length }} 张图片资源
            </div>
          </div>
        </div>

        <!-- 技能信息 -->
        <div class="section-title">⚔ 技能相关图片</div>
        <div class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>图标</th>
                <th>名称</th>
                <th>按键</th>
                <th>类型</th>
                <th>识别区域</th>
                <th>阈值</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="skillRows.length === 0">
                <td colspan="6" class="muted text-center">无</td>
              </tr>
              <tr v-for="a in skillRows" :key="a.id">
                <td>
                  <img
                    v-if="assetSrc(a) && !assetFailed[a.id]"
                    class="asset-img"
                    :src="assetSrc(a)"
                    alt=""
                    @error="onAssetError($event, a)"
                  />
                  <span v-else class="muted small">缺图</span>
                </td>
                <td>
                  {{ a.nameCn }}<br /><span class="muted small">{{
                    a.id
                  }}</span>
                  <template v-if="a.description"
                    ><br /><span class="muted small">{{
                      a.description
                    }}</span></template
                  >
                </td>
                <td>
                  <kbd>{{ a.skillKey || "-" }}</kbd>
                </td>
                <td>
                  <n-tag size="small">{{ a.kindName || a.kind || "" }}</n-tag>
                </td>
                <td>{{ a.defaultRegionName || a.defaultRegion || "-" }}</td>
                <td>
                  {{
                    a.confidenceThreshold != null ? a.confidenceThreshold : "-"
                  }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <!-- 其他图片（头像等） -->
        <div class="section-title">🖼 其他图片</div>
        <div class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>图片</th>
                <th>名称</th>
                <th>类型</th>
                <th>识别区域</th>
                <th>阈值</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="otherRows.length === 0">
                <td colspan="5" class="muted text-center">无</td>
              </tr>
              <tr v-for="a in otherRows" :key="a.id">
                <td>
                  <img
                    v-if="assetSrc(a) && !assetFailed[a.id]"
                    class="asset-img"
                    :src="assetSrc(a)"
                    alt=""
                    @error="onAssetError($event, a)"
                  />
                  <span v-else class="muted small">缺图</span>
                </td>
                <td>
                  {{ a.nameCn }}<br /><span class="muted small">{{
                    a.id
                  }}</span>
                  <template v-if="a.description"
                    ><br /><span class="muted small">{{
                      a.description
                    }}</span></template
                  >
                </td>
                <td>
                  <n-tag size="small">{{ a.kindName || a.kind || "" }}</n-tag>
                </td>
                <td>{{ a.defaultRegionName || a.defaultRegion || "-" }}</td>
                <td>
                  {{
                    a.confidenceThreshold != null ? a.confidenceThreshold : "-"
                  }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </n-modal>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from "vue";
import { NCard, NButton, NTag, NModal, useMessage } from "naive-ui";

const message = useMessage();

// ── 元素属性 → 自定义配色 ───────────────────────
// 想换颜色只改这里：键是角色档案里的 element 代码（ICE/FIRE/THUNDER/WIND/LIGHT/DARK），
// 值写任意 #rgb / #rrggbb 十六进制色即可（例如 ICE: "#33aaff"），改完重新构建前端生效。
// 标签本身按这个颜色的 15% 透明度铺底、40% 做描边，文字用原色，暗色主题下都看得清。
const ELEMENT_COLORS = {
  ICE: "#41AEFB", // 冷凝
  FIRE: "#F0744E", // 热熔
  THUNDER: "#AC67F3", // 导电
  WIND: "#54FAB1", // 气动
  LIGHT: "#F8E56C", // 衍射
  DARK: "#E649A6", // 湮灭
};
// 档案里出现表外元素（或 element 为空）时用的兜底色
const ELEMENT_FALLBACK = "#8b95a7";

/** "#rgb" / "#rrggbb" → [r, g, b]；解析失败返回 null */
function hexToRgb(hex) {
  const m = /^#?([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(String(hex).trim());
  if (!m) return null;
  let h = m[1];
  if (h.length === 3)
    h = h
      .split("")
      .map((ch) => ch + ch)
      .join("");
  return [
    parseInt(h.slice(0, 2), 16),
    parseInt(h.slice(2, 4), 16),
    parseInt(h.slice(4, 6), 16),
  ];
}

/** 元素代码 → n-tag 的 color 对象（底色 / 描边 / 文字三档透明度） */
function elementTagColor(el) {
  const hex = ELEMENT_COLORS[el] || ELEMENT_FALLBACK;
  const rgb = hexToRgb(hex);
  const tint = (alpha) =>
    rgb ? `rgba(${rgb.join(", ")}, ${alpha})` : `rgba(139, 149, 167, ${alpha})`;
  return {
    textColor: hex,
    color: tint(0.15),
    borderColor: tint(0.4),
  };
}

const characters = ref(null); // null=加载中, []=空

// 页头说明：读取中 / 空 / 正常三种文案
const heroSub = computed(() => {
  if (characters.value === null) return "正在扫描角色档案…";
  if (characters.value.length === 0)
    return "未发现角色档案（templates/meta/characters/*.json）";
  return `共 ${characters.value.length} 个角色 · 头像、技能图标与识别区域一览`;
});
const portraitFailed = reactive({}); // id → 头像加载失败
const assetFailed = reactive({}); // assetId → 图片加载失败
const validateProblems = ref([]);
const showValidate = ref(false);

const detail = ref({ assets: [] });
const detailTitle = ref("角色详情");
const detailPortraitFailed = ref(false);
const skillRows = ref([]);
const otherRows = ref([]);
const showDetailModal = ref(false);

/** 详情弹窗头像：优先原图（originFilePath），旧档案没原图时退回处理图（_BGR） */
const detailPortraitSrc = computed(() => {
  const p = (detail.value.portraits || [])[0];
  return (p && p.orginImageUrl) || detail.value.portraitUrl || "";
});

// ── 展示图：原图优先，BGR / _white 处理图只用于识别匹配，不给人看 ──
/** 列表头像地址：portraitOriginUrl 为原图，portraitUrl 为 _BGR 处理图 */
function portraitSrc(c) {
  return c.portraitOriginUrl || c.portraitUrl || "";
}

/** 资源缩略图地址：orginImageUrl 为原图，imageUrl 为 _white / _BGR 处理图 */
function assetSrc(a) {
  return a.orginImageUrl || a.imageUrl || "";
}

/** 原图缺失（旧档案没配 originFilePath）或 404 时退回处理图，避免破图 */
function onPortraitError(e, c) {
  const img = e.target;
  if (img.dataset.fallback === "1" || !c.portraitOriginUrl || !c.portraitUrl) {
    portraitFailed[c.id] = true;
    return;
  }
  img.dataset.fallback = "1";
  img.src = c.portraitUrl;
}

function onAssetError(e, a) {
  const img = e.target;
  if (img.dataset.fallback === "1" || !a.orginImageUrl || !a.imageUrl) {
    assetFailed[a.id] = true;
    return;
  }
  img.dataset.fallback = "1";
  img.src = a.imageUrl;
}

function onDetailPortraitError(e) {
  const img = e.target;
  const p = (detail.value.portraits || [])[0];
  const fallback = detail.value.portraitUrl;
  if (img.dataset.fallback === "1" || !p || !p.orginImageUrl || !fallback) {
    detailPortraitFailed.value = true;
    return;
  }
  img.dataset.fallback = "1";
  img.src = fallback;
}

// ── 角色列表 ──────────────────────────────────
async function loadCharacters() {
  const resp = await fetch("/api/assets/characters");
  characters.value = await resp.json();
}

// ── 角色详情：技能信息 ─────────────────────────
async function showDetail(id) {
  const resp = await fetch("/api/assets/characters/" + id);
  if (!resp.ok) {
    message.error("角色不存在");
    return;
  }
  const data = await resp.json();

  detailTitle.value = (data.nameCn || "") + "（" + (data.id || "") + "）";
  detail.value = data;
  detailPortraitFailed.value = false;

  const isSkill = (a) =>
    a.kind === "SKILL" ||
    a.kind === "HEAVY_ATTACK" ||
    a.kind === "DODGE" ||
    a.kind === "ULT";
  skillRows.value = data.assets.filter(isSkill);
  otherRows.value = data.assets.filter((a) => !isSkill(a));

  showDetailModal.value = true;
}

// ── 校验 ──────────────────────────────────────
async function validateAssets() {
  const resp = await fetch("/api/assets/validate");
  validateProblems.value = await resp.json();
  showValidate.value = true;
}

// ── 重新扫描（暂时隐藏：仅重载内存中的资源档案索引，后端接口保留） ──
// async function reloadAssets() {
//   const resp = await fetch("/api/assets/reload", { method: "POST" });
//   const data = await resp.json();
//   if (resp.ok) {
//     message.success("已重新加载 " + data.count + " 个角色");
//     loadCharacters();
//   } else {
//     message.error("重载失败: " + (data.error || ""));
//   }
// }

onMounted(loadCharacters);
</script>

<style scoped>
/* 技能信息弹窗：正文固定高度，条目多时内部滚动，避免每个角色弹窗高度都不一样 */
.detail-body {
  height: min(64vh, 580px);
  overflow-y: auto;
  scrollbar-gutter: stable;
  padding-right: 6px;
}
.char-row {
  display: flex;
  align-items: center;
  gap: 12px;
}
.char-name {
  font-size: 15px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.portrait-img {
  width: 64px;
  height: 64px;
  object-fit: cover;
  border-radius: 8px;
  border: 1px solid var(--wv-border);
  background: #111;
}
.asset-img {
  width: 48px;
  height: 48px;
  object-fit: contain;
  border-radius: 6px;
  border: 1px solid var(--wv-border);
  background: #111;
}
.img-placeholder {
  width: 64px;
  height: 64px;
  border-radius: 8px;
  border: 1px dashed rgba(255, 255, 255, 0.2);
  display: flex;
  align-items: center;
  justify-content: center;
  color: rgba(255, 255, 255, 0.35);
  font-size: 11px;
  background: #111;
  flex-shrink: 0;
}
.section-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--wv-primary);
  margin: 16px 0 8px;
}
.validate-list {
  margin: 0;
  padding-left: 20px;
  line-height: 1.9;
}
.text-warning {
  color: #f2c97c;
}
</style>
