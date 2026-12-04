START TRANSACTION READ ONLY;
SELECT id,role_id,merchant_id FROM identity_db.sys_user WHERE is_enabled=1 AND is_deleted=0 AND id IN(1,2,3,4) ORDER BY id;
COMMIT;
