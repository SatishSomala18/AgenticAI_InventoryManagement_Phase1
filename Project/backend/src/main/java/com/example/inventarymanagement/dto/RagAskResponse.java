package com.example.inventarymanagement.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;

@Schema(description = "RAG ask response payload")
public class RagAskResponse {

    @Schema(description = "Generated answer grounded in inventory manual", example = "Reorder point = average daily demand x lead time + safety stock.")
    private String answer;

    @Schema(description = "Retrieved source chunks used to ground the answer")
    private List<String> sourceDocuments = new ArrayList<>();

    public RagAskResponse() {
    }

    public RagAskResponse(String answer) {
        this.answer = answer;
    }

    public RagAskResponse(String answer, List<String> sourceDocuments) {
        this.answer = answer;
        this.sourceDocuments = sourceDocuments == null ? new ArrayList<>() : sourceDocuments;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public List<String> getSourceDocuments() {
        return sourceDocuments;
    }

    public void setSourceDocuments(List<String> sourceDocuments) {
        this.sourceDocuments = sourceDocuments == null ? new ArrayList<>() : sourceDocuments;
    }
}
