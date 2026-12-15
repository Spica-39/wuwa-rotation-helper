import { fileURLToPath, URL } from "node:url";
import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";

// 开发：npm run dev 起 Vite 开发服务器（HMR），/api 代理到 Spring Boot 18080
// 构建：产物直接输出到 Spring Boot 静态资源目录（不提交 git，由 mvn package 自动触发）
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      "@": fileURLToPath(new URL("./src", import.meta.url)),
    },
  },
  build: {
    outDir: "../src/main/resources/static",
    emptyOutDir: true,
  },
  server: {
    port: 5173,
    proxy: {
      "/api": "http://localhost:18080",
    },
  },
});
