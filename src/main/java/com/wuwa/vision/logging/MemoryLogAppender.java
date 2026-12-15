package com.wuwa.vision.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 把 Logback 事件写入 {@link LogBuffer} 的 Appender。
 *
 * <p>在 logback.xml 中由 AsyncAppender 包装，业务线程只负责入队。
 * append 内部吞掉所有异常：日志页是辅助功能，绝不能影响原有日志或业务线程。
 */
public class MemoryLogAppender extends AppenderBase<ILoggingEvent> {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final int MAX_MESSAGE_LENGTH = 2_000;

    @Override
    protected void append(ILoggingEvent event) {
        try {
            if (event == null) {
                return;
            }
            String message = event.getFormattedMessage();
            if (message == null) {
                message = "";
            }
            message = message.replace("\r\n", " ⏎ ")
                    .replace('\n', '⏎')
                    .replace('\r', ' ');
            if (message.length() > MAX_MESSAGE_LENGTH) {
                message = message.substring(0, MAX_MESSAGE_LENGTH) + "…";
            }
            String time = Instant.ofEpochMilli(event.getTimeStamp())
                    .atZone(ZONE)
                    .toLocalTime()
                    .format(TIME_FORMAT);
            LogBuffer.getInstance().append(
                    time,
                    event.getLevel() == null ? "" : event.getLevel().toString(),
                    event.getLoggerName() == null ? "" : event.getLoggerName(),
                    event.getThreadName() == null ? "" : event.getThreadName(),
                    message);
        } catch (Throwable ignored) {
            // 任何异常都不能反过来影响正常日志
        }
    }
}
