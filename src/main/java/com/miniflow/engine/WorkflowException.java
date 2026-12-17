package com.miniflow.engine;

/** 业务异常：流程/任务不存在、状态非法等可预期错误，统一返回 400 */
public class WorkflowException extends RuntimeException {

    public WorkflowException(String message) {
        super(message);
    }
}
