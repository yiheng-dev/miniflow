package com.miniflow.engine.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 离线启发式"AI"裁决器：不依赖任何外部服务或 API Key，开箱即用，
 * 用于本地演示与自动化测试，保证项目在没有大模型凭据时也能完整运行。
 *
 * <p>规则（确定性、可复现）：
 * <ul>
 *   <li>存在 amount：金额 ≤ 5000 通过，否则驳回</li>
 *   <li>存在 days：天数 ≤ 3 通过，否则驳回</li>
 *   <li>都不存在：默认通过</li>
 * </ul>
 * 真实大模型接入见 {@link SpringAiAdvisor}，通过 miniflow.ai.provider=spring-ai 启用。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "miniflow.ai.provider", havingValue = "heuristic", matchIfMissing = true)
public class HeuristicAiAdvisor implements AiAdvisor {

    private static final double AMOUNT_THRESHOLD = 5000;
    private static final double DAYS_THRESHOLD = 3;

    @Override
    public AiVerdict judge(AiRequest request) {
        Map<String, Object> vars = request.variables() == null ? Map.of() : request.variables();

        if (vars.get("amount") instanceof Number amount) {
            double v = amount.doubleValue();
            return v <= AMOUNT_THRESHOLD
                    ? AiVerdict.approve("金额 " + v + " 在自动审批阈值 " + AMOUNT_THRESHOLD + " 内", 0.9, "heuristic")
                    : AiVerdict.reject("金额 " + v + " 超过自动审批阈值 " + AMOUNT_THRESHOLD, 0.9, "heuristic");
        }
        if (vars.get("days") instanceof Number days) {
            double v = days.doubleValue();
            return v <= DAYS_THRESHOLD
                    ? AiVerdict.approve("请假天数 " + v + " 在自动审批阈值 " + DAYS_THRESHOLD + " 内", 0.85, "heuristic")
                    : AiVerdict.reject("请假天数 " + v + " 超过自动审批阈值 " + DAYS_THRESHOLD, 0.85, "heuristic");
        }
        return AiVerdict.approve("无自动拒绝规则命中，默认通过", 0.6, "heuristic");
    }
}
