package com.example.inventarymanagement.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RagExceptionTest {

    @Test
    void ragInitializationException_message_isSet() {
        RagInitializationException ex = new RagInitializationException("Init failed");
        assertThat(ex.getMessage()).isEqualTo("Init failed");
    }

    @Test
    void ragInitializationException_withCause_storesBoth() {
        Throwable cause = new IllegalStateException("root cause");
        RagInitializationException ex = new RagInitializationException("Init failed", cause);
        assertThat(ex.getMessage()).isEqualTo("Init failed");
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    void ragQueryException_message_isSet() {
        RagQueryException ex = new RagQueryException("Query failed");
        assertThat(ex.getMessage()).isEqualTo("Query failed");
    }

    @Test
    void ragQueryException_withCause_storesBoth() {
        Throwable cause = new RuntimeException("network error");
        RagQueryException ex = new RagQueryException("Query error", cause);
        assertThat(ex.getMessage()).isEqualTo("Query error");
        assertThat(ex.getCause()).isSameAs(cause);
    }
}
