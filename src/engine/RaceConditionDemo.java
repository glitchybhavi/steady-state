package engine;

/**
 * CLASS: RaceConditionDemo
 * SYLLABUS TOPIC: Unit 3 Race Condition vs. Synchronized Method
 * WHAT IS THIS CLASS?: Demonstrates lost increments when multiple threads update
 * shared data without synchronization, then proves synchronized fixes the race.
 */
public class RaceConditionDemo {
    private static class UnsafeCounter {
        private int count = 0;

        public void increment() { count++; }

        public int getCount() { return count; }
    }

    private static class SafeCounter {
        private int count = 0;

        public synchronized void increment() { count++; }

        public synchronized int getCount() { return count; }
    }

    public static void run() throws InterruptedException {
        final int threadCount = 4;
        final int incrementsPerThread = 25000;
        final int expected = threadCount * incrementsPerThread;

        final UnsafeCounter unsafe = new UnsafeCounter();
        Thread[] unsafeThreads = new Thread[threadCount];
        for (int i = 0; i < threadCount; i++) {
            unsafeThreads[i] = new Thread(new Runnable() {
                @Override
                public void run() {
                    for (int j = 0; j < incrementsPerThread; j++) {
                        unsafe.increment();
                    }
                }
            });
            unsafeThreads[i].start();
        }
        for (Thread t : unsafeThreads) {
            t.join();
        }

        final SafeCounter safe = new SafeCounter();
        Thread[] safeThreads = new Thread[threadCount];
        for (int i = 0; i < threadCount; i++) {
            safeThreads[i] = new Thread(new Runnable() {
                @Override
                public void run() {
                    for (int j = 0; j < incrementsPerThread; j++) {
                        safe.increment();
                    }
                }
            });
            safeThreads[i].start();
        }
        for (Thread t : safeThreads) {
            t.join();
        }

        System.out.println("\n=== RACE CONDITION DEMO ===");
        System.out.println("Threads: " + threadCount
                + " | Increments per thread: " + incrementsPerThread
                + " | Expected: " + expected);
        System.out.println("UnsafeCounter: " + unsafe.getCount()
                + " (lost " + (expected - unsafe.getCount()) + " updates)");
        System.out.println("SafeCounter  : " + safe.getCount()
                + " (expected " + expected + ")");
    }
}
