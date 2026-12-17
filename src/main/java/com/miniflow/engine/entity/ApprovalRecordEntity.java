package com.miniflow.engine.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;

/** 审批记录：只追加的审批历史流水，用于流程详情/审计 */
@Data
@Entity
@Table(name = "approval_record")
public class ApprovalRecordEntity {

    @Id
    private String id;

    private String instanceId;

    private String nodeId;
    private String nodeName;

    private String operator;

    @Enumerated(EnumType.STRING)
    private Decision decision;

    private String comment;

    private Instant createdAt;
}
