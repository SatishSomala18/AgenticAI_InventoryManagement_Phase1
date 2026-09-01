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

    @Schema(description = "True when the question requires live inventory data not available in the manual")
    private boolean requiresLiveData;

    @Schema(description = "Suggested app page for live-data questions, e.g. /alerts or /dashboard")
    private String suggestedPage;

    public RagAskResponse() {
    }

    public RagAskResponse(String answer) {
        this.answer = answer;
    }

    public RagAskResponse(String answer, List<String> sourceDocuments) {
        this.answer = answer;
        this.sourceDocuments = sourceDocuments == null ? new ArrayList<>() : sourceDocuments;
    }

    public RagAskResponse(String answer, List<String> sourceDocuments,
            boolean requiresLiveData, String suggestedPage) {
        this.answer = answer;
        this.sourceDocuments = sourceDocuments == null ? new ArrayList<>() : sourceDocuments;
        this.requiresLiveData = requiresLiveData;
        this.suggestedPage = suggestedPage;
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

    public boolean isRequiresLiveData() {
        return requiresLiveData;
    }

    public void setRequiresLiveData(boolean requiresLiveData) {
        this.requiresLiveData = requiresLiveData;
    }

    public String getSuggestedPage() {
        return suggestedPage;
    }

    public void setSuggestedPage(String suggestedPage) {
        this.suggestedPage = suggestedPage;
    }
}
