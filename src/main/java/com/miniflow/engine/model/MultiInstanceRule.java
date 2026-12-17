package com.miniflow.engine.model;

/** 多实例审批（会签/或签）的完成规则 */
public enum MultiInstanceRule {
    /** 会签：所有办理人都通过才通过；任一驳回即整体驳回 */
    ALL,
    /** 或签：任一办理人通过即通过，其余待办自动作废；全部驳回才整体驳回 */
    ANY
}
