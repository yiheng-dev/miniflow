package com.miniflow.engine.model;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class Node {

    private String id;
    private String name;
    private NodeType type;

    /** APPROVAL 节点的单一办理人（角色/用户标识） */
    private String assignee;

    /** APPROVAL 节点的多办理人（会签/或签）；非空时优先于 assignee */
    private List<String> assignees;

    /** 多实例审批的完成规则，缺省按会签 ALL 处理 */
    private MultiInstanceRule completeRule;

    /** CONDITION 节点的判断表达式，如 "days > 3" */
    private String expression;

    /** 默认流向的下一个节点 id */
    private String next;

    /** CONDITION 表达式为 true / false 时的流向 */
    private String nextOnTrue;
    private String nextOnFalse;

    /** PARALLEL_FORK 的分支出口列表 */
    private List<String> nexts;

    /** AI 节点给模型的指令（自然语言） */
    private String prompt;

    /** AI 节点：AI 驳回或"可疑"时转交的人工节点 id；为空则直接终止流程 */
    private String escalateTo;

    /** AI 节点：置信度低于该阈值视为"可疑"而转人工；为空则不按置信度判断 */
    private Double minConfidence;

    /** 所有可能的下游节点 id，用于计算入边数量 */
    public List<String> outgoingTargets() {
        List<String> targets = new ArrayList<>(4);
        if (next != null && !next.isBlank()) targets.add(next);
        if (nextOnTrue != null && !nextOnTrue.isBlank()) targets.add(nextOnTrue);
        if (nextOnFalse != null && !nextOnFalse.isBlank()) targets.add(nextOnFalse);
        if (nexts != null) targets.addAll(nexts);
        return targets;
    }

    /** 是否多实例（会签/或签）审批节点 */
    public boolean isMultiInstance() {
        return type == NodeType.APPROVAL && assignees != null && !assignees.isEmpty();
    }
}
