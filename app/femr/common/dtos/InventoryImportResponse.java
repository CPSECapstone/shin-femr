package femr.common.dtos;

import femr.common.models.InventoryImportChange;
import java.util.ArrayList;
import java.util.List;

/** Structured counts alongside the existing user-facing import summary. */
public class InventoryImportResponse extends ServiceResponse<String> {
    private final List<InventoryImportChange> changes = new ArrayList<>();
    public List<InventoryImportChange> getChanges() { return changes; }
    private final String uploadId;
    public InventoryImportResponse() { this(java.util.UUID.randomUUID().toString()); }
    public InventoryImportResponse(String uploadId) { this.uploadId = uploadId; }
    public String getUploadId() { return uploadId; }
    private String addedDetails, updatedDetails;
    public String getAddedDetails() { return addedDetails; }
    public String getUpdatedDetails() { return updatedDetails; }
    public void setMedicationDetails(String added, String updated) { addedDetails = added; updatedDetails = updated; }
    private Integer added;
    private Integer updated;
    public Integer getAdded() { return added; }
    public Integer getUpdated() { return updated; }
    public void complete(int added, int updated) {
        this.added = added;
        this.updated = updated;
        setResponseObject("Import successful: " + added + " medication" + (added == 1 ? "" : "s")
                + " added and " + updated + " " + (updated == 1 ? "medication" : "medications") + " updated.");
    }
}
