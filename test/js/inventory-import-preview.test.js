// Run with: node --test test/js/inventory-import-preview.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../../public/js/admin/inventory-import-preview.js'), 'utf8');

function element(value = '') {
    const classes = new Set();
    return {
        value, style: {}, textContent: '', listeners: {}, attributes: {},
        classList: { toggle(name, enabled) { enabled ? classes.add(name) : classes.delete(name); } },
        setAttribute(name, value) { this.attributes[name] = value; },
        addEventListener(name, fn) { this.listeners[name] = fn; },
        fire(name, event = {}) { this.listeners[name](event); }, focus() {}
    };
}
test('repeat filename requires confirmation and cancel permits selecting the same file again', async () => {
    const file = element('correct5.csv');
    file.dataset = { namesUrl: '/trip/import-names' };
    file.files = [{ name: 'correct5.csv' }];
    let submitted = 0, prompts = 0, proceed = false;
    const dialog = element(), message = element();
    message.replaceChildren = (...children) => { message.children = children; };
    dialog.showModal = () => {
        prompts++;
        assert.equal(message.children[1].tagName, 'strong');
        assert.equal(message.children[1].textContent, 'correct5.csv');
        if (proceed) dialog.returnValue = 'upload';
        dialog.fire('close');
    };
    const controls = { inventoryCsvFile: file, inventoryUploadDialog: dialog,
        uploadDialogMessage: message, uploadDialogTitle: element(), uploadDialogConfirm: element() };
    file.form = { submit() { assert.equal(file.disabled, false); submitted++; } };
    vm.runInNewContext(source, {
        document: { readyState: 'complete', getElementById: id => controls[id], createElement: tagName => ({ tagName }) },
        fetch: async () => ({ ok: true, json: async () => ['Correct5.csv'] })
    });
    await file.listeners.change();
    assert.equal(file.value, '');
    assert.equal(submitted, 0);
    proceed = true;
    await file.listeners.change();
    assert.equal(submitted, 1);
    proceed = false;
    await file.listeners.change();
    assert.equal(submitted, 1);
    file.files = [{ name: 'different.csv' }];
    await file.listeners.change();
    assert.equal(submitted, 2);
    assert.equal(prompts, 3);
});

function preview(entries, inventory = []) {
    const rows = entries.map(([name, quantity]) => {
        const row = element();
        row.name = element(name); row.quantity = element(quantity);
        row.removed = element('false'); row.remove = element(); row.combine = element();
        row.nameError = element(); row.quantityError = element(); row.combineError = element();
        row.status = element();
        row.name.closest = () => ({ querySelector: () => row.nameError });
        row.quantity.closest = () => ({ querySelector: () => row.quantityError });
        row.remove.closest = row.combine.closest = () => row;
        const selectors = {
            '.preview-medication': row.name, '.preview-quantity': row.quantity,
            '.preview-removed-value': row.removed, '.preview-combine': row.combine,
            '[data-preview-combine-error]': row.combineError, '[data-preview-status]': row.status
        };
        row.querySelector = selector => selectors[selector] || null;
        row.querySelectorAll = () => [row.name, row.quantity];
        return row;
    });
    const state = { rows, order: rows.slice(), canceled: false };
    const parent = { appendChild(row) {
        state.order.splice(state.order.indexOf(row), 1);
        state.order.push(row);
    } };
    rows.forEach(row => { row.parentNode = parent; });
    const form = { querySelectorAll(selector) {
        if (selector === '[data-preview-row]') return rows;
        if (selector === '[data-inventory-name]') return inventory.map(([value, stock]) => ({ value, dataset: { stock: String(stock) } }));
        return rows.map(row => ({ '.preview-remove': row.remove, '.preview-combine': row.combine,
            '.preview-removed-value': row.removed })[selector]);
    } };
    vm.runInNewContext(source, { setTimeout: fn => fn(), document: { readyState: 'complete', getElementById(id) {
        return id === 'inventoryImportPreviewForm' ? form : id === 'inventoryCsvFile' ? null : { requestSubmit() { state.canceled = true; } };
    } } });
    return state;
}

