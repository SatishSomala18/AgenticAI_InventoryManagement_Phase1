package com.example.inventarymanagement.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "RAG ask request payload")
public class RagAskRequest {

    @NotBlank(message = "question is required")
    @Schema(description = "Question asked to the inventory assistant", example = "What is the reorder point formula?")
    private String question;

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }
}
