package com.prodetect.backend.ingestion;

import com.prodetect.backend.auth.InstitutionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/ingest")
public class EntityIngestionController {

    private final EntityIngestionService ingestionService;

    public EntityIngestionController(
            EntityIngestionService ingestionService
    ) {
        this.ingestionService = ingestionService;
    }

    @PostMapping("/{institutionId}/{entityType}")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> ingest(
            @PathVariable String institutionId,
            @PathVariable String entityType,
            @RequestBody Map<String, Object> payload
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return ingestionService.ingest(
                institutionId,
                entityType,
                payload
        );
    }
}