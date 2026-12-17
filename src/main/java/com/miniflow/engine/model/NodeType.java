package com.miniflow.engine.model;

/**
 * 流程节点类型：
 * START          开始节点，进入后自动流向 next
 * APPROVAL       审批节点，生成待办任务（可单人或会签/或签），等待人工办理
 * CONDITION      条件网关，根据表达式选择走 nextOnTrue 或 nextOnFalse
 * PARALLEL_FORK  并行分支网关，一进多出，派生多个执行 token
 * PARALLEL_JOIN  并行汇合网关，多进一出，等待所有入边 token 到齐后放行
 * AI             智能审批节点，调用 AI 裁决器自动通过/驳回
 * END            结束节点，流程办结
 */
public enum NodeType {
    START,
    APPROVAL,
    CONDITION,
    PARALLEL_FORK,
    PARALLEL_JOIN,
    AI,
    END
}
