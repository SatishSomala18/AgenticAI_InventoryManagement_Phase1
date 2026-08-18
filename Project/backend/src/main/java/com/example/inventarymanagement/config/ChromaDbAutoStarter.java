package com.example.inventarymanagement.config;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Duration;
import java.util.List;

@Component
@ConditionalOnProperty(name = "app.rag.chroma.auto-start", havingValue = "true")
@Order(Integer.MIN_VALUE)
public class ChromaDbAutoStarter {

    private static final Logger logger = LoggerFactory.getLogger(ChromaDbAutoStarter.class);
    private static final int STARTUP_TIMEOUT_SECONDS = 30;

    private final RagProperties ragProperties;
    private Process chromaProcess;

    public ChromaDbAutoStarter(RagProperties ragProperties) {
        this.ragProperties = ragProperties;
    }

    // Called by RagServiceImpl before each bootstrap attempt
    public boolean ensureRunning() {
        if (isReachable()) {
            return true;
        }
        logger.info("ChromaDB not reachable — starting process: {}", ragProperties.getChroma().getExecutable());
        return startAndWait();
    }

    private boolean startAndWait() {
        try {
            RagProperties.Chroma cfg = ragProperties.getChroma();
            ProcessBuilder pb = new ProcessBuilder(
                    List.of(cfg.getExecutable(), "run", "--host", cfg.getHost(), "--port",
                            String.valueOf(cfg.getPort())));
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            chromaProcess = pb.start();
            logger.info("ChromaDB process started (PID {})", chromaProcess.pid());
        } catch (IOException ex) {
            logger.warn("Failed to start ChromaDB process: {}", ex.getMessage());
            return false;
        }

        long deadline = System.currentTimeMillis() + Duration.ofSeconds(STARTUP_TIMEOUT_SECONDS).toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (isReachable()) {
                logger.info("ChromaDB is ready at {}", ragProperties.getChroma().getBaseUrl());
                return true;
            }
            sleep(1_000);
        }
        logger.warn("ChromaDB did not become ready within {} seconds", STARTUP_TIMEOUT_SECONDS);
        return false;
    }

    private boolean isReachable() {
        try {
            HttpURLConnection conn = (HttpURLConnection) URI
                    .create(ragProperties.getChroma().getBaseUrl() + "/api/v2")
                    .toURL().openConnection();
            conn.setConnectTimeout(1_500);
            conn.setReadTimeout(1_500);
            conn.setRequestMethod("GET");
            int status = conn.getResponseCode();
            conn.disconnect();
            return status >= 200 && status < 300;
        } catch (Exception ignored) {
            return false;
        }
    }

    @PreDestroy
    public void stopIfOwned() {
        if (chromaProcess != null && chromaProcess.isAlive()) {
            logger.info("Stopping managed ChromaDB process (PID {})", chromaProcess.pid());
            chromaProcess.destroy();
        }
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
