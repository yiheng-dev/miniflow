package com.miniflow.engine.definition;

import com.miniflow.engine.model.FormField;
import com.miniflow.engine.model.Node;
import com.miniflow.engine.model.NodeType;
import com.miniflow.engine.model.ProcessDefinition;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BPMN 2.0 子集解析器：把标准 BPMN XML 转成引擎的 {@link ProcessDefinition}。
 *
 * <p>支持的元素：
 * startEvent / userTask / exclusiveGateway / parallelGateway / endEvent / sequenceFlow，
 * 以及 sequenceFlow 上的 conditionExpression。其它元素忽略。
 *
 * <p>映射规则：
 * <ul>
 *   <li>parallelGateway：多出边 → PARALLEL_FORK；多入边 → PARALLEL_JOIN</li>
 *   <li>exclusiveGateway：带 conditionExpression 的流为 true 分支，default 流为 false 分支</li>
 *   <li>userTask：取任意命名空间下的 assignee 属性（camunda/activiti/flowable 均可）</li>
 * </ul>
 */
@Slf4j
@Component
public class BpmnParser {

    public ProcessDefinition parse(InputStream in) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setExpandEntityReferences(false);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(in);

        Element process = first(doc.getDocumentElement(), "process");
        if (process == null) {
            throw new IllegalStateException("BPMN 中未找到 <process> 元素");
        }

        String key = attr(process, "id");
        String name = nz(attr(process, "name"), key);

        // 收集 sequenceFlow
        Map<String, Flow> flows = new LinkedHashMap<>();
        for (Element e : descendants(process, "sequenceFlow")) {
            Flow flow = new Flow();
            flow.id = attr(e, "id");
            flow.source = attr(e, "sourceRef");
            flow.target = attr(e, "targetRef");
            flow.condition = conditionText(e);
            if (flow.id != null) flows.put(flow.id, flow);
        }

        Map<String, List<Flow>> outgoing = new HashMap<>();
        Map<String, Integer> incoming = new HashMap<>();
        for (Flow flow : flows.values()) {
            outgoing.computeIfAbsent(flow.source, k -> new ArrayList<>()).add(flow);
            incoming.merge(flow.target, 1, Integer::sum);
        }

        List<Node> nodes = new ArrayList<>();
        String startId = null;

        for (Element e : childElements(process)) {
            String tag = e.getLocalName();
            String id = attr(e, "id");
            if (id == null) {
                continue;
            }
            switch (tag) {
                case "startEvent" -> {
                    Node n = base(id, nz(attr(e, "name"), "开始"), NodeType.START);
                    n.setNext(firstTarget(outgoing.get(id)));
                    nodes.add(n);
                    if (startId == null) startId = id;
                }
                case "endEvent" -> nodes.add(base(id, nz(attr(e, "name"), "结束"), NodeType.END));
                case "userTask" -> {
                    Node n = base(id, nz(attr(e, "name"), "审批"), NodeType.APPROVAL);
                    n.setAssignee(attrByLocalName(e, "assignee"));
                    n.setNext(firstTarget(outgoing.get(id)));
                    nodes.add(n);
                }
                case "exclusiveGateway" -> nodes.add(exclusiveGateway(e, id, outgoing, flows));
                case "parallelGateway" -> nodes.add(parallelGateway(e, id, outgoing, incoming));
                default -> { /* 忽略其它元素 */ }
            }
        }

