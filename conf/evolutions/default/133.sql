# --- !Ups
ALTER TABLE users ADD COLUMN display_preferences VARCHAR(1024) NULL;

# --- !Downs
ALTER TABLE users DROP COLUMN display_preferences;
