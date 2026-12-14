package com.prodetect.backend.rules;

import com.prodetect.backend.auth.InstitutionAccess;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    @GetMapping("/{institutionId}")
    public List<Map<String, Object>> list(
            @PathVariable String institutionId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String ruleId,
            @RequestParam(required = false) String transactionId,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(defaultValue = "0") int offset
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return alertService.list(
                institutionId,
                status,
                severity,
                ruleId,
                transactionId,
                fromDate,
                toDate,
                limit,
                offset
        );
    }

    @GetMapping("/{institutionId}/{alertId}")
    public Map<String, Object> get(
            @PathVariable String institutionId,
            @PathVariable String alertId
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return alertService.get(institutionId, alertId);
    }

    @GetMapping("/{institutionId}/{alertId}/investigation")
    public Map<String, Object> investigationContext(
            @PathVariable String institutionId,
            @PathVariable String alertId
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return alertService.investigationContext(institutionId, alertId);
    }

    @PatchMapping("/{institutionId}/{alertId}/status")
    public Map<String, Object> updateStatus(
            @PathVariable String institutionId,
            @PathVariable String alertId,
            @Valid @RequestBody AlertStatusRequest request
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return alertService.updateStatus(
                institutionId,
                alertId,
                request.status()
        );
    }
}
