package com.miniflow.app.dto;

import com.miniflow.engine.model.FormField;

import java.util.List;

/** 流程定义摘要（含发起表单定义），供前端渲染流程选择与输入表单 */
public record ProcessSummary(String key, String name, List<FormField> form) {
}
