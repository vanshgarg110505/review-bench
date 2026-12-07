package com.reviewbench.provider;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Runs an external process from an argument list (never through a shell) with a hard timeout. */
public interface ProcessRunner {

    record Result(int exitCode, String stdout, String stderr, boolean timedOut) {}

    Result run(List<String> command, Duration timeout) throws IOException;

    /** Default implementation. Output is capped to keep a hostile tool from exhausting memory. */
    class Default implements ProcessRunner {

        private static final int MAX_OUTPUT_CHARS = 4_000_000;

        @Override
        public Result run(List<String> command, Duration timeout) throws IOException {
            Process process = new ProcessBuilder(command).redirectErrorStream(false).start();
            process.getOutputStream().close();
            CompletableFuture<String> out = CompletableFuture.supplyAsync(() -> read(process.getInputStream()));
            CompletableFuture<String> err = CompletableFuture.supplyAsync(() -> read(process.getErrorStream()));
            try {
                if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(5, TimeUnit.SECONDS);
                    return new Result(-1, "", "timed out after " + timeout, true);
                }
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for process", e);
            }
            return new Result(process.exitValue(), out.join(), err.join(), false);
        }

        private static String read(java.io.InputStream in) {
            try (in) {
                byte[] bytes = in.readNBytes(MAX_OUTPUT_CHARS);
                in.transferTo(java.io.OutputStream.nullOutputStream());
                return new String(bytes, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return "";
            }
        }
    }
}
