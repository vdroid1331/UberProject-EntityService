-- Rider and driver IDs are the account IDs from the auth service.
CREATE TABLE rider
(
    id           BIGINT       NOT NULL PRIMARY KEY,
    name         VARCHAR(255) NOT NULL,
    phone_number VARCHAR(255) NOT NULL,
    rating       DOUBLE       NULL,
    created_at   DATETIME(6)  NOT NULL,
    updated_at   DATETIME(6)  NOT NULL
);

CREATE TABLE driver
(
    id              BIGINT       NOT NULL PRIMARY KEY,
    name            VARCHAR(255) NOT NULL,
    phone_number    VARCHAR(255) NOT NULL,
    license_number  VARCHAR(255) NOT NULL,
    aadhaar_number  VARCHAR(255) NULL,
    approval_status VARCHAR(32)  NOT NULL,
    rating          DOUBLE       NULL,
    created_at      DATETIME(6)  NOT NULL,
    updated_at      DATETIME(6)  NOT NULL,
    CONSTRAINT uc_driver_license_number UNIQUE (license_number)
);

CREATE TABLE car
(
    driver_id    BIGINT       NOT NULL PRIMARY KEY,
    plate_number VARCHAR(255) NOT NULL,
    brand        VARCHAR(255) NOT NULL,
    model        VARCHAR(255) NOT NULL,
    car_type     VARCHAR(32)  NOT NULL,
    color        VARCHAR(255) NOT NULL,
    CONSTRAINT uc_car_plate_number UNIQUE (plate_number),
    CONSTRAINT fk_car_driver FOREIGN KEY (driver_id) REFERENCES driver (id)
);
