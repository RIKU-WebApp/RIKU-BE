-- Each result is an aggregate count. Resolve conflicting histories before creating unique indexes.
SELECT COUNT(*) AS duplicate_participant_pairs FROM (
    SELECT 1 FROM participant GROUP BY post_id,user_id HAVING COUNT(*)>1
) duplicates;
SELECT COUNT(*) AS duplicate_pacer_pairs FROM (
    SELECT 1 FROM pacer GROUP BY post_id,user_id HAVING COUNT(*)>1
) duplicates;
SELECT COUNT(*) AS duplicate_normalized_phones FROM (
    SELECT 1 FROM users WHERE NULLIF(REPLACE(phone,'-',''),'') IS NOT NULL
    GROUP BY REPLACE(phone,'-','') HAVING COUNT(*)>1
) duplicates;
SELECT COUNT(*) AS run_points_crossing_korean_months
FROM user_point u JOIN post p ON p.post_id=u.post_id
WHERE u.point_type IN ('ADD_FLASH_CREATE','ADD_FLASH_JOIN','ADD_REGULAR_JOIN','ADD_TRAINING_JOIN','ADD_EVENT_JOIN')
  AND EXTRACT(YEAR_MONTH FROM TIMESTAMPADD(HOUR,9,u.created_at)) <> EXTRACT(YEAR_MONTH FROM TIMESTAMPADD(HOUR,9,p.date));
SHOW INDEX FROM user_point;
SHOW INDEX FROM participant;
SHOW INDEX FROM pacer;
