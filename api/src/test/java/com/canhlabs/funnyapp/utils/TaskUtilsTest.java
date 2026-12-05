package com.canhlabs.funnyapp.utils;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

 class TaskUtilsTest {
    @Test
     void testRunAll_AllTasksSuccessful() throws Exception {
        // Prepare tasks
        Callable<String> task1 = () -> "Task 1 Result";
        Callable<String> task2 = () -> "Task 2 Result";
        Callable<String> task3 = () -> "Task 3 Result";

        List<String> results = TaskUtils.runAll(List.of(task1, task2, task3));

        // Verify results
        assertEquals(3, results.size());
        assertEquals("Task 1 Result", results.get(0));
        assertEquals("Task 2 Result", results.get(1));
        assertEquals("Task 3 Result", results.get(2));
    }

    @Test
     void testRunAll_OneTaskFails() {
        // Prepare tasks
        Callable<String> task1 = () -> "Task 1 Result";
        Callable<String> task2 = () -> {
            throw new RuntimeException("Task 2 Failed");
        };
        Callable<String> task3 = () -> "Task 3 Result";

        // Verify that an exception is thrown when one task fails
        Exception exception = assertThrows(Exception.class, () -> TaskUtils.runAll(List.of(task1, task2, task3)));

        assertTrue(exception.getMessage().contains("Task 2 Failed"));
    }

    @Test
     void testRunAllIgnoreError_AllTasksSuccessful()  {
        // Prepare tasks
        Callable<String> task1 = () -> "Task 1 Result";
        Callable<String> task2 = () -> "Task 2 Result";
        Callable<String> task3 = () -> "Task 3 Result";

        List<TaskUtils.Result<String>> results = TaskUtils.runAllIgnoreError(List.of(task1, task2, task3));

        // Verify results
        assertEquals(3, results.size());
        assertTrue(results.get(0).isSuccess());
        assertEquals("Task 1 Result", results.get(0).getValue());
        assertTrue(results.get(1).isSuccess());
        assertEquals("Task 2 Result", results.get(1).getValue());
        assertTrue(results.get(2).isSuccess());
        assertEquals("Task 3 Result", results.get(2).getValue());
    }

    @Test
     void testRunAllIgnoreError_OneTaskFails()  {
        // Prepare tasks
        Callable<String> task1 = () -> "Task 1 Result";
        Callable<String> task2 = () -> {
            throw new RuntimeException("Task 2 Failed");
        };
        Callable<String> task3 = () -> "Task 3 Result";

        List<TaskUtils.Result<String>> results = TaskUtils.runAllIgnoreError(List.of(task1, task2, task3));

        // Verify results
        assertEquals(3, results.size());
        assertTrue(results.get(0).isSuccess());
        assertEquals("Task 1 Result", results.get(0).getValue());
        assertFalse(results.get(1).isSuccess());
        assertNotNull(results.get(1).getError());
        assertInstanceOf(RuntimeException.class, results.get(1).getError());
        assertEquals("Task 2 Failed", results.get(1).getError().getMessage());
        assertTrue(results.get(2).isSuccess());
        assertEquals("Task 3 Result", results.get(2).getValue());
    }

    @Test
     void testRunAllIgnoreError_AllTasksFail() {
        // Prepare tasks
        Callable<String> task1 = () -> {
            throw new RuntimeException("Task 1 Failed");
        };
        Callable<String> task2 = () -> {
            throw new RuntimeException("Task 2 Failed");
        };
        Callable<String> task3 = () -> {
            throw new RuntimeException("Task 3 Failed");
        };

        List<TaskUtils.Result<String>> results = TaskUtils.runAllIgnoreError(List.of(task1, task2, task3));

        // Verify results
        assertEquals(3, results.size());
        assertFalse(results.getFirst().isSuccess());
        assertNotNull(results.get(0).getError());
        assertEquals("Task 1 Failed", results.get(0).getError().getMessage());

        assertFalse(results.get(1).isSuccess());
        assertNotNull(results.get(1).getError());
        assertEquals("Task 2 Failed", results.get(1).getError().getMessage());

        assertFalse(results.get(2).isSuccess());
        assertNotNull(results.get(2).getError());
        assertEquals("Task 3 Failed", results.get(2).getError().getMessage());
    }

    @Test
    void runAllIgnoreError_interrupted_rethrowsAndKeepsInterruptFlag() {
        // The task blocks until it is cancelled: the wait only sees the interrupt while the task is still running.
        Callable<String> blocking = () -> {
            new java.util.concurrent.CountDownLatch(1).await();
            return "never";
        };
        Thread.currentThread().interrupt();
        try {
            RuntimeException e = assertThrows(RuntimeException.class,
                    () -> TaskUtils.runAllIgnoreError(List.of(blocking)));
            assertInstanceOf(InterruptedException.class, e.getCause());
            assertTrue(Thread.currentThread().isInterrupted(), "interrupt flag must be restored");
        } finally {
            Thread.interrupted(); // clear it so other tests on this thread are unaffected
        }
    }

    @Test
    void runAll_oneFails_throwsThatFailureAsCauseAndCancelsSlowSibling() throws Exception {
        CountDownLatch slowStarted = new CountDownLatch(1);
        AtomicBoolean slowInterrupted = new AtomicBoolean();
        Callable<String> slow = () -> {
            slowStarted.countDown();
            try {
                Thread.sleep(30_000);
                return "too late";
            } catch (InterruptedException e) {
                slowInterrupted.set(true);
                throw e;
            }
        };
        Callable<String> failing = () -> {
            slowStarted.await();
            throw new IllegalStateException("boom");
        };

        long start = System.nanoTime();
        ExecutionException e = assertThrows(ExecutionException.class, () -> TaskUtils.runAll(List.of(slow, failing)));

        assertInstanceOf(IllegalStateException.class, e.getCause());
        assertEquals("boom", e.getCause().getMessage());
        assertTrue(slowInterrupted.get(), "the slow sibling must be cancelled (interrupted)");
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < 10, "must not wait for the slow task");
    }

    @Test
    void runAll_keepsTaskOrderEvenWhenTasksFinishOutOfOrder() throws Exception {
        Callable<Integer> late = () -> {
            Thread.sleep(200);
            return 1;
        };
        Callable<Integer> early = () -> 2;

        assertEquals(List.of(1, 2), TaskUtils.runAll(List.of(late, early)));
    }

    @Test
    void runAll_tasksRunOnVirtualThreads() throws Exception {
        assertEquals(List.of(true, true), TaskUtils.runAll(List.of(
                () -> Thread.currentThread().isVirtual(), () -> Thread.currentThread().isVirtual())));
    }

    @Test
    void runAll_emptyList_returnsEmpty() throws Exception {
        assertTrue(TaskUtils.runAll(List.<Callable<String>>of()).isEmpty());
    }

    @Test
    void runAll_interrupted_cancelsTasksAndThrowsInterruptedException() {
        Callable<String> blocking = () -> {
            new CountDownLatch(1).await();
            return "never";
        };
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> TaskUtils.runAll(List.of(blocking)));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void runSingle_returnsResultFromAVirtualThread() throws Exception {
        assertTrue(TaskUtils.runSingle(() -> Thread.currentThread().isVirtual()));
    }

    @Test
    void runSingle_failure_throwsExecutionExceptionWithCause() {
        ExecutionException e = assertThrows(ExecutionException.class,
                () -> TaskUtils.runSingle(() -> {
                    throw new IllegalArgumentException("bad");
                }));
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
    }

    @Test
    void runSingle_interrupted_cancelsTaskAndThrowsInterruptedException() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> TaskUtils.runSingle(() -> {
                new CountDownLatch(1).await();
                return "never";
            }));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void runAllIgnoreError_tasksRunOnVirtualThreads() {
        List<TaskUtils.Result<Boolean>> results = TaskUtils.runAllIgnoreError(
                List.of(() -> Thread.currentThread().isVirtual()));
        assertTrue(results.getFirst().getValue());
    }
}
