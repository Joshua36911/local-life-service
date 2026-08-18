package org.javaup;


import com.alibaba.fastjson.JSON;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.javaup.message.MessageExtend;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.util.Assert;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;


/**
 * @program: 黑马点评-plus升级版实战项目。添加 阿星不是程序员 微信，添加时备注 点评 来获取项目的完整资料
 * @description: RabbitMQ 消息发送抽象处理器（由 Kafka 版迁移，方法签名保持兼容）。
 * @author: 阿星不是程序员
 */
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractProducerHandler<M extends MessageExtend<?>> {
    
    private final RabbitTemplate rabbitTemplate;
    
    /**
     * 发送消息（默认交换机，routingKey = topic = 队列名）
     * 消息体：MessageExtend 的 JSON（兼容原 Kafka 序列化格式）
     * 消息头：携带 uuid / key / producerTime，供消费者解析
     */
    public final void sendMqMessage(String topic, M message) {
        Assert.hasText(topic, "topic must not be blank");
        Assert.notNull(message, "message must not be null");
        try {
            String json = JSON.toJSONString(message);
            MessageProperties props = new MessageProperties();
            props.setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN);
            props.setHeader("uuid", message.getUuid());
            props.setHeader("key", message.getKey() == null ? "" : message.getKey());
            props.setHeader("producerTime", message.getProducerTime() == null ? "" : String.valueOf(message.getProducerTime().getTime()));
            Map<String, String> headers = message.getHeaders();
            if (headers != null && !headers.isEmpty()) {
                headers.forEach((k, v) -> {
                    if (Objects.nonNull(k) && Objects.nonNull(v)) {
                        props.setHeader(k, v);
                    }
                });
            }
            Message amqpMessage = new Message(json.getBytes(StandardCharsets.UTF_8), props);
            rabbitTemplate.send(topic, amqpMessage);
            afterSendSuccess(topic, message);
        } catch (Exception ex) {
            afterSendFailure(topic, message, ex);
        }
    }
    
    @SuppressWarnings("unchecked")
    public final <T> void sendPayload(String topic, T payload) {
        M message = (M) MessageExtend.of(payload);
        sendMqMessage(topic, message);
    }
    
    @SuppressWarnings("unchecked")
    public final <T> void sendPayload(String topic, String key, T payload, Map<String, String> headers) {
        M message = (M) MessageExtend.of(payload, key, headers);
        sendMqMessage(topic, message);
    }
    
    public final void sendRecord(String topic, M message) {
        sendMqMessage(topic, message);
    }
    
    @SuppressWarnings("unchecked")
    public final <T> void sendBatch(String topic, List<T> payloads) {
        Assert.hasText(topic, "topic must not be blank");
        Assert.notNull(payloads, "payloads must not be null");
        payloads.forEach(p -> sendMqMessage(topic, (M) MessageExtend.of(p)));
    }
    
    @SuppressWarnings("unchecked")
    public final <T> void sendToDlq(String originalTopic, T payload, String reason) {
        String dlqTopic = originalTopic + ".DLQ";
        M message = (M) MessageExtend.of(payload);
        message.setHeaders(Map.of("dlqReason", reason));
        sendRecord(dlqTopic, message);
    }
    
    protected void afterSendSuccess(String topic, M message) {
        log.info("rabbitmq message send success, topic={}, uuid={}, key={}",
            topic, message.getUuid(), message.getKey());
    }
    
    protected void afterSendFailure(String topic, M message, Throwable throwable) {
        log.error("rabbitmq message send failed, topic={}, message={}", topic, JSON.toJSON(message), throwable);
    }
}
