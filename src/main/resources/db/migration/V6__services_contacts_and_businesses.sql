-- What a driver wants to drive, separated by commas. Empty for everything.
ALTER TABLE driver ADD services VARCHAR(100) NULL;

-- Who a rider wants to tell about a ride.
CREATE TABLE trusted_contact
(
    id           BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    rider_id     BIGINT      NOT NULL,
    name         VARCHAR(80) NOT NULL,
    phone_number VARCHAR(20) NOT NULL,
    CONSTRAINT uc_trusted_contact_phone UNIQUE (rider_id, phone_number),
    CONSTRAINT fk_trusted_contact_rider FOREIGN KEY (rider_id) REFERENCES rider (id)
);

-- Companies that pay for the rides of their people. Staff check each one first.
CREATE TABLE business
(
    id                BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name              VARCHAR(120) NOT NULL,
    gstin             VARCHAR(15)  NULL,
    billing_address   VARCHAR(255) NOT NULL,
    status            VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    status_note       VARCHAR(255) NULL,
    invite_hash       CHAR(64)     NULL,
    invite_expires_at DATETIME(6)  NULL,
    revision          INT          NOT NULL DEFAULT 1,
    created_at        DATETIME(6)  NOT NULL,
    CONSTRAINT uc_business_invite UNIQUE (invite_hash)
);

-- A rider belongs to one company at most.
CREATE TABLE business_member
(
    rider_id            BIGINT      NOT NULL PRIMARY KEY,
    business_id         BIGINT      NOT NULL,
    role                VARCHAR(16) NOT NULL,
    monthly_limit_paise BIGINT      NULL,
    joined_at           DATETIME(6) NOT NULL,
    CONSTRAINT fk_business_member_rider FOREIGN KEY (rider_id) REFERENCES rider (id),
    CONSTRAINT fk_business_member_business FOREIGN KEY (business_id) REFERENCES business (id)
);
