(function () {
    document.querySelectorAll('[data-history-toggle]').forEach(function (button) {
        button.addEventListener('click', function () {
            var panel = document.getElementById(button.getAttribute('aria-controls'));
            var expanded = button.getAttribute('aria-expanded') === 'true';
            panel.hidden = expanded;
            button.setAttribute('aria-expanded', String(!expanded));
        });
    });
    var dialog = document.getElementById('undo-dialog');
    if (!dialog) return;
    var form = dialog.querySelector('form');
    var select = form.elements.inventory;
    var error = document.getElementById('undo-error');
    var confirm = document.getElementById('undo-confirm');
    var cancel = document.getElementById('undo-cancel');
    var closeButton = document.getElementById('undo-close');
    function describe() {
        error.textContent = '';
        var choice = select.selectedOptions[0];
        form.elements.latest.value = choice.dataset.latest || '';
        document.getElementById('undo-description').textContent = choice.value ? choice.textContent : '';
    }
    select.addEventListener('change', describe);
    if (history.state && history.state.undoComplete) {
        // Locate the attempt even when a new upload has changed the table order.
        var attempt = document.getElementById('history-attempt-' + history.state.undoAttempt);
        if (attempt) {
            var panel = attempt.closest('tr');
            panel.hidden = false;
            document.querySelector('[data-history-toggle][aria-controls="' + panel.id + '"]')
                .setAttribute('aria-expanded', 'true');
            window.addEventListener('pageshow', function () {
                requestAnimationFrame(function () { attempt.scrollIntoView({ block: 'nearest' }); });
            }, { once: true });
        }
        document.getElementById('undo-result').textContent = 'Medication changes undone. Original import results are retained below.';
        history.replaceState(null, '', location.href);
    }
    document.querySelectorAll('[data-undo]').forEach(function (button) {
        button.addEventListener('click', function () {
            var id = button.dataset.undo;
            form.elements.attempt.value = id;
            select.replaceChildren(document.getElementById('choices-' + id).content.cloneNode(true));
            if (select.options.length > 1) {
                select.prepend(new Option('Choose a medication', '', true, true));
                select.value = '';
            }
            describe();
            dialog.showModal();
        });
    });
    [cancel, closeButton].forEach(function (button) {
        button.addEventListener('click', function () { dialog.close(); });
    });
    dialog.addEventListener('cancel', function (event) { if (confirm.disabled) event.preventDefault(); });
    form.addEventListener('submit', async function (event) {
        event.preventDefault();
        if (confirm.disabled) return;
        var body = new URLSearchParams(new FormData(form));
        confirm.disabled = cancel.disabled = closeButton.disabled = select.disabled = true;
        try {
            var response = await fetch(form.action, {
                method: 'POST', headers: { 'X-Requested-With': 'XMLHttpRequest' }, body: body
            });
            if (response.status === 204) {
                history.replaceState({ undoComplete: true, undoAttempt: form.elements.attempt.value }, '', location.href);
                location.reload();
                return;
            }
            if (response.status === 409) {
                var conflict = await response.json().catch(function () { return null; });
                var reason = conflict && typeof conflict.reason === 'string' && conflict.reason.trim();
                error.textContent = 'Undo blocked. ' + (reason ||
                    'Inventory or history has changed. Refresh and check the stock before trying again.');
            } else {
                error.textContent = 'Undo was unavailable. Refresh and check the inventory.';
            }
        } catch (failure) {
            error.textContent = 'Could not confirm the result. Refresh and check the inventory.';
        } finally {
            confirm.disabled = cancel.disabled = closeButton.disabled = select.disabled = false;
        }
    });
}());
