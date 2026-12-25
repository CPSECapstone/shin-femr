/*
     fEMR - fast Electronic Medical Records
     Copyright (C) 2014  Team fEMR

     fEMR is free software: you can redistribute it and/or modify
     it under the terms of the GNU General Public License as published by
     the Free Software Foundation, either version 3 of the License, or
     (at your option) any later version.

     fEMR is distributed in the hope that it will be useful,
     but WITHOUT ANY WARRANTY; without even the implied warranty of
     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
     GNU General Public License for more details.

     You should have received a copy of the GNU General Public License
     along with fEMR.  If not, see <http://www.gnu.org/licenses/>. If
     you have any questions, contact <info@teamfemr.org>.
*/
package femr.business.services.system;

import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.name.Named;
import femr.business.services.core.IInventoryService;
import femr.common.IItemModelMapper;
import femr.common.dtos.CurrentUser;
import femr.common.dtos.ServiceResponse;
import femr.common.dtos.InventoryImportResponse;
import femr.common.models.*;
import femr.data.IDataModelMapper;
import femr.data.daos.core.*;
import femr.data.models.core.*;
import femr.data.models.mysql.BurnRate;
import femr.util.calculations.dateUtils;
import femr.util.stringhelpers.CSVParserWrapper;
import femr.util.stringhelpers.CSVWriterGson;
import femr.util.stringhelpers.GsonFlattener;
import org.apache.commons.csv.CSVRecord;
import org.ejml.simple.SimpleMatrix;
import org.joda.time.DateTime;
import play.Logger;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public class InventoryService implements IInventoryService {

    private final IMedicationRepository medicationRepository;
    private final IUserRepository userRepository;
    private IDataModelMapper dataModelMapper;
    private final IItemModelMapper itemModelMapper;
    private final IBurnRateRepository burnRateRepository;
    private final IPrescriptionRepository prescriptionRepository;
    private final ICSVImportCacheRepository csvImportCacheRepository;

    @Inject
    public InventoryService(IMedicationRepository medicationRepository,
                            IUserRepository userRepository,
                            IDataModelMapper dataModelMapper,
                            @Named("identified") IItemModelMapper itemModelMapper,
                            IBurnRateRepository burnRateRepository,
                            IPrescriptionRepository prescriptionRepository,
                            ICSVImportCacheRepository csvImportCacheRepository
    ) {

        this.burnRateRepository = burnRateRepository;
        this.medicationRepository = medicationRepository;
        this.userRepository = userRepository;
        this.dataModelMapper = dataModelMapper;
        this.itemModelMapper = itemModelMapper;
        this.prescriptionRepository = prescriptionRepository;
        this.csvImportCacheRepository = csvImportCacheRepository;
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public ServiceResponse<List<MedicationItem>> retrieveMedicationInventorysByTripId(int tripId) {
        ServiceResponse<List<MedicationItem>> response = new ServiceResponse<>();

        List<? extends IMedicationInventory> medicationsInventory;
        try {
            medicationsInventory = medicationRepository.retrieveMedicationInventoriesByTripId(tripId, true);
        } catch (Exception ex) {
            response.addError("exception", ex.getMessage());
            return response;
        }

        List<MedicationItem> medicationItems = new ArrayList<>();

        for (IMedicationInventory m : medicationsInventory) {

            String name;
            if (m.getCreatedBy() == null) {
                name = "";
            } else {
                IUser user = userRepository.retrieveUserById(m.getCreatedBy());
                name = user.getLastName() + ", " + user.getFirstName();
            }

            String timeStamp;
            if (m.getTimeAdded() == null) {
                timeStamp = "";
            } else {
                timeStamp = dateUtils.convertTimeToString(m.getTimeAdded());
            }
            medicationItems.add(itemModelMapper.createMedicationItem(m.getMedication(), m.getQuantityCurrent(),
                    m.getQuantityInitial(), m.getIsDeleted(), timeStamp, name));
        }
        response.setResponseObject(medicationItems);

        return response;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ServiceResponse<MedicationItem> retrieveMedicationInventoryByMedicationIdAndTripId(int medicationId, int tripId) {
        ServiceResponse<MedicationItem> response = new ServiceResponse<>();

        try {

            IMedicationInventory medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId);
            MedicationItem medicationItem = itemModelMapper.createMedicationItem(medicationInventory.getMedication(), medicationInventory.getQuantityCurrent(), medicationInventory.getQuantityInitial(), medicationInventory.getIsDeleted(), null, null);
            response.setResponseObject(medicationItem);
        } catch (Exception ex) {

            Logger.error("Attempted and failed to execute retrieveMedicationInventoryByMedicationIdAndTripId(" + medicationId + "," + tripId + ") in InventoryService. Stack trace to follow.");
            ex.printStackTrace();
            response.addError("exception", ex.getMessage());
        }

        return response;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ServiceResponse<MedicationItem> setQuantityTotal(int medicationId, int tripId, int quantityTotal) {

        ServiceResponse<MedicationItem> response = new ServiceResponse<>();

        IMedicationInventory medicationInventory;
        MedicationItem medicationItem;
        try {

            medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId);
            medicationInventory.setQuantityInitial(quantityTotal);
            medicationInventory = medicationRepository.saveMedicationInventory(medicationInventory);
            medicationItem = itemModelMapper.createMedicationItem(medicationInventory.getMedication(), medicationInventory.getQuantityInitial(), medicationInventory.getQuantityCurrent(), null, null, null);

            response.setResponseObject(medicationItem);
        } catch (Exception ex) {

            response.addError("", ex.getMessage());
        }

        return response;
    }

    /**
     * @{inheritDoc}
     */
    @Override
    public ServiceResponse<Boolean> existsInventoryMedicationInTrip(int medicationId, int tripId) {
        ServiceResponse<Boolean> response = new ServiceResponse<>();
        IMedicationInventory medicationInventory;

        boolean existsInTrip = false;
        try {
            medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId);
            if (medicationInventory != null) {
                response.setResponseObject(new Boolean(true));
            } else {
                response.setResponseObject(new Boolean(false));
            }
        } catch (Exception ex) {
            response.addError("", ex.getMessage());
        }

        return response;

    }


    /**
     * {@inheritDoc}
     **/
    @Override
    public ServiceResponse<MedicationItem> setQuantityCurrent(int medicationId, int tripId, int newQuantity) {

        ServiceResponse<MedicationItem> response = new ServiceResponse<>();

        IMedicationInventory medicationInventory;
        MedicationItem medicationItem;
        try {
            //This should exist already, so no need to query for unique.
            medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId);
            medicationInventory.setQuantityCurrent(newQuantity);
            medicationInventory = medicationRepository.saveMedicationInventory(medicationInventory);
            medicationItem = itemModelMapper.createMedicationItem(medicationInventory.getMedication(), medicationInventory.getQuantityCurrent(), medicationInventory.getQuantityInitial(), null, null, null);

            response.setResponseObject(medicationItem);
        } catch (Exception ex) {
            response.addError("", ex.getMessage());
        }

        return response;

    }

    /**
     * {@inheritDoc}
     **/
    @Override
    public ServiceResponse<MedicationItem> createOrUpdateMedicationInventory(int medicationId, int tripId, int quantityCurrent, DateTime timeAdded, String createdBy) {
        ServiceResponse<MedicationItem> response = new ServiceResponse<>();

        IMedicationInventory medicationInventory;
        MedicationItem medicationItem;
        try {
            medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId);


            if (medicationInventory == null) {
                //If the medication is not in the inventory, then create it.
                //Assume new inventory medications have 0 current quantity and 0 total quantity.

                medicationInventory = dataModelMapper.createMedicationInventory(quantityCurrent, quantityCurrent, medicationId, tripId);

            } else {

                medicationInventory.setQuantityCurrent(medicationInventory.getQuantityCurrent() + quantityCurrent);
                medicationInventory.setTimeAdded(timeAdded);
            }
            medicationInventory = medicationRepository.saveMedicationInventory(medicationInventory);
            medicationItem = itemModelMapper.createMedicationItem(medicationInventory.getMedication(), medicationInventory.getQuantityInitial(), medicationInventory.getQuantityCurrent(), null, timeAdded == null ? null : timeAdded.toString(), createdBy);
            response.setResponseObject(medicationItem);
        } catch (Exception ex) {


            response.addError("", ex.getMessage());
        }

        return response;
    }


    /**
     * {@inheritDoc}
     **/
    @Override
    public ServiceResponse<MedicationItem> reAddInventoryMedication(int medicationId, int tripId) {
        return setDeletionStateOfInventoryMedication(medicationId, tripId, false);
    }

    /**
     * {@inheritDoc}
     **/
    @Override
    public ServiceResponse<MedicationItem> deleteInventoryMedication(int medicationId, int tripId) {
        return setDeletionStateOfInventoryMedication(medicationId, tripId, true);
    }

    private ServiceResponse<MedicationItem> setDeletionStateOfInventoryMedication(int medicationId, int tripId, boolean stateToSetTo) {
        ServiceResponse<MedicationItem> response = new ServiceResponse<>();

        IMedicationInventory medicationInventory;
        MedicationItem medicationItem;
        try {
            //This should exist already, so no need to query for unique.
            medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId);
            //Soft-delete of the medication from the formulary, then update the backend to reflect the change.
            if (stateToSetTo == true) {
                medicationInventory.setIsDeleted(DateTime.now());
            } else {
                medicationInventory.setIsDeleted(null);
            }
            medicationInventory = medicationRepository.saveMedicationInventory(medicationInventory);
            medicationItem = itemModelMapper.createMedicationItem(medicationInventory.getMedication(), medicationInventory.getQuantityCurrent(), medicationInventory.getQuantityInitial(), medicationInventory.getIsDeleted(), null, null);
            response.setResponseObject(medicationItem);

        } catch (Exception ex) {

            Logger.error("InventoryService-setDeletionStateOfInventoryMedication error while delete state of inventory medication", ex.getStackTrace(), ex);
            response.addError("", ex.getMessage());
        }

        return response;
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public ServiceResponse<MedicationItem> subtractFromQuantityCurrent(int medicationId, int tripId, int quantityToSubtract) {

        ServiceResponse<MedicationItem> response = new ServiceResponse<>();
        MedicationItem medicationItem = null;

        try {

            IMedicationInventory medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId);

            if (medicationInventory != null && medicationInventory.getMedication() != null) {

                int currentQuantity = 0;
                int totalQuantity = 0;

                medicationInventory.setQuantityCurrent(medicationInventory.getQuantityCurrent() - quantityToSubtract);
                medicationInventory = medicationRepository.saveMedicationInventory(medicationInventory);
                currentQuantity = medicationInventory.getQuantityCurrent();
                totalQuantity = medicationInventory.getQuantityInitial();

                medicationItem = itemModelMapper.createMedicationItem(medicationInventory.getMedication(), currentQuantity, totalQuantity, null, null, null);
            } else {
                Logger.error("InventoryService-subtractFromQuantityCurrent", "tried to search for medication inventory but got null", "medicationId: " + medicationId + "tripId: " + tripId);
            }
        } catch (Exception ex) {

            response.addError("", ex.getMessage());
        }
        response.setResponseObject(medicationItem);

        return response;
    }

    /**
     * {@inheritDoc}
     */

    @Override
    public ServiceResponse<String> exportCSV(int tripId) {


        List<? extends IMedicationInventory> medicationInventory = medicationRepository.retrieveMedicationInventoriesByTripId(tripId, false);


        // Convert result of query to a list to export
        List<InventoryExportItem> inventoryExport = new ArrayList<>();
        for (IMedicationInventory med : medicationInventory) {


            String name;
            if(med.getCreatedBy() == null) {
                name = "";
            } else {
                IUser user = userRepository.retrieveUserById(med.getCreatedBy());
                name = user.getLastName() + ", " + user.getFirstName();
            }


            String timeStamp;
            if(med.getTimeAdded() == null) {
                timeStamp = "";
            } else {
                timeStamp = dateUtils.convertTimeToString(med.getTimeAdded());
            }
            inventoryExport.add(new InventoryExportItem(itemModelMapper.createMedicationItem(
                    med.getMedication(), med.getQuantityCurrent(), med.getQuantityInitial(), med.getIsDeleted(),
                    timeStamp, name)));
        }


        // Convert export list to json
        Gson gson = new Gson();
        GsonFlattener parser = new GsonFlattener();
        List<Map<String, String>> flatJson = parser.parse(gson.toJsonTree(inventoryExport).getAsJsonArray());


        // Convert json to CSV
        CSVWriterGson writer = new CSVWriterGson();
        String csvString = writer.getAsCSV(flatJson, InventoryExportItem.getFieldOrder());


        ServiceResponse<String> response = new ServiceResponse<>();
        response.setResponseObject(csvString.toString());


        return response;
    }

    private boolean isMedicationValid(String medication) {
        return (medication != null && !medication.isEmpty());
    }

    private String quantityError(String quantity) {
        if (quantity == null || quantity.trim().isEmpty()) return "Quantity is required.";
        try {
            Integer.parseInt(quantity);
            return null;
        } catch (NumberFormatException ex) {
            return quantity.matches("[+]?[0-9]+")
                    ? "Quantity cannot exceed 2,147,483,647." : "Invalid quantity";
        }
    }

    @Override
    public ServiceResponse<CSVImportItem> parseCSV(Object file) {
        ServiceResponse<CSVImportItem> response = new ServiceResponse<>();

        long NUMBER_OF_ROWS_ADDED = 0; // Parse step adds no rows to the formulary
        String ROW_SUBMIT_ERROR = null; // Parse set adds no rows to the formulary, thus submit errors should be null by default
        ArrayList<CSVImportRowItem> csvImportRowItemsArrayList = new ArrayList<>();
        ArrayList<String> csvFormatErrorsArrayList = new ArrayList<>();

        // Clear the old cache of values
        csvImportCacheRepository.clearCache();

        File myObj = (File) file;
        try (Reader reader = Files.newBufferedReader(myObj.toPath(), StandardCharsets.UTF_8)) {
            String[] expectedHeaders = new String[] {"Medication", "Quantity"};
            List<CSVRecord> records = CSVParserWrapper.parse(reader, expectedHeaders);

            for (CSVRecord record : records) {
                // Create the medication cell item
                String medicationValue = record.get("Medication");
                String medicationCellError = null;
                if (!isMedicationValid(medicationValue)) {
                    medicationCellError = "Invalid medication";
                }
                CSVImportCellItem medicationCellItem = itemModelMapper.createCSVImportCellItem(medicationValue, medicationCellError);

                // Create the quantity cell item
                String quantityValue = record.get("Quantity");
                String quantityCellError = quantityError(quantityValue);
                CSVImportCellItem quantityCellItem = itemModelMapper.createCSVImportCellItem(quantityValue, quantityCellError);

                // Create the row item
                long recordNumber = record.getRecordNumber();
                CSVImportRowItem rowItem = itemModelMapper.createCSVImportRowItem(
                        recordNumber,
                        medicationCellItem,
                        quantityCellItem,
                        ROW_SUBMIT_ERROR
                );
                csvImportRowItemsArrayList.add(rowItem);
            }
        } catch (IOException ex) {
            // Any IOException's caught will come from the parsing step, highlight them as format errors
            csvFormatErrorsArrayList.add(ex.getMessage());
        }

        Map<String, Integer> nameCounts = new HashMap<>();
        for (CSVImportRowItem row : csvImportRowItemsArrayList) {
            String name = row.getMedicationCellItem().getValue();
            nameCounts.put(name, nameCounts.getOrDefault(name, 0) + 1);
        }
        for (CSVImportRowItem row : csvImportRowItemsArrayList) {
            String name = row.getMedicationCellItem().getValue();
            if (isMedicationValid(name) && nameCounts.get(name) > 1) {
                row.getMedicationCellItem().setCellError(DUPLICATE_MEDICATION_ERROR);
            }
        }
        // Cache the representations for each parsed row
        csvImportCacheRepository.setCache(csvImportRowItemsArrayList);

        // Final response object creation
        ArrayList<CSVImportRowItem> csvImportRowItemsClientCopy = new ArrayList<>(csvImportRowItemsArrayList);
        ArrayList<String> csvFormatErrorsClientCopy = new ArrayList<>(csvFormatErrorsArrayList);
        CSVImportItem csvImportItem = itemModelMapper.createCSVImportItem(
                NUMBER_OF_ROWS_ADDED,
                csvImportRowItemsClientCopy,
                csvFormatErrorsClientCopy
        );
        response.setResponseObject(csvImportItem);

        return response;
    }

    private static final String DUPLICATE_MEDICATION_ERROR =
            "Duplicate medication names detected. Combine these rows or give each medication a different name.";

    @Override
    public ServiceResponse<CSVImportItem> submitCSV(int tripId, CurrentUser currentUser, CSVSubmitItem csvSubmitItem) {
        ServiceResponse<CSVImportItem> response = new ServiceResponse<>();

        long numberOfRowsAdded = 0;
        Set<Integer> added = new HashSet<>(), updated = new HashSet<>();
        List<String> addedDetails = new ArrayList<>(), updatedDetails = new ArrayList<>();
        List<InventoryImportChange> changes = new ArrayList<>();
        ArrayList<String> CSV_FORMAT_ERRORS = new ArrayList<>(); // No parsing during submit, thus this will stay empty
        HashMap<Long, CSVSubmitEditItem> edits = csvSubmitItem.getEdits();
        HashSet<Long> deletions = csvSubmitItem.getDeletions();
        List<? extends IMedicationInventory> existentMedicationInventory = medicationRepository.retrieveMedicationInventoriesByTripId(tripId, false);
        String createdBy = String.format("%s, %s", currentUser.getLastName(), currentUser.getFirstName());
        Map<String, IMedicationInventory> iMedicationInventoryByFullname = new HashMap<>();
        ArrayList<CSVImportRowItem> csvImportRowItemsRemainingArrayList = new ArrayList<>();

        for (IMedicationInventory med : existentMedicationInventory) {
            MedicationItem medHelper = itemModelMapper.createMedicationItem(med.getMedication(), 0, 0, null, null, null);
            // Full names of medications without ingredients or a form end in a space, but the parser trims all additional whitespace
            iMedicationInventoryByFullname.put(medHelper.getFullName().trim(), med);
        }

        // Count final names before saving anything, including edits and excluding removed rows.
        Map<String, Integer> nameCounts = new HashMap<>();
        for (CSVImportRowItem row : csvImportCacheRepository.getCache()) {
            if (deletions.contains(row.getRecordNumber())) continue;
            CSVSubmitEditItem edit = edits.get(row.getRecordNumber());
            String name = edit != null && edit.getMedication() != null
                    ? edit.getMedication() : row.getMedicationCellItem().getValue();
            nameCounts.put(name, nameCounts.getOrDefault(name, 0) + 1);
        }
        for (CSVImportRowItem rowItem : csvImportCacheRepository.getCache()) {
            long recordNumber = rowItem.getRecordNumber();
            if (deletions.contains(recordNumber)) {
                continue;
            }

            CSVImportCellItem medicationCellItem = rowItem.getMedicationCellItem();
            CSVImportCellItem quantityCellItem = rowItem.getQuantityCellItem();

            // If edits are present, update the cached value(s)
            if (edits.containsKey(recordNumber)) {
                CSVSubmitEditItem csvSubmitEditItem = edits.get(recordNumber);

                // Update the medication if the value is not null
                String medicationValueEdit = csvSubmitEditItem.getMedication();
                if (medicationValueEdit != null) {
                    String medicationCellError = null;
                    if (!isMedicationValid(medicationValueEdit)) {
                        medicationCellError = "Invalid medication";
                    }
                    medicationCellItem.setValue(medicationValueEdit);
                    medicationCellItem.setCellError(medicationCellError);
                }

                // Update the quantity if the value is not null
                String quantityValueEdit = csvSubmitEditItem.getQuantity();
                if (quantityValueEdit != null) {
                    quantityCellItem.setValue(quantityValueEdit);
                }
            }

            // Recheck even unchanged names so removing/renaming another row clears stale duplicate errors.
            String finalName = medicationCellItem.getValue();
            medicationCellItem.setCellError(!isMedicationValid(finalName) ? "Invalid medication"
                    : nameCounts.getOrDefault(finalName, 0) > 1 ? DUPLICATE_MEDICATION_ERROR : null);
            // A name edit alone can change whether a negative adjustment is allowed.
            String value = quantityCellItem.getValue();
            String error = quantityError(value);
            IMedicationInventory entry = iMedicationInventoryByFullname.get(finalName);
            int quantityBefore = entry == null ? 0 : entry.getQuantityCurrent();
            int quantity = error == null ? Integer.parseInt(value) : 0;
            if (quantity < 0 && isMedicationValid(finalName)) {
                if (entry == null) {
                    error = "This medication does not exist in the inventory. Please enter a non-negative quantity.";
                } else if ((long) quantityBefore + quantity < 0) {
                    error = "Quantity cannot reduce inventory below zero. Current inventory: " + quantityBefore;
                }
            }
            quantityCellItem.setCellError(error);
            // Validate there are no issues with the medication and quantity values before proceeding
            if (medicationCellItem.getCellError() != null || quantityCellItem.getCellError() != null) {
                rowItem.setRowSubmitError(null);
                csvImportRowItemsRemainingArrayList.add(rowItem);
                continue;
            }

            String medication = medicationCellItem.getValue();

            // TODO: Currently, if the medication name isn't an exact match, create a new entry. May want to update this later
            boolean entryExists = (entry != null);
            java.sql.Timestamp previousTime = entryExists && entry.getTimeAdded() != null
                    ? new java.sql.Timestamp(entry.getTimeAdded().getMillis()) : null;
            int medicationId = entryExists
                    ? entry.getMedication().getId()
                    : medicationRepository.createNewMedication(medication).getId();
            DateTime timeAdded = entryExists
                    ? quantity != 0
                    ? DateTime.now()
                    : entry.getTimeAdded()
                    : DateTime.now();

            ServiceResponse<MedicationItem> medicationItemServiceResponse;
            medicationItemServiceResponse = createOrUpdateMedicationInventory(
                    medicationId,
                    tripId,
                    quantity,
                    timeAdded,
                    createdBy
            );
            if (medicationItemServiceResponse.hasErrors()) {
                rowItem.setRowSubmitError(String.valueOf((medicationItemServiceResponse.getErrors().values())));
                csvImportRowItemsRemainingArrayList.add(rowItem);
                continue;
            } else if (!entryExists) {
                // Key by the CSV text so later rows with the same name update this entry instead of creating a duplicate medication
                iMedicationInventoryByFullname.put(
                        medication,
                        medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId)
                );
            }
            if (!entryExists) added.add(medicationId);
            else if (!added.contains(medicationId)) updated.add(medicationId);
            IMedicationInventory saved = iMedicationInventoryByFullname.get(medication);
            if (saved != null && saved.getId() > 0 && saved.getQuantityInitial() != null) {
                changes.add(new InventoryImportChange(saved.getId(), medicationId, medication,
                        entryExists ? quantityBefore : null, quantityBefore + quantity,
                        saved.getQuantityInitial(), previousTime));
            }
            String savedDetail = medication.replace('\n', ' ').replace('\r', ' ')
                    + " — quantity added: " + quantity;
            if (!entryExists) addedDetails.add(savedDetail);
            else updatedDetails.add(savedDetail + " (before: " + quantityBefore
                    + ", after: " + ((long) quantityBefore + quantity) + ")");
            numberOfRowsAdded++;
        }

        // Cache the remaining rows that have yet to be submitted
        csvImportCacheRepository.setCache(csvImportRowItemsRemainingArrayList);

        // Final response object creation
        ArrayList<CSVImportRowItem> csvImportRowItemsClientCopy = new ArrayList<>(csvImportRowItemsRemainingArrayList);
        CSVImportItem csvImportItem = itemModelMapper.createCSVImportItem(
                numberOfRowsAdded,
                csvImportRowItemsClientCopy,
                CSV_FORMAT_ERRORS
        );
        csvImportItem.getChanges().addAll(changes);
        csvImportItem.setMedicationCounts(added.size(), updated.size());
        csvImportItem.setMedicationDetails(String.join("\n", addedDetails), String.join("\n", updatedDetails));
        response.setResponseObject(csvImportItem);

        return response;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ServiceResponse<String> importCSV(int tripId, Object file, CurrentUser currentUser) {

        InventoryImportResponse response = new InventoryImportResponse();
        Set<Integer> added = new HashSet<>();
        Set<Integer> updated = new HashSet<>();
        List<? extends IMedicationInventory> existentMedicationInventory = medicationRepository.retrieveMedicationInventoriesByTripId(tripId, false);
        Map<String, IMedicationInventory> iMedicationInventoryByFullname = new HashMap<>();
        String createdBy = String.format("%s, %s", currentUser.getLastName(), currentUser.getFirstName());
        File myObj = (File) file;

        try (Reader reader = Files.newBufferedReader(myObj.toPath(), StandardCharsets.UTF_8)) {
            String[] expectedHeaders = new String[] {"Medication", "Quantity"};
            List<CSVRecord> records = CSVParserWrapper.parse(reader, expectedHeaders);

            for (IMedicationInventory med : existentMedicationInventory) {
                MedicationItem medHelper = itemModelMapper.createMedicationItem(med.getMedication(), 0, 0, null, null, null);
                // Full names of medications without ingredients or a form end in a space, but the parser trims all additional whitespace
                iMedicationInventoryByFullname.put(medHelper.getFullName().trim(), med);
            }

            for (CSVRecord record : records) {
                try {
                    String medication = record.get("Medication");
                    int quantity = Integer.parseInt(record.get("Quantity"));

                    // TODO: Currently, if the medication name isn't an exact match, create a new entry. May want to update this later
                    IMedicationInventory entry = iMedicationInventoryByFullname.get(medication);
                    boolean entryExists = (entry != null);
                    int medicationId = entryExists
                            ? entry.getMedication().getId()
                            : medicationRepository.createNewMedication(medication).getId();
                    DateTime timeAdded = entryExists
                            ? quantity != 0
                                ? DateTime.now()
                                : entry.getTimeAdded()
                            : DateTime.now();

                    ServiceResponse<MedicationItem> medicationItemServiceResponse;
                    medicationItemServiceResponse = createOrUpdateMedicationInventory(
                            medicationId,
                            tripId,
                            quantity,
                            timeAdded,
                            createdBy
                    );
                    if (medicationItemServiceResponse.hasErrors()) {
                        // TODO: Regroup on how to deal with errors for creating/updating the inventory
                        response.addError("", String.valueOf((medicationItemServiceResponse.getErrors().values())));
                    } else {
                        if (!entryExists) added.add(medicationId);
                        else if (!added.contains(medicationId)) updated.add(medicationId);
                        if (!entryExists) {
                            // Later rows with this name update the same medication.
                            iMedicationInventoryByFullname.put(
                                    medication,
                                    medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(medicationId, tripId)
                            );
                        }
                    }
                } catch (NumberFormatException ex) {
                    // TODO: Update the field of the error to be the row number (may have to update loop to standard for)
                    response.addError("", ex.getMessage());
                }
            }
        } catch (IOException ex) {
            response.addError("", ex.getMessage());
        }

        if (!response.hasErrors()) response.complete(added.size(), updated.size());
        return response;
    }

    public int sum(int[] arr){
        return Arrays.stream(arr).sum();
    }

    public Long sumL(Long[] arr){
        Long all = 0L;
        for (int i = 0; i<arr.length;i++){
            all=Long.sum(all,arr[i]);
        }
        return all;
    }

    public Long[] piL(Long[] x, Long[] y){
        Long[] pi = new Long[x.length];
        for (int i = 0; i < x.length; i++) {
            pi[i] = x[i] * y[i];
        }
        return pi;
    }

    public Long[] power(int[] arr, int deg){
        Long[] po = new Long[arr.length];
        for (int i = 0; i<arr.length;i++){
            po[i] = (long) Math.pow(arr[i],deg);
        }
        return po;
    }

    @Override
    public IBurnRate callPredictor(int medId, int tripId) {

        // Initiate burn-rate
        BurnRate burnRate = (BurnRate) burnRateRepository.retrieveBurnRateByMedIdAndTripId(medId, tripId);
        if (burnRate == null)
            burnRate = (BurnRate) burnRateRepository.createBurnRate(medId, null, DateTime.now(), tripId);

        // Check Time slot passed
        DateTime currentTime = DateTime.now();
        DateTime startDT = new DateTime(currentTime.getMillis() - (7 * 3 * 24 * 3600000L));
        Long timeSlot = 24L;
        Long diffTime = timeSlot*7*3;
        Long countTS = diffTime / timeSlot; // Count of Time slots passed

        // If we are in new time slot
        if (countTS >= 1L) {

            int[] arrPP = new int[countTS.intValue()]; // X
            Long[] arrTS = new Long[countTS.intValue()]; // Y

            for (int c = 0; c < countTS; c++) {

                List<? extends IPatientPrescription> listPP = prescriptionRepository.retrieveAllPrescriptionsByMedicationId(
                        medId, new DateTime(Long.sum(startDT.getMillis(), c * timeSlot*3600000L))
                        , new DateTime(Long.sum(startDT.getMillis(), (c + 1) * timeSlot*3600000L)));

                int quantity = 0; // Accumulated quantity
                for (IPatientPrescription pp : listPP) {
                    quantity += pp.getAmount();
                }

                arrPP[c] = quantity;
                arrTS[c] = Long.sum(startDT.getMillis()/3600000L, Long.sum(c * 10L, 5L) / 10L * timeSlot);

            }

            Long avgTime = Long.sum(currentTime.getMillis(), startDT.getMillis()) / (2*3600000L); // XBar (count of time slices)
            int avgPrescriptions = sum(arrPP) / arrPP.length; // YBar

            // initiate matrix
            int dim = 2;
            double[][] mX = new double[dim][dim];
            double[][] mY = new double[dim][1];
            for (int i=0; i<dim; i++){
                for (int j=0; j<dim;j++){
                    mX[i][j] = sumL(power(arrPP,i+j)); // Sigma X^ deg+i
                }
                mY[i][0] = sumL(piL(power(arrPP,i),arrTS)); // Sigma X^i * Y
            }

            SimpleMatrix smX = new SimpleMatrix(mX);
            smX = smX.invert();
            SimpleMatrix smY = new SimpleMatrix(mY);
            SimpleMatrix result = smX.mult(smY);

            String results ="";
            for (int k=0;k<result.numRows();k++){
                results=results.concat(String.valueOf(result.get(k,0)));
                if(k!=result.numRows()-1)
                    results=results.concat(":");
            }
            // Updating burn-rate
            burnRate.setAs(results);
            DateTime firstOfCurrentDt = new DateTime(Long.sum(startDT.getMillis(), countTS * timeSlot*3600000L));
            burnRate.setCalculatedTime(firstOfCurrentDt);
            burnRateRepository.updateBurnRate(burnRate);
        }

        return burnRate;
    }

    @Override
    public ServiceResponse<String> exportShoppingListCSV(int tripId, int desiredWeeksOnHand) {

        List<ShoppingListExportItem> shoppingListExportItems = createShoppingList(tripId, desiredWeeksOnHand);


        // Convert export shopping list to json
        Gson gson = new Gson();
        GsonFlattener parser = new GsonFlattener();
        List<Map<String, String>> flatJson = parser.parse(gson.toJsonTree(shoppingListExportItems).getAsJsonArray());

        // Convert json to CSV
        CSVWriterGson writer = new CSVWriterGson();
        String csvString = writer.getAsCSV(flatJson, ShoppingListExportItem.getFieldOrder());

        ServiceResponse<String> response = new ServiceResponse<>();
        response.setResponseObject(csvString.toString());

        return response;
    }

    @Override
    public int getRequiredQuantity(int medId, int weeksCount) {
        System.out.println("asdasda");
        BurnRate burnRate = (BurnRate) burnRateRepository.retrieveBurnRateByMedId(medId);
        if (burnRate == null){
            return -1; //no prediction found
        }
        String as = burnRate.getAs();
        String[] asArray = as.split(":",0);
        Long yS = 0L;
        Long yE = 0L;
        Long xS = DateTime.now().getMillis()/3600000L;
        Long xE = xS + (weeksCount * 7 * 24);
        for (int i = 0; i < asArray.length; i++) {
            Double asI = Double.parseDouble(asArray[i]);
            int ci = (int) Math.ceil(asI / (i + 1) * 1000);
            yS = Long.sum(yS, (long) (ci * (Math.pow(xS, i + 1))));
            yE = Long.sum(yE, (long) (ci * (Math.pow(xE, i + 1))));
        }
        int requiredQ=(int) (Long.sum(yE, -yS));
        if (requiredQ >0){
            return (int) (Long.sum(yE, -yS));
        }else {
            return (int) (Long.sum(yE, 0));
        }
    }

    @Override
    public List<ShoppingListExportItem> createShoppingList(int tripId, int desiredWeeksOnHand) {

        List<? extends IBurnRate> medicationBurnRates = burnRateRepository.retrieveAllBurnRatesByTripId(tripId);


        List<ShoppingListExportItem> shoppingListExportItems = new ArrayList<>();
        int quantity;
        for (IBurnRate burnRate : medicationBurnRates) {
            IMedicationInventory medicationInventory = medicationRepository.retrieveMedicationInventoryByMedicationIdAndTripId(burnRate.getMedId(), tripId);

            if (medicationInventory != null && burnRate.getAs() != "") {
                quantity = getRequiredQuantity(burnRate.getMedId(), desiredWeeksOnHand);
                System.out.println(quantity);
                if (quantity > medicationInventory.getQuantityCurrent()) {
                    shoppingListExportItems.add(new ShoppingListExportItem(itemModelMapper.createMedicationItem(
                            medicationInventory.getMedication(),
                            null,
                            null,
                            null,
                            null,
                            null
                    ), quantity - medicationInventory.getQuantityCurrent()));
                }
            }
        }
        return shoppingListExportItems;
    }
}
