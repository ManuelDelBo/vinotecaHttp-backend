package com.utn.corralon.features.imageStorage;

import com.utn.corralon.features.imageStorage.pending.PendingDeletionRetryScheduler;
import com.utn.corralon.features.imageStorage.pending.PendingDeletionRetryService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** El reintento no debe retener el hilo compartido de tareas programadas. */
class PendingDeletionRetrySchedulerTest {

    @Test
    void theScheduledMethodReturnsAtOnce_runsOnItsOwnThread_andNeverOverlaps() throws InterruptedException {
        PendingDeletionRetryService service = mock(PendingDeletionRetryService.class);
        List<String> threads = new CopyOnWriteArrayList<>();
        Semaphore started = new Semaphore(0);
        CountDownLatch release = new CountDownLatch(1);
        when(service.retryDue()).thenAnswer(invocation -> {
            threads.add(Thread.currentThread().getName());
            started.release();
            // Cloudinary "colgado".
            release.await(10, TimeUnit.SECONDS);
            return new PendingDeletionRetryService.Summary(0, 0, 0);
        });
        PendingDeletionRetryScheduler scheduler = new PendingDeletionRetryScheduler(service);

        long before = System.nanoTime();
        scheduler.retry();
        assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - before)).isLessThan(2);
        assertThat(started.tryAcquire(5, TimeUnit.SECONDS)).isTrue();

        // Con la pasada anterior en curso no se encola otra.
        scheduler.retry();
        scheduler.retry();
        release.countDown();
        assertThat(started.tryAcquire(300, TimeUnit.MILLISECONDS)).isFalse();

        // Terminada, la siguiente vuelve a correr.
        for (int i = 0; i < 50 && threads.size() < 2; i++) {
            scheduler.retry();
            started.tryAcquire(100, TimeUnit.MILLISECONDS);
        }

        assertThat(threads).hasSizeGreaterThanOrEqualTo(2).containsOnly("cloudinary-pending-retry");
    }

    @Test
    void aFailedRunDoesNotStopTheFollowingOnes() throws InterruptedException {
        PendingDeletionRetryService service = mock(PendingDeletionRetryService.class);
        Semaphore calls = new Semaphore(0);
        when(service.retryDue()).thenAnswer(invocation -> {
            calls.release();
            throw new IllegalStateException("base caida");
        });
        PendingDeletionRetryScheduler scheduler = new PendingDeletionRetryScheduler(service);

        scheduler.retry();
        assertThat(calls.tryAcquire(5, TimeUnit.SECONDS)).isTrue();

        boolean ranAgain = false;
        for (int i = 0; i < 50 && !ranAgain; i++) {
            scheduler.retry();
            ranAgain = calls.tryAcquire(100, TimeUnit.MILLISECONDS);
        }
        assertThat(ranAgain).isTrue();
    }
}
