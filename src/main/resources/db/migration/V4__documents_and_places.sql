-- Why a driver was denied, or has to be approved again. The driver sees it.
ALTER TABLE driver ADD approval_note VARCHAR(255) NULL;

-- The files are in the object storage under object_key.
CREATE TABLE driver_document
(
    id           BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    driver_id    BIGINT       NOT NULL,
    type         VARCHAR(32)  NOT NULL,
    expires_on   DATE         NOT NULL,
    object_key   VARCHAR(255) NOT NULL,
    content_type VARCHAR(64)  NOT NULL,
    size         BIGINT       NOT NULL,
    uploaded_at  DATETIME(6)  NOT NULL,
    CONSTRAINT uc_driver_document_type UNIQUE (driver_id, type),
    CONSTRAINT fk_driver_document_driver FOREIGN KEY (driver_id) REFERENCES driver (id),
    INDEX idx_driver_document_expiry (expires_on)
);

CREATE TABLE saved_place
(
    id        BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    rider_id  BIGINT       NOT NULL,
    label     VARCHAR(40)  NOT NULL,
    address   VARCHAR(255) NULL,
    latitude  DOUBLE       NOT NULL,
    longitude DOUBLE       NOT NULL,
    CONSTRAINT uc_saved_place_label UNIQUE (rider_id, label),
    CONSTRAINT fk_saved_place_rider FOREIGN KEY (rider_id) REFERENCES rider (id)
);
