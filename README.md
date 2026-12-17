# MiniFlow · 轻量工作流引擎

一个基于 Spring Boot 3 + Spring AI 的轻量级工作流 / 审批引擎，不依赖 Flowable / Activiti，从零实现 token 执行模型。

## 效果预览

| 审批工作台 | 智能报销（AI 优先转人工） |
| :---: | :---: |
| ![审批工作台](docs/screenshots/workbench.png) | ![智能报销](docs/screenshots/flow-detail.png) |

| 并行审批流程图 | 全流程可视化 |
| :---: | :---: |
| ![并行审批](docs/screenshots/flow-parallel.png) | ![全流程可视化](docs/screenshots/flow-visual.png) |

## 项目结构

```text
miniflow/
├── src/main/java/com/miniflow
│   ├── engine/                      # 引擎内核（可独立复用）
│   │   ├── model/                   # Node / NodeType / MultiInstanceRule / ProcessDefinition / FormField
│   │   ├── definition/              # ProcessDefinitionRegistry（加载 JSON+BPMN）、BpmnParser（BPMN 解析）
│   │   ├── expression/              # ConditionEvaluator（SpEL 条件求值）
│   │   ├── ai/                      # AiAdvisor 接口、HeuristicAiAdvisor、SpringAiAdvisor
│   │   ├── entity/                  # 流程实例 / 任务 / 审批记录 / 执行 token
│   │   ├── repository/              # Spring Data JPA 仓储
│   │   └── WorkflowEngine.java      # 引擎核心：token 推进 / 会签 / 并发与幂等 / 事务重试
│   └── app/                         # Web 接入层
│       ├── controller/              # REST 接口 + 全局异常处理
│       └── dto/                     # 请求 / 响应对象
├── src/main/resources
│   ├── processes/                   # 流程定义：leave-request / leave-bpmn / expense-parallel /
│   │                                #   expense-approval(BPMN) / purchase-countersign / expense-ai
│   ├── static/index.html            # 审批工作台前端（无构建）
│   └── application*.yml             # 配置（默认 MySQL，h2 profile 用于测试 / 零依赖演示）
├── src/test/java/...                # 14 个集成测试
├── loadtest/                        # JMeter 压测计划（throughput.jmx / same-task.jmx）
├── docs/                            # 全流程可视化 + 效果截图
└── pom.xml
```

## 核心接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/processes` | 流程定义列表（含发起表单 schema） |
| GET | `/api/assignees` | 所有流程出现过的办理人（角色） |
| GET | `/api/processes/{key}/graph` | 流程拓扑图（节点 + 边） |
| POST | `/api/processes/{key}/start` | 发起流程 |
| GET | `/api/tasks?assignee=` | 某办理人的待办任务 |
| POST | `/api/tasks/{taskId}/complete` | 办理任务（通过 / 驳回，支持幂等键） |
| GET | `/api/instances` | 流程实例列表 |
| GET | `/api/instances/{id}` | 实例详情（活动节点 + 审批历史 + 待办） |

## 模块说明

| 模块 | 端口 | 职责 |
|---|---:|---|
| `app` | 8080 | Web 接入：REST 接口、DTO、全局异常处理 |
| `engine/model` | - | 流程模型：节点类型、多实例规则、流程定义、表单字段 |
| `engine/definition` | - | 加载 JSON / BPMN 流程定义；BPMN 2.0 子集解析 |
| `engine/expression` | - | 条件网关的 SpEL 表达式求值 |
| `engine/ai` | - | AI 裁决：接口 + 离线启发式 + Spring AI（ChatClient） |
| `engine/entity` + `repository` | - | 4 张表实体与 JPA 仓储（实例 / 任务 / 审批记录 / token） |
| `engine/WorkflowEngine` | - | 引擎核心：token 推进、会签 / 或签、并发重试、幂等 |
| `resources/static` | - | 审批工作台前端（原生 HTML / JS + SVG 流程图） |
| `resources/processes` | - | 内置流程定义（JSON / BPMN） |
| `loadtest` | - | JMeter 压测计划（吞吐 + 并发抢同一任务） |

## 系统架构

```mermaid
flowchart LR
    Browser[审批工作台 / JMeter] -->|REST /api| App[WorkflowController + DTO]
    App --> Engine[WorkflowEngine]

    Engine --> Registry[ProcessDefinitionRegistry / BpmnParser]
    Engine --> SpEL[ConditionEvaluator · SpEL]
    Engine --> AI[AiAdvisor · 启发式 / Spring AI]
    Engine --> Repo[Repository]
    Repo --> DB[(MySQL / H2)]
    Registry --> Defs[processes/*.json · *.bpmn]
```

## 技术栈

| 层次 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.4.5、Spring Data JPA |
| 存储 | MySQL（默认）、H2（自动化测试 / 零依赖演示） |
| 表达式 | SpEL（条件网关） |
| AI | Spring AI 1.0.0、通义千问 qwen-plus（OpenAI 兼容） |
| 流程标准 | BPMN 2.0 子集（JDK DOM 解析） |
| 前端 | 原生 HTML / CSS / JavaScript、SVG 流程图 |
| 测试 / 压测 | JUnit 5、Spring Boot Test、JMeter |

## 功能特性

- **Token 执行模型**：流程以执行 token 在节点图上推进，单线一个 token、并行分支派多个 token、汇合按入边数收敛，实现真正的 DAG 流转。
- **并行网关**：`PARALLEL_FORK` 一进多出、`PARALLEL_JOIN` 多进一出同步汇合。
- **会签 / 或签**：审批节点支持多办理人；`ALL` 会签全员通过、任一驳回即整体驳回；`ANY` 或签任一通过即放行、其余待办自动作废。
- **条件网关**：基于 SpEL 的表达式动态路由（如 `days > 3`、`amount > 5000`）。
- **并发安全 + 幂等 + 乐观锁**：`@Version` 乐观锁 + 事务外有界重试；`idempotencyKey` 幂等重放；并发办理同一任务只成功一次。
- **BPMN 2.0 子集解析**：支持 startEvent / userTask / exclusiveGateway / parallelGateway / endEvent / sequenceFlow，JSON 与 BPMN 双定义格式。
- **AI 智能审批**：`AiAdvisor` 接口抽象，集成 Spring AI（ChatClient）调用通义千问；AI 优先自动放行，驳回 / 低置信转人工复核；默认离线启发式兜底。
- **配置化表单**：流程定义声明 `form` schema，前端动态渲染输入框并校验，新增流程无需改前端。
- **可视化流程图**：按实例状态渲染流程拓扑（待办 / 进行中 / 已完成 / 驳回 / 未开始）。
- **测试与压测**：14 个 Spring Boot 集成测试；JMeter 吞吐 / 并发压测计划。
