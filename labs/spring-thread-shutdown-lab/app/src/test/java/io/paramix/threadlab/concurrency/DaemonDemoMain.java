package io.paramix.threadlab.concurrency;

/** {@link DaemonThreadTest}'in ayrı bir JVM'de çalıştırdığı program: main hemen biter, worker 3 adım çalışır. */
public final class DaemonDemoMain {

    public static void main(String[] args) {
        boolean daemon = Boolean.parseBoolean(args[0]);
        Thread worker = new Thread(() -> {
            try {
                for (int i = 1; i <= 3; i++) {
                    Thread.sleep(300);
                    System.out.println("step " + i);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                System.out.println("finally ran");
            }
        });
        worker.setDaemon(daemon);
        worker.start();
        System.out.println("main done");
    }
}
