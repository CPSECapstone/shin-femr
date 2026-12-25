package femr.common.models;

import java.sql.Timestamp;

/** A null previous quantity means this import created the trip inventory row. */
public final class InventoryImportChange {
    public final int inventoryId, medicationId, after, initial;
    public final Integer before;
    public final String name;
    public final Timestamp previousTime;

    public InventoryImportChange(int inventoryId, int medicationId, String name, Integer before,
                                 int after, int initial, Timestamp previousTime) {
        this.inventoryId = inventoryId;
        this.medicationId = medicationId;
        this.name = name;
        this.before = before;
        this.after = after;
        this.initial = initial;
        this.previousTime = previousTime;
    }
}
