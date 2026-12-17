package com.miniflow.engine.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Data;

import java.time.Instant;

/** 待办/已办任务：审批节点生成的工作项 */
@Data
@Entity
@Table(name = "task")
public class TaskEntity {

    @Id
    private String id;

    private String instanceId;

    /** 所属执行 token，会签/或签按 token 分组统计 */
    private String tokenId;

    private String nodeId;
    private String nodeName;

    /** 办理人（角色/用户标识） */
    private String assignee;

    @Enumerated(EnumType.STRING)
    private TaskStatus status;

    private Instant createdAt;
    private Instant completedAt;

    /** 实际办理人 */
    private String operator;

    @Enumerated(EnumType.STRING)
    private Decision decision;

    private String comment;

    /** 幂等键：携带同一 key 的重放请求返回相同结果，避免重复办理 */
    private String idempotencyKey;

    /** 乐观锁版本：并发办理同一任务时，只有一个能成功 */
    @Version
    private Long version;
}
