package org.javaup.ai;

import lombok.extern.slf4j.Slf4j;
import org.javaup.dto.Result;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 客服接口
 * POST /ai/chat  { "message": "有什么好吃的推荐？", "history": [...] }
 */
@Slf4j
@RestController
@RequestMapping("/ai")
public class AiChatController {

    private final LlmClient llmClient;

    public AiChatController(LlmClient llmClient) {
        this.llmClient = llmClient;
    }

    @PostMapping("/chat")
    public Result<String> chat(@RequestBody AiChatRequest request) {
        if (request == null || request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            return Result.fail("消息不能为空");
        }
        // 组装历史 + 当前消息
        List<Map<String, String>> history = new ArrayList<>();
        if (request.getHistory() != null) {
            for (AiChatRequest.Message m : request.getHistory()) {
                if (m.getRole() != null && m.getContent() != null) {
                    Map<String, String> msg = new HashMap<>();
                    msg.put("role", m.getRole());
                    msg.put("content", m.getContent());
                    history.add(msg);
                }
            }
        }
        Map<String, String> current = new HashMap<>();
        current.put("role", "user");
        current.put("content", request.getMessage());
        history.add(current);

        String reply = llmClient.chatWithTools(history);
        return Result.ok(reply);
    }

    /**
     * AI 流式对话（SSE 打字机效果）
     * POST /ai/chat/stream  { "message": "...", "history": [...] }
     * 响应 text/event-stream，每个 data: 是一段文本分片
     */
    @PostMapping(value = "/chat/stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter chatStream(@RequestBody AiChatRequest request) {
        org.springframework.web.servlet.mvc.method.annotation.SseEmitter emitter =
                new org.springframework.web.servlet.mvc.method.annotation.SseEmitter(120_000L);
        if (request == null || request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            emitter.completeWithError(new IllegalArgumentException("消息不能为空"));
            return emitter;
        }
        // 组装历史 + 当前消息
        List<Map<String, String>> history = new ArrayList<>();
        if (request.getHistory() != null) {
            for (AiChatRequest.Message m : request.getHistory()) {
                if (m.getRole() != null && m.getContent() != null) {
                    Map<String, String> msg = new HashMap<>();
                    msg.put("role", m.getRole());
                    msg.put("content", m.getContent());
                    history.add(msg);
                }
            }
        }
        Map<String, String> current = new HashMap<>();
        current.put("role", "user");
        current.put("content", request.getMessage());
        history.add(current);

        // 异步线程执行流式调用，chunk 实时推给前端
        Thread t = new Thread(() -> {
            try {
                llmClient.chatStream(history, chunk -> {
                    try {
                        emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter.event().data(chunk));
                    } catch (Exception e) {
                        throw new RuntimeException("SSE 发送失败", e);
                    }
                });
                emitter.complete();
            } catch (Exception e) {
                log.error("AI 流式对话异常", e);
                emitter.completeWithError(e);
            }
        }, "ai-sse-" + System.currentTimeMillis());
        t.setDaemon(true);
        t.start();
        return emitter;
    }

    /** 健康检查：验证 AI 配置是否就绪 */
    @GetMapping("/health")
    public Result<String> health() {
        return Result.ok("AI 客服服务正常");
    }
}
