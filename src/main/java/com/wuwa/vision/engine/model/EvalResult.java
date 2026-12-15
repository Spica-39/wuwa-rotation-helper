package com.wuwa.vision.engine.model;

import lombok.Getter;

/**
 * 条件评估结果。
 *
 * <p>ready / trigger 的判定统一返回该对象：{@code passed=true} 表示条件通过（技能就绪或动作已触发），
 * 同时用 {@code detail} 说明通过依据（类型、置信度、阈值、等待时长等），由调用方以 INFO 打出；
 * {@code passed=false} 时 {@code detail} 是可选的观测值，由调用方以 DEBUG 打出，便于调阈值；
 * {@code detail} 为 {@code null} 表示该次失败无需输出日志（如 DELAY 未到点，避免逐拍刷屏）。
 */
@Getter
public final class EvalResult {

    /**
     * 无观测值的失败结果，供不需要日志的失败分支复用（不可变，可安全共享）
     */
    private static final EvalResult FAIL = new EvalResult(false, null);

    /**
     * 条件是否通过
     */
    private final boolean passed;

    /**
     * 通过依据 / 失败观测值，可为 null
     */
    private final String detail;

    private EvalResult(boolean passed, String detail) {
        this.passed = passed;
        this.detail = detail;
    }

    /**
     * 构造通过结果
     *
     * @param detail 通过依据（如置信度、阈值、等待时长），可为 null
     */
    public static EvalResult pass(String detail) {
        return new EvalResult(true, detail);
    }

    /**
     * 构造失败结果
     *
     * @param detail 失败观测值，可为 null 表示不输出日志
     */
    public static EvalResult fail(String detail) {
        return new EvalResult(false, detail);
    }

    /**
     * 构造无观测值的失败结果，不输出日志
     */
    public static EvalResult fail() {
        return FAIL;
    }
}
