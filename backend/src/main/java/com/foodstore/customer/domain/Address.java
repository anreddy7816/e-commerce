package com.foodstore.customer.domain;

import com.foodstore.common.geo.IndianState;
import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A saved delivery address. Deleting archives it, because past orders keep their own address snapshot
 * and nothing may silently change them.
 */
@Entity
@Table(name = "addresses")
public class Address extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    private String label;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String phone;

    @Column(nullable = false)
    private String line1;

    private String line2;

    private String landmark;

    @Column(nullable = false)
    private String city;

    @Enumerated(EnumType.STRING)
    @Column(name = "state_code", nullable = false)
    private IndianState state;

    @Column(nullable = false)
    private String pincode;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    @Column(name = "archived_at")
    private Instant archivedAt;

    protected Address() {
    }

    public Address(UUID userId) {
        this.userId = userId;
    }

    public void update(String label, String fullName, String phone, String line1, String line2, String landmark,
                       String city, IndianState state, String pincode) {
        this.label = label;
        this.fullName = fullName;
        this.phone = phone;
        this.line1 = line1;
        this.line2 = line2;
        this.landmark = landmark;
        this.city = city;
        this.state = state;
        this.pincode = pincode;
    }

    public void archive(Instant now) {
        this.archivedAt = now;
        this.isDefault = false;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getLabel() {
        return label;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhone() {
        return phone;
    }

    public String getLine1() {
        return line1;
    }

    public String getLine2() {
        return line2;
    }

    public String getLandmark() {
        return landmark;
    }

    public String getCity() {
        return city;
    }

    public IndianState getState() {
        return state;
    }

    public String getPincode() {
        return pincode;
    }

    public boolean isDefault() {
        return isDefault;
    }

    public void setDefault(boolean isDefault) {
        this.isDefault = isDefault;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }
}
