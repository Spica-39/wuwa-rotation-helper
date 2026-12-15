package com.wuwa.vision.vo;

import com.wuwa.vision.logging.LogBuffer;
import com.wuwa.vision.logging.LogLine;
import lombok.Data;

import java.util.List;

/**
 * {@code GET /api/logs} 的返回值。
 */
@Data
public class LogQueryResponse {

    /**
     * 本次返回的日志行（时间正序）。
     */
    private List<LogLine> lines;

    /**
     * 本次启动后产生的最新序号（已淘汰的行也计入）。
     */
    private long latestSeq;

    /**
     * 当前缓冲中仍保留的最旧序号。
     */
    private long oldestSeq;

    /**
     * 当前缓冲行数。
     */
    private int size;

    /**
     * 缓冲容量。
     */
    private int capacity;

    /**
     * 因超出容量被淘汰的行数。
     */
    private long dropped;

    /**
     * 检索匹配总数；tail 模式下等于 lines.size()。
     */
    private int matched;

    public static LogQueryResponse from(LogBuffer.Page page) {
        LogQueryResponse response = new LogQueryResponse();
        response.lines = page.getLines();
        response.latestSeq = page.getLatestSeq();
        response.oldestSeq = page.getOldestSeq();
        response.size = page.getSize();
        response.capacity = page.getCapacity();
        response.dropped = page.getDropped();
        response.matched = page.getMatched();
        return response;
    }
}
