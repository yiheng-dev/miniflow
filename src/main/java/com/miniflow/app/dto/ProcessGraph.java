package com.miniflow.app.dto;

import java.util.List;

/** 流程拓扑图：节点 + 边，供前端渲染流程图并高亮当前节点 */
public record ProcessGraph(List<NodeView> nodes, List<EdgeView> edges) {

    public record NodeView(String id, String name, String type) {
    }

    /** label 可用于标注特殊边（如 AI 节点的"转人工"分支），普通边为 null */
    public record EdgeView(String from, String to, String label) {
    }
}
