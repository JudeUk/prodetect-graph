
package com.prodetect.backend.ingestion;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/relationships")
public class EntityRelationshipController {

    private final EntityRelationshipService relationshipService;

    public EntityRelationshipController(
            EntityRelationshipService relationshipService
    ) {
        this.relationshipService = relationshipService;
    }

    @PostMapping("/{institutionId}/{sourceEntity}/{relationshipName}")
    public Map<String, Object> createRelationship(
            @PathVariable String institutionId,
            @PathVariable String sourceEntity,
            @PathVariable String relationshipName,
            @Valid @RequestBody RelationshipRequest request
    ) {
        return relationshipService.createRelationship(
                institutionId,
                sourceEntity,
                relationshipName,
                request
        );
    }
}
