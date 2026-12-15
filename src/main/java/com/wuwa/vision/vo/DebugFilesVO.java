package com.wuwa.vision.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 调试文件列表响应 — {@code GET /api/debug/files} 的返回值。
 *
 * <p>列出 debug-output 目录下所有截图文件，按修改时间倒序排列。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
public class DebugFilesVO {

    /**
     * 调试输出目录的绝对路径
     */
    private String dir;

    /**
     * 目录中的文件总数
     */
    private int count;

    /**
     * 文件名及大小列表，格式如 "debug-143052-full.png (245 KB)"，按时间倒序
     */
    private List<String> files;
}
