package com.example.inventarymanagement.controller;

import com.example.inventarymanagement.config.CommonApiErrorResponses;
import com.example.inventarymanagement.dto.RagAskRequest;
import com.example.inventarymanagement.dto.RagAskResponse;
import com.example.inventarymanagement.service.AgentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/agent")
@Tag(name = "Inventory Agent", description = "Phase 3 ReAct agent — answers both live-data and policy questions")
@CommonApiErrorResponses
public class AgentController {

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    @PostMapping("/ask")
    @Operation(summary = "Ask the inventory agent", description = "Routes inventory questions to live data tools or the policy RAG chain and returns a direct answer.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Answer generated")
    })
    @PreAuthorize("hasAnyRole('STORE_MANAGER','INVENTORY_ANALYST','PROCUREMENT_OFFICER','WAREHOUSE_STAFF')")
    public ResponseEntity<RagAskResponse> ask(@Valid @RequestBody RagAskRequest request) {
        return ResponseEntity.ok(agentService.ask(request.getQuestion()));
    }
}
