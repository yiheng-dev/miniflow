package com.miniflow.engine.ai;

import com.miniflow.engine.entity.Decision;

/**
 * AI 裁决结果：通过/驳回 + 理由 + 置信度 + 由哪个裁决器给出。
 */
public record AiVerdict(Decision decision, String reason, double confidence, String provider) {

    public static AiVerdict approve(String reason, double confidence, String provider) {
        return new AiVerdict(Decision.APPROVE, reason, confidence, provider);
    }

    public static AiVerdict reject(String reason, double confidence, String provider) {
        return new AiVerdict(Decision.REJECT, reason, confidence, provider);
    }
}
