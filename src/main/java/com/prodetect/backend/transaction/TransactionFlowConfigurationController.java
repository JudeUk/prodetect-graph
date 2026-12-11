
package com.prodetect.backend.transaction;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/transaction-flows")
@CrossOrigin(origins = "http://localhost:4200")
public class TransactionFlowConfigurationController {

    private final TransactionFlowConfigurationService service;

    public TransactionFlowConfigurationController(
            TransactionFlowConfigurationService service
    ) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionFlowConfiguration create(
            @Valid @RequestBody TransactionFlowRequest request
    ) {
        return service.create(request);
    }

    @GetMapping("/{institutionId}")
    public List<TransactionFlowConfiguration> getAll(
            @PathVariable String institutionId
    ) {
        return service.getAll(institutionId);
    }

    @GetMapping("/{institutionId}/{name}")
    public TransactionFlowConfiguration getByName(
            @PathVariable String institutionId,
            @PathVariable String name
    ) {
        return service.getByName(institutionId, name);
    }
}
