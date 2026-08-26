package com.example.inventarymanagement.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@ExtendWith(MockitoExtension.class)
class ChromaDbAutoStarterTest {

    @Test
    void ensureRunning_whenChromaNotReachable_returnsFalse() {
        RagProperties props = buildRagProperties();
        ChromaDbAutoStarter starter = new ChromaDbAutoStarter(props);

        // ChromaDB is not running locally, so ensureRunning should fail quickly
        // We override by using an unreachable port
        props.getChroma().setBaseUrl("http://localhost:19999");
        props.getChroma().setExecutable("nonexistent-chroma-executable-xyz");

        boolean result = starter.ensureRunning();

        assertThat(result).isFalse();
    }

    @Test
    void stopIfOwned_whenNoProcessStarted_doesNotThrow() {
        RagProperties props = buildRagProperties();
        ChromaDbAutoStarter starter = new ChromaDbAutoStarter(props);

        assertThatCode(starter::stopIfOwned).doesNotThrowAnyException();
    }

    private RagProperties buildRagProperties() {
        RagProperties props = new RagProperties();
        props.getChroma().setAutoStart(true);
        props.getChroma().setExecutable("nonexistent-chroma-xyz");
        props.getChroma().setHost("localhost");
        props.getChroma().setPort(19999);
        props.getChroma().setBaseUrl("http://localhost:19999");
        return props;
    }
}
