package com.miniflow.engine.model;

import lombok.Data;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 一个流程定义：由若干节点组成的有向图，从 startNodeId 开始流转。
 */
@Data
public class ProcessDefinition {

    private String key;
    private String name;
    private String startNodeId;
    private List<Node> nodes;

    /** 发起表单定义（可选）：前端据此渲染输入项，用户无需手写流程变量 JSON */
    private List<FormField> form;

    private transient Map<String, Node> nodeIndex;
    private transient Map<String, Long> incomingIndex;

    /** 按 id 取节点，O(1)。首次访问时建立索引。 */
    public Node node(String nodeId) {
        if (nodeIndex == null) {
            nodeIndex = nodes.stream().collect(Collectors.toMap(Node::getId, Function.identity()));
        }
        Node node = nodeIndex.get(nodeId);
        if (node == null) {
            throw new IllegalArgumentException("流程[" + key + "]中不存在节点: " + nodeId);
        }
        return node;
    }

    /** 指向某节点的入边数量，并行汇合网关据此判断需要等待几个 token。 */
    public long incomingEdgeCount(String nodeId) {
        if (incomingIndex == null) {
            incomingIndex = new HashMap<>();
            for (Node n : nodes) {
                for (String target : n.outgoingTargets()) {
                    incomingIndex.merge(target, 1L, Long::sum);
                }
            }
        }
        return incomingIndex.getOrDefault(nodeId, 0L);
    }
}
