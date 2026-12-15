package io.paramix.threadlab.async;

import io.paramix.threadlab.web.RequestIdFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code @Async} Boot'un {@code applicationTaskExecutor}'ında ({@code task-N}) çalışır ve tek {@code TaskDecorator}
 * bean'i bu executor'a otomatik takılır: requestId worker thread'e taşınır.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "lab.scheduling.enabled=false")
class AsyncMdcTest {

    @Autowired
    TestRestTemplate rest;

    @Autowired
    ApplicationContext context;

    @Test
    void asyncRunsOnBootsExecutorWithTheCallersRequestId() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(RequestIdFilter.HEADER, "req-42");

        ReportService.ReportResult result = rest.exchange("/api/reports?name=daily", HttpMethod.GET,
                new HttpEntity<>(headers), ReportService.ReportResult.class).getBody();

        assertThat(result.thread()).startsWith("task-");
        assertThat(result.requestId()).isEqualTo("req-42");
    }

    @Test
    void bootsExecutorIsStillThereBecauseThePriceExecutorIsNotAnExecutorBean() {
        ThreadPoolTaskExecutor executor = context.getBean("applicationTaskExecutor", ThreadPoolTaskExecutor.class);
        assertThat(executor.getCorePoolSize()).isEqualTo(8);
        assertThat(executor.getQueueCapacity()).isEqualTo(500);
        assertThat(context.getBeansOfType(java.util.concurrent.Executor.class))
                .doesNotContainKey("historicalPriceTaskExecutor");
    }
}
