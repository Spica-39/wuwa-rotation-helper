package com.wuwa.vision.logging;

import lombok.Getter;

/**
 * 一条内存日志。
 *
 * <p>只保留 Web 日志页需要的字段；消息在进入缓冲前已格式化为单行并截断。
 */
@Getter
public class LogLine {

    private final long seq;
    private final String time;
    private final String level;
    private final String logger;
    private final String thread;
    private final String message;

    public LogLine(long seq, String time, String level, String logger, String thread, String message) {
        this.seq = seq;
        this.time = time;
        this.level = level;
        this.logger = logger;
        this.thread = thread;
        this.message = message;
    }

    /**
     * 兼容旧 {@code /api/settings/logs} 的纯文本行格式。
     */
    public String toDisplayLine() {
        return time + " [" + thread + "] " + level + " " + logger + " - " + message;
    }
}
