package io.paramix.threadlab.lifecycle;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Kapanış sırasında olanları sırasıyla kaydeden küçük günlük. Her kayıt loglanır; testler sırayı buradan doğrular.
 * Bilerek bean değil: bean'ler yok edilirken bile çalışmaya devam etmesi gerekiyor.
 */
public final class ShutdownJournal {

    private static final Logger log = LoggerFactory.getLogger(ShutdownJournal.class);
    private static final List<String> EVENTS = new CopyOnWriteArrayList<>();
    private static volatile long startNanos = System.nanoTime();

    private ShutdownJournal() {
    }

    public static void record(String event) {
        EVENTS.add(event);
        long ms = (System.nanoTime() - startNanos) / 1_000_000;
        log.info("[shutdown-journal] +{} ms [{}] {}", ms, Thread.currentThread().getName(), event);
    }

    public static List<String> events() {
        return List.copyOf(EVENTS);
    }

    public static void reset() {
        EVENTS.clear();
        startNanos = System.nanoTime();
    }
}
