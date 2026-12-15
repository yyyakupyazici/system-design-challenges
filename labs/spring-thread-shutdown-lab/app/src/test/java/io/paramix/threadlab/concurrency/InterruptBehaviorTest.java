package io.paramix.threadlab.concurrency;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code interrupt()} bir thread'i durdurmaz; bayrağı {@code true} yapar ve JVM'deki üç uyanma noktasını
 * (sleep, park, monitör) dürter. Sonrasında ne olacağına uyanan kod karar verir. Her test bir uyanma noktasını
 * ve ona verilen tepkiyi kanıtlıyor. Açıklama: docs/01-thread-ve-interrupt.md
 */
class InterruptBehaviorTest {

    @AfterEach
    void clearOwnFlag() {
        Thread.interrupted();
    }

    @Test
    void sleepWakesUpThrowsAndClearsTheFlag() throws Exception {
        AtomicReference<Boolean> flagInCatch = new AtomicReference<>();
        AtomicLong wokeAfterMs = new AtomicLong();
        Thread worker = Thread.ofPlatform().start(() -> {
            long start = System.nanoTime();
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException e) {
                wokeAfterMs.set(millisSince(start));
                flagInCatch.set(Thread.currentThread().isInterrupted());
            }
        });

        Thread.sleep(200);
        worker.interrupt();
        worker.join(2_000);

