
package com.prodetect.backend.transaction;

import com.prodetect.backend.auth.InstitutionAccess;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/transactions/flow")
public class TransactionFlowInvestigationController {

    private final TransactionFlowInvestigationService service;

    public TransactionFlowInvestigationController(
            TransactionFlowInvestigationService service
    ) {
        this.service = service;
    }

    @GetMapping("/{institutionId}/{entityType}/{entityId}")
    public Map<String, Object> trace(
            @PathVariable String institutionId,
            @PathVariable String entityType,
            @PathVariable String entityId,

            @RequestParam(defaultValue = "BOTH")
            String direction,

            @RequestParam(defaultValue = "3")
            int depth,

            @RequestParam(defaultValue = "100")
            int limit
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return service.trace(
                institutionId,
                entityType,
                entityId,
                direction,
                depth,
                limit
        );
    }
}
