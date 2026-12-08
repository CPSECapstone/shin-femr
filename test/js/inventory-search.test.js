// Run with: node --test test/js/inventory-search.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const Fuse = require('../../public/js/libraries/fuse.js');
const source = fs.readFileSync(path.join(__dirname, '../../public/js/admin/inventory.js'), 'utf8');

function setup() {
    const rows = [
        ['1', 'Amoxicillin 500 mg', '10', '20', '2024-01-01', 'Alice'],
        ['2', 'Ibuprofen 200 mg', '5', '10', '2024-01-02', 'Bob'],
        ['3', 'Paracetamol', '3', '4', '2024-01-03', 'Carol']
    ];
    const node = {};
    const filters = [];
    let inputHandler;
    let visible = rows;
    const table = {
        rows() { return { every(callback) { rows.forEach((row, index) => callback.call({ index: () => index, data: () => row })); } }; },
        table() { return { node: () => node }; },
        draw() { visible = rows.filter((row, index) => filters.every(filter => filter({ nTable: node }, row, index))); }
    };
    const input = { off() { return this; }, on(event, handler) { inputHandler = handler; return this; } };
    const empty = { length: 0, click() { return this; }, each() { return this; }, unbind() { return this; }, keypress() { return this; } };
    const inventory = { length: 1, DataTable: () => table, on() { return this; } };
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
        search(query) { inputHandler.call({ value: query }); return visible.map(row => row[1]); },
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
