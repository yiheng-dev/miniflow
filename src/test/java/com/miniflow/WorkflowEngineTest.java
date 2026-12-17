package com.miniflow;

import com.miniflow.engine.WorkflowEngine;
import com.miniflow.engine.WorkflowException;
import com.miniflow.engine.definition.ProcessDefinitionRegistry;
import com.miniflow.engine.model.ProcessDefinition;
import com.miniflow.engine.entity.ApprovalRecordEntity;
import com.miniflow.engine.entity.Decision;
import com.miniflow.engine.entity.InstanceStatus;
import com.miniflow.engine.entity.ProcessInstanceEntity;
import com.miniflow.engine.entity.TaskEntity;
import com.miniflow.engine.entity.TaskStatus;
import com.miniflow.engine.repository.ApprovalRecordRepository;
import com.miniflow.engine.repository.ExecutionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("h2")
class WorkflowEngineTest {

    @Autowired
    private WorkflowEngine engine;
    @Autowired
    private ProcessDefinitionRegistry registry;
    @Autowired
    private ExecutionRepository executionRepository;
    @Autowired
    private ApprovalRecordRepository approvalRecordRepository;

    // ---------- 辅助 ----------

    private String bizKey() {
        return "T-" + UUID.randomUUID();
    }

    private ProcessInstanceEntity start(String key, Map<String, Object> vars) {
        return engine.start(key, bizKey(), "alice", vars);
    }

    private TaskEntity pendingOf(String instanceId, String assignee) {
        return engine.pendingTasks(assignee).stream()
                .filter(t -> t.getInstanceId().equals(instanceId) && t.getStatus() == TaskStatus.PENDING)
                .findFirst()
                .orElseThrow(() -> new AssertionError("没有找到 [" + assignee + "] 处理实例 " + instanceId + " 的待办"));
    }

    private long countPending(String instanceId, String assignee) {
        return engine.pendingTasks(assignee).stream()
                .filter(t -> t.getInstanceId().equals(instanceId) && t.getStatus() == TaskStatus.PENDING)
                .count();
    }

    private void approve(String instanceId, String assignee) {
        TaskEntity t = pendingOf(instanceId, assignee);
        engine.complete(t.getId(), assignee, Decision.APPROVE, "同意", null);
    }

    private void reject(String instanceId, String assignee) {
        TaskEntity t = pendingOf(instanceId, assignee);
        engine.complete(t.getId(), assignee, Decision.REJECT, "不同意", null);
    }

    // ---------- 用例 ----------

    @Test
    void leaveRequest_sequentialWithCondition() {
        ProcessInstanceEntity inst = start("leave-request", Map.of("days", 5, "reason", "探亲"));
        assertEquals(InstanceStatus.RUNNING, inst.getStatus());
        assertEquals(1, countPending(inst.getId(), "manager"));

        approve(inst.getId(), "manager");
        // days > 3 → 进入 HR 审批
        assertEquals(1, countPending(inst.getId(), "hr"));

        approve(inst.getId(), "hr");
        ProcessInstanceEntity done = engine.getInstance(inst.getId());
        assertEquals(InstanceStatus.APPROVED, done.getStatus());
        assertTrue(executionRepository.findByInstanceId(inst.getId()).isEmpty(), "结束后不应残留 token");
    }

    @Test
    void leaveRequest_shortLeaveSkipsHr() {
        ProcessInstanceEntity inst = start("leave-request", Map.of("days", 2));
        approve(inst.getId(), "manager");
        assertEquals(0, countPending(inst.getId(), "hr"));
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
    }

    @Test
    void parallelForkJoin_waitsForAllBranches() {
        ProcessInstanceEntity inst = start("expense-parallel", Map.of("amount", 800));
        approve(inst.getId(), "manager");

        // 并行分出财务、审计两个待办
        assertEquals(1, countPending(inst.getId(), "finance"));
        assertEquals(1, countPending(inst.getId(), "audit"));
        assertEquals(2, engine.activeNodeNames(inst.getId()).size());

        // 只完成一个分支：汇合网关应继续等待，流程仍在运行
        approve(inst.getId(), "finance");
        assertEquals(InstanceStatus.RUNNING, engine.getInstance(inst.getId()).getStatus());

        // 完成第二个分支：汇合 → 结束 → 通过
        approve(inst.getId(), "audit");
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
        assertTrue(executionRepository.findByInstanceId(inst.getId()).isEmpty());
    }

    @Test
    void bpmn_parallelProcessLoadedAndRuns() {
        assertNotNull(registry.get("expense-bpmn"));
        ProcessInstanceEntity inst = engine.start("expense-bpmn", bizKey(), "alice", Map.of("amount", 800));
        approve(inst.getId(), "manager");
        assertEquals(1, countPending(inst.getId(), "finance"));
        assertEquals(1, countPending(inst.getId(), "audit"));
        approve(inst.getId(), "finance");
        approve(inst.getId(), "audit");
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
    }

    @Test
    void bpmn_parallel_largeAmountRequiresBossAfterJoin() {
        ProcessInstanceEntity inst = engine.start("expense-bpmn", bizKey(), "alice", Map.of("amount", 9000));
        approve(inst.getId(), "manager");
        approve(inst.getId(), "finance");
        approve(inst.getId(), "audit");
        // 汇合后 amount > 5000 → 需总监终审
        assertEquals(1, countPending(inst.getId(), "boss"));
        approve(inst.getId(), "boss");
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
    }

