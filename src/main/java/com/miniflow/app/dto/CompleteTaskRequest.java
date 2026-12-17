package com.miniflow.app.dto;

import com.miniflow.engine.entity.Decision;
import lombok.Data;

@Data
public class CompleteTaskRequest {

    private String operator;

    /** APPROVE 通过 / REJECT 驳回 */
    private Decision decision;

    private String comment;

    /** 可选幂等键：携带同一 key 重复提交返回相同结果，避免网络重试造成重复办理 */
    private String idempotencyKey;
}
