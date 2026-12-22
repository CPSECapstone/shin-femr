package femr.business.services.system;

import com.google.inject.Inject;
import femr.common.dtos.CurrentUser;
import femr.common.dtos.InventoryImportResponse;
import femr.common.dtos.ServiceResponse;
import femr.common.models.InventoryImportHistoryItem;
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
                     + "successful,medications_added,medications_updated,error_details,added_details,updated_details,upload_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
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
            statement.executeUpdate();
            trimHistory(connection, tripId);
        }
    }

    public List<InventoryImportHistoryItem> list(int tripId) throws SQLException {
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
        List<InventoryImportHistoryItem> items = new ArrayList<>();
        for (String name : files.keySet()) {
            java.util.Collections.reverse(files.get(name));
            java.util.Collections.reverse(latestUploads.get(name));
            items.add(InventoryImportHistoryItem.summarize(latestUploads.get(name), files.get(name)));
            if (items.size() == HISTORY_LIMIT) break;
        }
        return items;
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
