package femr.business.services.system;

import com.google.inject.Inject;
import femr.common.dtos.CurrentUser;
import femr.common.dtos.InventoryImportResponse;
import femr.common.dtos.ServiceResponse;
import femr.common.models.InventoryImportHistoryItem;
import femr.common.models.InventoryImportChange;
import play.db.Database;
import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;

/** Persistence for import results, kept separate from the changing CSV parser. */
public class InventoryImportHistoryService {
    public static final int HISTORY_LIMIT = 25;
    private final Database database;
    @Inject public InventoryImportHistoryService(Database database) { this.database = database; }

    public void record(int tripId, CurrentUser user, String filename, Instant uploadedAt,
                       ServiceResponse<String> result) throws SQLException {
        boolean successful = !result.hasErrors();
        InventoryImportResponse counts = result instanceof InventoryImportResponse
                ? (InventoryImportResponse) result : null;
        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO inventory_import_history (trip_id,user_id,uploaded_by,filename,uploaded_at,"
                     + "successful,medications_added,medications_updated,error_details,added_details,updated_details,upload_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            statement.setInt(1, tripId);
            statement.setInt(2, user.getId());
            statement.setString(3, limit(user.getFirstName() + " " + user.getLastName()));
            statement.setString(4, filename(filename));
            statement.setTimestamp(5, Timestamp.from(uploadedAt));
            statement.setBoolean(6, successful);
            statement.setObject(7, counts != null ? counts.getAdded() : null, Types.INTEGER);
            statement.setObject(8, counts != null ? counts.getUpdated() : null, Types.INTEGER);
            String details = successful ? null : String.join("\n", result.getErrors().values());
            if (details != null && details.length() > 15000) {
                details = details.substring(0, 15000) + "\nAdditional errors omitted.";
            }
            statement.setString(9, details);
            statement.setString(10, counts == null ? null : counts.getAddedDetails());
            statement.setString(11, counts == null ? null : counts.getUpdatedDetails());
            statement.setString(12, counts == null ? UUID.randomUUID().toString() : counts.getUploadId());
            connection.setAutoCommit(false);
            try {
                statement.executeUpdate();
                if (counts != null && !counts.getChanges().isEmpty()) {
                    try (ResultSet ids = statement.getGeneratedKeys()) {
                        if (!ids.next()) throw new SQLException("Missing import ID");
                        recordChanges(connection, tripId, ids.getLong(1), counts.getChanges());
                    }
                }
                trimHistory(connection, tripId);
                connection.commit();
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
        }
    }

    private void recordChanges(Connection db, int trip, long attempt, List<InventoryImportChange> changes) throws SQLException {
        // Only offer undo for confirmed writes with the expected inventory identity and stock.
        try (PreparedStatement insert = db.prepareStatement(
                "INSERT INTO inventory_import_changes (attempt_id,inventory_id,medication_id,medication_name,"
                + "quantity_before,quantity_after,initial_stock,previous_time,saved_time) "
                + "SELECT ?,id,medication_id,?,?,quantity_current,quantity_initial,?,timeAdded FROM medication_inventories "
                + "WHERE mission_trip_id=? AND id=? AND medication_id=? AND quantity_current=? AND quantity_initial=? AND isDeleted IS NULL")) {
            for (InventoryImportChange change : changes) {
                insert.setLong(1, attempt);
                insert.setString(2, change.name);
                insert.setObject(3, change.before, Types.INTEGER);
                insert.setTimestamp(4, change.previousTime);
                insert.setInt(5, trip);
                insert.setInt(6, change.inventoryId);
                insert.setInt(7, change.medicationId);
                insert.setInt(8, change.after);
                insert.setInt(9, change.initial);
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    public List<InventoryImportHistoryItem> list(int tripId) throws SQLException {
        Map<Long, InventoryImportHistoryItem> byId = new LinkedHashMap<>();
        Map<String, List<InventoryImportHistoryItem>> files = new LinkedHashMap<>();
        Map<String, String> latestIds = new LinkedHashMap<>();
        Map<String, List<InventoryImportHistoryItem>> latestUploads = new LinkedHashMap<>();
        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT uploaded_by,filename,uploaded_at,successful,medications_added,medications_updated,error_details,added_details,updated_details,upload_id,id,completed_at "
                     + "FROM inventory_import_history WHERE trip_id=? ORDER BY id DESC")) {
            statement.setInt(1, tripId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String key = rows.getString(10);
                    if (key == null) key = "legacy-" + rows.getLong(11);
                    InventoryImportHistoryItem attempt = new InventoryImportHistoryItem(
                        rows.getString(1), rows.getString(2), rows.getTimestamp(3), rows.getBoolean(4),
                        (Integer) rows.getObject(5), (Integer) rows.getObject(6), rows.getString(7), rows.getString(8), rows.getString(9),
                        rows.getTimestamp("completed_at"));
                    attempt.setAttemptId(rows.getLong("id"));
                    byId.put(attempt.getAttemptId(), attempt);
                    String name = attempt.getFilename().toLowerCase(Locale.ROOT);
                    files.computeIfAbsent(name, k -> new ArrayList<>()).add(attempt);
                    // Uploads can overlap. Keep submission order separate from the latest upload's totals.
                    latestIds.putIfAbsent(name, key);
                    if (key.equals(latestIds.get(name))) {
                        latestUploads.computeIfAbsent(name, k -> new ArrayList<>()).add(attempt);
                    }
                }
            }
        }
        loadUndoOptions(tripId, byId);
        List<InventoryImportHistoryItem> items = new ArrayList<>();
        for (String name : files.keySet()) {
            java.util.Collections.reverse(files.get(name));
            java.util.Collections.reverse(latestUploads.get(name));
            items.add(InventoryImportHistoryItem.summarize(latestUploads.get(name), files.get(name)));
            if (items.size() == HISTORY_LIMIT) break;
        }
        return items;
    }

    private void loadUndoOptions(int trip, Map<Long, InventoryImportHistoryItem> attempts) throws SQLException {
        Map<Integer, Long> latest = new LinkedHashMap<>();
        Map<Integer, Integer> later = new LinkedHashMap<>();
        // Earlier undo operations marked all affected rows with the same actor and timestamp.
        try (Connection db = database.getConnection();
             PreparedStatement query = db.prepareStatement(
                     "SELECT c.*, CASE WHEN c.undone_at IS NOT NULL AND c.undo_result IS NULL THEN "
                     + "(SELECT COALESCE(CAST(old.quantity_before AS CHAR(16)), 'removed') FROM inventory_import_changes old "
                     + "WHERE old.inventory_id=c.inventory_id AND old.undone_at=c.undone_at AND old.undone_by=c.undone_by "
                     + "AND old.undo_result IS NULL ORDER BY old.attempt_id LIMIT 1) ELSE c.undo_result END AS restored "
                     + "FROM inventory_import_changes c JOIN inventory_import_history h ON h.id=c.attempt_id "
                     + "WHERE h.trip_id=? ORDER BY c.attempt_id DESC,c.medication_name")) {
            query.setInt(1, trip);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    long id = rows.getLong("attempt_id");
                    InventoryImportHistoryItem attempt = attempts.get(id);
                    if (attempt == null) continue;
                    int inventory = rows.getInt("inventory_id");
                    String name = rows.getString("medication_name");
                    if (rows.getTimestamp("undone_at") != null) {
                        attempt.addUndone(name, rows.getString("restored"));
                        continue;
                    }
                    latest.putIfAbsent(inventory, id);
                    int count = later.getOrDefault(inventory, 0);
                    String action = rows.getObject("quantity_before") == null ? "remove from this trip"
                            : "restore quantity to " + rows.getInt("quantity_before");
                    attempt.getUndoOptions().add(new InventoryImportHistoryItem.UndoOption(inventory,
                            latest.get(inventory), name + " — " + action + " (" + count + " later "
                            + (count == 1 ? "change" : "changes") + ")"));
                    later.put(inventory, count + 1);
                }
            }
        }
    }

    /** Empty on success, otherwise a user-facing reason for rolling back. */
    public Optional<String> undo(int trip, long attempt, int inventory, long latest, int actor) throws SQLException {
        try (Connection db = database.getConnection()) {
            db.setAutoCommit(false);
            try {
                Optional<String> blocked = restore(db, trip, attempt, inventory, latest, actor);
                if (blocked.isPresent()) db.rollback(); else db.commit();
                return blocked;
            } catch (SQLException | RuntimeException error) {
                db.rollback();
                throw error;
            }
        }
    }

    private Optional<String> restore(Connection db, int trip, long attempt, int inventory, long latest, int actor) throws SQLException {
        int medication, initial, quantity;
        Timestamp time;
        try (PreparedStatement lock = db.prepareStatement("SELECT medication_id,quantity_initial,quantity_current,timeAdded "
                + "FROM medication_inventories WHERE mission_trip_id=? AND id=? AND isDeleted IS NULL FOR UPDATE")) {
            lock.setInt(1, trip);
            lock.setInt(2, inventory);
            try (ResultSet row = lock.executeQuery()) {
                if (!row.next()) return Optional.of("This medication is no longer active in this trip’s inventory.");
                medication = row.getInt(1);
                initial = row.getInt(2);
                quantity = row.getInt(3);
                time = row.getTimestamp(4);
            }
        }
        // Walk back through every active import, stopping on a manual adjustment, dispensing or missing link.
        boolean remove = false;
        long oldest = -1;
        int count = 0;
        try (PreparedStatement chain = db.prepareStatement("SELECT c.* FROM inventory_import_changes c "
                + "WHERE c.attempt_id IN (SELECT id FROM inventory_import_history WHERE trip_id=?) AND c.inventory_id=? "
                + "AND c.attempt_id>=? AND c.undone_at IS NULL ORDER BY c.attempt_id DESC FOR UPDATE")) {
            chain.setInt(1, trip);
            chain.setInt(2, inventory);
            chain.setLong(3, attempt);
            try (ResultSet rows = chain.executeQuery()) {
                while (rows.next()) {
                    oldest = rows.getLong("attempt_id");
                    if (count == 0 && oldest != latest)
                        return Optional.of("The latest import for this medication has changed. Refresh Import History to review it.");
                    if (remove || rows.getInt("medication_id") != medication)
                        return Optional.of("The inventory record no longer matches the imported medication.");
                    int expected = rows.getInt("quantity_after");
                    if (expected != quantity) {
                        if (count == 0) return Optional.of("The latest import left " + expected
                                + " in stock. The current quantity is " + quantity + ".");
                        return Optional.of("The quantity changed between imports. One import ended with "
                                + expected + ", but the next started with " + quantity + ".");
                    }
                    if (rows.getInt("initial_stock") != initial)
                        return Optional.of("The recorded initial quantity was " + rows.getInt("initial_stock")
                                + ". The inventory now lists an initial quantity of " + initial + ".");
                    if (!java.util.Objects.equals(time, rows.getTimestamp("saved_time")))
                        return Optional.of(count == 0 ? "The inventory timestamp changed after the latest import."
                                : "The inventory timestamps do not match between imports.");
                    quantity = rows.getInt("quantity_before");
                    remove = rows.wasNull();
                    time = rows.getTimestamp("previous_time");
                    count++;
                }
            }
        }
        if (count == 0 || oldest != attempt)
            return Optional.of("This change was already undone or is no longer in Import History.");
        try (PreparedStatement update = db.prepareStatement("UPDATE medication_inventories SET "
                + (remove ? "isDeleted=CURRENT_TIMESTAMP" : "quantity_current=?, timeAdded=?")
                + " WHERE id=? AND mission_trip_id=?");
             PreparedStatement mark = db.prepareStatement("UPDATE inventory_import_changes SET undone_at=CURRENT_TIMESTAMP,undone_by=?,undo_result=? "
                     + "WHERE inventory_id=? AND attempt_id>=? AND attempt_id<=? AND undone_at IS NULL")) {
            int index = 1;
            if (!remove) {
                update.setInt(index++, quantity);
                update.setTimestamp(index++, time);
            }
            update.setInt(index++, inventory);
            update.setInt(index, trip);
            update.executeUpdate();
            mark.setInt(1, actor);
            mark.setString(2, remove ? "removed" : Integer.toString(quantity));
            mark.setInt(3, inventory);
            mark.setLong(4, attempt);
            mark.setLong(5, latest);
            if (mark.executeUpdate() != count)
                return Optional.of("Import History changed during the undo. Refresh the page before trying again.");
            return Optional.empty();
        }
    }

    public List<String> recentNames(int tripId) throws SQLException {
        List<String> names = new ArrayList<>();
        try (Connection connection = database.getConnection();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT DISTINCT filename FROM inventory_import_history WHERE trip_id=?")) {
            query.setInt(1, tripId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) names.add(rows.getString(1));
            }
        }
        return names;
    }

    private void trimHistory(Connection connection, int tripId) throws SQLException {
        List<Long> expired = new ArrayList<>();
        Set<String> retained = new HashSet<>();
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT id,filename FROM inventory_import_history WHERE trip_id=? ORDER BY id DESC")) {
            query.setInt(1, tripId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    String name = rows.getString(2).toLowerCase(Locale.ROOT);
                    if (retained.size() < HISTORY_LIMIT) retained.add(name);
                    else if (!retained.contains(name)) expired.add(rows.getLong(1));
                }
            }
        }
        if (!expired.isEmpty()) {
            try (PreparedStatement delete = connection.prepareStatement(
                    "DELETE FROM inventory_import_history WHERE trip_id=? AND id=?")) {
                delete.setInt(1, tripId);
                for (Long id : expired) {
                    delete.setLong(2, id);
                    delete.addBatch();
                }
                delete.executeBatch();
            }
        }
    }

    private static String filename(String name) {
        if (name == null || name.trim().isEmpty()) return "No file selected";
        name = name.replace('\\', '/');
        return limit(name.substring(name.lastIndexOf('/') + 1));
    }
    private static String limit(String value) { return value.substring(0, Math.min(value.length(), 255)); }
}
