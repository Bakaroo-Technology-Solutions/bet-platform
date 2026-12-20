package com.sunsetbet.modules.wallet;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.util.List;
import java.time.Instant;
import com.sunsetbet.modules.wallet.payment.PaymentProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class WalletFinanceController {
    private final WalletFinanceService service;
    public WalletFinanceController(WalletFinanceService service){this.service=service;}
    @GetMapping("/api/v1/player/wallet") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.WalletView wallet(@AuthenticationPrincipal Jwt jwt){return service.walletView(user(jwt));}
    @GetMapping("/api/v1/player/wallet/deposit-providers") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public List<WalletFinanceService.ProviderView> depositProviders(){return service.availableDepositProviders();}
    @PostMapping("/api/v1/player/wallet/deposits") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.DepositView deposit(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody DepositRequest r){return service.requestDeposit(user(jwt),r.providerKey()==null?"MOCK_ETHIOPIA":r.providerKey(),r.paymentMethodKey()==null?"MOBILE_MONEY":r.paymentMethodKey(),r.amount(),r.idempotencyKey());}
    @GetMapping("/api/v1/player/wallet/deposits/{id}") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.DepositView deposit(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return service.depositView(id,user(jwt));}
    @PostMapping("/api/v1/player/wallet/deposits/{id}/payment-details") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.DepositView paymentDetails(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody PaymentDetails r){return service.submitPaymentDetails(id,user(jwt),r.paymentReference(),r.documents());}
    @PostMapping("/api/v1/player/wallet/withdrawals") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.RequestView withdrawal(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Request r){return service.requestWithdrawal(user(jwt),r.amount(),r.idempotencyKey(),r.beneficiaryId());}
    @GetMapping("/api/v1/player/wallet/withdrawals/{id}") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.RequestView withdrawal(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return service.withdrawalView(id,user(jwt));}
    @PostMapping("/api/v1/player/wallet/withdrawal-beneficiaries") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.BeneficiaryView beneficiary(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Beneficiary r){return service.addWithdrawalBeneficiary(user(jwt),r.providerKey(),r.destinationToken(),r.label());}
    @PostMapping("/api/v1/player/wallet/withdrawal-beneficiaries/{id}/verify") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public WalletFinanceService.BeneficiaryView verifyBeneficiary(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return service.verifyWithdrawalBeneficiary(user(jwt),id);}
    @PostMapping("/api/v1/admin/finance/deposits/manual") @PreAuthorize("hasAuthority('PERM_FINANCE_DEPOSIT_CREATE')")
    public WalletFinanceService.DepositView manualDeposit(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody ManualDeposit r){return service.createManualDeposit(r.playerId(),r.amount(),r.idempotencyKey(),r.reason(),user(jwt));}
    @GetMapping("/api/v1/admin/finance/deposits") @PreAuthorize("hasAnyAuthority('PERM_FINANCE_DEPOSIT_REVIEW','PERM_FINANCE_DEPOSIT_APPROVE')")
    public List<WalletFinanceService.DepositQueueItem> depositQueue(@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.depositQueue(status,page,size);}
    @GetMapping("/api/v1/admin/finance/deposits/{id}/documents") @PreAuthorize("hasAuthority('PERM_FINANCE_DEPOSIT_REVIEW')")
    public List<WalletFinanceService.DocumentView> depositDocuments(@PathVariable long id){return service.depositDocuments(id);}
    @PostMapping("/api/v1/admin/finance/deposits/{id}/review") @PreAuthorize("hasAuthority('PERM_FINANCE_DEPOSIT_APPROVE')")
    public WalletFinanceService.RequestView reviewDeposit(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Review r){return service.reviewDeposit(id,user(jwt),r.reason());}
    @PostMapping("/api/v1/admin/finance/deposits/{id}/approve") @PreAuthorize("hasAuthority('PERM_FINANCE_DEPOSIT_APPROVE')")
    public WalletFinanceService.RequestView approveDeposit(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return service.approveDeposit(id,user(jwt));}
    @PostMapping("/api/v1/admin/finance/deposits/{id}/reject") @PreAuthorize("hasAuthority('PERM_FINANCE_DEPOSIT_APPROVE')")
    public WalletFinanceService.RequestView rejectDeposit(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Rejection r){return service.rejectDeposit(id,user(jwt),r.reason());}
    @PostMapping("/api/v1/payment-providers/{provider}/callbacks")
    public WalletFinanceService.CallbackResult callback(@PathVariable String provider,@RequestHeader("X-Provider-Signature") String signature,@Valid @RequestBody ProviderCallbackRequest r){return service.verifyProviderCallback(provider,new PaymentProvider.ProviderCallback(r.eventId(),r.providerTimestamp(),r.depositReference(),r.paymentReference(),r.amount(),r.currency(),r.status()),signature);}
    @GetMapping("/api/v1/admin/finance/deposits/policy") @PreAuthorize("hasAuthority('PERM_FINANCE_LEDGER_READ')")
    public WalletFinanceService.DepositPolicyView depositPolicy(){return service.depositPolicy();}
    @PutMapping("/api/v1/admin/finance/deposits/policy") @PreAuthorize("hasAuthority('PERM_SYSTEM_SETTINGS_MANAGE')")
    public WalletFinanceService.DepositPolicyView depositPolicy(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody WalletFinanceService.DepositPolicyRequest request){return service.updateDepositPolicy(request,user(jwt));}
    @PostMapping("/api/v1/admin/finance/withdrawals/{id}/approve") @PreAuthorize("hasAuthority('PERM_FINANCE_WITHDRAWAL_APPROVE')")
    public WalletFinanceService.RequestView approveWithdrawal(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return service.approveWithdrawal(id,user(jwt));}
    @PostMapping("/api/v1/admin/finance/withdrawals/{id}/risk-review") @PreAuthorize("hasAuthority('PERM_FINANCE_WITHDRAWAL_RISK_REVIEW')")
    public WalletFinanceService.RequestView riskReviewWithdrawal(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Review r){return service.reviewWithdrawalRisk(id,user(jwt),r.reason());}
    @GetMapping("/api/v1/admin/finance/withdrawals/policy") @PreAuthorize("hasAuthority('PERM_FINANCE_LEDGER_READ')")
    public WalletFinanceService.WithdrawalPolicyView withdrawalPolicy(){return service.withdrawalPolicy();}
    @PutMapping("/api/v1/admin/finance/withdrawals/policy") @PreAuthorize("hasAuthority('PERM_SYSTEM_SETTINGS_MANAGE')")
    public WalletFinanceService.WithdrawalPolicyView withdrawalPolicy(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody WalletFinanceService.WithdrawalPolicyRequest r){return service.updateWithdrawalPolicy(r,user(jwt));}
    @PostMapping("/api/v1/admin/finance/withdrawals/{id}/process") @PreAuthorize("hasAuthority('PERM_FINANCE_WITHDRAWAL_APPROVE')")
    public WalletFinanceService.RequestView processWithdrawal(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return service.beginWithdrawalPayment(id,user(jwt));}
    @PostMapping("/api/v1/admin/finance/withdrawals/{id}/reverse") @PreAuthorize("hasAuthority('PERM_FINANCE_WITHDRAWAL_APPROVE')")
    public WalletFinanceService.RequestView reverseWithdrawal(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Rejection r){return service.reverseCompletedWithdrawal(id,user(jwt),r.reason());}
    @PostMapping("/api/v1/payment-providers/{provider}/withdrawal-callbacks")
    public WalletFinanceService.CallbackResult withdrawalCallback(@PathVariable String provider,@RequestHeader("X-Provider-Signature") String signature,@Valid @RequestBody ProviderCallbackRequest r){return service.confirmWithdrawalCallback(provider,new PaymentProvider.ProviderCallback(r.eventId(),r.providerTimestamp(),r.depositReference(),r.paymentReference(),r.amount(),r.currency(),r.status()),signature);}
    @PostMapping("/api/v1/admin/finance/withdrawals/{id}/reject") @PreAuthorize("hasAuthority('PERM_FINANCE_WITHDRAWAL_APPROVE')")
    public WalletFinanceService.RequestView rejectWithdrawal(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@RequestBody Rejection r){return service.rejectWithdrawal(id,user(jwt),r.reason());}
    private static long user(Jwt jwt){return Long.parseLong(jwt.getSubject());}
    public record Request(@jakarta.validation.constraints.NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal amount,@NotBlank String idempotencyKey,@jakarta.validation.constraints.NotNull Long beneficiaryId){}
    public record Beneficiary(@NotBlank String providerKey,@NotBlank String destinationToken,@NotBlank String label){}
    public record DepositRequest(@jakarta.validation.constraints.NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal amount,@NotBlank String idempotencyKey,String providerKey,String paymentMethodKey){}
    public record ManualDeposit(@jakarta.validation.constraints.NotNull Long playerId,@jakarta.validation.constraints.NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal amount,@NotBlank String idempotencyKey,@NotBlank String reason){}
    public record Review(@NotBlank String reason){}
    public record PaymentDetails(@NotBlank String paymentReference,List<WalletFinanceService.DocumentInput> documents){}
    public record ProviderCallbackRequest(@NotBlank String eventId,@jakarta.validation.constraints.NotNull Instant providerTimestamp,@NotBlank String depositReference,@NotBlank String paymentReference,@jakarta.validation.constraints.NotNull @DecimalMin("0.01") BigDecimal amount,@NotBlank String currency,@NotBlank String status){}
    public record PaymentReference(String providerReference){}
    public record Rejection(@NotBlank String reason){}
}
