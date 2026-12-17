package com.miniflow.engine.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;

/**
 * 执行 token：流程图上"当前活动位置"的载体。
 * 单线流程只有一个 token；并行网关会派生多个 token，汇合网关再收敛为一个。
 */
@Data
@Entity
@Table(name = "execution")
public class ExecutionEntity {

    @Id
    private String id;

    private String instanceId;

    /** token 当前停留的节点 */
    private String nodeId;

    @Enumerated(EnumType.STRING)
    private TokenStatus status;

    private Instant createdAt;
}
