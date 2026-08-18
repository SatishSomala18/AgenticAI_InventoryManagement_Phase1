import { apiClient } from '../api/client';
import { API_PATHS } from '../utils/constants';

export function askRagQuestion(question) {
    return apiClient.post(API_PATHS.RAG_ASK, { question }).then((res) => ({
        answer: res.data?.answer || '',
        sourceDocuments: Array.isArray(res.data?.sourceDocuments) ? res.data.sourceDocuments : [],
        requiresLiveData: res.data?.requiresLiveData ?? false,
        suggestedPage: res.data?.suggestedPage || null,
    }));
}

export function askAgentQuestion(question) {
    return apiClient.post(API_PATHS.AGENT_ASK, { question }).then((res) => ({
        answer: res.data?.answer || '',
        sourceDocuments: Array.isArray(res.data?.sourceDocuments) ? res.data.sourceDocuments : [],
        requiresLiveData: res.data?.requiresLiveData ?? false,
        suggestedPage: res.data?.suggestedPage || null,
    }));
}
