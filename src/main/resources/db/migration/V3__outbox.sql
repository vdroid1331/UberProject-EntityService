-- Events are saved with the change they describe and sent to Kafka afterwards.
CREATE TABLE outbox
(
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    topic      VARCHAR(128) NOT NULL,
    event_key  VARCHAR(128) NOT NULL,
    payload    TEXT         NOT NULL,
    created_at DATETIME(6)  NOT NULL,
    sent_at    DATETIME(6)  NULL,
    INDEX idx_outbox_sent (sent_at, id)
);
