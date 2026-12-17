package com.miniflow.engine.entity;

/** 任务状态 */
public enum TaskStatus {
    PENDING,
    COMPLETED,
    /** 被会签/或签的其它分支或流程终止而作废 */
    CANCELLED
}
