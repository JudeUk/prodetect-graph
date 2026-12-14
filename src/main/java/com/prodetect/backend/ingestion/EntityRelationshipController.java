package com.prodetect.backend.ingestion;

import com.prodetect.backend.auth.InstitutionAccess;
import com.prodetect.backend.schema.SchemaRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/relationships")
public class EntityRelationshipController {

    private final EntityRelationshipService relationshipService;

    public EntityRelationshipController(
            EntityRelationshipService relationshipService
    ) {
        this.relationshipService = relationshipService;
    }

    @GetMapping("/{institutionId}/{sourceEntity}")
    public List<SchemaRequest.RelationshipDefinition> listDefinitions(
            @PathVariable String institutionId,
            @PathVariable String sourceEntity
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return relationshipService.listDefinitions(institutionId, sourceEntity);
    }

    @PostMapping("/{institutionId}/{sourceEntity}")
    @ResponseStatus(HttpStatus.CREATED)
    public SchemaRequest.RelationshipDefinition createDefinition(
            @PathVariable String institutionId,
            @PathVariable String sourceEntity,
            @Valid @RequestBody SchemaRequest.RelationshipDefinition definition
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return relationshipService.createDefinition(
                institutionId,
                sourceEntity,
                definition
        );
    }

    @PutMapping("/{institutionId}/{sourceEntity}/{relationshipName}")
    public SchemaRequest.RelationshipDefinition updateDefinition(
            @PathVariable String institutionId,
            @PathVariable String sourceEntity,
            @PathVariable String relationshipName,
            @Valid @RequestBody SchemaRequest.RelationshipDefinition definition
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return relationshipService.updateDefinition(
                institutionId,
                sourceEntity,
                relationshipName,
                definition
        );
    }

    @DeleteMapping("/{institutionId}/{sourceEntity}/{relationshipName}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteDefinition(
            @PathVariable String institutionId,
            @PathVariable String sourceEntity,
            @PathVariable String relationshipName
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        relationshipService.deleteDefinition(
                institutionId,
                sourceEntity,
                relationshipName
        );
    }
}
