
package com.prodetect.backend.transaction;

import com.prodetect.backend.auth.InstitutionAccess;
import jakarta.validation.constraints.NotBlank;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/transactions")
public class TransactionIngestionController {

    private final TransactionIngestionService service;

    public TransactionIngestionController(
            TransactionIngestionService service
    ) {
        this.service = service;
    }

    @PostMapping("/{institutionId}/{flowName}")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> ingest(
            @PathVariable @NotBlank String institutionId,
            @PathVariable @NotBlank String flowName,
            @RequestBody Map<String, Object> payload
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return service.ingest(institutionId, flowName, payload);
    }







 @GetMapping("/investigate/{institutionId}/{entityType}/{entityId}")
    public List<Map<String, Object>> investigate(
            @PathVariable String institutionId,
            @PathVariable String entityType,
            @PathVariable String entityId,

            @RequestParam(defaultValue = "BOTH")
            String direction,

            @RequestParam(required = false)
            String fromDate,

            @RequestParam(required = false)
            String toDate,

            @RequestParam(required = false)
            Double minAmount,

            @RequestParam(required = false)
            Double maxAmount,

            @RequestParam(required = false)
            String currency,

            @RequestParam(required = false)
            String status,

            @RequestParam(defaultValue = "100")
            int limit
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return service.getEntityTransactions(
                institutionId,
                entityType,
                entityId,
                direction,
                fromDate,
                toDate,
                minAmount,
                maxAmount,
                currency,
                status,
                limit
        );
    }


}
