package com.example.uberprojectentityservice;

import com.example.contracts.DriverApprovalStatus;
import com.example.contracts.ServiceType;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Set;

@Entity
@Getter
@Setter
public class Driver {

    @Id
    private Long id;
    private String name;
    private String phoneNumber;
    private String licenseNumber;
    private String aadhaarNumber;
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private DriverApprovalStatus approvalStatus = DriverApprovalStatus.PENDING;
    private String approvalNote;
    private Double rating;
    private boolean suspended;
    /** Empty for everything. */
    @Convert(converter = ServiceSet.class)
    private Set<ServiceType> services;
    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;
}
