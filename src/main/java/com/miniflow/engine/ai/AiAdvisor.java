package com.miniflow.engine.ai;

/**
 * AI 审批裁决器。引擎的 AI 节点通过它做自动放行/拦截。
 * 实现可替换：离线启发式（默认）或接入大模型（见 SpringAiAdvisor）。
 */
public interface AiAdvisor {

    AiVerdict judge(AiRequest request);
}
