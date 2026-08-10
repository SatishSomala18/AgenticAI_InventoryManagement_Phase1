package com.example.inventarymanagement.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RagPropertiesTest {

    @Test
    void defaultValues_areCorrect() {
        RagProperties props = new RagProperties();

        assertThat(props.isEnabled()).isTrue();
        assertThat(props.getManualLocation()).isEqualTo("classpath:rag/inventory_manual.md");
        assertThat(props.getChunkSize()).isEqualTo(600);
        assertThat(props.getChunkOverlap()).isEqualTo(50);
        assertThat(props.getTopK()).isEqualTo(4);
        assertThat(props.getOllama()).isNotNull();
        assertThat(props.getChroma()).isNotNull();
    }

    @Test
    void setters_updateValues() {
        RagProperties props = new RagProperties();
        props.setEnabled(false);
        props.setManualLocation("classpath:custom/manual.md");
        props.setChunkSize(1000);
        props.setChunkOverlap(100);
        props.setTopK(8);

        assertThat(props.isEnabled()).isFalse();
        assertThat(props.getManualLocation()).isEqualTo("classpath:custom/manual.md");
        assertThat(props.getChunkSize()).isEqualTo(1000);
        assertThat(props.getChunkOverlap()).isEqualTo(100);
        assertThat(props.getTopK()).isEqualTo(8);
    }

    @Test
    void ollamaDefaults_areCorrect() {
        RagProperties.Ollama ollama = new RagProperties.Ollama();

        assertThat(ollama.getBaseUrl()).isEqualTo("http://localhost:11434");
        assertThat(ollama.getChatModel()).isEqualTo("smollm");
        assertThat(ollama.getEmbeddingModel()).isEqualTo("smollm");
    }

    @Test
    void ollamaSetters_updateValues() {
        RagProperties.Ollama ollama = new RagProperties.Ollama();
        ollama.setBaseUrl("http://ollama.example.com");
        ollama.setChatModel("llama3");
        ollama.setEmbeddingModel("nomic-embed-text");

        assertThat(ollama.getBaseUrl()).isEqualTo("http://ollama.example.com");
        assertThat(ollama.getChatModel()).isEqualTo("llama3");
        assertThat(ollama.getEmbeddingModel()).isEqualTo("nomic-embed-text");
    }

    @Test
    void chromaDefaults_areCorrect() {
        RagProperties.Chroma chroma = new RagProperties.Chroma();

        assertThat(chroma.getBaseUrl()).isEqualTo("http://localhost:8000");
        assertThat(chroma.getCollection()).isEqualTo("inventory_manual");
        assertThat(chroma.isAutoStart()).isFalse();
        assertThat(chroma.getExecutable()).isEqualTo("chroma");
        assertThat(chroma.getHost()).isEqualTo("localhost");
        assertThat(chroma.getPort()).isEqualTo(8000);
    }

    @Test
    void chromaSetters_updateValues() {
        RagProperties.Chroma chroma = new RagProperties.Chroma();
        chroma.setBaseUrl("http://chroma.example.com");
        chroma.setCollection("my_collection");
        chroma.setAutoStart(true);
        chroma.setExecutable("/usr/local/bin/chroma");
        chroma.setHost("chroma.example.com");
        chroma.setPort(9000);

        assertThat(chroma.getBaseUrl()).isEqualTo("http://chroma.example.com");
        assertThat(chroma.getCollection()).isEqualTo("my_collection");
        assertThat(chroma.isAutoStart()).isTrue();
        assertThat(chroma.getExecutable()).isEqualTo("/usr/local/bin/chroma");
        assertThat(chroma.getHost()).isEqualTo("chroma.example.com");
        assertThat(chroma.getPort()).isEqualTo(9000);
    }

    @Test
    void ragProperties_setOllamaAndChroma_updatesNestedObjects() {
        RagProperties props = new RagProperties();
        RagProperties.Ollama customOllama = new RagProperties.Ollama();
        customOllama.setBaseUrl("http://custom-ollama:11434");
        RagProperties.Chroma customChroma = new RagProperties.Chroma();
        customChroma.setPort(9999);

        props.setOllama(customOllama);
        props.setChroma(customChroma);

        assertThat(props.getOllama().getBaseUrl()).isEqualTo("http://custom-ollama:11434");
        assertThat(props.getChroma().getPort()).isEqualTo(9999);
    }
}
