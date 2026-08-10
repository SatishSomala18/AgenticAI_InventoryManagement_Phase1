package com.example.inventarymanagement.config;

import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(RagProperties.class)
public class RagConfig {

    @Bean
    @ConditionalOnProperty(prefix = "app.rag", name = "enabled", havingValue = "true")
    public ChatLanguageModel ragChatLanguageModel(RagProperties properties) {
        return OllamaChatModel.builder()
                .baseUrl(properties.getOllama().getBaseUrl())
                .modelName(properties.getOllama().getChatModel())
                .temperature(0.2)
                .build();
    }

    @Bean(name = "ollamaRestClient")
    public RestClient ollamaRestClient(RagProperties properties) {
        return RestClient.builder()
                .baseUrl(properties.getOllama().getBaseUrl())
                .build();
    }

    @Bean(name = "chromaRestClient")
    public RestClient chromaRestClient(RagProperties properties) {
        return RestClient.builder()
                .baseUrl(properties.getChroma().getBaseUrl())
                .build();
    }
}
