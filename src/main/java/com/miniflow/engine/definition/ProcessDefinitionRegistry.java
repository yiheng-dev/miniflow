package com.miniflow.engine.definition;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniflow.engine.model.Node;
import com.miniflow.engine.model.NodeType;
import com.miniflow.engine.model.ProcessDefinition;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 启动时从 classpath:processes/ 加载全部流程定义，放入内存注册表。
 * 同时支持 JSON 定义（*.json）与 BPMN 2.0 子集（*.bpmn）。
 * 流程定义是"设计期"数据，只读，运行时按 key 取用。
 */
@Slf4j
@Component
public class ProcessDefinitionRegistry {

    private final ObjectMapper objectMapper;
    private final BpmnParser bpmnParser;
    private final Map<String, ProcessDefinition> definitions = new LinkedHashMap<>();

    public ProcessDefinitionRegistry(ObjectMapper objectMapper, BpmnParser bpmnParser) {
        this.objectMapper = objectMapper;
        this.bpmnParser = bpmnParser;
    }

    @PostConstruct
    public void load() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();

        for (Resource resource : resolver.getResources("classpath:processes/*.json")) {
            try (InputStream in = resource.getInputStream()) {
                register(objectMapper.readValue(in, ProcessDefinition.class), resource);
            }
        }

        for (Resource resource : resolver.getResources("classpath:processes/*.bpmn")) {
            try (InputStream in = resource.getInputStream()) {
                register(bpmnParser.parse(in), resource);
            }
        }

        if (definitions.isEmpty()) {
            log.warn("未找到任何流程定义文件 (classpath:processes/*.json | *.bpmn)");
        }
    }

    private void register(ProcessDefinition def, Resource resource) {
        validate(def);
        if (definitions.containsKey(def.getKey())) {
            log.warn("流程定义 key 重复，后加载的将覆盖: {}", def.getKey());
        }
        definitions.put(def.getKey(), def);
        log.info("已加载流程定义: {} ({}来自 {})", def.getKey(), def.getName(), resource.getFilename());
    }

    private void validate(ProcessDefinition def) {
        if (def.getKey() == null || def.getKey().isBlank()) {
            throw new IllegalStateException("流程定义缺少 key");
        }
        if (def.getNodes() == null || def.getNodes().isEmpty()) {
            throw new IllegalStateException("流程[" + def.getKey() + "]缺少节点");
        }
        if (def.getStartNodeId() == null) {
            throw new IllegalStateException("流程[" + def.getKey() + "]缺少 startNodeId");
        }
        for (Node node : def.getNodes()) {
            if (node.getType() == NodeType.PARALLEL_FORK
                    && (node.getNexts() == null || node.getNexts().isEmpty())) {
                throw new IllegalStateException(
                        "流程[" + def.getKey() + "]并行分支节点缺少 nexts: " + node.getId());
            }
        }
    }

    public ProcessDefinition get(String key) {
        ProcessDefinition def = definitions.get(key);
        if (def == null) {
            throw new IllegalArgumentException("不存在流程定义: " + key);
        }
        return def;
    }

    public Collection<ProcessDefinition> all() {
        return Collections.unmodifiableCollection(definitions.values());
    }
}
