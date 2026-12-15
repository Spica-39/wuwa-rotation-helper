<template>
  <n-config-provider
    :theme="darkTheme"
    :theme-overrides="themeOverrides"
    :locale="zhCN"
    :date-locale="dateZhCN"
  >
    <n-dialog-provider>
      <n-message-provider>
        <header class="app-nav">
          <div class="app-nav-inner">
            <span class="brand">
              <img
                class="brand-logo"
                src="/logo.png"
                alt=""
                width="30"
                height="30"
              />
              <span>Wuwa Rotation Helper</span>
            </span>
            <span class="nav-sep" aria-hidden="true" />
            <nav class="nav-tabs">
              <router-link
                v-for="opt in navOptions"
                :key="opt.key"
                :to="opt.key"
                class="nav-tab"
                :class="{ active: route.path === opt.key }"
              >
                {{ opt.label }}
              </router-link>
            </nav>
            <button class="about-entry" type="button" @click="showAbout = true">
              关于 / 声明
            </button>
          </div>
        </header>

        <!-- 关于 / 声明：版本、作者、免责与免费声明（入口在导航右侧） -->
        <n-modal
          v-model:show="showAbout"
          preset="card"
          title="关于与声明"
          :bordered="false"
          style="width: 560px; max-width: calc(100vw - 32px)"
        >
          <div class="about-head">
            <img
              class="about-logo"
              src="/logo.png"
              alt=""
              width="44"
              height="44"
            />
            <div>
              <div class="about-name">Wuwa Rotation Helper</div>
              <div class="muted small">
                鸣潮轴辅助 · 本地识图悬浮窗 · v{{ version || "—" }}
              </div>
            </div>
          </div>

          <ul class="about-list">
            <li>
              <b>纯屏幕识别</b>：只截屏做图像匹配，不读游戏内存、不注入
              DLL、不修改游戏文件（类 OBS/ACT 原理）。
            </li>
            <li>
              <b>完全免费且开源</b
              >：官方发布不收取任何费用，作者未提供付费授权或商业支持；
              若你是付费获得的，请向卖家退款。
            </li>
            <li>
              <b>使用建议</b>：本项目主要用于学习 Java、OpenCV
              图像识别与桌面/Web UI
              开发，作者不建议用于商业或营利用途；协议本身允许商业使用，该建议不构成额外许可限制。
            </li>
            <li>
              <b>名称与修改版</b>：项目名称、Logo 和图标不在 AGPL
              授权范围内；修改版请更换 名称与图标，注明“基于 Wuwa Rotation
              Helper 修改”，并保留版权声明与 NOTICE 文件。
            </li>
            <li>
              <b>封号风险</b
              >：使用第三方工具可能违反游戏用户协议，存在账号被处罚或封禁的风险，
              请了解风险后自行决定是否使用。
            </li>
            <li>
              <b>与官方无关</b>：本项目与《鸣潮》官方及库洛游戏无任何关联。
            </li>
            <li>
              <b>第三方素材与商标</b>：《鸣潮》/ Wuthering Waves
              及其角色、游戏图像、图标、名称
              和相关商标归库洛游戏及相关权利人所有，不属于本项目 AGPL 许可范围。
            </li>
          </ul>

          <div class="about-foot muted small">
            作者：Laniakea（GitHub @Spica-39） · 协议 AGPL-3.0 ·
            源码：github.com/Spica-39/wuwa-rotation-helper · 声明同样写在 README
            和发布包内的《使用说明.txt》中
          </div>
        </n-modal>

        <!-- 轴编辑器 keep-alive：离开页面保留编排内容，轴管理才能做「编辑器是否为空」检查 -->
        <router-view v-slot="{ Component }">
          <keep-alive include="EditorView">
            <component :is="Component" />
          </keep-alive>
        </router-view>
      </n-message-provider>
    </n-dialog-provider>
  </n-config-provider>
</template>

<script setup>
import { ref, onMounted } from "vue";
import { useRoute } from "vue-router";
import {
  NConfigProvider,
  NMessageProvider,
  NDialogProvider,
  NModal,
  darkTheme,
  zhCN,
  dateZhCN,
} from "naive-ui";

const route = useRoute();

const showAbout = ref(false);
const version = ref("");

// 版本号取后端 /api/system/status，避免前端再维护一份；取不到就不显示（不影响使用）
onMounted(async () => {
  // 支持用 /#about 直接打开声明（方便把「关于」当链接发出去）
  if (window.location.hash === "#about") showAbout.value = true;
  try {
    const resp = await fetch("/api/system/status");
    if (resp.ok) {
      const data = await resp.json();
      version.value = data.version || "";
    }
  } catch {
    /* 状态接口不可用时静默降级 */
  }
});

// 主题：Naive 暗色 + 项目主色 #00c8b4（与悬浮窗 overlay.css 保持一致）
const themeOverrides = {
  common: {
    primaryColor: "#00c8b4",
    primaryColorHover: "#1fdcc8",
    primaryColorPressed: "#00a88d",
    primaryColorSuppl: "#00c8b4",
    borderRadius: "8px",
    // Naive 默认的「弹窗色」是偏亮的灰紫（#2c2c32），和页面 #101014 差得远；
    // 统一压到页面底色附近，只比底色亮一点点，靠描边和投影分层。
    modalColor: "#15151b",
    popoverColor: "#191920",
  },
  Card: {
    colorModal: "#15151b",
    borderColor: "rgba(255, 255, 255, 0.1)",
    borderRadius: "12px",
    titleTextColor: "rgba(255, 255, 255, 0.94)",
    titleFontWeight: "600",
    titleFontSize: "16px",
  },
  Dialog: {
    color: "#15151b",
    borderColor: "rgba(255, 255, 255, 0.1)",
    borderRadius: "12px",
    titleTextColor: "rgba(255, 255, 255, 0.94)",
    titleFontWeight: "600",
  },
};

const navOptions = [
  { label: "控制台", key: "/" },
  { label: "轴管理", key: "/rotations" },
  { label: "轴编辑器", key: "/editor" },
  { label: "资源管理", key: "/assets" },
  { label: "日志", key: "/logs" },
];
</script>

<style scoped>
/* 导航右侧「关于 / 声明」入口：低调的小字，不抢菜单视觉 */
.about-entry {
  margin-left: auto;
  padding: 6px 10px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: var(--wv-text-2);
  font: inherit;
  font-size: 12px;
  white-space: nowrap;
  cursor: pointer;
  transition:
    color 0.16s ease,
    background 0.16s ease,
    border-color 0.16s ease;
}
.about-entry:hover {
  color: var(--wv-primary);
  background: rgba(0, 200, 180, 0.08);
  border-color: rgba(0, 200, 180, 0.24);
}

/* 关于弹窗 */
.about-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.about-logo {
  display: block;
  border-radius: 8px;
}
.about-name {
  font-size: 16px;
  font-weight: 600;
  color: var(--wv-primary);
}
.about-list {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  line-height: 1.9;
  color: rgba(255, 255, 255, 0.78);
}
.about-list li {
  margin: 4px 0;
}
.about-list b {
  color: rgba(255, 255, 255, 0.92);
}
.about-foot {
  margin-top: 16px;
}
</style>
