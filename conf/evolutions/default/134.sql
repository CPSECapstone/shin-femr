# --- !Ups
CREATE TABLE inventory_import_changes (
    attempt_id BIGINT NOT NULL,
    inventory_id INT NOT NULL,
    medication_id INT NOT NULL,
    medication_name TEXT NOT NULL,
    quantity_before INT NULL,
    quantity_after INT NOT NULL,
    initial_stock INT NOT NULL,
    previous_time DATETIME NULL,
    saved_time DATETIME NULL,
    undone_at DATETIME NULL,
    undone_by INT NULL,
    PRIMARY KEY (attempt_id, inventory_id),
    INDEX inventory_change_sequence (inventory_id, attempt_id),
    FOREIGN KEY (attempt_id) REFERENCES inventory_import_history(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

# --- !Downs
DROP TABLE inventory_import_changes;
