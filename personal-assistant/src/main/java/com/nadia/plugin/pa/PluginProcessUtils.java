package com.nadia.plugin.pa;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Timeout-safe subprocess output reader for the {@code personal-assistant} plugin.
 */
public final class PluginProcessUtils {

    public record ProcessResult(boolean finished, int exitCode, String output) {}

    private PluginProcessUtils() {}

    public static ProcessResult awaitProcessOutput(Process process, long timeout, TimeUnit unit, boolean destroyOnTimeout) throws InterruptedException {
        return awaitProcessOutput(process, timeout, unit, destroyOnTimeout, StandardCharsets.UTF_8);
    }

    public static ProcessResult awaitProcessOutput(Process process, long timeout, TimeUnit unit, boolean destroyOnTimeout, Charset charset) throws InterruptedException {
        Charset cs = charset != null ? charset : StandardCharsets.UTF_8;
        StringBuilder sb = new StringBuilder();
        Thread reader = Thread.ofVirtual().start(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream(), cs))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (!sb.isEmpty()) sb.append('\n');
                    sb.append(line);
                }
            } catch (Exception ignored) {}
        });
        boolean finished = process.waitFor(timeout, unit);
        if (!finished && destroyOnTimeout) {
            process.destroyForcibly();
        }
        reader.join(2000);
        return new ProcessResult(finished, finished ? process.exitValue() : -1, sb.toString());
    }
}
