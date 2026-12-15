package com.wuwa.vision.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 通用状态响应 VO。
 *
 * <p>用于简单的操作结果返回（启动/停止/删除/保存等）。
 * 通过 {@link JsonInclude.Include#NON_NULL} 自动省略 null 字段，
 * 使同一个类可以覆盖多种返回形态。
 *
 * <pre>
 *   new StatusResponse().setStatus("started")       → {"status":"started"}
 *   new StatusResponse().setStatus("loaded").setName("xx")     → {"status":"loaded","name":"xx"}
 *   new StatusResponse().setStatus("reloaded").setCount(5)     → {"status":"reloaded","count":5}
 *   new StatusResponse().setError("请先加载一个轴")   → {"error":"请先加载一个轴"}
 * </pre>
 */
@Data
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class StatusResponse {

    /**
     * 操作状态标识，如 started / stopped / paused / saved / loaded / ok
     */
    private String status;

    /**
     * 关联的资源名称（导入/加载轴时附带）
     */
    private String name;

    /**
     * 计数（重新扫描时附带已加载的轴数量）
     */
    private Integer count;

    /**
     * 错误信息（操作失败时附带）
     */
    private String error;
}
