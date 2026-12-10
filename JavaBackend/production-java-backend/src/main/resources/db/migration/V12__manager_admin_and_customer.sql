ALTER TABLE app_user DROP CONSTRAINT app_user_role_check;
UPDATE app_user SET role='MANAGER' WHERE role='CLIENT';
ALTER TABLE app_user ADD CONSTRAINT app_user_role_check CHECK
 (role IN ('MANAGER','ADMIN','PLANNER','SHOP_MANAGER','WORKER','REPORTING'));
ALTER TABLE production_order RENAME COLUMN client_id TO manager_id;
ALTER INDEX idx_production_order_client_id RENAME TO idx_production_order_manager_id;
ALTER TABLE production_order
 ADD COLUMN customer_name VARCHAR(200),
 ADD COLUMN contact_person VARCHAR(200),
 ADD COLUMN customer_phone VARCHAR(50),
 ADD COLUMN customer_email VARCHAR(254),
 ADD CONSTRAINT production_order_customer_check CHECK (
  (customer_name IS NULL AND contact_person IS NULL AND customer_phone IS NULL AND customer_email IS NULL)
  OR (customer_name IS NOT NULL AND length(trim(customer_name))>0
   AND (NULLIF(trim(customer_phone),'') IS NOT NULL OR NULLIF(trim(customer_email),'') IS NOT NULL)));
