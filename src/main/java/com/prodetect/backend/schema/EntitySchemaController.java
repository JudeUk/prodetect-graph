package com.prodetect.backend.schema;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/schemas")
@CrossOrigin(origins = "http://localhost:4200")
public class EntitySchemaController {

    private final EntitySchemaService service;

    public EntitySchemaController(EntitySchemaService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EntitySchema create(@Valid @RequestBody SchemaRequest request) {
        return service.create(request);
    }

    @GetMapping
    public List<EntitySchema> list(
            @RequestParam String institutionId
    ) {
        return service.findByInstitution(institutionId);
    }

    @GetMapping("/{id}")
    public EntitySchema get(@PathVariable String id) {
        return service.findById(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        service.delete(id);
    }
}