// AJAX STUFF
var manageInventoryFeature = {

    /**
     * Set click event for when a user clicks the Remove button in the
     * 'Remove' column of the inventory table.
     */
    bindRemoveButtonClick: function(){

        $(".removeBtn").unbind("click");
        $('.removeBtn').click(function () {
            manageInventoryFeature.toggleMedication(this);

        });
    },
    /**
     * Set click event for when a user clicks the edit current quantity
     * button. Event opens a textbox to alter the quantity.
     */
    bindEditCurrentQuantityButtonClick: function(){

        $(".editCurrentQuantityBtn").unbind("click");
        $(".editCurrentQuantityBtn").click(function(){
            $(this).siblings(".editCurrentQuantity").first().hide();
            $(this).siblings(".editCurrentInput").first().show();
            $(this).hide();
        });
    },
    /**
     * Set click event for when a user clicks the edit initial quantity
     * button. Event opens a textbox to alter the quantity.
     */

    bindEditTotalQuantityButtonClick: function(){
        $(".editTotalQuantityBtn").unbind("click");
        $(".editTotalQuantityBtn").click(function(){
            $(this).siblings(".editTotalQuantity").first().hide();
            $(this).siblings(".editTotalInput").first().show();
            $(this).hide();
        });
    },
    /**
     * Set click event for when a user presses enter after they are done editing
     * the current quantity.
     */
    bindEditCurrentQuantityEnterKey: function(){

        $(".editCurrentInput").unbind("keypress");
        $(".editCurrentInput").keypress(function(e) {
            if (e.which == 13) {

                manageInventoryFeature.editCurrentQuantity( this );
                e.preventDefault();
            }
        });
    },
    /**
     * Set click event for when a user presses enter after they are done editing
     * the initial quantity.
     */
    bindEditTotalQuantityEnterKey: function(){

        $(".editTotalInput").unbind("keypress");
        $(".editTotalInput").keypress(function(e) {
            if (e.which == 13) {
                manageInventoryFeature.editTotalQuantity( this );
                e.preventDefault();
            }
        });
    },
    /**
     * AJAX call that gets triggered after a user clicks enter for a new
     * current quantity value.
     */
    editCurrentQuantity: function ( inputField ) {

        var value = $(inputField).val();
        var id = $(inputField).siblings('input.medication_id').first().val();
        var tripId = $(inputField).siblings('input.trip_id').first().val();


        $.ajax({
            url: '/admin/inventory/editCurrent/' + id + "/" + tripId,
            type: 'POST',
            data: {
                quantity: value
            },
            dataType: 'text',
            success: function () {

                // Hide edit field
                $(inputField).hide();

                // Show edit button
                $(inputField).siblings(".editCurrentQuantityBtn").show();

                // Update text quantity value and show
                $(inputField).siblings(".editCurrentQuantity").text(value);
                $(inputField).siblings(".editCurrentQuantity").show();
            },
            error: function () {

                //don't change button - implies an error
            }
        });
    },
    /**
     * AJAX call that gets triggered after a user clicks enter for a new
     * initial quantity value.
     */
    editTotalQuantity: function ( inputField ) {

        var value = $(inputField).val();
        var id = $(inputField).siblings('input.medication_id').first().val();
        var tripId = $(inputField).siblings('input.trip_id').first().val();


        $.ajax({
            url: '/admin/inventory/editTotal/' + id + "/" + tripId,
            type: 'POST',
            data: {
                quantity: value
            },
            dataType: 'text',
            success: function () {

                // Hide edit field
                $(inputField).hide();

                // Show edit button
                $(inputField).siblings(".editTotalQuantityBtn").show();

                // Update text quantity value and show
                $(inputField).siblings(".editTotalQuantity").text(value);
                $(inputField).siblings(".editTotalQuantity").show();
            },
            error: function () {

                //don't change button - implies an error
            }
        });
    },
    /**
     * AJAX call that gets triggered after a user clicks remove for any medication
     * in the inventory.
     */
    toggleMedication: function ( btn ) {
        var editCell = $(btn).parents("td").siblings("td.currentQuantity").first();

        var id = $(editCell).find('input.medication_id').val();
        var tripId = $(editCell).find('input.trip_id').val();

        if ($(btn).hasClass("admin-chip-button--danger")) {
            $.ajax({
                url: '/admin/inventory/delete/' + id + "/" + tripId,
                type: 'POST',
                data: {},
                dataType: 'text',
                success: function () {
                    var label = (window.invTranslations && window.invTranslations.undo) || 'Undo';
                    $(btn).html(label);
                    $(btn).removeClass("admin-chip-button--danger");
                    $(btn).addClass("admin-chip-button--success");
                },
                error: function () {
                    //don't change button - implies an error
                }
            });
        }
        else {
            $.ajax({
                url: '/admin/inventory/readd/' + id + "/" + tripId,
                type: 'POST',
                data: {},
                dataType: 'text',
                success: function () {
                    var label = (window.invTranslations && window.invTranslations.remove) || 'Remove';
                    $(btn).html(label);
                    $(btn).removeClass("admin-chip-button--success");
                    $(btn).addClass("admin-chip-button--danger");
                },
                error: function () {
                    //don't change button - implies an error
                }
            });
        }
    }
};

function normalizeInventoryStrengthAmount(amount) {
    var parts = amount.split('.');
    var whole = parts[0].replace(/^0+/, '') || '0';
    var fraction = (parts[1] || '').replace(/0+$/, '');
    return fraction ? whole + '.' + fraction : whole;
}