test('three duplicates combine into the clicked row and cannot be counted twice', () => {
    const { rows } = preview([['Demo', '10'], ['Demo', '20'], ['Demo', '5'], ['Other', '7']]);
    assert.ok(rows[0].nameError.textContent.includes('Duplicate'));
    rows[1].combine.fire('click');
    assert.equal(rows[1].quantity.value, '35');
    assert.equal(rows[1].nameError.textContent, '');
    assert.equal(rows[0].removed.value, 'true');
    assert.equal(rows[2].style.display, 'none');
    rows[1].combine.fire('click');
    assert.equal(rows[1].quantity.value, '35');
    assert.equal(rows[3].quantity.value, '7');
});
test('rename, removal, and restoration revalidate every matching field', () => {
    const { rows } = preview([['Demo', '10'], ['Demo', '20']]);
    rows[1].name.value = 'Other'; rows[1].name.fire('input');
    assert.equal(rows[0].nameError.textContent, '');
    rows[1].name.value = 'Demo'; rows[1].name.fire('input');
    assert.equal(rows[0].name.attributes['aria-invalid'], 'true');
    rows[1].remove.fire('click');
    assert.equal(rows[0].nameError.textContent, '');
    rows[1].remove.fire('click');
    assert.ok(rows[0].nameError.textContent.includes('Duplicate'));
});
test('invalid quantities cannot be combined, but correcting them enables combining', () => {
    const { rows } = preview([['Demo', 'ten'], ['Demo', '20']]);
    rows[0].combine.fire('click');
    assert.ok(rows[0].combineError.textContent.includes('Correct the quantities'));
    assert.equal(rows[1].removed.value, 'false');
    rows[0].quantity.value = '10'; rows[0].quantity.fire('input');
    rows[0].combine.fire('click');
    assert.equal(rows[0].quantity.value, '30');
});
test('overflow leaves all rows unchanged', () => {
    const { rows } = preview([['Demo', '2147483647'], ['Demo', '1']]);
    rows[0].combine.fire('click');
    assert.ok(rows[0].combineError.textContent.includes('outside'));
    assert.equal(rows[0].quantity.value, '2147483647');
    assert.equal(rows[1].removed.value, 'false');
});
test('negative adjustments require an existing medication and recheck after renaming', () => {
    const { rows: [row] } = preview([['New', '-2']], [['Existing', 5]]);
    assert.equal(row.quantityError.textContent, 'This medication does not exist in the inventory. Please enter a non-negative quantity.');
    row.name.value = 'Existing'; row.name.fire('input');
    assert.equal(row.quantityError.textContent, '');
    row.name.value = 'New'; row.name.fire('input');
    assert.equal(row.status.textContent, '\u2717');
    row.quantity.value = '0'; row.quantity.fire('input');
    assert.equal(row.quantityError.textContent, '');
});

test('subtracting more than stock fails until the adjustment leaves zero', () => {
    const { rows: [row] } = preview([['Aspirin', '-6']], [['Aspirin', 5]]);
    assert.equal(row.quantityError.textContent, 'Quantity cannot reduce inventory below zero. Current inventory: 5');
    row.quantity.value = '-5'; row.quantity.fire('input');
    assert.equal(row.quantityError.textContent, '');
    assert.equal(row.status.textContent, '\u2713');
});

test('signed quantities and exact case-sensitive names match the importer', () => {
    const { rows } = preview([['Demo', '-10'], ['Demo', '+20'], ['demo', '3']]);
    rows[0].combine.fire('click');
    assert.equal(rows[0].quantity.value, '10');
    assert.equal(rows[2].removed.value, 'false');
});
test('removing the last row still cancels', () => {
    const state = preview([['Demo', '10']]);
    state.rows[0].remove.fire('click');
    assert.equal(state.canceled, true);
});

test('an oversized quantity clears at the maximum', () => {
    const { rows: [row] } = preview([['Demo', '2147483648']]);
    assert.equal(row.quantityError.textContent, 'Quantity cannot exceed 2,147,483,647.');
    row.quantity.value = '2147483647';
    row.quantity.fire('input');
    assert.equal(row.quantityError.textContent, '');
});

test('missing quantity is distinct from a nonnumeric quantity', () => {
    const { rows } = preview([['Demo', '']]);
    assert.equal(rows[0].quantityError.textContent, 'Quantity is required.');
    rows[0].quantity.value = '   '; rows[0].quantity.fire('input');
    assert.equal(rows[0].quantityError.textContent, 'Quantity is required.');
    rows[0].quantity.value = 'ten'; rows[0].quantity.fire('input');
    assert.equal(rows[0].quantityError.textContent, 'Please enter a valid whole number');
    rows[0].quantity.value = '0'; rows[0].quantity.fire('input');
    assert.equal(rows[0].quantityError.textContent, '');
});

test('errors come first and scattered duplicate groups stay together', () => {
    const state = preview([['Normal', '67'], ['A', '10'], ['B', '20'], ['Bad', 'ten'],
        ['A', '30'], ['Fine', '9'], ['B', '40'], ['A', '50']]);
    assert.deepEqual(state.order.map(row => state.rows.indexOf(row)), [1, 4, 7, 2, 6, 3, 0, 5]);
    assert.equal(state.rows[0].status.textContent, '\u2713');
    assert.equal(state.rows[1].status.textContent, '\u2717');
    assert.equal(state.rows[3].status.attributes['aria-label'], 'Row needs correction');
});
test('status changes while typing and fixed rows move down after leaving the field', () => {
    const state = preview([['Normal', '67'], ['Bad', 'ten']]);
    const row = state.rows[1];
    row.quantity.value = '10'; row.quantity.fire('input');
    assert.equal(row.status.textContent, '\u2713');
    assert.equal(state.order[0], row);
    row.quantity.fire('blur');
    assert.deepEqual(state.order, state.rows);
});
test('combining duplicates moves the valid result below remaining errors', () => {
    const state = preview([['A', '10'], ['Other', 'ten'], ['A', '20']]);
    state.rows[0].combine.fire('click');
    assert.equal(state.order[0], state.rows[1]);
    assert.equal(state.order[1], state.rows[0]);
    assert.equal(state.rows[0].status.textContent, '\u2713');
    assert.equal(state.rows[2].status.textContent, '');
});
