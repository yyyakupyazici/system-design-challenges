package io.paramix.threadlab.lifecycle;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Kapanış sırasını gözle görmek için küçük bean'ler. Her biri ne zaman çağrıldığını {@link ShutdownJournal}'a yazar.
 *
 * <ul>
 *   <li>{@link InboundConsumer}: bir mesaj dinleyicisini taklit eden {@link SmartLifecycle}. Fazı web graceful
 *       shutdown fazından büyük, yani web isteklerinden önce durur: kapanan uygulama yeni mesaj almaz.</li>
 *   <li>{@link AuditWriter}: üç yok etme kancasının hepsini kullanır, sıralarını gösterir.</li>
 *   <li>{@link ReportJob}: {@link AuditWriter}'a bağımlı; bağımlı olan önce yok edilir.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "lab.lifecycle-demo.enabled", havingValue = "true", matchIfMissing = true)
public class LifecycleDemoConfig {

    @Bean
    InboundConsumer inboundConsumer() {
        return new InboundConsumer();
    }

    @Bean(destroyMethod = "close")
    AuditWriter auditWriter() {
        return new AuditWriter();
    }

    @Bean
    ReportJob reportJob(AuditWriter auditWriter) {
        return new ReportJob(auditWriter);
    }

    public static class InboundConsumer implements SmartLifecycle {

        /** Web graceful shutdown fazı {@code DEFAULT_PHASE - 1024}; bundan büyük faz önce durur. */
        static final int PHASE = SmartLifecycle.DEFAULT_PHASE - 512;

        private volatile boolean running;

        @Override
        public void start() {
            running = true;
        }

        @Override
        public void stop(Runnable callback) {
            ShutdownJournal.record("InboundConsumer.stop() phase=DEFAULT_PHASE-512");
            running = false;
            callback.run(); // gerçek bir dinleyici burada elindeki mesajı bitirip callback'i çağırırdı
        }

        @Override
        public void stop() {
            stop(() -> { });
        }

        @Override
        public boolean isRunning() {
            return running;
        }

        @Override
        public int getPhase() {
            return PHASE;
        }
    }

    public static class AuditWriter implements DisposableBean {

        @PreDestroy
        public void preDestroy() {
            ShutdownJournal.record("AuditWriter @PreDestroy");
        }

        @Override
        public void destroy() {
            ShutdownJournal.record("AuditWriter DisposableBean.destroy()");
        }

        public void close() {
            ShutdownJournal.record("AuditWriter destroyMethod close()");
        }
    }

    public static class ReportJob {

        private final AuditWriter auditWriter;

        public ReportJob(AuditWriter auditWriter) {
            this.auditWriter = auditWriter;
        }

        @PreDestroy
        public void preDestroy() {
            // AuditWriter hâlâ yok edilmedi: kapanırken kullanılabilir
            ShutdownJournal.record("ReportJob @PreDestroy (AuditWriter still alive: " + (auditWriter != null) + ")");
        }
    }
}
