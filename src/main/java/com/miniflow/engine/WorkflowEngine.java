package com.miniflow.engine;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniflow.engine.ai.AiAdvisor;
import com.miniflow.engine.ai.AiRequest;
import com.miniflow.engine.ai.AiVerdict;
import com.miniflow.engine.definition.ProcessDefinitionRegistry;
import com.miniflow.engine.entity.ApprovalRecordEntity;
import com.miniflow.engine.entity.Decision;
import com.miniflow.engine.entity.ExecutionEntity;
import com.miniflow.engine.entity.InstanceStatus;
import com.miniflow.engine.entity.ProcessInstanceEntity;
import com.miniflow.engine.entity.TaskEntity;
import com.miniflow.engine.entity.TaskStatus;
import com.miniflow.engine.entity.TokenStatus;
import com.miniflow.engine.expression.ConditionEvaluator;
import com.miniflow.engine.model.MultiInstanceRule;
import com.miniflow.engine.model.Node;
import com.miniflow.engine.model.ProcessDefinition;
import com.miniflow.engine.repository.ApprovalRecordRepository;
import com.miniflow.engine.repository.ExecutionRepository;
import com.miniflow.engine.repository.ProcessInstanceRepository;
import com.miniflow.engine.repository.TaskRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 轻量工作流引擎核心。
 *
 * <p>执行模型：流程图上流动的是 {@link ExecutionEntity token}。单线流程只有一个 token；
 * 并行分支网关（PARALLEL_FORK）派生多个 token，并行汇合网关（PARALLEL_JOIN）等待全部入边到齐后收敛。
 * {@link #advance(ProcessInstanceEntity, ProcessDefinition)} 反复处理 ACTIVE token，
 * 自动跑过开始/条件/AI/网关节点，遇到审批节点则生成待办并把 token 置为等待。
 *
 * <p>并发与幂等：实体带 {@code @Version} 乐观锁，{@link #complete} 在事务外对乐观锁冲突做有限次重试；
 * 携带相同 {@code idempotencyKey} 的重放请求直接返回既有结果。
 */
@Slf4j
@Service
public class WorkflowEngine {

    private static final int MAX_RETRY = 5;
    private static final int LOOP_GUARD = 5000;

    private final ProcessDefinitionRegistry definitionRegistry;
    private final ConditionEvaluator conditionEvaluator;
    private final ProcessInstanceRepository instanceRepository;
    private final TaskRepository taskRepository;
    private final ApprovalRecordRepository approvalRecordRepository;
    private final ExecutionRepository executionRepository;
    private final ObjectMapper objectMapper;
    private final AiAdvisor aiAdvisor;
    private final TransactionTemplate transactionTemplate;

    public WorkflowEngine(ProcessDefinitionRegistry definitionRegistry,
                          ConditionEvaluator conditionEvaluator,
                          ProcessInstanceRepository instanceRepository,
                          TaskRepository taskRepository,
                          ApprovalRecordRepository approvalRecordRepository,
                          ExecutionRepository executionRepository,
                          ObjectMapper objectMapper,
                          AiAdvisor aiAdvisor,
                          PlatformTransactionManager transactionManager) {
        this.definitionRegistry = definitionRegistry;
        this.conditionEvaluator = conditionEvaluator;
        this.instanceRepository = instanceRepository;
        this.taskRepository = taskRepository;
        this.approvalRecordRepository = approvalRecordRepository;
        this.executionRepository = executionRepository;
        this.objectMapper = objectMapper;
        this.aiAdvisor = aiAdvisor;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ==================== 发起 ====================

    /** 发起一个流程实例，自动推进到第一个停靠点（审批节点 / 结束）。 */
    public ProcessInstanceEntity start(String processKey, String businessKey, String applicant,
                                       Map<String, Object> variables) {
        return transactionTemplate.execute(status -> {
            ProcessDefinition definition = definitionRegistry.get(processKey);

            ProcessInstanceEntity instance = new ProcessInstanceEntity();
            instance.setId(UUID.randomUUID().toString());
            instance.setProcessKey(processKey);
            instance.setProcessName(definition.getName());
            instance.setBusinessKey(businessKey);
            instance.setApplicant(applicant);
            instance.setStatus(InstanceStatus.RUNNING);
            instance.setCurrentNodeId(definition.getStartNodeId());
            instance.setStartTime(Instant.now());
            instance.setVariablesJson(writeVariables(variables));
            instanceRepository.save(instance);

            executionRepository.save(newToken(instance, definition.getStartNodeId()));

            advance(instance, definition);
            updateCurrentNodeDisplay(instance);
            instanceRepository.save(instance);
            return instance;
        });
    }

    // ==================== 办理 ====================

    /**
     * 办理任务（通过/驳回）。对乐观锁冲突做有限次重试；
     * 相同 idempotencyKey 的重放请求幂等返回。
     */
    public ProcessInstanceEntity complete(String taskId, String operator, Decision decision,
                                          String comment, String idempotencyKey) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transactionTemplate.execute(
                        status -> doComplete(taskId, operator, decision, comment, idempotencyKey));
            } catch (OptimisticLockingFailureException | jakarta.persistence.OptimisticLockException e) {
                if (attempt >= MAX_RETRY) {
                    log.warn("办理任务[{}]并发冲突重试 {} 次仍失败", taskId, attempt);
                    throw new WorkflowException("系统繁忙，任务状态被并发修改，请重试");
                }
                log.debug("办理任务[{}]乐观锁冲突，第 {} 次重试", taskId, attempt);
            }
        }
    }

    private ProcessInstanceEntity doComplete(String taskId, String operator, Decision decision,
                                             String comment, String idempotencyKey) {
        TaskEntity task = taskRepository.findById(taskId)
                .orElseThrow(() -> new WorkflowException("任务不存在: " + taskId));

        if (task.getStatus() != TaskStatus.PENDING) {
            // 幂等重放：同一 key 再次提交返回既有结果
            if (idempotencyKey != null && idempotencyKey.equals(task.getIdempotencyKey())) {
                return loadInstance(task.getInstanceId());
            }
            throw new WorkflowException("任务已办理，不能重复处理");
        }
        if (decision == null) {
            throw new WorkflowException("decision 不能为空");
        }

        task.setStatus(TaskStatus.COMPLETED);
        task.setCompletedAt(Instant.now());
        task.setOperator(operator);
        task.setDecision(decision);
        task.setComment(comment);
        task.setIdempotencyKey(idempotencyKey);
        taskRepository.save(task);
        saveRecord(task, decision, comment);

        ProcessInstanceEntity instance = loadInstance(task.getInstanceId());
        ProcessDefinition definition = definitionRegistry.get(instance.getProcessKey());
        Node node = definition.node(task.getNodeId());

        if (node.isMultiInstance()) {
            handleMultiInstance(instance, definition, node, task, decision);
        } else {
            handleSingle(instance, definition, node, task, decision);
        }
        instanceRepository.save(instance);
        return instance;
    }

    /** 单审批人节点办理 */
    private void handleSingle(ProcessInstanceEntity instance, ProcessDefinition definition,
                              Node node, TaskEntity task, Decision decision) {
        if (decision == Decision.REJECT) {
            terminate(instance, InstanceStatus.REJECTED);
            return;
        }
        ExecutionEntity token = executionRepository.findById(task.getTokenId())
                .orElseThrow(() -> new WorkflowException("执行 token 不存在: " + task.getTokenId()));
        moveToken(token, node.getNext());
        advance(instance, definition);
    }

    /** 会签/或签节点办理 */
    private void handleMultiInstance(ProcessInstanceEntity instance, ProcessDefinition definition,
                                     Node node, TaskEntity task, Decision decision) {
        ExecutionEntity token = executionRepository.findById(task.getTokenId())
                .orElseThrow(() -> new WorkflowException("执行 token 不存在: " + task.getTokenId()));

        List<TaskEntity> siblings = taskRepository.findByTokenId(token.getId());
        boolean anyPending = siblings.stream().anyMatch(t -> t.getStatus() == TaskStatus.PENDING);
        boolean anyApproved = siblings.stream()
                .anyMatch(t -> t.getStatus() == TaskStatus.COMPLETED && t.getDecision() == Decision.APPROVE);
        boolean anyRejected = siblings.stream()
                .anyMatch(t -> t.getStatus() == TaskStatus.COMPLETED && t.getDecision() == Decision.REJECT);

        MultiInstanceRule rule = node.getCompleteRule() == null ? MultiInstanceRule.ALL : node.getCompleteRule();

        if (rule == MultiInstanceRule.ANY) {
            if (anyApproved) {
                cancelPending(siblings);
                moveToken(token, node.getNext());
                advance(instance, definition);
            } else if (!anyPending) {
                terminate(instance, InstanceStatus.REJECTED);
            }
        } else { // ALL 会签
            if (anyRejected) {
                cancelPending(siblings);
                terminate(instance, InstanceStatus.REJECTED);
            } else if (!anyPending) {
                moveToken(token, node.getNext());
                advance(instance, definition);
            }
        }
    }

    // ==================== 状态机推进 ====================

    /**
     * 反复处理 ACTIVE token：每个 token 依节点类型推进/派生/收敛，
     * 直到没有 ACTIVE token（全部停在审批等待或流程结束）。
     */
    private void advance(ProcessInstanceEntity instance, ProcessDefinition definition) {
        int guard = 0;
        while (true) {
            List<ExecutionEntity> active =
                    executionRepository.findByInstanceIdAndStatus(instance.getId(), TokenStatus.ACTIVE);
            if (active.isEmpty()) {
                break;
            }
            if (guard++ > LOOP_GUARD) {
                throw new WorkflowException("流程节点出现死循环，请检查流程定义: " + definition.getKey());
            }
            for (ExecutionEntity token : active) {
                processToken(instance, definition, token);
            }
        }
        updateCurrentNodeDisplay(instance);
    }

    private void processToken(ProcessInstanceEntity instance, ProcessDefinition definition, ExecutionEntity token) {
        Node node = definition.node(token.getNodeId());
        switch (node.getType()) {
            case START -> moveToken(token, node.getNext());
            case CONDITION -> {
                boolean pass = conditionEvaluator.evaluate(node.getExpression(), readVariables(instance));
                moveToken(token, pass ? node.getNextOnTrue() : node.getNextOnFalse());
            }
            case APPROVAL -> {
                spawnTasks(instance, node, token);
                token.setStatus(TokenStatus.WAITING);
                executionRepository.save(token);
            }
            case PARALLEL_FORK -> fork(instance, node, token);
            case PARALLEL_JOIN -> join(instance, definition, node, token);
            case AI -> runAiNode(instance, definition, node, token);
            case END -> finishToken(instance, token);
        }
    }

    /** 并行分支：删除入向 token，按分支派生多个 ACTIVE token */
    private void fork(ProcessInstanceEntity instance, Node node, ExecutionEntity token) {
        List<String> branches = node.getNexts();
        if (branches == null || branches.isEmpty()) {
            throw new WorkflowException("并行分支节点缺少 nexts: " + node.getId());
        }
        executionRepository.delete(token);
        for (String branch : branches) {
            executionRepository.save(newToken(instance, branch));
        }
    }

    /** 并行汇合：token 在此等待，入边到齐后收敛为一个 token 继续前进 */
    private void join(ProcessInstanceEntity instance, ProcessDefinition definition,
                      Node node, ExecutionEntity token) {
        token.setStatus(TokenStatus.WAITING);
        executionRepository.save(token);

        long required = definition.incomingEdgeCount(node.getId());
        List<ExecutionEntity> waiting = executionRepository.findByInstanceIdAndNodeIdAndStatus(
                instance.getId(), node.getId(), TokenStatus.WAITING);
        if (required > 0 && waiting.size() >= required) {
            executionRepository.deleteAll(waiting);
            if (node.getNext() != null && !node.getNext().isBlank()) {
                executionRepository.save(newToken(instance, node.getNext()));
            }
        }
    }

    /**
     * AI 节点：调用裁决器。
     * 高置信度通过 → 自动放行到 next；被驳回或置信度低于 minConfidence（可疑）→
     * 若配置了 escalateTo 则转人工复核，否则直接终止流程。
     */
    private void runAiNode(ProcessInstanceEntity instance, ProcessDefinition definition,
                           Node node, ExecutionEntity token) {
        AiVerdict verdict = aiAdvisor.judge(
                new AiRequest(node.getId(), node.getPrompt(), readVariables(instance)));
        saveAiRecord(instance, node, verdict);

        boolean approved = verdict.decision() == Decision.APPROVE;
        boolean suspicious = node.getMinConfidence() != null
                && verdict.confidence() < node.getMinConfidence();

        if (approved && !suspicious) {
            moveToken(token, node.getNext());
            return;
        }

        String escalateTo = node.getEscalateTo();
        if (escalateTo != null && !escalateTo.isBlank()) {
            log.info("AI 节点[{}]未自动通过（decision={}, confidence={}），转人工复核: {}",
                    node.getId(), verdict.decision(), verdict.confidence(), escalateTo);
            moveToken(token, escalateTo);
        } else {
            executionRepository.delete(token);
            terminate(instance, InstanceStatus.REJECTED);
        }
    }

    /** 结束节点：消费 token，全部 token 结束后实例办结 */
    private void finishToken(ProcessInstanceEntity instance, ExecutionEntity token) {
        executionRepository.delete(token);
        executionRepository.flush();
        if (executionRepository.findByInstanceId(instance.getId()).isEmpty()) {
            instance.setStatus(InstanceStatus.APPROVED);
            instance.setEndTime(Instant.now());
        }
    }

    // ==================== 任务/记录 ====================

    private void spawnTasks(ProcessInstanceEntity instance, Node node, ExecutionEntity token) {
        List<String> assignees = node.getAssignees();
        if (assignees != null && !assignees.isEmpty()) {
            for (String assignee : assignees) {
                createTask(instance, node, token, assignee);
            }
        } else {
            createTask(instance, node, token, node.getAssignee());
        }
    }

    private void createTask(ProcessInstanceEntity instance, Node node, ExecutionEntity token, String assignee) {
        TaskEntity task = new TaskEntity();
        task.setId(UUID.randomUUID().toString());
        task.setInstanceId(instance.getId());
        task.setTokenId(token.getId());
        task.setNodeId(node.getId());
        task.setNodeName(node.getName());
        task.setAssignee(assignee);
        task.setStatus(TaskStatus.PENDING);
        task.setCreatedAt(Instant.now());
        taskRepository.save(task);
        log.info("流程[{}]生成待办: {} -> {}", instance.getId(), node.getName(), assignee);
    }

    /** 流程终止：作废所有待办、清理所有 token */
    private void terminate(ProcessInstanceEntity instance, InstanceStatus status) {
        instance.setStatus(status);
        instance.setEndTime(Instant.now());

        List<TaskEntity> pending = taskRepository.findByInstanceIdAndStatus(instance.getId(), TaskStatus.PENDING);
        for (TaskEntity t : pending) {
            t.setStatus(TaskStatus.CANCELLED);
            t.setCompletedAt(Instant.now());
        }
        taskRepository.saveAll(pending);

        executionRepository.deleteAll(executionRepository.findByInstanceId(instance.getId()));
        instanceRepository.save(instance);
    }

    private void cancelPending(List<TaskEntity> siblings) {
        for (TaskEntity t : siblings) {
            if (t.getStatus() == TaskStatus.PENDING) {
                t.setStatus(TaskStatus.CANCELLED);
                t.setCompletedAt(Instant.now());
                taskRepository.save(t);
            }
        }
    }

    private void saveRecord(TaskEntity task, Decision decision, String comment) {
        ApprovalRecordEntity record = new ApprovalRecordEntity();
        record.setId(UUID.randomUUID().toString());
        record.setInstanceId(task.getInstanceId());
        record.setNodeId(task.getNodeId());
        record.setNodeName(task.getNodeName());
        record.setOperator(task.getOperator());
        record.setDecision(decision);
        record.setComment(comment);
        record.setCreatedAt(Instant.now());
        approvalRecordRepository.save(record);
    }

    private void saveAiRecord(ProcessInstanceEntity instance, Node node, AiVerdict verdict) {
        ApprovalRecordEntity record = new ApprovalRecordEntity();
        record.setId(UUID.randomUUID().toString());
        record.setInstanceId(instance.getId());
        record.setNodeId(node.getId());
        record.setNodeName(node.getName());
        record.setOperator("AI:" + verdict.provider());
        record.setDecision(verdict.decision());
        record.setComment(verdict.reason() + "（置信度 " + String.format("%.2f", verdict.confidence()) + "）");
        record.setCreatedAt(Instant.now());
        approvalRecordRepository.save(record);
    }

    // ==================== token 工具 ====================

    private ExecutionEntity newToken(ProcessInstanceEntity instance, String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            throw new WorkflowException("流程分支指向了空节点: " + instance.getProcessKey());
        }
        ExecutionEntity token = new ExecutionEntity();
        token.setId(UUID.randomUUID().toString());
        token.setInstanceId(instance.getId());
        token.setNodeId(nodeId);
        token.setStatus(TokenStatus.ACTIVE);
        token.setCreatedAt(Instant.now());
        return token;
    }

    private void moveToken(ExecutionEntity token, String targetNodeId) {
        if (targetNodeId == null || targetNodeId.isBlank()) {
            throw new WorkflowException("节点没有可流向的下一个节点: " + token.getNodeId());
        }
        token.setNodeId(targetNodeId);
        token.setStatus(TokenStatus.ACTIVE);
        executionRepository.save(token);
    }

    /** 把实例的 currentNodeId 刷新为第一个活动 token 所在节点，供列表展示 */
    private void updateCurrentNodeDisplay(ProcessInstanceEntity instance) {
        List<ExecutionEntity> tokens = executionRepository.findByInstanceId(instance.getId());
        tokens.stream().map(ExecutionEntity::getNodeId).findFirst()
                .ifPresent(instance::setCurrentNodeId);
    }

    // ==================== 查询 ====================

    public List<TaskEntity> pendingTasks(String assignee) {
        return taskRepository.findByAssigneeAndStatusOrderByCreatedAtDesc(assignee, TaskStatus.PENDING);
    }

    public List<ProcessInstanceEntity> listInstances() {
        return instanceRepository.findAllByOrderByStartTimeDesc();
    }

    public ProcessInstanceEntity getInstance(String instanceId) {
        return loadInstance(instanceId);
    }

    public List<ApprovalRecordEntity> history(String instanceId) {
        return approvalRecordRepository.findByInstanceIdOrderByCreatedAtAsc(instanceId);
    }

    public List<TaskEntity> pendingTasksOfInstance(String instanceId) {
        return taskRepository.findByInstanceIdAndStatus(instanceId, TaskStatus.PENDING);
    }

    /** 当前有活动 token 的节点名称（并行时可能多个） */
    public List<String> activeNodeNames(String instanceId) {
        ProcessInstanceEntity instance = loadInstance(instanceId);
        ProcessDefinition definition = definitionRegistry.get(instance.getProcessKey());
        return executionRepository.findByInstanceId(instanceId).stream()
                .map(t -> definition.node(t.getNodeId()).getName())
                .distinct()
                .toList();
    }

    /** 当前有活动 token 的节点 id（供流程图高亮，并行时可能多个） */
    public List<String> activeNodeIds(String instanceId) {
        return executionRepository.findByInstanceId(instanceId).stream()
                .map(ExecutionEntity::getNodeId)
                .distinct()
                .toList();
    }

    private ProcessInstanceEntity loadInstance(String instanceId) {
        return instanceRepository.findById(instanceId)
                .orElseThrow(() -> new WorkflowException("流程实例不存在: " + instanceId));
    }

    // ==================== 变量 JSON ====================

    private String writeVariables(Map<String, Object> variables) {
        try {
            return objectMapper.writeValueAsString(variables == null ? Map.of() : variables);
        } catch (Exception e) {
            throw new WorkflowException("流程变量序列化失败: " + e.getMessage());
        }
    }

    private Map<String, Object> readVariables(ProcessInstanceEntity instance) {
        try {
            if (instance.getVariablesJson() == null || instance.getVariablesJson().isBlank()) {
                return Map.of();
            }
            return objectMapper.readValue(instance.getVariablesJson(),
                    new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new WorkflowException("流程变量解析失败: " + e.getMessage());
        }
    }
}
