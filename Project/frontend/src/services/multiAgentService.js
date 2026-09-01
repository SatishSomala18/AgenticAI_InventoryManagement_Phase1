import axios from 'axios';
import { TOKEN_STORAGE_KEY } from '../utils/constants';

const client = axios.create({
    baseURL: import.meta.env.VITE_MULTI_AGENT_API_BASE_URL || 'http://localhost:8010/api/v1',
    timeout: 90000,
    headers: { 'Content-Type': 'application/json' },
});

client.interceptors.request.use((config) => {
    try {
        const session = JSON.parse(localStorage.getItem(TOKEN_STORAGE_KEY) || 'null');
        if (session?.accessToken) config.headers.Authorization = `Bearer ${session.accessToken}`;
    } catch {
        // The shared auth client owns invalid-session cleanup.
    }
    return config;
});

export function analyzeProduct(productId) {
    return client.post(`/multi-agent/analyze/${productId}`).then((response) => response.data);
}
