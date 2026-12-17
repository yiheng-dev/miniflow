package com.miniflow.engine.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Data;

import java.time.Instant;

/** 流程实例：一次流程发起的运行态数据 */
@Data
@Entity
@Table(name = "process_instance")
public class ProcessInstanceEntity {

    @Id
    private String id;

    private String processKey;
    private String processName;

    /** 业务主键，比如请假单号，方便和业务单关联 */
    private String businessKey;

    private String applicant;

    @Enumerated(EnumType.STRING)
    private InstanceStatus status;

    /** 当前停在哪个节点 */
    private String currentNodeId;

    /** 流程变量，以 JSON 存储 */
    @Column(length = 4000)
    private String variablesJson;

    private Instant startTime;
    private Instant endTime;

    /** 乐观锁版本：并行分支并发推进同一实例时串行化，避免状态丢失 */
    @Version
    private Long version;
}
