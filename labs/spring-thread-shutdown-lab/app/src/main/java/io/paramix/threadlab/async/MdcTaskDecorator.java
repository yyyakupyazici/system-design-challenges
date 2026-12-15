package io.paramix.threadlab.async;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;

/** Görevi gönderen thread'in MDC'sini görevi çalıştıran thread'e taşır, sonra worker'ın MDC'sini geri yükler. */
public class MdcTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        Map<String, String> callerMdc = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            setMdc(callerMdc);
            try {
                runnable.run();
            } finally {
                setMdc(previous);
            }
        };
    }

    private static void setMdc(Map<String, String> contextMap) {
        if (contextMap == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(contextMap);
        }
    }
}
