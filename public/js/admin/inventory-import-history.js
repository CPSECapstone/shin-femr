(function () {
    document.querySelectorAll('[data-history-toggle]').forEach(function (button) {
        button.addEventListener('click', function () {
            var panel = document.getElementById(button.getAttribute('aria-controls'));
            var expanded = button.getAttribute('aria-expanded') === 'true';
            panel.hidden = expanded;
            button.setAttribute('aria-expanded', String(!expanded));
        });
    });
}());
