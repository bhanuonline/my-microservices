package com.example.kafkalab.security;

import java.util.Map;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Adds the security settings to every producer/consumer factory — beans, and the ones created inline
 * inside templates and listener-container factories (the lab has many of both).
 *
 * <p>Raw clients that copy {@code stringConsumerFactory.getConfigurationProperties()} inherit them too;
 * KafkaAdmin, Kafka Streams and the producer benchmark add {@link KafkaSecurityProperties#clientConfigs()}
 * explicitly.
 *
 * <p>Properties are bound with {@link Binder} instead of injecting the {@code @ConfigurationProperties} bean:
 * a BeanPostProcessor is created before the binding post-processor is fully in place, so an injected
 * properties bean could be created early and stay UNBOUND (all nulls).
 */
public class KafkaSecurityPostProcessor implements BeanPostProcessor, EnvironmentAware {

    private Map<String, Object> security = Map.of();

    @Override
    public void setEnvironment(Environment environment) {
        security = Binder.get(environment)
                .bind("kafka-lab.security", Bindable.of(KafkaSecurityProperties.class))
                .map(KafkaSecurityProperties::clientConfigs)
                .orElse(Map.of());
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (security.isEmpty()) {
            return bean;
        }
        if (bean instanceof DefaultKafkaProducerFactory<?, ?> pf) {
            pf.updateConfigs(security);
        } else if (bean instanceof DefaultKafkaConsumerFactory<?, ?> cf) {
            cf.updateConfigs(security);
        } else if (bean instanceof KafkaTemplate<?, ?> t && t.getProducerFactory() instanceof DefaultKafkaProducerFactory<?, ?> pf) {
            pf.updateConfigs(security);
        } else if (bean instanceof AbstractKafkaListenerContainerFactory<?, ?, ?> f
                && f.getConsumerFactory() instanceof DefaultKafkaConsumerFactory<?, ?> cf) {
            cf.updateConfigs(security);
        }
        return bean;
    }

    boolean active() {
        return !security.isEmpty();
    }
}
