package femr.common.models;

import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Collections;

/** A completed CSV submission, including the medications saved during that attempt. */
public class InventoryImportHistoryItem {
    private long attemptId;
    private final java.util.List<UndoOption> undoOptions = new java.util.ArrayList<>();
    private final java.util.List<String> undone = new java.util.ArrayList<>();
    public long getAttemptId() { return attemptId; }
    public void setAttemptId(long value) { attemptId = value; }
    public List<UndoOption> getUndoOptions() { return undoOptions; }
    public List<String> getUndone() { return undone; }
    private final java.util.Set<String> undoneNames = new java.util.HashSet<>();
    public void addUndone(String name, String result) {
        undoneNames.add(name.replace('\n', ' ').replace('\r', ' '));
        undone.add(name + (result == null ? "" : "removed".equals(result)
                ? " (Removed from inventory)" : " (Quantity returned to " + result + ")"));
    }
    public boolean isUndone(String name) { return undoneNames.contains(name); }

    public static final class UndoOption {
        private final int inventoryId;
        private final long latest;
        private final String description;
        public UndoOption(int inventoryId, long latest, String description) {
            this.inventoryId = inventoryId;
            this.latest = latest;
            this.description = description;
        }
        public int getInventoryId() { return inventoryId; }
        public long getLatest() { return latest; }
        public String getDescription() { return description; }
    }
    private List<InventoryImportHistoryItem> attempts;
    public List<InventoryImportHistoryItem> getAttempts() {
        return attempts == null ? Collections.singletonList(this) : attempts;
    }
    public static InventoryImportHistoryItem summarize(List<InventoryImportHistoryItem> attempts,
                                                       List<InventoryImportHistoryItem> allAttempts) {
        if (allAttempts.size() == 1) return allAttempts.get(0);
        InventoryImportHistoryItem first = attempts.get(0);
        InventoryImportHistoryItem last = attempts.get(attempts.size() - 1);
        Integer totalAdded = null, totalUpdated = null;
        for (InventoryImportHistoryItem attempt : attempts) {
            if (attempt.added != null) totalAdded = (totalAdded == null ? 0 : totalAdded) + attempt.added;
            if (attempt.updated != null) totalUpdated = (totalUpdated == null ? 0 : totalUpdated) + attempt.updated;
        }
        InventoryImportHistoryItem summary = new InventoryImportHistoryItem(first.uploadedBy, first.filename,
                first.uploadedAt, last.successful, totalAdded, totalUpdated);
        summary.attempts = Collections.unmodifiableList(allAttempts);
        return summary;
    }
    private final String uploadedBy, filename;
    private final Timestamp uploadedAt;
    private final Timestamp completedAt;
    public long getUploadedMillis() { return uploadedAt.getTime(); }
    public Long getCompletedMillis() { return completedAt == null ? null : completedAt.getTime(); }
    private static final DateTimeFormatter ATTEMPT_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);
    public String getCompletedAt() {
        return completedAt == null ? null : ATTEMPT_TIME.format(completedAt.toInstant());
    }
    private final boolean successful;
    private final Integer added, updated;
    private final String errorDetails;
    private final String addedDetails, updatedDetails;
    public String getAddedDetails() { return addedDetails; }
    public String getUpdatedDetails() { return updatedDetails; }
    public InventoryImportHistoryItem(String uploadedBy, String filename, Timestamp uploadedAt,
                                      boolean successful, Integer added, Integer updated) {
        this(uploadedBy, filename, uploadedAt, successful, added, updated, null);
    }
    public InventoryImportHistoryItem(String uploadedBy, String filename, Timestamp uploadedAt,
                                      boolean successful, Integer added, Integer updated, String errorDetails) {
        this(uploadedBy, filename, uploadedAt, successful, added, updated, errorDetails, null, null);
    }
    public InventoryImportHistoryItem(String uploadedBy, String filename, Timestamp uploadedAt,
                                      boolean successful, Integer added, Integer updated, String errorDetails,
                                      String addedDetails, String updatedDetails) {
        this(uploadedBy, filename, uploadedAt, successful, added, updated, errorDetails, addedDetails, updatedDetails, null);
    }
    public InventoryImportHistoryItem(String uploadedBy, String filename, Timestamp uploadedAt,
                                      boolean successful, Integer added, Integer updated, String errorDetails,
                                      String addedDetails, String updatedDetails, Timestamp completedAt) {
        this.completedAt = completedAt;
        this.uploadedBy = uploadedBy; this.filename = filename; this.uploadedAt = uploadedAt;
        this.successful = successful; this.added = added; this.updated = updated;
        this.errorDetails = errorDetails;
        this.addedDetails = addedDetails;
        this.updatedDetails = updatedDetails;
    }
    public String getErrorDetails() {
        if (errorDetails == null) return null;
        // Show previously recorded row messages in the same past tense as new submissions.
        return errorDetails
                .replace("failed: Medication name is required.", "failed: Medication name was missing.")
                .replace("failed: Please enter a valid whole number.", "failed: Quantity was not a valid whole number.")
                .replace("failed: Duplicate medication names detected. Combine these rows or give each medication a different name.", "failed: Duplicate medication names were detected.")
                .replace("failed: Could not save this medication to the inventory. Try again.", "failed: Medication could not be saved to the inventory.");
    }
    public String getUploadedBy() { return uploadedBy; }
    public String getFilename() { return filename; }
    public String getUploadedAt() {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
                .withZone(ZoneOffset.UTC).format(uploadedAt.toInstant());
    }
    public boolean getSuccessful() { return successful; }
    public String getOutcome() {
        if (successful) return "Successful";
        if ((added != null && added > 0) || (updated != null && updated > 0)) return "Partially successful";
        return "Failed";
    }
    public Integer getAdded() { return added; }
    public Integer getUpdated() { return updated; }
}
