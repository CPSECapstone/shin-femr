# --- !Ups
ALTER TABLE inventory_import_history ADD COLUMN error_details TEXT NULL;

# --- !Downs
ALTER TABLE inventory_import_history DROP COLUMN error_details;
