package com.miniflow.engine.expression;

import org.springframework.context.expression.MapAccessor;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 条件网关的表达式求值器，基于 Spring 自带的 SpEL。
 * 以流程变量 Map 作为 SpEL 根对象，并启用 MapAccessor，
 * 因此可以直接写 "days > 3" 这种自然表达式（变量名即 Map 的 key）。
 */
@Component
public class ConditionEvaluator {

    private final SpelExpressionParser parser = new SpelExpressionParser();

    public boolean evaluate(String expression, Map<String, Object> variables) {
        StandardEvaluationContext context = new StandardEvaluationContext();
        context.setVariables(variables);
        context.setRootObject(variables);
        context.addPropertyAccessor(new MapAccessor());
        Expression exp = parser.parseExpression(expression);
        Boolean result = exp.getValue(context, Boolean.class);
        return Boolean.TRUE.equals(result);
    }
}
