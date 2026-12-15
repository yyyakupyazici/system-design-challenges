package io.paramix.threadlab.lifecycle;

import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Kapanışın ilk iki adımını günlüğe yazar: readiness'in düşmesi ve {@link ContextClosedEvent}. */
@Component
public class ShutdownObserver {

    @EventListener
    public void onReadiness(AvailabilityChangeEvent<ReadinessState> event) {
        ShutdownJournal.record("readiness " + event.getState());
    }

    @EventListener
    public void onContextClosed(ContextClosedEvent event) {
        ShutdownJournal.record("ContextClosedEvent");
    }
}
