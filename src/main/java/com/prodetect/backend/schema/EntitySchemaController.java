package com.prodetect.backend.schema;

import jakarta.validation.Valid;
import com.prodetect.backend.auth.InstitutionAccess;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/schemas")
public class EntitySchemaController {

    private final EntitySchemaService service;

    public EntitySchemaController(EntitySchemaService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EntitySchema create(@Valid @RequestBody SchemaRequest request) {
        InstitutionAccess.requireInstitution(request.institutionId());
        return service.create(request);
    }

    @GetMapping
    public List<EntitySchema> list(
            @RequestParam String institutionId
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return service.findByInstitution(institutionId);
    }

    @GetMapping("/{id}")
    public EntitySchema get(@PathVariable String id) {
        EntitySchema schema = service.findById(id);
        InstitutionAccess.requireInstitution(schema.getInstitutionId());
        return schema;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        EntitySchema schema = service.findById(id);
        InstitutionAccess.requireInstitution(schema.getInstitutionId());
        service.delete(id);
    }
}