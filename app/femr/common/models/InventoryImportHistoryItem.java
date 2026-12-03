package femr.common.models;

import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** A completed CSV submission, including the medications saved during that attempt. */
public class InventoryImportHistoryItem {
    private final String uploadedBy, filename;
    private final Timestamp uploadedAt;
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
