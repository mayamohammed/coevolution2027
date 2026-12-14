package com.coevolution.gui;

import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.concurrent.Task;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class LocalApi extends Task<Boolean> {
    static final String URL = System.getProperty("api.url",
            "http://localhost:" + System.getenv().getOrDefault("COEVOLUTION_PORT", "5000"));

    private volatile Process process;

    @Override
    protected Boolean call() throws Exception {
        URI address = URI.create(URL);
        URI health = address.resolve("/health");
        if (isOnline(health)) return true;
        if (!"http".equals(address.getScheme()) ||
                !List.of("localhost", "127.0.0.1").contains(String.valueOf(address.getHost()))) {
            return false;
        }

        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve("scripts/start_api.py"))) {
            root = root.getParent();
        }
        if (root == null) throw new IOException("Cannot locate scripts/start_api.py");

        String configuredRuntime = System.getenv("COEVOLUTION_RUNTIME_DIR");
        Path runtime = configuredRuntime == null || configuredRuntime.isBlank()
                ? root.resolve(".runtime") : root.resolve(configuredRuntime);
        Files.createDirectories(runtime);
        Path log = runtime.resolve("api.log");

        boolean windows = System.getProperty("os.name").startsWith("Windows");
        String python = windows ? "python.exe" : "python3";
        var builder = new ProcessBuilder(python, "-u", "scripts/start_api.py")
                .directory(root.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
        builder.environment().put("COEVOLUTION_RUNTIME_DIR", runtime.toString());
        builder.environment().put("COEVOLUTION_PORT", Integer.toString(
                address.getPort() < 0 ? 80 : address.getPort()));
        synchronized (this) {
            if (isCancelled()) return false;
            try {
                process = builder.start();
            } catch (IOException ex) {
                throw new IOException("Cannot start " + python + ". Install Python 3.12 or 3.13 and add it to PATH.", ex);
            }
        }
        while (!isCancelled() && process.isAlive()) {
            if (isOnline(health)) return true;
            Thread.sleep(500);
        }
        if (isCancelled()) return false;
        if (isOnline(health)) return true;
        throw new IOException("Python API startup failed. See " + log);
    }

    private static boolean isOnline(URI health) {
        try {
            var connection = (HttpURLConnection) health.toURL().openConnection();
            connection.setConnectTimeout(1000);
            connection.setReadTimeout(1000);
            try (var body = connection.getInputStream()) {
                return "OK".equalsIgnoreCase(new ObjectMapper().readTree(body).path("status").asText());
            } finally {
                connection.disconnect();
            }
        } catch (IOException ex) {
            return false;
        }
    }

    synchronized void close() {
        cancel();
        if (process != null && process.isAlive()) {
            var children = process.descendants().toList();
            process.destroy();
            children.forEach(ProcessHandle::destroy);
        }
    }
}
