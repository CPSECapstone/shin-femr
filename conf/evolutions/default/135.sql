# --- !Ups
ALTER TABLE inventory_import_changes ADD COLUMN undo_result VARCHAR(16) NULL;

# --- !Downs
ALTER TABLE inventory_import_changes DROP COLUMN undo_result;
