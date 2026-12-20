package com.sunsetbet.modules.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/finance/reconciliation")
@PreAuthorize("hasAuthority('PERM_FINANCE_RECONCILIATION_MANAGE')")
public class FinancialReconciliationController {
    private final FinancialReconciliationService service;
    public FinancialReconciliationController(FinancialReconciliationService service){this.service=service;}
    @PostMapping public FinancialReconciliationService.Report run(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String idempotencyKey){return service.reconcile(user(jwt),idempotencyKey);}
    @GetMapping("/runs") public List<Map<String,Object>> runs(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.runs(page,size);}
    @GetMapping("/summary") public List<Map<String,Object>> summary(){return service.summary();}
    @GetMapping("/exceptions") public List<Map<String,Object>> queue(@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.exceptionQueue(status,page,size);}
    @GetMapping("/runs/{runId}/exceptions") public List<Map<String,Object>> exceptions(@PathVariable long runId){return service.exceptions(runId);}
    @GetMapping("/exceptions/{id}/history") public List<Map<String,Object>> exceptionHistory(@PathVariable long id){return service.exceptionHistory(id);}
    @PostMapping("/exceptions/{id}/status") public Map<String,Object> status(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody StatusChange request){return service.transition(id,user(jwt),request.status(),request.reason());}
    @PostMapping("/bank-statements/{bankKey}/{statementReference}/records") public ImportResult importBankRecords(@AuthenticationPrincipal Jwt jwt,@PathVariable String bankKey,@PathVariable String statementReference,@Valid @RequestBody BankStatement request){return new ImportResult(service.importBankRecords(user(jwt),bankKey,statementReference,request.records().stream().map(BankRecord::toRecord).toList()));}
    private static long user(Jwt jwt){return Long.parseLong(jwt.getSubject());}
    public record StatusChange(@NotBlank String status,@NotBlank String reason){}
    public record BankStatement(@NotNull List<@Valid BankRecord> records){}
    public record BankRecord(@NotBlank String externalTransactionId,@NotBlank String paymentReference,@NotBlank String direction,@NotNull BigDecimal amount,@NotBlank String currency,@NotNull Instant occurredAtUtc){FinancialReconciliationService.BankRecord toRecord(){return new FinancialReconciliationService.BankRecord(externalTransactionId,paymentReference,direction,amount,currency,occurredAtUtc);}}
    public record ImportResult(int inserted){ }
}
