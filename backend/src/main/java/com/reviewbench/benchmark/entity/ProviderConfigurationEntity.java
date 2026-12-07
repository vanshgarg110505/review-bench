package com.reviewbench.benchmark.entity;

import com.reviewbench.common.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "provider_configuration")
@Getter
@Setter
public class ProviderConfigurationEntity extends AuditedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "provider_id", nullable = false)
    private Long providerId;

    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "settings_json", nullable = false)
    private String settingsJson = "{}";

    @Column(name = "encrypted_secret")
    private String encryptedSecret;

    @Column(name = "price_in_per_1k")
    private BigDecimal priceInPer1k;

    @Column(name = "price_out_per_1k")
    private BigDecimal priceOutPer1k;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;
}
