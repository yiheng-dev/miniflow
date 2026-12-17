package com.miniflow.engine.ai;

import java.util.Map;

/**
 * 请求 AI 裁决的入参：节点 id、给模型的指令、以及当前流程变量。
 */
public record AiRequest(String nodeId, String prompt, Map<String, Object> variables) {
}
