package com.fintech.scaling.p05_eventsourcing;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.math.BigDecimal;

/** Facts that happened, named in the past tense, never changed once stored. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = WalletEvent.Opened.class, name = "Opened"),
        @JsonSubTypes.Type(value = WalletEvent.Deposited.class, name = "Deposited"),
        @JsonSubTypes.Type(value = WalletEvent.Withdrawn.class, name = "Withdrawn")
})
public sealed interface WalletEvent permits WalletEvent.Opened, WalletEvent.Deposited, WalletEvent.Withdrawn {
    record Opened(String owner) implements WalletEvent {}
    record Deposited(BigDecimal amount, String reference) implements WalletEvent {}
    record Withdrawn(BigDecimal amount, String reference) implements WalletEvent {}
}
