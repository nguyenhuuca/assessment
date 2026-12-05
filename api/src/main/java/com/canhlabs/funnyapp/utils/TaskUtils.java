package com.canhlabs.funnyapp.utils;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Runs tasks in parallel on virtual threads (ADR-0043: plain {@code ExecutorService}, no preview APIs).
 * Every method waits for all the tasks it started before returning (the executor is closed in
 * try-with-resources), so no task outlives the call.
 */
@Slf4j
public class TaskUtils {

    private TaskUtils() {
    }

    /**
     * Run all tasks in parallel and return their results, in task order, if all succeed.
     * When one task fails, the others are cancelled (interrupted) and an {@link ExecutionException} whose cause is
     * that first failure is thrown. Equivalent to JavaScript's Promise.all().
     *
     * @param tasks List of Callable tasks
     * @return List of results from the tasks
     * @throws ExecutionException   if any task fails (cause = the first failure)
     * @throws InterruptedException if the caller is interrupted while waiting (the tasks are cancelled)
     */
    public static <T> List<T> runAll(List<Callable<T>> tasks) throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletionService<T> completion = new ExecutorCompletionService<>(executor);
            List<Future<T>> futures = new ArrayList<>(tasks.size());
            for (Callable<T> task : tasks) {
                futures.add(completion.submit(task));
            }
            try {
                for (int i = 0; i < futures.size(); i++) {
                    completion.take().get(); // throws on the first task to fail, in completion order
                }
            } catch (ExecutionException | InterruptedException e) {
                futures.forEach(f -> f.cancel(true));
                throw e;
            }
            List<T> results = new ArrayList<>(futures.size());
            for (Future<T> future : futures) {
                results.add(future.resultNow());
            }
            return results;
        }
    }

    /**
     * Run all tasks in parallel, ignore failures, and return success/failure for each, in task order.
     * Equivalent to JavaScript's Promise.allSettled().
     *
     * @param tasks List of Callable tasks
     * @return List of Result objects representing success or failure
     * @throws RuntimeException wrapping {@link InterruptedException} if the caller is interrupted (flag kept)
     */
    public static <T> List<Result<T>> runAllIgnoreError(List<Callable<T>> tasks) {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Result<T>> results = new ArrayList<>(tasks.size());
            for (Future<T> future : executor.invokeAll(tasks)) {
                try {
                    results.add(Result.success(future.get()));
                } catch (ExecutionException e) {
                    results.add(Result.failure(e.getCause()));
                }
            }
            return results;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // keep the interrupt visible to the caller
            throw new RuntimeException(e);
        }
    }

    /**
     * Wrapper class representing the result of a task, which may succeed or fail.
     */
    public static class Result<T> {
        private final T value;
        private final Throwable error;

        private Result(T value, Throwable error) {
            this.value = value;
            this.error = error;
        }

        public static <T> Result<T> success(T value) {
            return new Result<>(value, null);
        }

        public static <T> Result<T> failure(Throwable error) {
            return new Result<>(null, error);
        }

        public boolean isSuccess() {
            return error == null;
        }

        public T getValue() {
            return value;
        }

        public Throwable getError() {
            return error;
        }
    }

    /**
     * Run one task on a virtual thread and wait for it.
     *
     * @throws ExecutionException   if the task fails (cause = its exception)
     * @throws InterruptedException if the caller is interrupted while waiting (the task is cancelled)
     */
    public static <T> T runSingle(Callable<T> task) throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            log.info("thread name: {}, is virtual: {}", Thread.currentThread().getName(),
                    Thread.currentThread().isVirtual());
            Future<T> future = executor.submit(task);
            try {
                return future.get();
            } catch (InterruptedException e) {
                future.cancel(true);
                throw e;
            }
        }
    }

}
