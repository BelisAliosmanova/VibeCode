package com.vide.vibe.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "pricing")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Pricing extends SoftDeletableEntity {

    public enum BillingCycle {
        ONE_TIME, MONTHLY, YEARLY, USAGE_BASED
    }

    public enum PricingType {
        FREE, FREEMIUM, PAID, CONTACT_US
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "app_id")
    private App app;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private PricingType type;

    @Column(name = "amount", precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_cycle", length = 30)
    private BillingCycle billingCycle;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "source_url", length = 2048)
    private String sourceUrl;

    public String getDisplayPrice() {
        if (amount == null) {
            if (billingCycle == BillingCycle.USAGE_BASED) return "Usage-based pricing";
            return switch (type) {
                case FREE -> "Free download";
                case FREEMIUM -> "Free plan available";
                case PAID -> "Paid";
                case CONTACT_US -> "Contact for price";
            };
        }
        String price = (currency == null ? "" : currency + " ") + amount.stripTrailingZeros().toPlainString();
        if (billingCycle == null) return price;
        return price + switch (billingCycle) {
            case ONE_TIME -> " one-time";
            case MONTHLY -> " / month";
            case YEARLY -> " / year";
            case USAGE_BASED -> " usage-based";
        };
    }
}
