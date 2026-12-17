package com.miniflow.app.dto;

import com.miniflow.engine.entity.ApprovalRecordEntity;
import com.miniflow.engine.entity.ProcessInstanceEntity;
import com.miniflow.engine.entity.TaskEntity;
import lombok.Data;

import java.util.List;

@Data
public class InstanceDetail {

    private ProcessInstanceEntity instance;

    /** 主展示节点名（第一个活动 token 所在节点） */
    private String currentNodeName;

    /** 全部活动节点名（并行时可能有多个） */
    private List<String> activeNodes;

    /** 全部活动节点 id（供流程图高亮） */
    private List<String> activeNodeIds;

    private List<ApprovalRecordEntity> history;
    private List<TaskEntity> pendingTasks;
}
