package com.foodstore.shipping.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

/** A PIN code we deliver to, its delivery zone and whether cash on delivery is offered there. */
@Entity
@Table(name = "serviceable_pincodes")
public class ServiceablePincode {

    @Id
    private String pincode;

    @Column(name = "state_code", nullable = false)
    private String stateCode;

    private String city;

    @Column(nullable = false)
    private String zone;

    @Column(name = "cod_available", nullable = false)
    private boolean codAvailable;

    @Column(name = "delivery_days_min", nullable = false)
    private int deliveryDaysMin;

    @Column(name = "delivery_days_max", nullable = false)
    private int deliveryDaysMax;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ServiceablePincode() {
    }

    public ServiceablePincode(String pincode) {
        this.pincode = pincode;
    }

    public void update(String stateCode, String city, String zone, boolean codAvailable, int daysMin, int daysMax,
                       boolean active) {
        this.stateCode = stateCode;
        this.city = city;
        this.zone = zone;
        this.codAvailable = codAvailable;
        this.deliveryDaysMin = daysMin;
        this.deliveryDaysMax = daysMax;
        this.active = active;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public String getPincode() {
        return pincode;
    }

    public String getStateCode() {
        return stateCode;
    }

    public String getCity() {
        return city;
    }

    public String getZone() {
        return zone;
    }

    public boolean isCodAvailable() {
        return codAvailable;
    }

    public int getDeliveryDaysMin() {
        return deliveryDaysMin;
    }

    public int getDeliveryDaysMax() {
        return deliveryDaysMax;
    }

    public boolean isActive() {
        return active;
    }
}
