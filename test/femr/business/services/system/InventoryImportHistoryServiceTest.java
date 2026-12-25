package femr.business.services.system;

import femr.common.dtos.CurrentUser;
import femr.common.dtos.InventoryImportResponse;
import femr.common.dtos.ServiceResponse;
import femr.common.models.InventoryImportHistoryItem;
import org.junit.*;
import play.db.Database;
import java.sql.*;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class InventoryImportHistoryServiceTest {
    private Database database;
    private InventoryImportHistoryService history;
    private CurrentUser user;
    private Connection keepAlive;
    private final Instant uploadedAt = Instant.parse("2026-11-12T12:30:00Z");

    @Before public void setup() throws Exception {
        String url = "jdbc:h2:mem:history" + System.nanoTime() + ";MODE=MySQL";
        keepAlive = DriverManager.getConnection(url);
        String migration = new String(Files.readAllBytes(Paths.get("conf/evolutions/default/129.sql")), StandardCharsets.UTF_8);
        String schema = migration.split("# --- !Downs")[0].replace("# --- !Ups", "")
                .replace("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4", "").trim();
        try (Statement statement = keepAlive.createStatement()) { statement.execute(schema); }
        String detailsMigration = new String(Files.readAllBytes(Paths.get("conf/evolutions/default/130.sql")), StandardCharsets.UTF_8);
        try (Statement statement = keepAlive.createStatement()) {
            statement.execute(detailsMigration.split("# --- !Downs")[0].replace("# --- !Ups", "").trim());
        }
        database = mock(Database.class);
        String successMigration = new String(Files.readAllBytes(Paths.get("conf/evolutions/default/131.sql")), StandardCharsets.UTF_8);
        try (Statement statement = keepAlive.createStatement()) {
            for (String sql : successMigration.split("# --- !Downs")[0].replace("# --- !Ups", "").split(";")) {
                if (!sql.trim().isEmpty()) statement.execute(sql.trim());
            }
        }
        String grouping = new String(Files.readAllBytes(Paths.get("conf/evolutions/default/132.sql")), StandardCharsets.UTF_8);
        try (Statement statement = keepAlive.createStatement()) {
            for (String sql : grouping.split("# --- !Downs")[0].replace("# --- !Ups", "").split(";")) {
                if (!sql.trim().isEmpty()) statement.execute(sql.trim());
            }
        }
        String changes = new String(Files.readAllBytes(Paths.get("conf/evolutions/default/134.sql")), StandardCharsets.UTF_8);
        try (Statement statement = keepAlive.createStatement()) {
            statement.execute(changes.split("# --- !Downs")[0].replace("# --- !Ups", "")
                    .replace("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4", "").trim());
            statement.execute("ALTER TABLE inventory_import_changes ADD COLUMN undo_result VARCHAR(16) NULL");
            statement.execute("CREATE TABLE medication_inventories(id INT PRIMARY KEY,mission_trip_id INT, medication_id INT,"
                    + "quantity_current INT,quantity_initial INT,timeAdded DATETIME,isDeleted DATETIME)");
            statement.execute("INSERT INTO medication_inventories VALUES (1,1,11,15,10,NULL,NULL),(2,1,12,8,8,NULL,NULL)");
        }
        when(database.getConnection()).thenAnswer(call -> DriverManager.getConnection(url));
        history = new InventoryImportHistoryService(database);
        user = mock(CurrentUser.class);
        when(user.getId()).thenReturn(7);
        when(user.getFirstName()).thenReturn("CSV");
        when(user.getLastName()).thenReturn("Tester");
    }
    @After public void cleanup() throws Exception { keepAlive.close(); }

    private long change(String file, Integer before, int after) throws Exception {
        try (Statement statement = keepAlive.createStatement()) {
            statement.executeUpdate("UPDATE medication_inventories SET quantity_current=" + after + " WHERE id=1");
        }
        InventoryImportResponse result = new InventoryImportResponse();
        result.complete(before == null ? 1 : 0, before == null ? 0 : 1);
        result.getChanges().add(new femr.common.models.InventoryImportChange(1, 11, "Demo", before, after, 10, null));
        history.record(1, user, file, uploadedAt, result);
        return history.list(1).get(0).getAttempts().stream().mapToLong(InventoryImportHistoryItem::getAttemptId).max().getAsLong();
    }

    private int scalar(String sql) throws Exception {
        try (Statement statement = keepAlive.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    @Test public void undoOnlySelectedMedicationAcrossFilesAndPreserveHistory() throws Exception {
        long first = change("a.csv", 10, 15);
        InventoryImportResponse mixed = new InventoryImportResponse();
        mixed.complete(1, 1);
        mixed.addError("3", "Missing quantity");
        mixed.getChanges().add(new femr.common.models.InventoryImportChange(2, 12, "Other", null, 8, 8, null));
        mixed.getChanges().add(new femr.common.models.InventoryImportChange(1, 11, "Demo", 15, 15, 10, null));
        history.record(1, user, "partial.csv", uploadedAt, mixed);
        long last = change("b.csv", 15, 25);
        assertTrue(history.undo(2, first, 1, last, 7).get().contains("no longer active"));
        assertTrue(history.undo(1, first, 1, first, 7).get().contains("latest import"));
        assertTrue(history.undo(1, first, 2, last, 7).isPresent());
        assertFalse(history.undo(1, first, 1, last, 7).isPresent());
        assertTrue(history.undo(1, first, 1, last, 7).get().contains("already undone"));
        assertEquals(10, scalar("SELECT quantity_current FROM medication_inventories WHERE id=1"));
        assertEquals(8, scalar("SELECT quantity_current FROM medication_inventories WHERE id=2 AND isDeleted IS NULL"));
        assertEquals(3, scalar("SELECT COUNT(*) FROM inventory_import_changes WHERE undone_by=7"));
        assertEquals(1, history.list(1).get(1).getUndoOptions().size());
        String restored = "Demo (Quantity returned to 10)";
        assertTrue(history.list(1).get(1).isUndone("Demo"));
        assertFalse(history.list(1).get(1).isUndone("Other"));
        assertFalse(history.list(1).get(1).isUndone("Demo 2"));
        assertEquals(restored, history.list(1).get(1).getUndone().get(0));
        assertEquals(restored, history.list(1).get(0).getUndone().get(0));
        try (Statement sql = keepAlive.createStatement()) {
            sql.executeUpdate("UPDATE inventory_import_changes SET undo_result=NULL");
        }
        assertEquals(restored, history.list(1).get(0).getUndone().get(0));
    }

    @Test public void undoAdditionSoftDeletesOnlyTheTripItem() throws Exception {
        long first = change("new.csv", null, 10);
        long last = change("new.csv", 10, 30);
        assertFalse(history.undo(1, first, 1, last, 7).isPresent());
        assertEquals(1, scalar("SELECT COUNT(*) FROM medication_inventories WHERE id=1 AND isDeleted IS NOT NULL"));
        assertEquals("Demo (Removed from inventory)", history.list(1).get(0).getAttempts().get(1).getUndone().get(0));
        assertTrue(history.list(1).get(0).getAttempts().get(0).isUndone("Demo"));
    }

    @Test public void interveningStockChangesBlockUndoWithoutPartialWrites() throws Exception {
        long first = change("a.csv", 10, 15);
        long last = change("b.csv", 12, 22);
        assertTrue(history.undo(1, first, 1, last, 7).get().contains("ended with 15, but the next started with 12"));
        assertEquals(22, scalar("SELECT quantity_current FROM medication_inventories WHERE id=1"));
        keepAlive.createStatement().executeUpdate("UPDATE medication_inventories SET quantity_current=20 WHERE id=1");
        assertEquals("The latest import left 22 in stock. The current quantity is 20.",
                history.undo(1, last, 1, last, 7).get());
        assertEquals(0, scalar("SELECT COUNT(*) FROM inventory_import_changes WHERE undone_at IS NOT NULL"));
    }

    @Test public void persistsCountsUploaderFilenameAndUploadTime() throws Exception {
        InventoryImportResponse result = new InventoryImportResponse();
        result.complete(2, 3);
        result.setMedicationDetails("Demo — quantity added: 67", "Existing — quantity added: 20");
        history.record(1, user, "C:/uploads/demo.csv", uploadedAt, result);
        InventoryImportHistoryItem item = new InventoryImportHistoryService(database).list(1).get(0);
        assertEquals("CSV Tester", item.getUploadedBy());
        assertEquals("demo.csv", item.getFilename());
        assertEquals("2026-11-12 12:30 UTC", item.getUploadedAt());
        assertTrue(item.getSuccessful());
        assertEquals("Demo — quantity added: 67", item.getAddedDetails());
        assertEquals("Existing — quantity added: 20", item.getUpdatedDetails());
        assertNull(item.getErrorDetails());
        assertEquals("Successful", item.getOutcome());
        assertEquals(Integer.valueOf(2), item.getAdded());
        assertEquals(Integer.valueOf(3), item.getUpdated());
    }
    @Test public void partialSubmissionKeepsSavedCounts() throws Exception {
        InventoryImportResponse result = new InventoryImportResponse();
        result.complete(2, 3);
        result.setMedicationDetails("New — quantity added: 5", "Existing — quantity added: 10");
        result.addError("import", "failed");
        history.record(1, user, "partial.csv", uploadedAt, result);
        InventoryImportHistoryItem item = history.list(1).get(0);
        assertFalse(item.getSuccessful());
        assertEquals("New — quantity added: 5", item.getAddedDetails());
        assertEquals("Existing — quantity added: 10", item.getUpdatedDetails());
        assertEquals("failed", item.getErrorDetails());
        assertEquals("Partially successful", item.getOutcome());
        assertEquals(Integer.valueOf(2), item.getAdded());
        assertEquals(Integer.valueOf(3), item.getUpdated());
    }
    @Test public void failureWithoutSavedCountsStaysFailed() throws Exception {
        ServiceResponse<String> result = new ServiceResponse<>();
        result.addError("import", "failed");
        history.record(1, user, null, uploadedAt, result);
        InventoryImportHistoryItem item = history.list(1).get(0);
        assertEquals("Failed", item.getOutcome());
        assertNull(item.getAdded());
        assertNull(item.getUpdated());
        assertEquals("No file selected", item.getFilename());
    }
    @Test public void zeroSavedMedicationsIsNotPartialSuccess() throws Exception {
        InventoryImportResponse result = new InventoryImportResponse();
        result.complete(0, 0);
        result.addError("import", "invalid rows");
        history.record(1, user, "invalid.csv", uploadedAt, result);
        InventoryImportHistoryItem item = history.list(1).get(0);
        assertEquals("Failed", item.getOutcome());
        assertEquals(Integer.valueOf(0), item.getAdded());
        assertEquals(Integer.valueOf(0), item.getUpdated());
    }
    @Test public void savesMultipleFailureReasonsAndSupportsOldEntries() throws Exception {
        ServiceResponse<String> result = new ServiceResponse<>();
        result.addError("row4", "Row 4 failed: Please enter a valid whole number.");
        result.addError("row5", "Row 5 failed: Duplicate medication names detected.");
        history.record(1, user, "errors.csv", uploadedAt, result);
        String details = history.list(1).get(0).getErrorDetails();
        assertTrue(details.contains("Row 4 failed: Quantity was not a valid whole number."));
        assertTrue(details.contains("Row 5 failed: Duplicate medication names detected."));
        try (Statement statement = keepAlive.createStatement()) {
            statement.executeUpdate("UPDATE inventory_import_history SET error_details=NULL");
        }
        assertNull(history.list(1).get(0).getErrorDetails());
    }
    @Test public void filenameCountsAllAttemptsUntilEviction() throws Exception {
        InventoryImportResponse first = new InventoryImportResponse();
        first.complete(0, 3);
        first.addError("5", "Row 5 failed: Quantity was missing.");
        history.record(1, user, "correct5.csv", uploadedAt, first);
        InventoryImportResponse retry = new InventoryImportResponse(first.getUploadId());
        retry.complete(1, 1);
        retry.setMedicationDetails("New", "Existing");
        history.record(1, user, "correct5.csv", uploadedAt, retry);
        try (PreparedStatement times = keepAlive.prepareStatement(
                "UPDATE inventory_import_history SET completed_at = CASE WHEN successful THEN ? ELSE ? END")) {
            times.setTimestamp(1, Timestamp.from(uploadedAt.plusSeconds(45)));
            times.setTimestamp(2, Timestamp.from(uploadedAt.plusSeconds(12)));
            times.executeUpdate();
        }
        assertEquals(1, history.list(1).size());
        InventoryImportHistoryItem item = history.list(1).get(0);
        assertEquals("Successful", item.getOutcome());
        assertEquals(Integer.valueOf(4), item.getUpdated());
        assertEquals(Integer.valueOf(1), item.getAdded());
        assertEquals("Partially successful", item.getAttempts().get(0).getOutcome());
        assertEquals("2026-11-12 12:30:12 UTC", item.getAttempts().get(0).getCompletedAt());
        assertEquals("2026-11-12 12:30:45 UTC", item.getAttempts().get(1).getCompletedAt());
        assertTrue(item.getAttempts().get(0).getErrorDetails().contains("Row 5"));
        assertEquals("New", item.getAttempts().get(1).getAddedDetails());
        assertEquals("Existing", item.getAttempts().get(1).getUpdatedDetails());
        assertTrue(history.recentNames(1).contains("correct5.csv"));
        assertTrue(history.recentNames(2).isEmpty());
        assertEquals(2, item.getAttempts().size());
        InventoryImportResponse repeat = new InventoryImportResponse();
        repeat.complete(0, 0);
        repeat.addError("row", "Quantity was missing.");
        history.record(1, user, "CORRECT5.csv", uploadedAt.plusSeconds(60), repeat);
        history.record(2, user, "correct5.csv", uploadedAt, repeat);
        assertEquals(1, history.list(2).get(0).getAttempts().size());
        assertEquals(1, history.list(1).size());
        item = history.list(1).get(0);
        assertEquals(3, item.getAttempts().size());
        assertEquals("Failed", item.getOutcome());
        assertEquals(Integer.valueOf(0), item.getAdded());
        assertEquals("Partially successful", item.getAttempts().get(0).getOutcome());
        assertEquals("Successful", item.getAttempts().get(1).getOutcome());
        assertEquals("Failed", item.getAttempts().get(2).getOutcome());
        for (int i = 0; i < 24; i++) history.record(1, user, "other" + i + ".csv", uploadedAt, new InventoryImportResponse());
        assertEquals(3, history.list(1).get(24).getAttempts().size());
        history.record(1, user, "next.csv", uploadedAt, new InventoryImportResponse());
        assertEquals(25, history.list(1).size());
        assertFalse(history.recentNames(1).stream().anyMatch(name -> name.equalsIgnoreCase("correct5.csv")));
        history.record(1, user, "correct5.csv", uploadedAt, new InventoryImportResponse());
        assertEquals(1, history.list(1).get(0).getAttempts().size());
    }

    @Test public void keepsOnlyLatest25PerTripInDatabase() throws Exception {
        ServiceResponse<String> result = new ServiceResponse<>();
        result.addError("import", "failed");
        history.record(2, user, "other.csv", uploadedAt, result);
        for (int i = 0; i < 27; i++) history.record(1, user, "file" + i + ".csv", uploadedAt, result);
        List<InventoryImportHistoryItem> first = history.list(1);
        assertEquals(25, first.size());
        assertEquals("file26.csv", first.get(0).getFilename());
        assertEquals("file2.csv", first.get(24).getFilename());
        assertEquals("other.csv", history.list(2).get(0).getFilename());
        try (Statement statement = keepAlive.createStatement();
             ResultSet count = statement.executeQuery("SELECT COUNT(*) FROM inventory_import_history WHERE trip_id=1")) {
            assertTrue(count.next());
            assertEquals(25, count.getInt(1));
        }
        assertTrue(history.list(3).isEmpty());
    }
}
