package com.darshanpc.transactionservice.config;

import com.darshanpc.transactionservice.messaging.OutboxPublisher;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {

    @Bean
    public NewTopic paymentEventsTopic() {
        return TopicBuilder.name(OutboxPublisher.TOPIC).partitions(1).replicas(1).build();
    }
}
