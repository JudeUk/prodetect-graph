package com.prodetect.backend.ingestion;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/ingest")
@CrossOrigin(origins = "http://localhost:4200")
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
        return ingestionService.ingest(
                institutionId,
                entityType,
                payload
        );
    }
}