package com.example.inventarymanagement.service;

import com.example.inventarymanagement.dto.RagAskResponse;

public interface RagService {
    RagAskResponse ask(String question);
}
