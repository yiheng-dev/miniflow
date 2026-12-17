package com.miniflow.engine.model;

import lombok.Data;

import java.util.List;

/**
 * 流程表单字段定义：供前端渲染人性化的发起表单。
 * 终端用户只填表单，流程变量由表单值自动组装，无需手写 JSON。
 */
@Data
public class FormField {

    /** 变量名，如 amount / days */
    private String key;

    /** 展示标签，如 "报销金额" */
    private String label;

    /** 控件类型：text | number | textarea | select | date */
    private String type;

    private boolean required;

    private String placeholder;

    private Double min;
    private Double max;

    /** select 的可选项 */
    private List<String> options;

    private String defaultValue;
}
