package com.miniflow.engine.entity;

/** 执行 token 状态 */
public enum TokenStatus {
    /** 可被引擎推进 */
    ACTIVE,
    /** 挂起：等待人工办理或等待并行汇合 */
    WAITING
}
