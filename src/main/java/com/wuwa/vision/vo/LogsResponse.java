package com.wuwa.vision.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 日志响应 — {@code GET /api/settings/logs} 的返回值。
 *
 * <p>返回本次进程启动后内存缓冲中的最近 100 行，用于兼容旧调用方；
 * 新的日志页请使用 {@code GET /api/logs}。
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
public class LogsResponse {

    /**
     * 日志行列表，最多 100 行，按时间正序
     */
    private List<String> lines;
}
