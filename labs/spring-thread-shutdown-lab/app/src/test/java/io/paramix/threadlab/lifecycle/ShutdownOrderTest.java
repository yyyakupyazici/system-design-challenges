package io.paramix.threadlab.lifecycle;

import io.paramix.threadlab.ThreadLabApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Gerçek uygulamayı (gömülü Tomcat ile) başlatıp kapatır ve kapanış adımlarının sırasını doğrular.
 * Açıklama: docs/03-spring-boot-kapanis.md
 */
class ShutdownOrderTest {

    @Test
    void contextCloseFollowsTheDocumentedOrder() {
        ConfigurableApplicationContext context = new SpringApplicationBuilder(ThreadLabApplication.class)
                .run("--server.port=0", "--lab.scheduling.enabled=false", "--spring.main.banner-mode=off");
        ShutdownJournal.reset();

        context.close();
        List<String> events = ShutdownJournal.events();

        assertThat(events).containsSubsequence(
                "readiness REFUSING_TRAFFIC",                       // 1. trafik kesilir
                "ContextClosedEvent",                               // 2. kapanış olayı
                "InboundConsumer.stop() phase=DEFAULT_PHASE-512",   // 3. SmartLifecycle fazları
                "ReportJob @PreDestroy (AuditWriter still alive: true)", // 4. bean'ler: bağımlı olan önce
                "AuditWriter @PreDestroy",                          //    bir bean içinde: @PreDestroy,
                "AuditWriter DisposableBean.destroy()",             //    DisposableBean,
                "AuditWriter destroyMethod close()");               //    destroy metodu
        assertThat(events).containsSubsequence("InboundConsumer.stop() phase=DEFAULT_PHASE-512",
                "HistoricalPriceTaskExecutor.destroy()");
    }
}
