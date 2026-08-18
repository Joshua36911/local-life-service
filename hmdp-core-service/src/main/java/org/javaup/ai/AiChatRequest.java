package org.javaup.ai;

import lombok.Data;

import java.util.List;

/**
 * AI 聊天请求体
 */
@Data
public class AiChatRequest {
    /** 用户消息 */
    private String message;
    /** 可选：历史消息（role=user/assistant, content=文本） */
    private List<Message> history;
    /** 会话标识（可选，便于前端按会话管理） */
    private String sessionId;

    @Data
    public static class Message {
        private String role;
        private String content;
    }
}
