package io.paramix.threadlab.concurrency;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JVM, geriye yalnızca daemon thread'ler kaldığında kendiliğinden kapanır. Daemon thread'ler o an kesilir,
 * {@code finally} bile çalışmaz. Testler ayrı bir JVM başlatıyor, çünkü konu tam olarak JVM'in çıkışı.
 */
class DaemonThreadTest {

    @Test
    void nonDaemonWorkerKeepsTheJvmAliveUntilItFinishes() throws Exception {
        String output = runInChildJvm(false);
        assertThat(output).contains("main done", "step 3", "finally ran");
    }

    @Test
    void daemonWorkerIsKilledWhenMainEndsWithoutRunningFinally() throws Exception {
        String output = runInChildJvm(true);
        assertThat(output).contains("main done").doesNotContain("step 1").doesNotContain("finally ran");
    }

    @Test
    void daemonStatusCannotChangeWhileAliveAndVirtualThreadsAreAlwaysDaemon() throws Exception {
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        Thread running = Thread.ofPlatform().start(() -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertThatThrownBy(() -> running.setDaemon(true)).isInstanceOf(IllegalThreadStateException.class);
        release.countDown();
        running.join();
        running.setDaemon(true); // bitmiş thread'de hata yok, ama artık hiçbir etkisi de yok

        assertThat(Thread.ofVirtual().unstarted(() -> { }).isDaemon()).isTrue();
        assertThat(Thread.ofPlatform().unstarted(() -> { }).isDaemon())
                .as("yeni thread, onu yaratan thread'in durumunu alır").isEqualTo(Thread.currentThread().isDaemon());
    }

    private static String runInChildJvm(boolean daemon) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                DaemonDemoMain.class.getName(), String.valueOf(daemon))
                .redirectErrorStream(true)
                .start();
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
}
