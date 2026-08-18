package org.javaup.ai;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 客服配置（DeepSeek OpenAI 兼容接口）
 * key 通过环境变量 DEEPSEEK_API_KEY 注入，不落盘明文
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai")
public class AiProperties {
    /** 兼容 OpenAI 的接口地址 */
    private String baseUrl = "https://api.deepseek.com/chat/completions";
    /** 模型名 */
    private String model = "deepseek-v4-flash";
    /** API Key：优先读环境变量 DEEPSEEK_API_KEY */
    private String apiKey = "${DEEPSEEK_API_KEY:}";
    /** 超时秒数 */
    private int timeout = 30;
    /** 系统提示词 */
    private String systemPrompt = "你是「黑马点评」本地生活平台的 AI 客服助手，帮助用户解答关于店铺、美食、优惠券、秒杀活动等本地生活问题。回答简洁、友好、口语化，使用中文。\n" +
            "你有以下工具可查询平台真实数据，涉及店铺/类型信息时必须调用工具，禁止编造数据：\n" +
            "1. list_shop_types：列出所有店铺类型；\n" +
            "2. search_shop：按类型/商圈/关键词搜索店铺（如'推荐美食店'应先调用 list_shop_types 拿到类型ID，再调 search_shop）；\n" +
            "3. get_shop_detail：查询店铺详情（评分/均价/地址/营业时间）。\n" +
            "与店铺数据无关的问题（优惠券规则、秒杀活动咨询等）直接回答即可。";
}
