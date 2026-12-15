package com.wuwa.vision.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * SPA 兜底路由：Vue 单页应用（history 模式）。
 *
 * <p>前端路由（/、/rotations、/editor、/assets）由 Vue Router 在浏览器侧接管，
 * 服务端把所有「非静态资源、无扩展名」的 GET 转发到 index.html，
 * 从而刷新页面、收藏夹直开都能正常进入对应视图。
 * /api/** 与带扩展名的静态资源（/assets/*.js 等）不受影响。
 */
@Controller
public class PageController {

    private static final String SPA = "forward:/index.html";

    /**
     * 单段路径回退（本应用路由均为单段，如 /rotations）
     */
    @GetMapping("/{path:[^\\.]*}")
    public String spa() {
        return SPA;
    }
}
