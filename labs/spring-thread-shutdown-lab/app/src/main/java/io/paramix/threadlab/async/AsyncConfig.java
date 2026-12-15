package io.paramix.threadlab.async;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * {@code @Async} Spring Boot'un {@code applicationTaskExecutor}'ında çalışır. Context'te tek bir
 * {@link TaskDecorator} bean'i varsa Boot onu bu executor'a kendisi takar: MDC aktarımı için ayrı bir
 * executor tanımlamaya gerek yok. Ayrı bir {@code Executor} bean'i tanımlamak ise Boot'un executor'ını kapatırdı.
 */
@Configuration(proxyBeanMethods = false)
@EnableAsync
public class AsyncConfig {

    @Bean
    TaskDecorator mdcTaskDecorator() {
        return new MdcTaskDecorator();
    }
}