function parseInventoryStrengths(value) {
    // Use the units seeded for the formulary, including common concentration denominators.
    var amount = '(\\d+(?:\\.\\d+)?|\\.\\d+)';
    var unit = '(mcg|mg|gr|iu|oz|ml|g|u|%)';
    var denominator = `(?:\\s*/\\s*(?:${amount}\\s*)?(ml|dl|l|g))?`;
    var pattern = new RegExp(`(^|[^\\p{L}\\p{N}.,])${amount}\\s*${unit}${denominator}(?![\\p{L}\\p{N}])`, 'giu');
    var strengths = [];
    var text = value.replace(pattern, function(match, separator, value, unit, denominatorValue, denominatorUnit) {
        var strength = normalizeInventoryStrengthAmount(value) + unit.toLowerCase();
        if (denominatorUnit) {
            strength += '/' + normalizeInventoryStrengthAmount(denominatorValue || '1') + denominatorUnit.toLowerCase();
        }
        strengths.push(strength);
        return separator;
    });
    return { text: text, strengths: strengths };
}

$(document).ready(function () {

    $("#addNewIngredient").click(function(){

        var newRow = $(this).siblings(".ingredientFields.first").clone().removeClass("first");

        $(newRow).find('input').val('');
        $(newRow).find('select').val("%");
        $(newRow).find('label').remove();

        $(this).before(newRow);
        bindRemoveAction($(newRow).find(".removeIngredient"));
    });

    $(".removeIngredient").each(function(idx, elem){

        bindRemoveAction(elem);
    });


    // Exposed so the language fetch callback can call it with translated strings.
    // Safe to call multiple times — the isDataTable guard prevents double init.
    window.initInventoryTable = function(dtLang) {
        var $inventoryTable = $('#inventoryTable');
        if (!$inventoryTable.length) return;
        if ($.fn.DataTable && $.fn.DataTable.isDataTable('#inventoryTable')) return;
        var table = $inventoryTable.DataTable({
            columnDefs: [{ orderable: false, targets: [4] }],
            language: dtLang || {}
        });
        var tableNode = table.table().node();
        var medications = [];
        var strengthsByRow = new Map();
        table.rows().every(function() {
            var index = this.index();
            var name = this.node().cells[1].textContent;
            medications.push({ index: index, name: name });
            strengthsByRow.set(index, new Set(parseInventoryStrengths(name).strengths));
        });
        var fuse = new Fuse(medications, { keys: ['name'], threshold: 0.25, ignoreLocation: true });
        var requestedStrengths = [];
        var searchExpression = null;
        var fuzzyRows = new Set();
        $.fn.dataTable.ext.search.push(function(settings, data, index) {
            if (settings.nTable !== tableNode) return true;
            var rowStrengths = strengthsByRow.get(index);
            if (!requestedStrengths.every(function(strength) { return rowStrengths && rowStrengths.has(strength); })) {
                return false;
            }
            return !searchExpression || searchExpression.test(data.join('  ')) || fuzzyRows.has(index);
        });
        $('#inventoryTable_filter input').off('.DT').on('input', function() {
            var query = this.value;
            var parsed = parseInventoryStrengths(query);
            requestedStrengths = parsed.strengths;
            if (requestedStrengths.length) {
                query = parsed.text.replace(/\s+/g, ' ').trim();
            }
            searchExpression = query ? $.fn.dataTable.ext.internal._fnFilterCreateSearch(query, false, true, true) : null;
            fuzzyRows.clear();
            if (query.trim().length >= 3) {
                fuse.search(query).forEach(function(result) { fuzzyRows.add(result.item.index); });
            }
            table.draw();
        });
        // The custom filter owns the query. Keep DataTables from resetting the input on redraw.
        $inventoryTable.off('search.dt.DT').on('draw.dt', function() {
            manageInventoryFeature.bindEditCurrentQuantityButtonClick();
            manageInventoryFeature.bindEditTotalQuantityButtonClick();
            manageInventoryFeature.bindEditCurrentQuantityEnterKey();
            manageInventoryFeature.bindEditTotalQuantityEnterKey();
            manageInventoryFeature.bindRemoveButtonClick();
        });
    };
    manageInventoryFeature.bindEditCurrentQuantityButtonClick();
    manageInventoryFeature.bindEditTotalQuantityButtonClick();
    manageInventoryFeature.bindEditCurrentQuantityEnterKey();
    manageInventoryFeature.bindEditTotalQuantityEnterKey();
    manageInventoryFeature.bindRemoveButtonClick();


    if ($('#addConceptMedicineSelect2').length > 0){

        $('#addConceptMedicineSelect2').select2({
            placeholder: "Search medicine:"
        });
    }
});

function bindRemoveAction(element){

    $(element).click(function(){

        // don't let the first row get removed
        if( $(this).parents(".ingredientFields").index() > 0 ) {
            $(this).parents(".ingredientFields").remove();
        }
    });
}

$('#submitMedicationButton').click(function () {
    // resetting any border that may have been applied previously
    $('.medicationIngredient').css('border', '');

    for(var x = 0; x < $('.medicationIngredient').length; x++){
        if($('.medicationsStrength')[x].value.trim().length > 0 && $('.medicationIngredient')[x].value.trim().length == 0){
            $('.medicationIngredient').eq(x).css('border', '1px solid red');
            return false;
        }
    }
    return true;
});
