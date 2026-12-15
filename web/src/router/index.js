import { createRouter, createWebHistory } from "vue-router";

const routes = [
  {
    path: "/",
    component: () => import("../views/ConsoleView.vue"),
    meta: { title: "Wuwa Rotation Helper - 控制台" },
  },
  {
    path: "/rotations",
    component: () => import("../views/RotationsView.vue"),
    meta: { title: "Wuwa Rotation Helper - 轴管理" },
  },
  {
    path: "/editor",
    component: () => import("../views/EditorView.vue"),
    meta: { title: "Wuwa Rotation Helper - 轴编辑器" },
  },
  {
    path: "/assets",
    component: () => import("../views/AssetsView.vue"),
    meta: { title: "Wuwa Rotation Helper - 资源管理" },
  },
  {
    path: "/logs",
    component: () => import("../views/LogsView.vue"),
    meta: { title: "Wuwa Rotation Helper - 日志" },
  },
];

const router = createRouter({
  history: createWebHistory(),
  routes,
  // 路由切换时滚回顶部（原多页应用每次导航天然是新页面）
  scrollBehavior() {
    return { top: 0 };
  },
});

// 导航高亮：router-link 默认加 active-class = 'active'，首页用精确匹配
router.options.activeClass = "active";

router.afterEach((to) => {
  document.title = to.meta.title || "Wuwa Rotation Helper";
});

export default router;
