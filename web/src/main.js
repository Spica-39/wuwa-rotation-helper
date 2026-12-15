import { createApp } from "vue";
import App from "./App.vue";
import router from "./router";

// UI 组件库：Naive UI（暗色主题与主题色在 App.vue 的 NConfigProvider 里配置）
import "./assets/app.css";

createApp(App).use(router).mount("#app");
