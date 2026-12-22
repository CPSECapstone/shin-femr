(function () {
    function confirmUpload(name, unavailable) {
        var prefix = unavailable ? 'Could not check whether ' : '';
        var suffix = unavailable ? ' was already uploaded for this trip.'
                : ' has already been uploaded for this trip. Submitting the same quantities again will apply them a second time.';
        var dialog = document.getElementById('inventoryUploadDialog');
        if (!dialog || !dialog.showModal) return window.confirm(prefix + name + suffix + ' Continue?');
        document.getElementById('uploadDialogTitle').textContent = unavailable
                ? 'Upload without checking?' : 'Upload this file again?';
        var filename = document.createElement('strong');
        filename.textContent = name;
        document.getElementById('uploadDialogMessage').replaceChildren(prefix, filename, suffix);
        document.getElementById('uploadDialogConfirm').textContent = unavailable ? 'Continue' : 'Upload again';
        // Escape retains the previous return value unless it is reset before opening.
        dialog.returnValue = 'cancel';
        return new Promise(function (resolve) {
            dialog.addEventListener('close', function () {
                resolve(dialog.returnValue === 'upload');
            }, { once: true });
            dialog.showModal();
        });
    }

    function initializeInventoryImportPreview() {
        var file = document.getElementById('inventoryCsvFile');
        if (file) file.addEventListener('change', async function () {
            if (!file.files.length) return;
            var name = file.files[0].name;
            var duplicate = false;
            var unavailable = false;
            file.disabled = true;
            try {
                var response = await fetch(file.dataset.namesUrl, { cache: 'no-store' });
                if (!response.ok) throw new Error('History unavailable');
                var names = await response.json();
                duplicate = names.some(function (previous) { return previous.toLowerCase() === name.toLowerCase(); });
            } catch (error) {
                unavailable = true;
            } finally {
                file.disabled = false;
            }
            if ((duplicate || unavailable) && !(await confirmUpload(name, unavailable))) {
                file.value = '';
                return;
            }
            file.form.submit();
        });
        var form = document.getElementById('inventoryImportPreviewForm');
        if (!form) return;
        var originalRows = Array.from(form.querySelectorAll('[data-preview-row]'));
        var inventory = new Map(Array.from(form.querySelectorAll('[data-inventory-name]'),
                function (field) { return [field.value.trim(), Number(field.dataset.stock)]; }));
        var rowStates = new Map();

        function updateField(input, valid, message) {
            input.classList.toggle('inventory-import-preview__invalid', !valid);
            input.setAttribute('aria-invalid', String(!valid));
            var error = input.closest('td').querySelector('[data-preview-field-error]');
            error.textContent = valid ? '' : message;
            error.style.display = valid ? 'none' : 'block';
        }

        var duplicateMessage = 'Duplicate medication names detected. Combine these rows or give each medication a different name.';
        function activeRows() {
            return Array.from(form.querySelectorAll('[data-preview-row]')).filter(function (row) {
                return row.querySelector('.preview-removed-value').value !== 'true';
            });
        }
        function validQuantity(value) {
            return /^[+-]?[0-9]+$/.test(value) && Number(value) >= -2147483648 && Number(value) <= 2147483647;
        }
        function validateRow(row, duplicate) {
            var medication = row.querySelector('.preview-medication');
            var quantity = row.querySelector('.preview-quantity');
            var quantityValid = validQuantity(quantity.value);
            var stock = inventory.get(medication.value);
            var subtracting = quantityValid && Number(quantity.value) < 0 && medication.value.length > 0;
            var negativeNew = subtracting && stock === undefined;
            var belowZero = subtracting && stock !== undefined && stock + Number(quantity.value) < 0;
            quantityValid = quantityValid && !negativeNew && !belowZero;
            var medicationValid = medication.value.length > 0 && !duplicate;
            updateField(medication, medicationValid, duplicate ? duplicateMessage : 'Medication name is required.');
            updateField(quantity, quantityValid, negativeNew
                    ? 'This medication does not exist in the inventory. Please enter a non-negative quantity.'
                    : belowZero ? 'Quantity cannot reduce inventory below zero. Current inventory: ' + stock
                    : quantity.value.trim().length === 0
                    ? 'Quantity is required.'
                    : /^\+?[0-9]+$/.test(quantity.value) && Number(quantity.value) > 2147483647
                    ? 'Quantity cannot exceed 2,147,483,647.' : 'Please enter a valid whole number');
            row.querySelector('.preview-combine').style.display = duplicate ? 'inline-block' : 'none';
            // A save failure cannot be cleared by checking the field values in the browser.
            var saveError = row.querySelector('[data-preview-submit-error]');
            var invalid = !medicationValid || !quantityValid || !!saveError;
            var removed = row.querySelector('.preview-removed-value').value === 'true';
            row.classList.toggle('inventory-import-preview__error-row',
                    invalid);
            var status = row.querySelector('[data-preview-status]');
            status.textContent = removed ? '' : invalid ? '\u2717' : '\u2713';
            status.setAttribute('aria-label', removed ? 'Removed row' : invalid ? 'Row needs correction' : 'Valid row');
            status.classList.toggle('inventory-import-preview__status--invalid', invalid);
            rowStates.set(row, { invalid: invalid, removed: removed, duplicate: duplicate, name: medication.value });
        }

        function sortRows() {
            // Build groups in original CSV order; each duplicate group stays together.
            var errors = [], valid = [], removed = [], groupedNames = new Set();
            originalRows.forEach(function (row) {
                var state = rowStates.get(row);
                if (state.removed) { removed.push(row); return; }
                if (!state.invalid) { valid.push(row); return; }
                if (!state.duplicate) { errors.push(row); return; }
                if (groupedNames.has(state.name)) return;
                groupedNames.add(state.name);
                originalRows.forEach(function (candidate) {
                    var other = rowStates.get(candidate);
                    if (!other.removed && other.duplicate && other.name === state.name) errors.push(candidate);
                });
            });
            errors.concat(valid, removed).forEach(function (row) { row.parentNode.appendChild(row); });
        }

        function validateAll(reorder) {
            var counts = new Map();
            activeRows().forEach(function (row) {
                var name = row.querySelector('.preview-medication').value;
                counts.set(name, (counts.get(name) || 0) + 1);
            });
            form.querySelectorAll('[data-preview-row]').forEach(function (row) {
                row.querySelector('[data-preview-combine-error]').textContent = '';
                var name = row.querySelector('.preview-medication').value;
                var duplicate = row.querySelector('.preview-removed-value').value !== 'true'
                        && name.length > 0 && counts.get(name) > 1;
                validateRow(row, duplicate);
            });
            if (reorder !== false) sortRows();
        }

        form.querySelectorAll('.preview-combine').forEach(function (button) {
            button.addEventListener('click', function () {
                var target = button.closest('[data-preview-row]');
                var name = target.querySelector('.preview-medication').value;
                var matches = activeRows().filter(function (row) {
                    return row.querySelector('.preview-medication').value === name;
                });
                if (matches.length < 2) return;
                var error = target.querySelector('[data-preview-combine-error]');
                if (!matches.every(function (row) { return validQuantity(row.querySelector('.preview-quantity').value); })) {
                    error.textContent = 'Correct the quantities in these rows before combining them.';
                    return;
                }
                var total = matches.reduce(function (sum, row) { return sum + Number(row.querySelector('.preview-quantity').value); }, 0);
                if (!Number.isSafeInteger(total) || total < -2147483648 || total > 2147483647) {
                    error.textContent = 'The combined quantity is outside the supported whole-number range.';
                    return;
                }
                target.querySelector('.preview-quantity').value = String(total);
                matches.forEach(function (row) {
                    if (row === target) return;
                    // Keep deletion fields for the server, but do not allow restoring quantities already combined.
                    row.querySelector('.preview-removed-value').value = 'true';
                    row.style.display = 'none';
                });
                validateAll();
                target.querySelector('.preview-quantity').focus();
            });
        });

        form.querySelectorAll('[data-preview-row]').forEach(function (row) {
            row.querySelectorAll('.preview-medication, .preview-quantity').forEach(function (input) {
                // Update feedback immediately, but don't move a field out from under someone typing.
                input.addEventListener('input', function () { validateAll(false); });
                input.addEventListener('blur', function (event) {
                    // Button actions validate and sort after their click is handled.
                    if (event.relatedTarget && event.relatedTarget.tagName === 'BUTTON') return;
                    setTimeout(function () {
                        if (!originalRows.some(function (candidate) {
                            return candidate.querySelector('.preview-medication') === document.activeElement
                                    || candidate.querySelector('.preview-quantity') === document.activeElement;
                        })) validateAll();
                    }, 0);
                });
            });
        });

        form.querySelectorAll('.preview-remove').forEach(function (button) {
            button.addEventListener('click', function () {
                var row = button.closest('[data-preview-row]');
                var input = row.querySelector('.preview-removed-value');
                var removed = input.value !== 'true';
                input.value = removed ? 'true' : 'false';
                row.classList.toggle('inventory-import-preview__removed', removed);
                button.textContent = removed ? 'Restore' : 'Remove';
                validateAll();
                var hasRows = Array.from(form.querySelectorAll('.preview-removed-value'))
                        .some(function (field) { return field.value !== 'true'; });
                if (!hasRows) {
                    document.getElementById('inventoryImportCancelForm').requestSubmit();
                }
            });
        });
        validateAll();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initializeInventoryImportPreview);
    } else {
        initializeInventoryImportPreview();
    }
}());
