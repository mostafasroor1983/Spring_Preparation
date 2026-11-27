package com.fintech.boot.p02_service;

import com.fintech.boot.p01_config.PaymentLimitsProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/** Constructor injection only. Final fields, no field injection, trivially unit-testable. */
@Service
public class LimitCheckService {

    private final PaymentLimitsProperties limits;

    public LimitCheckService(PaymentLimitsProperties limits) {
        this.limits = limits;
    }

    public boolean withinPerTransactionLimit(BigDecimal amount) {
        return amount.signum() > 0 && amount.compareTo(limits.perTransaction()) <= 0;
    }
}
