const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync('public/js/admin/inventory-import-history.js', 'utf8');

function setup(status, restoredState, reason) {
    function element() {
        return { addEventListener(key, callback) { this[key] = callback; } };
    }
    const button = Object.assign(element(), { dataset: { undo: '14' } });
    const choice = { value: '5', textContent: 'Demo — restore quantity to 10', dataset: { latest: '19' } };
    const select = Object.assign(element(), {
        value: '5', selectedOptions: [choice], options: [choice], replaceChildren() {}
    });
    const form = Object.assign(element(), {
        elements: { inventory: select, attempt: {}, latest: {} }, action: '/admin/inventory/1/import-history/undo'
    });
    const dialog = Object.assign(element(), {
        querySelector: () => form, showModal() { this.open = true; }, close() { this.open = false; }
    });
    const nodes = { 'undo-dialog': dialog, 'undo-close': element(), 'choices-14': { content: { cloneNode() {} } },
        'undo-confirm': element(), 'undo-cancel': element(), 'undo-error': {}, 'undo-description': {} };
    const requests = [];
    const panel = { id: 'history-details-3', hidden: !!restoredState };
    nodes['undo-result'] = {};
    nodes['history-attempt-14'] = { closest: () => panel, scrollIntoView() { panel.scrolled = true; } };
    const context = {
        window: { addEventListener(event, fn) { if (event === 'pageshow') fn(); } },
        requestAnimationFrame: fn => fn(),
        document: { getElementById: id => nodes[id], querySelectorAll: key => key === '[data-undo]' ? [button] : [],
            querySelector: selector => {
                assert.equal(selector, '[data-history-toggle][aria-controls="history-details-3"]');
                return { setAttribute(key, value) { panel[key] = value; } };
            } },
        history: { state: restoredState, replaceState(state) { this.state = state; } },
        location: { reload() { this.reloaded = true; } },
        FormData: function (source) {
            return Object.entries(source.elements).map(([key, input]) => [key, input.value]);
        },
        URLSearchParams,
        fetch: async (url, options) => { requests.push(options); return { status, json: async () => ({ reason }) }; }
    };
    vm.runInNewContext(source, context);
    if (!restoredState) button.click();
    return { nodes, requests, dialog, context, panel, select, submit: () => form.submit({ preventDefault() {} }) };
}

test('undo reopens the matching details and returns to the attempt after reload', async () => {
    const page = setup(204);
    await page.submit();
    const refreshed = setup(204, page.context.history.state);
    assert.equal(refreshed.panel.hidden, false);
    assert.equal(refreshed.panel['aria-expanded'], 'true');
    assert.equal(refreshed.panel.scrolled, true);
    assert.equal(refreshed.context.history.state, null);
});

test('undo displays the selected result and cancel sends nothing', () => {
    const page = setup(204);
    assert.match(page.nodes['undo-description'].textContent, /restore quantity to 10/);
    page.nodes['undo-cancel'].click();
    assert.equal(page.panel.hidden, false);
    assert.equal(page.context.location.reloaded, undefined);
    assert.equal(page.dialog.open, false);
    assert.equal(page.requests.length, 0);
});

test('close button dismisses the dialog without submitting', () => {
    const page = setup(204);
    page.nodes['undo-close'].click();
    assert.equal(page.dialog.open, false);
    assert.equal(page.requests.length, 0);
});

test('confirm sends the selected stock ID and attempt range just once', async () => {
    const page = setup(204);
    await Promise.all([page.submit(), page.submit()]);
    assert.equal(page.requests.length, 1);
    assert.deepEqual(Object.fromEntries(page.requests[0].body), { inventory: '5', attempt: '14', latest: '19' });
    assert.equal(page.context.location.reloaded, true);
});

test('quantity conflicts explain the mismatch until another medication is selected', async () => {
    const reason = 'The latest import left 30 in stock. The current quantity is 25.';
    const page = setup(409, null, reason);
    await page.submit();
    assert.equal(page.nodes['undo-error'].textContent, 'Undo blocked. ' + reason);
    assert.equal(page.dialog.open, true);
    assert.equal(page.select.disabled, false);
    page.select.change();
    assert.equal(page.nodes['undo-error'].textContent, '');
});

test('stale history shows a conflict without claiming success', async () => {
    const page = setup(409);
    await page.submit();
    assert.match(page.nodes['undo-error'].textContent, /changed/);
    assert.equal(page.context.location.reloaded, undefined);
});
