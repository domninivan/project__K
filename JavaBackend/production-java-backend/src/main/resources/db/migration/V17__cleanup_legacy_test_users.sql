-- Remove only legacy integration-test accounts, never business history.
-- A UUID alone, a role alone, or the default name alone is not sufficient.
DELETE FROM app_user u
WHERE u.full_name = 'New User'
  AND u.role IN ('SHOP_MANAGER', 'WORKER', 'REPORTING')
  AND u.username ~ ('^' || u.role || '-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$')
  AND NOT EXISTS (SELECT 1 FROM production_order o WHERE o.manager_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM manager_notification n WHERE n.manager_id = u.id);
