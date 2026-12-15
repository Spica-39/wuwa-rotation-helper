package com.wuwa.vision.controller;

import com.wuwa.vision.logging.LogBuffer;
import com.wuwa.vision.vo.LogQueryResponse;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

/**
 * 本次启动后的内存日志查询。
 *
 * <p>数据只来自 {@link LogBuffer} 的环形缓冲，不回读历史日志文件。
 * 读取在 Tomcat 线程完成，写日志的引擎线程只做内存追加。
 */
@Api(tags = "日志 API")
@RestController
@RequestMapping("/api/logs")
public class LogController {

    private static final int MAX_LIMIT = 2_000;
    private static final int DEFAULT_TAIL = 1_000;
    private static final int DEFAULT_INCREMENT = 500;
    private static final int MAX_KEYWORD_LENGTH = 100;

    @ApiOperation("查询本次启动后的日志")
    @GetMapping
    public LogQueryResponse query(
            @RequestParam(value = "tail", required = false) Integer tail,
            @RequestParam(value = "afterSeq", required = false) Long afterSeq,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "level", required = false) String level,
            @RequestParam(value = "limit", required = false) Integer limit) {

        LogBuffer buffer = LogBuffer.getInstance();
        String keyword = normalizeKeyword(q);
        String levelFilter = normalizeLevel(level);
        int pageSize = clamp(limit, 1, MAX_LIMIT, DEFAULT_INCREMENT);

        LogBuffer.Page page;
        if (afterSeq != null && afterSeq > 0) {
            page = buffer.after(afterSeq, pageSize, keyword, levelFilter);
        } else if (!keyword.isEmpty() || !"ALL".equals(levelFilter)) {
            page = buffer.query(keyword, levelFilter, pageSize);
        } else {
            page = buffer.tail(clamp(tail, 1, MAX_LIMIT, DEFAULT_TAIL));
        }
        return LogQueryResponse.from(page);
    }

    private static String normalizeKeyword(String q) {
        if (q == null) {
            return "";
        }
        String trimmed = q.trim();
        if (trimmed.length() > MAX_KEYWORD_LENGTH) {
            trimmed = trimmed.substring(0, MAX_KEYWORD_LENGTH);
        }
        return trimmed;
    }

    private static String normalizeLevel(String level) {
        if (level == null || level.trim().isEmpty()) {
            return "ALL";
        }
        String upper = level.trim().toUpperCase(Locale.ROOT);
        if ("DEBUG".equals(upper) || "INFO".equals(upper)
                || "WARN".equals(upper) || "ERROR".equals(upper)) {
            return upper;
        }
        return "ALL";
    }

    private static int clamp(Integer value, int min, int max, int fallback) {
        if (value == null) {
            return fallback;
        }
        return Math.max(min, Math.min(value, max));
    }
}
