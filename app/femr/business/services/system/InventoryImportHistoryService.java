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
                     + "successful,medications_added,medications_updated,error_details,added_details,updated_details) VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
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
            statement.executeUpdate();
            trimHistory(connection, tripId);
        }
    }

    public List<InventoryImportHistoryItem> list(int tripId) throws SQLException {
        List<InventoryImportHistoryItem> items = new ArrayList<>();
        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT uploaded_by,filename,uploaded_at,successful,medications_added,medications_updated,error_details,added_details,updated_details "
                     + "FROM inventory_import_history WHERE trip_id=? ORDER BY id DESC LIMIT ?")) {
            statement.setInt(1, tripId);
            statement.setInt(2, HISTORY_LIMIT);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) items.add(new InventoryImportHistoryItem(
                        rows.getString(1), rows.getString(2), rows.getTimestamp(3), rows.getBoolean(4),
                        (Integer) rows.getObject(5), (Integer) rows.getObject(6), rows.getString(7), rows.getString(8), rows.getString(9)));
            }
        }
        return items;
    }

    private void trimHistory(Connection connection, int tripId) throws SQLException {
        Long cutoff = null;
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT id FROM inventory_import_history WHERE trip_id=? ORDER BY id DESC LIMIT 1 OFFSET ?")) {
            query.setInt(1, tripId);
            query.setInt(2, HISTORY_LIMIT);
            try (ResultSet rows = query.executeQuery()) {
                if (rows.next()) cutoff = rows.getLong(1);
            }
        }
        if (cutoff != null) {
            try (PreparedStatement delete = connection.prepareStatement(
                    "DELETE FROM inventory_import_history WHERE trip_id=? AND id<=?")) {
                delete.setInt(1, tripId);
                delete.setLong(2, cutoff);
                delete.executeUpdate();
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
