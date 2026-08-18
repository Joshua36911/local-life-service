package org.javaup.config;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.javaup.constant.Constant.SECKILL_VOUCHER_CACHE_INVALIDATION_TOPIC;
import static org.javaup.constant.Constant.SECKILL_VOUCHER_TOPIC;

/**
 * RabbitMQ 配置（由 Kafka 版迁移）
 * 生产者使用默认交换机（routingKey = 队列名），因此只需声明队列即可
 * 显式声明：@RabbitListener 默认不会自动创建队列，不存在的队列会导致消息静默丢失
 */
@Configuration
@EnableRabbit
public class RabbitConfig {

    /** 前缀（与 Kafka 版 topic 前缀一致，如 hmdp-seckill_voucher_topic） */
    @Value("${prefix.distinction.name:hmdp}")
    private String prefix;

    /** 秒杀券下单消息队列（默认交换机路由，队列名 = topic 名） */
    @Bean
    public Queue seckillVoucherQueue() {
        return new Queue(prefix + "-" + SECKILL_VOUCHER_TOPIC, true);
    }

    /** 秒杀券缓存失效广播队列 */
    @Bean
    public Queue seckillVoucherInvalidationQueue() {
        return new Queue(prefix + "-" + SECKILL_VOUCHER_CACHE_INVALIDATION_TOPIC, true);
    }

    /** 秒杀券缓存失效 DLQ 队列 */
    @Bean
    public Queue seckillVoucherInvalidationDlqQueue() {
        return new Queue(prefix + "-" + SECKILL_VOUCHER_CACHE_INVALIDATION_TOPIC + ".DLQ", true);
    }
}
