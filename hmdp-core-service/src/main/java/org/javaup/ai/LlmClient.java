package org.javaup.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DeepSeek LLM 客户端（OpenAI 兼容 chat completions）
 * 零新依赖：使用 Spring RestTemplate + Jackson
 */
@Slf4j
@Component
public class LlmClient {

    private final AiProperties props;
    private final RestTemplate restTemplate;
    private final AiToolExecutor toolExecutor;
    private final ObjectMapper objectMapper;

    public LlmClient(AiProperties props, RestTemplate restTemplate, AiToolExecutor toolExecutor) {
        this.props = props;
        this.restTemplate = restTemplate;
        this.toolExecutor = toolExecutor;
        // 独立 ObjectMapper：关闭全局 WRITE_NUMBERS_AS_STRINGS（项目配置会把数字序列化成字符串，导致 DeepSeek 拒绝 max_tokens）
        this.objectMapper = com.fasterxml.jackson.databind.json.JsonMapper.builder()
                .disable(com.fasterxml.jackson.core.JsonGenerator.Feature.WRITE_NUMBERS_AS_STRINGS)
                .build();
    }

    /**
     * 多轮对话
     * @param history 历史消息（role: user/assistant）
     * @return 模型回复文本
     */
    public String chat(List<Map<String, String>> history) {
        try {
            // 组装请求体
            List<Map<String, String>> messages = new ArrayList<>();
            Map<String, String> sys = new HashMap<>();
            sys.put("role", "system");
            sys.put("content", props.getSystemPrompt());
            messages.add(sys);
            messages.addAll(history);

            Map<String, Object> body = new HashMap<>();
            body.put("model", props.getModel());
            body.put("messages", messages);
            body.put("max_tokens", 4096);
            body.put("temperature", 0.7);

            // 发送请求
            String key = resolveApiKey();
            String json = restTemplate.postForObject(props.getBaseUrl(),
                    buildRequest(jsonBody(body), key), String.class);
            if (json == null) {
                return "抱歉，AI 服务暂时没有响应，请稍后再试。";
            }
            JsonNode root = objectMapper.readTree(json);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.asText().isEmpty()) {
                // 推理模型思考过长时 content 可能为空，尝试 reasoning_content
                JsonNode reasoning = root.path("choices").path(0).path("message").path("reasoning_content");
                log.warn("AI 返回空 content, reasoning: {}", reasoning.asText().substring(0, Math.min(100, reasoning.asText().length())));
                return "抱歉，我还没想好怎么回答，请换个问题试试。";
            }
            return content.asText();
        } catch (Exception e) {
            log.error("AI 调用失败", e);
            return "AI 服务开小差了，请稍后再试。（" + e.getClass().getSimpleName() + "）";
        }
    }

    /**
     * 带 Function Calling 的多轮对话
     * 流程：请求带 tools → 模型返回 tool_calls → 执行工具 → 结果回填(role=tool) → 模型组织最终回答
     * 循环上限 3 轮，防止工具调用死循环
     */
    public String chatWithTools(List<Map<String, String>> history) {
        try {
            // 组装 messages：system + 历史 + 当前
            List<Map<String, Object>> messages = new ArrayList<>();
            Map<String, Object> sys = new HashMap<>();
            sys.put("role", "system");
            sys.put("content", props.getSystemPrompt());
            messages.add(sys);
            for (Map<String, String> h : history) {
                Map<String, Object> m = new HashMap<>();
                m.put("role", h.get("role"));
                m.put("content", h.get("content"));
                messages.add(m);
            }

            String apiKey = resolveApiKey();
            for (int round = 0; round < 3; round++) {
                Map<String, Object> body = new HashMap<>();
                body.put("model", props.getModel());
                body.put("messages", messages);
                body.put("max_tokens", 4096);
                body.put("temperature", 0.7);
                body.put("tools", buildTools());

                String json = restTemplate.postForObject(props.getBaseUrl(),
                        buildRequest(objectMapper.writeValueAsString(body), apiKey), String.class);
                if (json == null) {
                    return "抱歉，AI 服务暂时没有响应，请稍后再试。";
                }
                JsonNode root = objectMapper.readTree(json);
                JsonNode message = root.path("choices").path(0).path("message");
                JsonNode toolCalls = message.path("tool_calls");

                if (toolCalls.isArray() && toolCalls.size() > 0) {
                    // 模型要求调用工具：assistant 消息(含 tool_calls)原样入列，OpenAI 协议要求
                    messages.add(messageNodeToMap(message));
                    for (JsonNode tc : toolCalls) {
                        String id = tc.path("id").asText();
                        String name = tc.path("function").path("name").asText();
                        String args = tc.path("function").path("arguments").asText("{}");
                        log.info("AI 调用工具: {} args={}", name, args);
                        String result = toolExecutor.execute(name, args);
                        Map<String, Object> toolMsg = new HashMap<>();
                        toolMsg.put("role", "tool");
                        toolMsg.put("tool_call_id", id);
                        toolMsg.put("content", result);
                        messages.add(toolMsg);
                    }
                    continue; // 下一轮，让模型基于工具结果组织回答
                }

                // 无工具调用：直接返回文本
                String content = message.path("content").asText("");
                if (content.isEmpty()) {
                    JsonNode reasoning = message.path("reasoning_content");
                    String r = reasoning.asText("");
                    log.warn("AI 返回空 content, reasoning: {}", r.substring(0, Math.min(100, r.length())));
                    return "抱歉，我还没想好怎么回答，请换个问题试试。";
                }
                return content;
            }
            return "抱歉，AI 处理超时了，请重试。";
        } catch (Exception e) {
            log.error("AI 调用失败", e);
            return "AI 服务开小差了，请稍后再试。（" + e.getClass().getSimpleName() + "）";
        }
    }

    /** 把响应里的 message 节点转成可回传的 Map（保留 content 和 tool_calls） */
    @SuppressWarnings("unchecked")
    private Map<String, Object> messageNodeToMap(JsonNode message) throws Exception {
        Map<String, Object> m = new HashMap<>();
        m.put("role", message.path("role").asText("assistant"));
        m.put("content", message.path("content").asText(""));
        if (message.has("tool_calls")) {
            m.put("tool_calls", objectMapper.convertValue(message.get("tool_calls"), List.class));
        }
        return m;
    }

    /** 工具定义（JSON Schema，OpenAI 兼容格式） */
    private List<Map<String, Object>> buildTools() {
        List<Map<String, Object>> tools = new ArrayList<>();
        // 工具1：列店铺类型
        tools.add(toolDef("list_shop_types",
                "列出平台所有店铺类型（美食、KTV、丽人、健身等）。用户问'有什么类型的店/有哪些分类'时调用",
                null));
        // 工具2：搜索店铺
        Map<String, Object> searchProps = new LinkedHashMap<>();
        searchProps.put("typeId", Map.of("type", "integer", "description", "店铺类型ID，可先调用 list_shop_types 获取"));
        searchProps.put("area", Map.of("type", "string", "description", "商圈，如：陆家嘴、徐家汇"));
        searchProps.put("keyword", Map.of("type", "string", "description", "店名关键词，如：川菜、火锅"));
        Map<String, Object> searchParams = new LinkedHashMap<>();
        searchParams.put("type", "object");
        searchParams.put("properties", searchProps);
        tools.add(toolDef("search_shop",
                "按条件搜索店铺，返回前5家评分最高的店铺。用户问'推荐店铺/有什么好吃的/某商圈有什么店'时调用",
                searchParams));
        // 工具3：店铺详情
        Map<String, Object> detailProps = new LinkedHashMap<>();
        detailProps.put("shopId", Map.of("type", "integer", "description", "店铺ID"));
        Map<String, Object> detailParams = new LinkedHashMap<>();
        detailParams.put("type", "object");
        detailParams.put("properties", detailProps);
        detailParams.put("required", List.of("shopId"));
        tools.add(toolDef("get_shop_detail",
                "查询某家店铺的详细信息（评分、均价、地址、营业时间等）。用户问'某家店怎么样/人均多少/在哪'时调用",
                detailParams));
        return tools;
    }

    private Map<String, Object> toolDef(String name, String description, Map<String, Object> parameters) {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        if (parameters != null) {
            function.put("parameters", parameters);
        }
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    /**
     * 带 Function Calling 的流式对话（SSE 打字机效果）
     * 流程：请求带 tools + stream → 逐行解析 data: 分片 → content 分片实时回调
     * 若模型要调工具：累积 tool_calls → 执行工具 → 结果回填 → 下一轮，最终轮才开始流式输出
     * 使用 JDK 内置 HttpClient（零新依赖），循环上限 3 轮
     */
    public void chatStream(List<Map<String, String>> history, java.util.function.Consumer<String> onChunk) {
        try {
            // 组装 messages：system + 历史 + 当前
            List<Map<String, Object>> messages = new ArrayList<>();
            Map<String, Object> sys = new HashMap<>();
            sys.put("role", "system");
            sys.put("content", props.getSystemPrompt());
            messages.add(sys);
            for (Map<String, String> h : history) {
                Map<String, Object> m = new HashMap<>();
                m.put("role", h.get("role"));
                m.put("content", h.get("content"));
                messages.add(m);
            }

            String apiKey = resolveApiKey();
            java.net.http.HttpClient httpClient = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(java.time.Duration.ofSeconds(10))
                    .build();

            for (int round = 0; round < 3; round++) {
                Map<String, Object> body = new HashMap<>();
                body.put("model", props.getModel());
                body.put("messages", messages);
                body.put("max_tokens", 4096);
                body.put("temperature", 0.7);
                body.put("stream", true);
                body.put("tools", buildTools());

                java.net.http.HttpRequest httpReq = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(props.getBaseUrl()))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + apiKey)
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                        .build();

                java.net.http.HttpResponse<java.io.InputStream> resp =
                        httpClient.send(httpReq, java.net.http.HttpResponse.BodyHandlers.ofInputStream());

                // 累积：content 分片（实时回调） + tool_calls（按 index 拼 arguments）
                Map<Integer, Map<String, String>> toolCalls = new LinkedHashMap<>();
                StringBuilder contentBuf = new StringBuilder();

                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(resp.body(), java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (!line.startsWith("data:")) {
                            continue;
                        }
                        String data = line.substring(5).trim();
                        if ("[DONE]".equals(data)) {
                            break;
                        }
                        JsonNode chunk = objectMapper.readTree(data);
                        JsonNode delta = chunk.path("choices").path(0).path("delta");
                        String content = delta.path("content").asText("");
                        if (!content.isEmpty()) {
                            contentBuf.append(content);
                            onChunk.accept(content);
                        }
                        JsonNode tcs = delta.path("tool_calls");
                        if (tcs.isArray()) {
                            for (JsonNode tc : tcs) {
                                int idx = tc.path("index").asInt();
                                Map<String, String> acc = toolCalls.computeIfAbsent(idx, k -> new LinkedHashMap<>());
                                if (tc.path("id").isTextual()) {
                                    acc.put("id", tc.path("id").asText());
                                }
                                if (tc.path("function").path("name").isTextual()) {
                                    acc.put("name", tc.path("function").path("name").asText());
                                }
                                if (tc.path("function").path("arguments").isTextual()) {
                                    acc.merge("args", tc.path("function").path("arguments").asText(), String::concat);
                                }
                            }
                        }
                    }
                }

                if (!toolCalls.isEmpty()) {
                    // 工具调用轮：assistant 消息（含 tool_calls）原样回填，再执行工具
                    Map<String, Object> asst = new LinkedHashMap<>();
                    asst.put("role", "assistant");
                    asst.put("content", contentBuf.toString());
                    List<Map<String, Object>> tcList = new ArrayList<>();
                    for (Map<String, String> tc : toolCalls.values()) {
                        Map<String, Object> tcMap = new LinkedHashMap<>();
                        tcMap.put("id", tc.get("id"));
                        tcMap.put("type", "function");
                        Map<String, Object> fn = new LinkedHashMap<>();
                        fn.put("name", tc.get("name"));
                        fn.put("arguments", tc.getOrDefault("args", "{}"));
                        tcMap.put("function", fn);
                        tcList.add(tcMap);
                    }
                    asst.put("tool_calls", tcList);
                    messages.add(asst);
                    for (Map<String, String> tc : toolCalls.values()) {
                        Map<String, Object> toolMsg = new HashMap<>();
                        toolMsg.put("role", "tool");
                        toolMsg.put("tool_call_id", tc.get("id"));
                        toolMsg.put("content", toolExecutor.execute(tc.get("name"), tc.getOrDefault("args", "{}")));
                        messages.add(toolMsg);
                    }
                    continue; // 下一轮，让模型基于工具结果组织回答（流式输出）
                }

                if (contentBuf.length() == 0) {
                    onChunk.accept("抱歉，我还没想好怎么回答，请换个问题试试。");
                }
                return;
            }
            onChunk.accept("抱歉，AI 处理超时了，请重试。");
        } catch (Exception e) {
            log.error("AI 流式调用失败", e);
            onChunk.accept("AI 服务开小差了，请稍后再试。");
        }
    }

    /** 从环境变量解析 API Key */
    private String resolveApiKey() {
        String env = System.getenv("DEEPSEEK_API_KEY");
        if (env != null && !env.isEmpty()) {
            return env;
        }
        // 配置里的 ${DEEPSEEK_API_KEY:} 占位符兜底
        String cfg = props.getApiKey();
        if (cfg != null && cfg.startsWith("${")) {
            return "";
        }
        return cfg == null ? "" : cfg;
    }

    /** 构造带 Authorization 头的请求（避免 RestTemplate 直接传 headers 的繁琐） */
    private org.springframework.http.HttpEntity<String> buildRequest(String jsonBody, String apiKey) {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        if (apiKey != null && !apiKey.isEmpty()) {
            headers.setBearerAuth(apiKey);
        }
        return new org.springframework.http.HttpEntity<>(jsonBody, headers);
    }

    private String jsonBody(Map<String, Object> body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
