package femr.common.models;

import java.util.ArrayList;

public class CSVImportItem {
    private final ArrayList<InventoryImportChange> changes = new ArrayList<>();
    public ArrayList<InventoryImportChange> getChanges() { return changes; }
    private String addedDetails, updatedDetails;
    public String getAddedDetails() { return addedDetails; }
    public String getUpdatedDetails() { return updatedDetails; }
    public void setMedicationDetails(String added, String updated) { addedDetails = added; updatedDetails = updated; }
    private int medicationsAdded, medicationsUpdated;
    public int getMedicationsAdded() { return medicationsAdded; }
    public int getMedicationsUpdated() { return medicationsUpdated; }
    public void setMedicationCounts(int added, int updated) { medicationsAdded = added; medicationsUpdated = updated; }
    private long numberOfRowsAdded;
    private ArrayList<CSVImportRowItem> csvImportRowItems;
    private ArrayList<String> csvFormatErrors;

    public CSVImportItem() {
        this.numberOfRowsAdded = 0;
        this.csvImportRowItems = new ArrayList<>();
        this.csvFormatErrors = new ArrayList<>();
    }

    public void setNumberOfRowsAdded(long numberOfRowsAdded) {
        this.numberOfRowsAdded = numberOfRowsAdded;
    }

    public long getNumberOfRowsAdded() {
        return this.numberOfRowsAdded;
    }

    public void setCSVImportRowItems(ArrayList<CSVImportRowItem> csvImportRowItems) {
        // Null-check guard
        if (csvImportRowItems == null) {
            return;
        }
        this.csvImportRowItems = csvImportRowItems;
    }

    public ArrayList<CSVImportRowItem> getCSVImportRowItems() {
        return this.csvImportRowItems;
    }

    public void setCSVFormatErrors(ArrayList<String> csvFormatErrors) {
        // Null-check guard
        if (csvFormatErrors == null) {
            return;
        }
        this.csvFormatErrors = csvFormatErrors;
    }

    public ArrayList<String> getCSVFormatErrors() {
        return this.csvFormatErrors;
    }
}
