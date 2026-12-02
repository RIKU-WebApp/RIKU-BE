SET SESSION lock_wait_timeout=3;
SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='run_recruitment_group' AND column_name='group_capacity');
SET @ddl=IF(@missing, 'ALTER TABLE run_recruitment_group ADD COLUMN group_capacity INT NULL', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='session_version');
SET @ddl=IF(@missing, 'ALTER TABLE users ADD COLUMN session_version VARCHAR(36) NULL', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='temporary_password_expires_at');
SET @ddl=IF(@missing, 'ALTER TABLE users ADD COLUMN temporary_password_expires_at DATETIME(6) NULL', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='ranking_excluded');
SET @ddl=IF(@missing, 'ALTER TABLE users ADD COLUMN ranking_excluded BOOLEAN NULL', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @seeding = EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='ranking_excluded' AND is_nullable='YES');
UPDATE users SET ranking_excluded=(user_id IN (10,29,6,79)) WHERE @seeding AND ranking_excluded IS NULL;
SET @ddl=IF(@seeding, 'ALTER TABLE users MODIFY ranking_excluded BOOLEAN NOT NULL DEFAULT FALSE', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='ranking_tab_hidden');
SET @ddl=IF(@missing, 'ALTER TABLE users ADD COLUMN ranking_tab_hidden BOOLEAN NULL', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @seeding = EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='ranking_tab_hidden' AND is_nullable='YES');
UPDATE users SET ranking_tab_hidden=(user_id IN (231,331,412)) WHERE @seeding AND ranking_tab_hidden IS NULL;
SET @ddl=IF(@seeding, 'ALTER TABLE users MODIFY ranking_tab_hidden BOOLEAN NOT NULL DEFAULT FALSE', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='password_inquiry' AND column_name='completed_at');
SET @ddl=IF(@missing, 'ALTER TABLE password_inquiry ADD COLUMN completed_at DATETIME(6) NULL', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='password_inquiry' AND column_name='completed_by');
SET @ddl=IF(@missing, 'ALTER TABLE password_inquiry ADD COLUMN completed_by BIGINT NULL', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

UPDATE password_inquiry SET completed_at=UTC_TIMESTAMP(6) WHERE status='COMPLETED' AND completed_at IS NULL;
SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='participant' AND index_name='uq_participant_post_user');
SET @ddl=IF(@missing, 'CREATE UNIQUE INDEX uq_participant_post_user ON participant (post_id,user_id)', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user_point' AND index_name='ix_point_daily');
SET @ddl=IF(@missing, 'CREATE INDEX ix_point_daily ON user_point (user_id,point_type,created_at)', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user_point' AND index_name='ix_point_period');
SET @ddl=IF(@missing, 'CREATE INDEX ix_point_period ON user_point (created_at,user_id)', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='post' AND index_name='ix_upcoming_post');
SET @ddl=IF(@missing, 'CREATE INDEX ix_upcoming_post ON post (status,post_type,post_status,date,post_id)', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

SET @missing = NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='password_inquiry' AND index_name='ix_completed_inquiry');
SET @ddl=IF(@missing, 'CREATE INDEX ix_completed_inquiry ON password_inquiry (completed_at)', 'SELECT 1');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;

CREATE TABLE IF NOT EXISTS refresh_session (id VARCHAR(36) PRIMARY KEY, user_id BIGINT NOT NULL, expires_at DATETIME(6) NOT NULL, KEY ix_refresh_expiry(expires_at), FOREIGN KEY (user_id) REFERENCES users(user_id)) ENGINE=InnoDB;
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_point' AND column_name='attendance_day'), 'SELECT 1', 'ALTER TABLE user_point ADD COLUMN attendance_day DATE NULL');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='user_point' AND index_name='uq_daily_attendance'), 'SELECT 1', 'CREATE UNIQUE INDEX uq_daily_attendance ON user_point(user_id,attendance_day)');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='phone_normalized'), 'SELECT 1', 'ALTER TABLE users ADD COLUMN phone_normalized VARCHAR(255) GENERATED ALWAYS AS (NULLIF(REPLACE(phone, ''-'', ''''), '''')) VIRTUAL');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='users' AND index_name='uq_phone_normalized'), 'SELECT 1', 'CREATE UNIQUE INDEX uq_phone_normalized ON users(phone_normalized)');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='pacer' AND index_name='uq_pacer_post_user'), 'SELECT 1', 'CREATE UNIQUE INDEX uq_pacer_post_user ON pacer(post_id,user_id)');
PREPARE patch FROM @ddl;
EXECUTE patch;
DEALLOCATE PREPARE patch;
SET SESSION lock_wait_timeout=DEFAULT;
