package io.paramix.threadlab.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * {@code @Scheduled} örneği: Boot'un {@code taskScheduler}'ında ({@code scheduling-N} thread'leri) çalışır.
 * Scheduler varsayılanda tek thread'lik: yavaş bir iş diğer bütün zamanlanmış işleri bekletir.
 */
@Component
@ConditionalOnProperty(name = "lab.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class PriceCacheWarmupJob {

    private static final Logger log = LoggerFactory.getLogger(PriceCacheWarmupJob.class);

    @Scheduled(fixedDelayString = "${lab.scheduling.warmup-interval:60s}", initialDelayString = "${lab.scheduling.warmup-interval:60s}")
    public void warmUp() {
        log.info("price cache warm-up tick on {}", Thread.currentThread().getName());
    }
}
