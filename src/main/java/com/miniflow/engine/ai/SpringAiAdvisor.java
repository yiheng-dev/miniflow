package com.miniflow.engine.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniflow.engine.entity.Decision;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 基于 Spring AI ChatClient 的 AI 审批裁决器。设置 {@code miniflow.ai.provider=spring-ai}
 * 并配置 OpenAI（或兼容）模型后启用；否则默认使用 {@link HeuristicAiAdvisor}。
 *
 * <p>让模型输出结构化 JSON（decision/reason/confidence），失败时降级为默认通过，
 * 保证审批链路不会因大模型抖动而卡死。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "miniflow.ai.provider", havingValue = "spring-ai")
public class SpringAiAdvisor implements AiAdvisor {

    private static final String SYSTEM_PROMPT = """
            你是企业流程审批助手。根据审批节点指令和流程变量做出裁决。
            只输出一个 JSON 对象，不要包含多余文字：
            {"decision":"APPROVE 或 REJECT","reason":"简洁中文理由","confidence":0到1之间的小数}
            """;

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;

    public SpringAiAdvisor(ChatClient.Builder chatClientBuilder, ObjectMapper objectMapper) {
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public AiVerdict judge(AiRequest request) {
        String user = "审批节点: " + request.nodeId()
                + "\n审批指令: " + (request.prompt() == null ? "(无)" : request.prompt())
                + "\n流程变量: " + request.variables();
        try {
            String content = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(user)
                    .call()
                    .content();
            return parse(content);
        } catch (Exception e) {
            log.warn("Spring AI 调用失败，降级默认通过: {}", e.getMessage());
            return AiVerdict.approve("AI 调用失败降级通过: " + e.getMessage(), 0.0, "spring-ai(fallback)");
        }
    }

    private AiVerdict parse(String content) {
        try {
            String json = extractJson(content);
            JsonNode node = objectMapper.readTree(json);
            Decision decision = "REJECT".equalsIgnoreCase(node.path("decision").asText("APPROVE"))
                    ? Decision.REJECT : Decision.APPROVE;
            String reason = node.path("reason").asText("(无理由)");
            double confidence = node.path("confidence").asDouble(0.6);
            return new AiVerdict(decision, reason, confidence, "spring-ai");
        } catch (Exception e) {
            log.warn("AI 返回无法解析为 JSON，按原文兜底: {}", content);
            boolean reject = content != null && content.toUpperCase().contains("REJECT");
            return new AiVerdict(reject ? Decision.REJECT : Decision.APPROVE,
                    content == null ? "(空响应)" : content, 0.3, "spring-ai(raw)");
        }
    }

    private String extractJson(String content) {
        if (content == null) {
            throw new IllegalArgumentException("空响应");
        }
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("响应中没有 JSON");
        }
        return content.substring(start, end + 1);
    }
}
