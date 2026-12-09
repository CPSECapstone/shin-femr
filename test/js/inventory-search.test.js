// Run with: node --test test/js/inventory-search.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const Fuse = require('../../public/js/libraries/fuse.js');
const source = fs.readFileSync(path.join(__dirname, '../../public/js/admin/inventory.js'), 'utf8');

function setup(extraRows = []) {
    const rows = [
        ['1', 'Amoxicillin 500 mg', '10', '20', '2024-01-01', 'Alice'],
        ['2', 'Ibuprofen 200 mg', '5', '10', '2024-01-02', 'Bob'],
        ['3', 'Paracetamol', '3', '4', '2024-01-03', 'Carol'],
        ...extraRows
    ];
    const node = {};
    const filters = [];
    let inputHandler;
    let visible = rows;
    let useNativeSearchValue = true;
    const input = { value: '', off() { return this; }, on(event, handler) { inputHandler = handler; return this; } };
    const table = {
        rows() {
            return { every(callback) {
                rows.forEach((row, index) => callback.call({
                    index: () => index,
                    data: () => row,
                    node: () => ({ cells: row.map(value => ({ textContent: value })) })
                }));
            } };
        },
        table() { return { node: () => node }; },
        draw() {
            if (useNativeSearchValue) input.value = '';
            visible = rows.filter((row, index) => filters.every(filter => filter({ nTable: node }, row, index)));
        }
    };
    const empty = { length: 0, click() { return this; }, each() { return this; }, unbind() { return this; }, keypress() { return this; } };
    const inventory = {
        length: 1,
        DataTable: () => table,
        off(event) {
            if (event === 'search.dt.DT') useNativeSearchValue = false;
            return this;
        },
        on() { return this; }
    };
    function $(selector) {
        if (selector === document) return { ready(callback) { callback(); } };
        if (selector === '#inventoryTable') return inventory;
        if (selector === '#inventoryTable_filter input') return input;
        return empty;
    }
    $.fn = { DataTable: { isDataTable: () => false }, dataTable: { ext: { search: filters, internal: {
        _fnFilterCreateSearch(query) {
            const escaped = query.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
            const terms = escaped.match(/"[^"]+"|[^ ]+/g) || [''];
            return new RegExp('^(?=.*?' + terms.map(term => term.replace(/^"(.*)"$/, '$1').replace('"', '')).join(')(?=.*?') + ').*$', 'i');
        }
    } } } };
    const document = {};
    const window = {};
    vm.runInNewContext(source, { $, document, window, Fuse });
    window.initInventoryTable({});
    return {
        search(query) {
            input.value = query;
            inputHandler.call(input);
            return visible.map(row => row[1]);
        },
        redraw() { table.draw(); return input.value; },
        filters
    };
}

test('exact, partial, and case-insensitive searches retain matches', () => {
    const inventory = setup();
    assert.deepEqual(inventory.search('Amoxicillin 500 mg'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('oxicill'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('IBUPROFEN'), ['Ibuprofen 200 mg']);
});

test('small spelling mistakes match medication names and unrelated terms do not', () => {
    const inventory = setup();
    assert.deepEqual(inventory.search('amoxcillin'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('zzzzzzzz'), []);
});

test('other columns, smart searches, and clearing the search keep working', () => {
    const inventory = setup();
    assert.deepEqual(inventory.search('Alice'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('500 Alice'), ['Amoxicillin 500 mg']);
    inventory.search('zzzzzzzz');
    assert.equal(inventory.search('').length, 3);
    assert.equal(inventory.search('   ').length, 3);
    assert.equal(inventory.filters[0]({ nTable: {} }, [], 0), true);
});

test('an explicit strength filters both literal and fuzzy matches', () => {
    const inventory = setup([
        ['4', 'Amoxicillin 250 mg'],
        ['5', 'Amoxicillin 1500 mg'],
        ['6', 'Amoxicillin 500 mcg'],
        ['7', 'Other medication', '500', '500', '2024-01-07', 'Kim']
    ]);

    assert.deepEqual(inventory.search('amoxcillin 500 mg'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('amoxicillin 500 mg'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('  AMOXCILLIN   500MG  '), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('500 mg'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('amoxicillin 900 mg'), []);
    assert.deepEqual(inventory.search('500 Kim'), ['Other medication']);
    assert.equal(inventory.search('').length, 7);
});

test('a matching strength does not admit a different medication name', () => {
    const inventory = setup([
        ['4', 'Metformin 500 mg']
    ]);

    assert.deepEqual(inventory.search('amoxcillin 500mg'), ['Amoxicillin 500 mg']);
});

test('changing and removing a strength updates the results in the same search box', () => {
    const inventory = setup([
        ['4', 'Amoxicillin 250 mg']
    ]);

    assert.deepEqual(inventory.search('amoxcillin 500mg'), ['Amoxicillin 500 mg']);
    assert.deepEqual(inventory.search('amoxcillin 250mg'), ['Amoxicillin 250 mg']);
    assert.deepEqual(inventory.search('amoxcillin'), ['Amoxicillin 500 mg', 'Amoxicillin 250 mg']);
});

test('percentage strengths match the requested amount exactly', () => {
    const inventory = setup([
        ['4', 'Hydrocortisone 1%'],
        ['5', 'Hydrocortisone 0.5%']
    ]);

    assert.deepEqual(inventory.search('hydrocortison 1%'), ['Hydrocortisone 1%']);
});

test('decimals and compact strengths compare as whole amounts with the same unit', () => {
    const inventory = setup([
        ['4', 'Dexamethasone 0.50 mg'],
        ['5', 'Dexamethasone 50 mg'],
        ['6', 'Dexamethasone 10.5 mg'],
        ['7', 'Dexamethasone 0.5mcg'],
        ['8', 'Dexamethasone 0.5mg']
    ]);

    assert.deepEqual(inventory.search('dexamethasone .5MG'), ['Dexamethasone 0.50 mg', 'Dexamethasone 0.5mg']);
});

test('concentration searches require matching numerator and denominator', () => {
    const inventory = setup([
        ['4', 'Suspension 250 mg / 5 mL'],
        ['5', 'Suspension 250 mg/10mL'],
        ['6', 'Suspension 250 mg/mL'],
        ['7', 'Suspension 250 mg'],
        ['8', 'Suspension 200 mg/5 mL']
    ]);

    assert.deepEqual(inventory.search('suspensoin 250mg/5ml'), ['Suspension 250 mg / 5 mL']);
    assert.deepEqual(inventory.search('250mg/1ml'), ['Suspension 250 mg/mL']);
    assert.deepEqual(inventory.search('suspension 250mg'), ['Suspension 250 mg']);
});

test('combination medications must contain every requested strength', () => {
    const inventory = setup([
        ['4', 'Co-amoxiclav 500 mg amoxicillin / 125 mg clavulanate (tabs)'],
        ['5', 'Co-amoxiclav 500 mg amoxicillin / 62.5 mg clavulanate (tabs)'],
        ['6', 'Co-amoxiclav 250 mg amoxicillin / 125 mg clavulanate (tabs)']
    ]);

    assert.deepEqual(inventory.search('co-amoxclav 500mg 125mg'), [
        'Co-amoxiclav 500 mg amoxicillin / 125 mg clavulanate (tabs)'
    ]);
});

test('a redraw keeps the visible query in sync with the filtered results', () => {
    const inventory = setup();
    inventory.search('amoxcillin 500 mg');
    assert.equal(inventory.redraw(), 'amoxcillin 500 mg');
});
