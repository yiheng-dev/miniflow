package com.miniflow.app.dto;

import lombok.Data;

import java.util.Map;

@Data
public class StartProcessRequest {

    private String businessKey;
    private String applicant;

    /** 流程变量，如 {days: 5, reason: "回家"} */
    private Map<String, Object> variables;
}
