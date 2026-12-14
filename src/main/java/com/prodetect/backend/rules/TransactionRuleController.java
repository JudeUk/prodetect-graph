package com.prodetect.backend.rules;

import com.prodetect.backend.auth.InstitutionAccess;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/rules")
public class TransactionRuleController {

    private final TransactionRuleService ruleService;
    private final RuleEvaluationService evaluationService;

    public TransactionRuleController(
            TransactionRuleService ruleService,
            RuleEvaluationService evaluationService
    ) {
        this.ruleService = ruleService;
        this.evaluationService = evaluationService;
    }

    @PostMapping("/{institutionId}")
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionRule create(
            @PathVariable String institutionId,
            @Valid @RequestBody TransactionRuleRequest request
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return ruleService.create(institutionId, request);
    }

    @GetMapping("/{institutionId}")
    public List<TransactionRule> list(@PathVariable String institutionId) {
        InstitutionAccess.requireInstitution(institutionId);
        return ruleService.list(institutionId);
    }

    @GetMapping("/{institutionId}/{ruleId}")
    public TransactionRule get(
            @PathVariable String institutionId,
            @PathVariable String ruleId
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return ruleService.get(institutionId, ruleId);
    }

    @PutMapping("/{institutionId}/{ruleId}")
    public TransactionRule update(
            @PathVariable String institutionId,
            @PathVariable String ruleId,
            @Valid @RequestBody TransactionRuleRequest request
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return ruleService.update(institutionId, ruleId, request);
    }

    @PatchMapping("/{institutionId}/{ruleId}/enabled")
    public TransactionRule setEnabled(
            @PathVariable String institutionId,
            @PathVariable String ruleId,
            @RequestBody RuleEnabledRequest request
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return ruleService.setEnabled(institutionId, ruleId, request.enabled());
    }

    @DeleteMapping("/{institutionId}/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @PathVariable String institutionId,
            @PathVariable String ruleId
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        ruleService.delete(institutionId, ruleId);
    }

    @PostMapping("/{institutionId}/{ruleId}/test")
    public Map<String, Object> test(
            @PathVariable String institutionId,
            @PathVariable String ruleId,
            @Valid @RequestBody RuleTestRequest request
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return evaluationService.testRule(institutionId, ruleId, request);
    }
}