    @Test
    void bpmn_conditionalGateway_leaveFlow() {
        assertNotNull(registry.get("leave-bpmn"));
        // 5 天 → 条件 days>3 为真 → 追加 HR
        ProcessInstanceEntity a = engine.start("leave-bpmn", bizKey(), "alice",
                Map.of("days", 5, "reason", "探亲"));
        approve(a.getId(), "manager");
        assertEquals(1, countPending(a.getId(), "hr"));
        approve(a.getId(), "hr");
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(a.getId()).getStatus());

        // 2 天 → 条件为假 → 跳过 HR
        ProcessInstanceEntity b = engine.start("leave-bpmn", bizKey(), "alice",
                Map.of("days", 2, "reason", "事假"));
        approve(b.getId(), "manager");
        assertEquals(0, countPending(b.getId(), "hr"));
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(b.getId()).getStatus());
    }

    @Test
    void bpmn_formFieldsParsedFromExtension() {
        ProcessDefinition def = registry.get("leave-bpmn");
        assertNotNull(def.getForm());
        assertTrue(def.getForm().stream()
                .anyMatch(f -> "days".equals(f.getKey()) && f.isRequired() && "number".equals(f.getType())));
    }

    @Test
    void countersignAll_requiresEveryoneApprove() {
        ProcessInstanceEntity inst = start("purchase-countersign", Map.of("amount", 20000));
        approve(inst.getId(), "dept");

        // 会签：生成技术/财务/法务三个待办
        assertEquals(1, countPending(inst.getId(), "tech"));
        assertEquals(1, countPending(inst.getId(), "finance"));
        assertEquals(1, countPending(inst.getId(), "legal"));

        approve(inst.getId(), "tech");
        approve(inst.getId(), "finance");
        // 还差法务：整体未完成
        assertEquals(InstanceStatus.RUNNING, engine.getInstance(inst.getId()).getStatus());

        approve(inst.getId(), "legal");
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
    }

    @Test
    void countersignAll_oneRejectRejectsWhole() {
        ProcessInstanceEntity inst = start("purchase-countersign", Map.of("amount", 20000));
        approve(inst.getId(), "dept");

        reject(inst.getId(), "tech");
        // 会签任一驳回 → 整体驳回，其余待办作废
        assertEquals(InstanceStatus.REJECTED, engine.getInstance(inst.getId()).getStatus());
        assertEquals(0, countPending(inst.getId(), "finance"));
        assertEquals(0, countPending(inst.getId(), "legal"));
    }

    @Test
    void aiFirst_autoApprovesNormalCase_noHumanTask() {
        ProcessInstanceEntity inst = start("expense-ai", Map.of("amount", 100));
        // AI 高置信通过：直接办结，不产生人工待办
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
        assertEquals(0, countPending(inst.getId(), "manager"));
    }

    @Test
    void aiFirst_escalatesRejectedToHuman_thenHumanApproves() {
        ProcessInstanceEntity inst = start("expense-ai", Map.of("amount", 9000));
        // AI 驳回 → 转人工复核：流程仍在运行，生成 manager 待办
        assertEquals(InstanceStatus.RUNNING, engine.getInstance(inst.getId()).getStatus());
        assertEquals(1, countPending(inst.getId(), "manager"));

        approve(inst.getId(), "manager");
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
    }

    @Test
    void aiFirst_humanCanRejectEscalation() {
        ProcessInstanceEntity inst = start("expense-ai", Map.of("amount", 9000));
        reject(inst.getId(), "manager");
        assertEquals(InstanceStatus.REJECTED, engine.getInstance(inst.getId()).getStatus());
    }

    @Test
    void concurrentComplete_sameTask_onlyOneSucceeds() throws Exception {
        ProcessInstanceEntity inst = start("leave-request", Map.of("days", 2));
        TaskEntity task = pendingOf(inst.getId(), "manager");

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                try {
                    gate.await();
                    engine.complete(task.getId(), "manager", Decision.APPROVE, "同意", null);
                    success.incrementAndGet();
                } catch (Exception e) {
                    failed.incrementAndGet();
                }
            }));
        }
        gate.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(1, success.get(), "并发办理同一任务应只有一次成功");
        assertEquals(threads - 1, failed.get(), "其余应被拒绝");

        // 只产生一条审批记录，未产生重复状态
        long records = approvalRecordRepository.findByInstanceIdOrderByCreatedAtAsc(inst.getId()).stream()
                .filter(r -> "manager".equals(r.getNodeId()))
                .count();
        assertEquals(1, records);
        assertEquals(InstanceStatus.APPROVED, engine.getInstance(inst.getId()).getStatus());
    }

    @Test
    void idempotentReplay_sameKeyReturnsSameResult() {
        ProcessInstanceEntity inst = start("leave-request", Map.of("days", 2));
        TaskEntity task = pendingOf(inst.getId(), "manager");
        String key = "req-" + UUID.randomUUID();

        ProcessInstanceEntity first = engine.complete(task.getId(), "manager", Decision.APPROVE, "同意", key);
        assertEquals(InstanceStatus.APPROVED, first.getStatus());

        // 同一幂等键重放：不抛异常，不产生第二条审批记录
        ProcessInstanceEntity replay = engine.complete(task.getId(), "manager", Decision.APPROVE, "同意", key);
        assertEquals(InstanceStatus.APPROVED, replay.getStatus());

        long records = approvalRecordRepository.findByInstanceIdOrderByCreatedAtAsc(inst.getId()).stream()
                .filter(r -> "manager".equals(r.getNodeId()))
                .count();
        assertEquals(1, records);
    }
}