        assertThat(wokeAfterMs.get()).isLessThan(1_000);   // 10 sn uyumadı
        assertThat(flagInCatch.get()).isFalse();             // exception fırlarken bayrak temizlendi
    }

    @Test
    void sleepFailsImmediatelyWhenTheFlagIsAlreadySet() {
        Thread.currentThread().interrupt();
        long start = System.nanoTime();

        assertThatThrownBy(() -> Thread.sleep(5_000)).isInstanceOf(InterruptedException.class);

        assertThat(millisSince(start)).isLessThan(100);
        assertThat(Thread.currentThread().isInterrupted()).isFalse();
    }

    @Test
    void parkReturnsSilentlyAndKeepsTheFlag() throws Exception {
        AtomicReference<Boolean> flagAfterPark = new AtomicReference<>();
        Thread worker = Thread.ofPlatform().start(() -> {
            LockSupport.park(); // java.util.concurrent'ın temeli: exception yok
            flagAfterPark.set(Thread.currentThread().isInterrupted());
        });

        Thread.sleep(200);
        worker.interrupt();
        worker.join(2_000);

        assertThat(flagAfterPark.get()).isTrue();
    }

    @Test
    void lockKeepsWaitingButRestoresTheFlagOnceItGetsTheLock() throws Exception {
        ReentrantLock lock = new ReentrantLock();
        AtomicReference<Boolean> flagAfterLock = new AtomicReference<>();
        lock.lock();
        Thread worker = Thread.ofPlatform().start(() -> {
            lock.lock();
            flagAfterLock.set(Thread.currentThread().isInterrupted());
            lock.unlock();
        });
        Thread.sleep(200);

        worker.interrupt();
        Thread.sleep(300);
        assertThat(worker.isAlive()).as("lock() interrupt'a rağmen beklemeye devam eder").isTrue();

        lock.unlock();
        worker.join(2_000);
        assertThat(flagAfterLock.get()).as("ama interrupt bilgisini kaybetmez").isTrue();
    }

    @Test
    void lockInterruptiblyGivesUpImmediately() throws Exception {
        ReentrantLock lock = new ReentrantLock();
        AtomicLong gaveUpAfterMs = new AtomicLong(-1);
        lock.lock();
        try {
            Thread worker = Thread.ofPlatform().start(() -> {
                try {
                    lock.lockInterruptibly();
                    lock.unlock();
                } catch (InterruptedException e) {
                    gaveUpAfterMs.set(0);
                }
            });
            Thread.sleep(200);
            long start = System.nanoTime();
            worker.interrupt();
            worker.join(2_000);
            assertThat(gaveUpAfterMs.get()).isZero();
            assertThat(millisSince(start)).isLessThan(500);
        } finally {
            lock.unlock();
        }
    }

    @Test
    void waitMustReacquireTheMonitorBeforeThrowing() throws Exception {
        Object monitor = new Object();
        AtomicLong thrownAfterMs = new AtomicLong();
        AtomicLong interruptedAt = new AtomicLong();
        Thread worker = Thread.ofPlatform().start(() -> {
            synchronized (monitor) {
                try {
                    monitor.wait();
                } catch (InterruptedException e) {
                    thrownAfterMs.set(millisSince(interruptedAt.get()));
                }
            }
        });
        Thread.sleep(200);

        synchronized (monitor) {
            interruptedAt.set(System.nanoTime());
            worker.interrupt();
            Thread.sleep(600); // monitörü tutmaya devam et
        }
        worker.join(2_000);

        assertThat(thrownAfterMs.get()).as("exception monitör boşalana kadar gelmez").isGreaterThanOrEqualTo(500);
    }

    @Test
    void waitingToEnterSynchronizedIgnoresInterrupt() throws Exception {
        Object monitor = new Object();
        AtomicReference<Boolean> flagInside = new AtomicReference<>();
        Thread worker;
        synchronized (monitor) {
            worker = Thread.ofPlatform().start(() -> {
                synchronized (monitor) {
                    flagInside.set(Thread.currentThread().isInterrupted());
                }
            });
            Thread.sleep(200);
            worker.interrupt();
            Thread.sleep(300);
            assertThat(worker.getState()).isEqualTo(Thread.State.BLOCKED);
        }
        worker.join(2_000);
        assertThat(flagInside.get()).isTrue();
    }

    @Test
    void platformThreadSocketReadIgnoresInterruptUntilReadTimeout() throws Exception {
        try (SilentServer server = new SilentServer(); Socket client = new Socket("localhost", server.port())) {
            client.setSoTimeout(1_500);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicReference<Boolean> flag = new AtomicReference<>();
            Thread worker = Thread.ofPlatform().start(() -> readOnce(client, failure, flag));
            Thread.sleep(200);

            long start = System.nanoTime();
            worker.interrupt();
            worker.join(5_000);

            assertThat(millisSince(start)).as("interrupt okumayı kesmedi").isGreaterThan(1_000);
            assertThat(failure.get()).isInstanceOf(SocketTimeoutException.class);
            assertThat(client.isClosed()).isFalse();
            assertThat(flag.get()).isTrue();
        }
    }

    @Test
    void virtualThreadSocketReadIsAbortedAndTheSocketClosed() throws Exception {
        try (SilentServer server = new SilentServer(); Socket client = new Socket("localhost", server.port())) {
            client.setSoTimeout(5_000);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            AtomicReference<Boolean> flag = new AtomicReference<>();
            Thread worker = Thread.ofVirtual().start(() -> readOnce(client, failure, flag));
            Thread.sleep(200);

            long start = System.nanoTime();
            worker.interrupt();
            worker.join(5_000);

            assertThat(millisSince(start)).isLessThan(1_000);
            assertThat(failure.get()).isInstanceOf(SocketException.class).hasMessageContaining("Closed by interrupt");
            assertThat(client.isClosed()).isTrue();
            assertThat(flag.get()).isTrue();
        }
    }

    @Test
    void interruptClosesAnInterruptibleNioChannel() throws Exception {
        try (ServerSocketChannel server = ServerSocketChannel.open().bind(new InetSocketAddress("localhost", 0));
             SocketChannel channel = SocketChannel.open(server.getLocalAddress());
             SocketChannel accepted = server.accept()) {
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = Thread.ofPlatform().start(() -> {
                try {
                    channel.read(ByteBuffer.allocate(1));
                } catch (IOException e) {
                    failure.set(e);
                }
            });
            Thread.sleep(200);
            worker.interrupt();
            worker.join(2_000);

            assertThat(failure.get()).isInstanceOf(ClosedByInterruptException.class);
            assertThat(channel.isOpen()).as("kanal kalıcı olarak kapandı").isFalse();
            assertThat(accepted.isOpen()).isTrue();
        }
    }

    @Test
    void completableFutureCancelDoesNotInterruptButFutureTaskCancelDoes() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            AtomicBoolean cfInterrupted = new AtomicBoolean();
            CountDownLatch cfStarted = new CountDownLatch(1);
            CountDownLatch cfDone = new CountDownLatch(1);
            CompletableFuture<Void> cf = CompletableFuture.runAsync(() -> {
                cfStarted.countDown();
                cfInterrupted.set(sleepAndReportInterrupt(800));
                cfDone.countDown();
            }, pool);
            cfStarted.await();
            cf.cancel(true); // mayInterruptIfRunning: CompletableFuture'da etkisi yok
            cfDone.await(3, TimeUnit.SECONDS);

            AtomicBoolean ftInterrupted = new AtomicBoolean();
            CountDownLatch ftStarted = new CountDownLatch(1);
            CountDownLatch ftDone = new CountDownLatch(1);
            FutureTask<Void> task = new FutureTask<>(() -> {
                ftStarted.countDown();
                ftInterrupted.set(sleepAndReportInterrupt(800));
                ftDone.countDown();
            }, null);
            pool.execute(task);
            ftStarted.await();
            task.cancel(true);
            ftDone.await(3, TimeUnit.SECONDS);

            assertThat(cf.isCancelled()).isTrue();
            assertThat(cfInterrupted).as("görev sonuna kadar çalıştı").isFalse();
            assertThat(ftInterrupted).as("çalışan thread interrupt edildi").isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void threadPoolClearsTheFlagBeforeTheNextTask() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            pool.submit(() -> Thread.currentThread().interrupt()).get(); // görev bayrağı true bırakıp bitti
            Boolean nextTaskSeesFlag = pool.submit(() -> Thread.currentThread().isInterrupted()).get();
            assertThat(nextTaskSeesFlag).isFalse();
        } finally {
            pool.shutdownNow();
        }
    }

    private static boolean sleepAndReportInterrupt(long ms) {
        try {
            Thread.sleep(ms);
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    private static void readOnce(Socket client, AtomicReference<Throwable> failure, AtomicReference<Boolean> flag) {
        try {
            client.getInputStream().read();
        } catch (IOException e) {
            failure.set(e);
        } finally {
            flag.set(Thread.currentThread().isInterrupted());
        }
    }

    private static long millisSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** Bağlantıyı kabul eden ama hiç cevap yazmayan sunucu: cevap vermeyen bir dış servis. */
    static final class SilentServer implements AutoCloseable {
        private final ServerSocket serverSocket = new ServerSocket(0);
        private final java.util.List<Socket> accepted = new java.util.concurrent.CopyOnWriteArrayList<>();

        SilentServer() throws IOException {
            Thread.ofPlatform().daemon().start(() -> {
                while (!serverSocket.isClosed()) {
                    try {
                        accepted.add(serverSocket.accept());
                    } catch (IOException e) {
                        return;
                    }
                }
            });
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            for (Socket socket : accepted) {
                socket.close();
            }
        }
    }
}
