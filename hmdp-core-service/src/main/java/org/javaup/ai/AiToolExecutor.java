package org.javaup.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.javaup.dto.Result;
import org.javaup.entity.Shop;
import org.javaup.entity.ShopType;
import org.javaup.service.IShopService;
import org.javaup.service.IShopTypeService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 工具执行器：Function Calling 落地实现
 * 模型识别用户意图后调用这些工具，返回平台真实业务数据（复用现有 Service/缓存链路）
 * 面试可展开：工具定义(JSON Schema) → 意图识别 → 参数提取 → 业务查询 → 结果回填 → 模型组织回答
 */
@Slf4j
@Component
public class AiToolExecutor {

    private final IShopService shopService;
    private final IShopTypeService shopTypeService;
    private final ObjectMapper objectMapper;

    public AiToolExecutor(IShopService shopService, IShopTypeService shopTypeService) {
        this.shopService = shopService;
        this.shopTypeService = shopTypeService;
        // 独立 ObjectMapper：与 LlmClient 同源策略，规避全局 WRITE_NUMBERS_AS_STRINGS 污染
        this.objectMapper = com.fasterxml.jackson.databind.json.JsonMapper.builder()
                .disable(com.fasterxml.jackson.core.JsonGenerator.Feature.WRITE_NUMBERS_AS_STRINGS)
                .build();
    }

    /**
     * 执行工具调用
     * @param name 工具名（由模型从 tools 定义中选择）
     * @param argumentsJson 模型按 JSON Schema 提取的参数
     * @return 执行结果 JSON（回填给模型组织回答）
     */
    public String execute(String name, String argumentsJson) {
        try {
            switch (name) {
                case "list_shop_types":
                    return listShopTypes();
                case "search_shop":
                    return searchShop(argumentsJson);
                case "get_shop_detail":
                    return getShopDetail(argumentsJson);
                default:
                    return "{\"error\":\"未知工具: " + name + "\"}";
            }
        } catch (Exception e) {
            log.error("AI 工具执行失败: {} args={}", name, argumentsJson, e);
            return "{\"error\":\"工具执行失败: " + e.getMessage() + "\"}";
        }
    }

    /** 工具1：列出平台所有店铺类型 */
    private String listShopTypes() throws Exception {
        List<ShopType> types = shopTypeService.list();
        List<Map<String, Object>> list = new ArrayList<>();
        for (ShopType t : types) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("name", t.getName());
            list.add(m);
        }
        return objectMapper.writeValueAsString(list);
    }

    /** 工具2：搜索店铺（按类型/商圈/关键词，返回前5家评分最高的） */
    private String searchShop(String argumentsJson) throws Exception {
        JsonNode args = objectMapper.readTree(argumentsJson);
        Long typeId = args.hasNonNull("typeId") ? args.get("typeId").asLong() : null;
        String area = args.hasNonNull("area") ? args.get("area").asText() : null;
        String keyword = args.hasNonNull("keyword") ? args.get("keyword").asText() : null;

        List<Shop> shops = shopService.lambdaQuery()
                .eq(typeId != null, Shop::getTypeId, typeId)
                .like(area != null && !area.isEmpty(), Shop::getArea, area)
                .like(keyword != null && !keyword.isEmpty(), Shop::getName, keyword)
                .orderByDesc(Shop::getScore)
                .last("limit 5")
                .list();

        List<Map<String, Object>> list = new ArrayList<>();
        for (Shop s : shops) {
            list.add(shopBrief(s));
        }
        return objectMapper.writeValueAsString(list);
    }

    /** 工具3：店铺详情（走 queryById → Redis 缓存 + 布隆过滤器 + 互斥锁 缓存链路） */
    private String getShopDetail(String argumentsJson) throws Exception {
        JsonNode args = objectMapper.readTree(argumentsJson);
        if (!args.hasNonNull("shopId")) {
            return "{\"error\":\"缺少 shopId 参数\"}";
        }
        Long shopId = args.get("shopId").asLong();
        Result result = shopService.queryById(shopId);
        if (result == null || !Boolean.TRUE.equals(result.getSuccess())) {
            return "{\"error\":\"店铺不存在或已下架\"}";
        }
        if (!(result.getData() instanceof Shop)) {
            return "{\"error\":\"店铺数据异常\"}";
        }
        Shop s = (Shop) result.getData();
        Map<String, Object> m = shopBrief(s);
        m.put("comments", s.getComments());
        m.put("openHours", s.getOpenHours());
        return objectMapper.writeValueAsString(m);
    }

    /** 店铺精简字段（避免把 images/createTime 等噪音喂给模型） */
    private Map<String, Object> shopBrief(Shop s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("name", s.getName());
        m.put("area", s.getArea());
        m.put("address", s.getAddress());
        m.put("avgPrice", s.getAvgPrice());
        m.put("score", s.getScore());
        m.put("sold", s.getSold());
        return m;
    }
}
