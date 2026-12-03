# --- !Ups
ALTER TABLE inventory_import_history ADD COLUMN added_details MEDIUMTEXT NULL;
ALTER TABLE inventory_import_history ADD COLUMN updated_details MEDIUMTEXT NULL;

# --- !Downs
ALTER TABLE inventory_import_history DROP COLUMN updated_details;
ALTER TABLE inventory_import_history DROP COLUMN added_details;
