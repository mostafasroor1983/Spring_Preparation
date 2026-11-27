package com.fintech.security.p04_api;

import com.fintech.security.p03_service.AccountService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
public class ProtectedController {

    private final AccountService accountService;

    public ProtectedController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/api/public/ping")
    public Map<String, String> ping() {
        return Map.of("status", "ok");
    }

    @GetMapping("/api/payments")
    public Map<String, Object> payments(Authentication auth) {
        return Map.of("user", auth.getName(), "payments", List.of("pay-1", "pay-2"));
    }

    @GetMapping("/api/admin/users")
    public List<String> users() {
        return List.of("teller", "admin");
    }

    @GetMapping("/api/accounts/{owner}/balance")
    public BigDecimal balance(@PathVariable String owner) {
        return accountService.balanceOf(owner);
    }

    @PostMapping("/api/accounts/{owner}/freeze")
    public String freeze(@PathVariable String owner) {
        return accountService.freezeAccount(owner);
    }

    @GetMapping("/oauth2-api/payments")
    public Map<String, Object> oauth2Payments(@AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return Map.of("subject", jwt.getSubject(),
                "authorities", auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }

    @GetMapping("/oauth2-api/me")
    public String me(Authentication auth) {
        return auth.getName();
    }

    @GetMapping("/api/mtls/whoami")
    public Map<String, Object> whoami(Authentication auth) {
        return Map.of("principal", auth.getName(),
                "authorities", auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }
}