        ProcessDefinition def = new ProcessDefinition();
        def.setKey(key);
        def.setName(name);
        def.setStartNodeId(startId);
        def.setNodes(nodes);
        List<FormField> form = parseForm(process);
        if (!form.isEmpty()) {
            def.setForm(form);
        }
        log.info("解析 BPMN: {} ({} 节点)", key, nodes.size());
        return def;
    }

    /**
     * 可选扩展：从 BPMN 的 &lt;extensionElements&gt; 里读取 &lt;miniflow:formField .../&gt; 作为发起表单，
     * 让 BPMN 流程在界面里也能像 JSON 流程一样渲染输入框。
     */
    private List<FormField> parseForm(Element process) {
        List<FormField> form = new ArrayList<>();
        for (Element e : descendants(process, "formField")) {
            FormField f = new FormField();
            f.setKey(attr(e, "key"));
            if (f.getKey() == null) {
                continue;
            }
            f.setLabel(nz(attr(e, "label"), f.getKey()));
            f.setType(nz(attr(e, "type"), "text"));
            f.setRequired("true".equalsIgnoreCase(attr(e, "required")));
            f.setPlaceholder(attr(e, "placeholder"));
            f.setDefaultValue(attr(e, "defaultValue"));
            f.setMin(parseDouble(attr(e, "min")));
            f.setMax(parseDouble(attr(e, "max")));
            form.add(f);
        }
        return form;
    }

    private Double parseDouble(String s) {
        if (s == null) {
            return null;
        }
        try {
            return Double.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Node exclusiveGateway(Element e, String id, Map<String, List<Flow>> outgoing, Map<String, Flow> flows) {
        Node n = base(id, nz(attr(e, "name"), "条件网关"), NodeType.CONDITION);
        List<Flow> outs = outgoing.getOrDefault(id, List.of());
        Flow conditional = outs.stream().filter(f -> f.condition != null).findFirst().orElse(null);
        Flow defaultFlow = outs.stream().filter(f -> f.condition == null).findFirst().orElse(null);
        String defaultId = attr(e, "default");
        if (defaultFlow == null && defaultId != null) {
            defaultFlow = flows.get(defaultId);
        }
        if (conditional != null) {
            n.setExpression(conditional.condition);
            n.setNextOnTrue(conditional.target);
        }
        n.setNextOnFalse(defaultFlow != null ? defaultFlow.target
                : (conditional != null ? conditional.target : firstTarget(outs)));
        return n;
    }

    private Node parallelGateway(Element e, String id, Map<String, List<Flow>> outgoing,
                                 Map<String, Integer> incoming) {
        List<Flow> outs = outgoing.getOrDefault(id, List.of());
        int inCount = incoming.getOrDefault(id, 0);
        if (outs.size() > 1 && inCount <= 1) {
            Node n = base(id, nz(attr(e, "name"), "并行分支"), NodeType.PARALLEL_FORK);
            n.setNexts(outs.stream().map(f -> f.target).toList());
            return n;
        }
        Node n = base(id, nz(attr(e, "name"), "并行汇合"), NodeType.PARALLEL_JOIN);
        n.setNext(firstTarget(outs));
        return n;
    }

    // ---------- DOM 辅助 ----------

    private Node base(String id, String name, NodeType type) {
        Node n = new Node();
        n.setId(id);
        n.setName(name);
        n.setType(type);
        return n;
    }

    private String firstTarget(List<Flow> flows) {
        return flows == null || flows.isEmpty() ? null : flows.get(0).target;
    }

    private String conditionText(Element flow) {
        Element cond = first(flow, "conditionExpression");
        if (cond == null) {
            return null;
        }
        String text = cond.getTextContent();
        return text == null || text.isBlank() ? null : text.trim();
    }

    private String attr(Element e, String name) {
        String v = e.getAttribute(name);
        return v == null || v.isBlank() ? null : v;
    }

    /** 按 localName 取属性，兼容 camunda:/activiti:/flowable: 等前缀 */
    private String attrByLocalName(Element e, String localName) {
        NamedNodeMap attrs = e.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            org.w3c.dom.Node a = attrs.item(i);
            if (localName.equals(a.getLocalName()) || localName.equals(a.getNodeName())) {
                String v = a.getNodeValue();
                if (v != null && !v.isBlank()) {
                    return v;
                }
            }
        }
        return null;
    }

    private List<Element> childElements(Element parent) {
        List<Element> result = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element el) {
                result.add(el);
            }
        }
        return result;
    }

    private List<Element> descendants(Element root, String localName) {
        List<Element> result = new ArrayList<>();
        collect(root, localName, result);
        return result;
    }

    private void collect(Element el, String localName, List<Element> out) {
        for (Element child : childElements(el)) {
            if (localName.equals(child.getLocalName())) {
                out.add(child);
            }
            collect(child, localName, out);
        }
    }

    private Element first(Element root, String localName) {
        if (localName.equals(root.getLocalName())) {
            return root;
        }
        for (Element el : descendantElements(root)) {
            if (localName.equals(el.getLocalName())) {
                return el;
            }
        }
        return null;
    }

    private List<Element> descendantElements(Element root) {
        List<Element> result = new ArrayList<>();
        collectAll(root, result);
        return result;
    }

    private void collectAll(Element el, List<Element> out) {
        for (Element child : childElements(el)) {
            out.add(child);
            collectAll(child, out);
        }
    }

    private String nz(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static final class Flow {
        String id;
        String source;
        String target;
        String condition;
    }
}
