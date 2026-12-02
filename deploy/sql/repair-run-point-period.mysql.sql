-- Set @first_point_id and @last_point_id on this connection after reviewing the range.
-- Only run-linked awards at a different effective timestamp are eligible.
CREATE TABLE IF NOT EXISTS run_point_period_repair (
    point_id BIGINT PRIMARY KEY,
    original_created_at DATETIME(6) NOT NULL,
    run_at DATETIME(6) NOT NULL,
    repaired_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;

START TRANSACTION;
INSERT INTO run_point_period_repair(point_id,original_created_at,run_at,repaired_at)
SELECT u.point_id,u.created_at,p.date,UTC_TIMESTAMP(6)
FROM user_point u JOIN post p ON p.post_id=u.post_id
LEFT JOIN run_point_period_repair r ON r.point_id=u.point_id
WHERE u.point_id BETWEEN @first_point_id AND @last_point_id AND r.point_id IS NULL
  AND u.point_type IN ('ADD_FLASH_CREATE','ADD_FLASH_JOIN','ADD_REGULAR_JOIN','ADD_TRAINING_JOIN','ADD_EVENT_JOIN')
  AND u.created_at <> p.date;
UPDATE user_point u JOIN run_point_period_repair r ON r.point_id=u.point_id
SET u.created_at=r.run_at
WHERE u.point_id BETWEEN @first_point_id AND @last_point_id AND u.created_at=r.original_created_at;
COMMIT;
