# --- !Ups
ALTER TABLE inventory_import_history ADD COLUMN upload_id VARCHAR(36) NULL;
UPDATE inventory_import_history SET upload_id = CONCAT('legacy-', id);
CREATE INDEX inventory_history_upload ON inventory_import_history (trip_id, upload_id, id);

# --- !Downs
DROP INDEX inventory_history_upload ON inventory_import_history;
ALTER TABLE inventory_import_history DROP COLUMN upload_id;
