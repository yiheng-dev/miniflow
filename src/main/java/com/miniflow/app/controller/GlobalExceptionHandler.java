package com.miniflow.app.controller;

import com.miniflow.engine.WorkflowException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler({WorkflowException.class, IllegalArgumentException.class})
    public ResponseEntity<Map<String, String>> handleBusiness(RuntimeException e) {
        String msg = e.getMessage() == null ? "请求参数不合法" : e.getMessage();
        return ResponseEntity.badRequest().body(Map.of("message", msg));
    }

    /** 静态资源不存在（如 favicon.ico）返回 404，不打错误栈 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, String>> handleNoResource(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "资源不存在"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleUnexpected(Exception e) {
        log.error("未处理的异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "服务器内部错误: " + e.getMessage()));
    }
}
