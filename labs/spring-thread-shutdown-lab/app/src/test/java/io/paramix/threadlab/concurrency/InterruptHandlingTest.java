package io.paramix.threadlab.concurrency;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code InterruptedException}'ı yakalayan kodun iki seçeneği var: tekrar fırlatmak ya da bayrağı geri koymak.
 * Yutmak sinyali kaybettirir. Açıklama: docs/01-thread-ve-interrupt.md
 */
class InterruptHandlingTest {

    @AfterEach
    void clearOwnFlag() {
        Thread.interrupted();
    }

    @Test
    void swallowingTheExceptionLosesTheStopSignal() throws Exception {
        int rounds = runLoopAndInterruptInRoundTwo(false);
        assertThat(rounds).as("döngü dur denildiğini hiç öğrenmedi").isEqualTo(6);
    }

    @Test
    void restoringTheFlagLetsTheCallerStop() throws Exception {
        int rounds = runLoopAndInterruptInRoundTwo(true);
        assertThat(rounds).isEqualTo(2);
    }

    @Test
    void staticInterruptedConsumesTheFlagWhileIsInterruptedOnlyReadsIt() {
        Thread.currentThread().interrupt();

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();   // dokunmaz
        assertThat(Thread.interrupted()).isTrue();                      // okur ve temizler
        assertThat(Thread.interrupted()).isFalse();
    }

    @Test
    void aGenericCatchSilentlySwallowsInterruptedException() {
        Thread.currentThread().interrupt();
        boolean caughtAsGenericException = false;
        try {
            Thread.sleep(1_000);
        } catch (Exception e) { // InterruptedException da bir Exception
            caughtAsGenericException = e instanceof InterruptedException;
        }
        assertThat(caughtAsGenericException).isTrue();
        assertThat(Thread.currentThread().isInterrupted()).as("bayrak gitti, sinyal kayboldu").isFalse();
    }

    /**
     * Üst katman hatayı loglayıp devam ediyor ve bayrağa bakıyor. Alt katman checked exception fırlatamıyor
     * (Supplier, Runnable gibi), bu yüzden unchecked'e sarıyor.
     */
    private static int runLoopAndInterruptInRoundTwo(boolean restoreFlag) throws Exception {
        AtomicInteger rounds = new AtomicInteger();
        Thread worker = Thread.ofPlatform().start(() -> {
            while (!Thread.currentThread().isInterrupted() && rounds.get() < 6) {
                rounds.incrementAndGet();
                try {
                    doWork(restoreFlag);
                } catch (RuntimeException e) {
                    // üst katman: logla ve devam et
                }
            }
        });
        Thread.sleep(450); // 2. turun ortası
        worker.interrupt();
        worker.join(5_000);
        return rounds.get();
    }

    private static void doWork(boolean restoreFlag) {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            if (restoreFlag) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("cancelled", e);
        }
    }
}
