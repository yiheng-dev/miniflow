package com.miniflow.app.controller;

import com.miniflow.app.dto.CompleteTaskRequest;
import com.miniflow.app.dto.InstanceDetail;
import com.miniflow.app.dto.ProcessGraph;
import com.miniflow.app.dto.ProcessSummary;
import com.miniflow.app.dto.StartProcessRequest;
import com.miniflow.engine.WorkflowEngine;
import com.miniflow.engine.definition.ProcessDefinitionRegistry;
import com.miniflow.engine.entity.ProcessInstanceEntity;
import com.miniflow.engine.entity.TaskEntity;
import com.miniflow.engine.model.Node;
import com.miniflow.engine.model.NodeType;
import com.miniflow.engine.model.ProcessDefinition;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class WorkflowController {

    private final WorkflowEngine engine;
    private final ProcessDefinitionRegistry definitionRegistry;

    /** 支持的流程定义列表 */
    @GetMapping("/processes")
    public List<ProcessSummary> processes() {
        return definitionRegistry.all().stream()
                .map(def -> new ProcessSummary(def.getKey(), def.getName(),
                        def.getForm() == null ? List.of() : def.getForm()))
                .toList();
    }

    /** 所有流程定义中出现过的办理人（角色），供前端渲染快捷切换 */
    @GetMapping("/assignees")
    public List<String> assignees() {
        Set<String> roles = new LinkedHashSet<>();
        for (ProcessDefinition def : definitionRegistry.all()) {
            for (Node n : def.getNodes()) {
                if (n.getAssignee() != null && !n.getAssignee().isBlank()) {
                    roles.add(n.getAssignee());
                }
                if (n.getAssignees() != null) {
                    for (String a : n.getAssignees()) {
                        if (a != null && !a.isBlank()) {
                            roles.add(a);
                        }
                    }
                }
            }
        }
        return new ArrayList<>(roles);
    }

    /** 流程拓扑图（节点 + 边），供前端渲染流程图 */
    @GetMapping("/processes/{key}/graph")
    public ProcessGraph graph(@PathVariable String key) {
        ProcessDefinition def = definitionRegistry.get(key);
        List<ProcessGraph.NodeView> nodes = def.getNodes().stream()
                .map(n -> new ProcessGraph.NodeView(n.getId(), n.getName(), n.getType().name()))
                .toList();
        Set<String> seen = new HashSet<>();
        List<ProcessGraph.EdgeView> edges = new ArrayList<>();
        for (Node n : def.getNodes()) {
            for (String target : n.outgoingTargets()) {
                if (seen.add(n.getId() + "->" + target)) {
                    edges.add(new ProcessGraph.EdgeView(n.getId(), target, null));
                }
            }
            if (n.getType() == NodeType.AI && n.getEscalateTo() != null && !n.getEscalateTo().isBlank()
                    && seen.add(n.getId() + "->" + n.getEscalateTo())) {
                edges.add(new ProcessGraph.EdgeView(n.getId(), n.getEscalateTo(), "驳回/可疑→人工"));
            }
        }
        return new ProcessGraph(nodes, edges);
    }

    /** 发起流程 */
    @PostMapping("/processes/{key}/start")
    public ProcessInstanceEntity start(@PathVariable String key, @RequestBody StartProcessRequest request) {
        return engine.start(key, request.getBusinessKey(), request.getApplicant(), request.getVariables());
    }

    /** 某个办理人的待办任务 */
    @GetMapping("/tasks")
    public List<TaskEntity> tasks(@RequestParam String assignee) {
        return engine.pendingTasks(assignee);
    }

    /** 办理任务：通过或驳回（支持幂等键） */
    @PostMapping("/tasks/{taskId}/complete")
    public ProcessInstanceEntity complete(@PathVariable String taskId, @RequestBody CompleteTaskRequest request) {
        return engine.complete(taskId, request.getOperator(), request.getDecision(),
                request.getComment(), request.getIdempotencyKey());
    }

    /** 全部流程实例 */
    @GetMapping("/instances")
    public List<ProcessInstanceEntity> instances() {
        return engine.listInstances();
    }

    /** 流程实例详情：当前节点（并行时多个）+ 审批历史 + 待办 */
    @GetMapping("/instances/{id}")
    public InstanceDetail instance(@PathVariable String id) {
        ProcessInstanceEntity instance = engine.getInstance(id);
        ProcessDefinition definition = definitionRegistry.get(instance.getProcessKey());
        String currentNodeName = instance.getCurrentNodeId() == null ? null
                : definition.node(instance.getCurrentNodeId()).getName();

        InstanceDetail detail = new InstanceDetail();
        detail.setInstance(instance);
        detail.setCurrentNodeName(currentNodeName);
        detail.setActiveNodes(engine.activeNodeNames(id));
        detail.setActiveNodeIds(engine.activeNodeIds(id));
        detail.setHistory(engine.history(id));
        detail.setPendingTasks(engine.pendingTasksOfInstance(id));
        return detail;
    }
}
