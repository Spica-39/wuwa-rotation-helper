package com.wuwa.vision.logging;

import lombok.Getter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 本次进程启动后的内存环形日志缓冲。
 *
 * <p>只保存最近 {@code capacity} 行；写满后淘汰最旧行并累加 {@code dropped}。
 * 读接口返回快照，锁只保护 O(1) 追加和一次短时间拷贝。
 */
public final class LogBuffer {

    public static final int DEFAULT_CAPACITY = 20_000;
    public static final int MIN_CAPACITY = 1_000;
    public static final int MAX_CAPACITY = 100_000;

    private static final LogBuffer INSTANCE = new LogBuffer();

    private final int capacity;
    private final ArrayDeque<LogLine> lines;
    private final ReentrantLock lock = new ReentrantLock();

    private long nextSeq = 1L;
    private long dropped = 0L;

    private LogBuffer() {
        this(configuredCapacity());
    }

    /**
     * 包级可见：测试用固定容量构造，不污染单例。
     */
    LogBuffer(int capacity) {
        this.capacity = Math.max(1, capacity);
        this.lines = new ArrayDeque<>(this.capacity);
    }

    public static LogBuffer getInstance() {
        return INSTANCE;
    }

    private static int configuredCapacity() {
        String raw = System.getProperty("wuwa.logs.max-lines");
        if (raw == null || raw.trim().isEmpty()) {
            return DEFAULT_CAPACITY;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return Math.max(MIN_CAPACITY, Math.min(value, MAX_CAPACITY));
        } catch (NumberFormatException e) {
            return DEFAULT_CAPACITY;
        }
    }

    public void append(String time, String level, String logger, String thread, String message) {
        lock.lock();
        try {
            lines.addLast(new LogLine(nextSeq++, time, level, logger, thread, message));
            while (lines.size() > capacity) {
                lines.removeFirst();
                dropped++;
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * 最新 {@code limit} 行（按时间正序）。
     */
    public Page tail(int limit) {
        State state = snapshot();
        int from = Math.max(0, state.lines.size() - normalizeLimit(limit));
        List<LogLine> result = new ArrayList<>(state.lines.subList(from, state.lines.size()));
        return page(state, result, result.size());
    }

    /**
     * 增量：返回 seq 大于 {@code afterSeq} 的最新 {@code limit} 条匹配行。
     */
    public Page after(long afterSeq, int limit, String keyword, String level) {
        return queryInternal(afterSeq, limit, keyword, level);
    }

    /**
     * 全缓冲检索：返回最新 {@code limit} 条匹配行，{@code matched} 是匹配总数。
     */
    public Page query(String keyword, String level, int limit) {
        return queryInternal(null, limit, keyword, level);
    }

    private Page queryInternal(Long afterSeq, int limit, String keyword, String level) {
        String needle = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String levelFilter = level == null ? "" : level.trim();
        boolean filterLevel = !levelFilter.isEmpty() && !"ALL".equalsIgnoreCase(levelFilter);
        int max = normalizeLimit(limit);

        State state = snapshot();
        List<LogLine> matched = new ArrayList<>();
        for (LogLine line : state.lines) {
            if (afterSeq != null && line.getSeq() <= afterSeq) {
                continue;
            }
            if (filterLevel && !levelFilter.equalsIgnoreCase(line.getLevel())) {
                continue;
            }
            if (!needle.isEmpty()
                    && !containsIgnoreCase(line.getMessage(), needle)
                    && !containsIgnoreCase(line.getLogger(), needle)) {
                continue;
            }
            matched.add(line);
        }
        int from = Math.max(0, matched.size() - max);
        List<LogLine> result = new ArrayList<>(matched.subList(from, matched.size()));
        return page(state, result, matched.size());
    }

    private Page page(State state, List<LogLine> result, int matched) {
        return new Page(result, state.latestSeq, state.oldestSeq,
                state.size, capacity, state.dropped, matched);
    }

    private State snapshot() {
        lock.lock();
        try {
            return new State(
                    new ArrayList<>(lines),
                    nextSeq - 1L,
                    lines.isEmpty() ? 0L : lines.peekFirst().getSeq(),
                    lines.size(),
                    dropped);
        } finally {
            lock.unlock();
        }
    }

    private static int normalizeLimit(int limit) {
        return Math.max(1, Math.min(limit, 2_000));
    }

    private static boolean containsIgnoreCase(String value, String lowerNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private static final class State {
        private final List<LogLine> lines;
        private final long latestSeq;
        private final long oldestSeq;
        private final int size;
        private final long dropped;

        private State(List<LogLine> lines, long latestSeq, long oldestSeq, int size, long dropped) {
            this.lines = lines;
            this.latestSeq = latestSeq;
            this.oldestSeq = oldestSeq;
            this.size = size;
            this.dropped = dropped;
        }
    }

    /**
     * 一次查询的快照，元数据与 lines 在同一把锁下取出，避免“看到新序号却漏掉新行”。
     */
    @Getter
    public static final class Page {
        private final List<LogLine> lines;
        private final long latestSeq;
        private final long oldestSeq;
        private final int size;
        private final int capacity;
        private final long dropped;
        private final int matched;

        Page(List<LogLine> lines, long latestSeq, long oldestSeq, int size,
             int capacity, long dropped, int matched) {
            this.lines = lines;
            this.latestSeq = latestSeq;
            this.oldestSeq = oldestSeq;
            this.size = size;
            this.capacity = capacity;
            this.dropped = dropped;
            this.matched = matched;
        }
    }
}
