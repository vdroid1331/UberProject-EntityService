package com.example.uberprojectentityservice;

import com.example.contracts.CarType;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Getter
@Setter
public class Car {

    @Id
    private Long driverId;
    private String plateNumber;
    private String brand;
    private String model;
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private CarType carType;
    private String color;
}
