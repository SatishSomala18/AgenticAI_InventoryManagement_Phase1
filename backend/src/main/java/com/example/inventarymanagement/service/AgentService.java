package com.example.inventarymanagement.service;

import com.example.inventarymanagement.dto.RagAskResponse;

public interface AgentService {
    RagAskResponse ask(String question);
}
