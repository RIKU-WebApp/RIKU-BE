-- Private, opt-in GPS archive. No entries in attendance, mileage or ranking tables.
SET SESSION lock_wait_timeout=3;
CREATE TABLE IF NOT EXISTS gps_run (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    client_id VARCHAR(43) NOT NULL,
    started_at DOUBLE NOT NULL,
    elapsed_ms DOUBLE NOT NULL,
    distance_m DOUBLE NOT NULL,
    active_ms DOUBLE NOT NULL,
    revision BIGINT NOT NULL,
    point_count INT NOT NULL,
    route MEDIUMBLOB NULL,
    CONSTRAINT uq_gps_owner_client UNIQUE (user_id, client_id),
    KEY ix_gps_owner_time (user_id, started_at, id),
    CONSTRAINT fk_gps_owner FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
SET SESSION lock_wait_timeout=DEFAULT;
