/* Bottom tab bar: Configuration / Advanced (the last tab is remembered). */
(function () {
  var buttons = document.querySelectorAll('.tabbtn');
  function show(id) {
    var tabs = document.querySelectorAll('.tab');
    for (var i = 0; i < tabs.length; i++) tabs[i].classList.toggle('hidden', tabs[i].id !== id);
    for (var j = 0; j < buttons.length; j++) buttons[j].classList.toggle('active', buttons[j].getAttribute('data-target') === id);
    try { window.scrollTo(0, 0); localStorage.setItem('ashuTab', id); } catch (e) { /* storage may be blocked */ }
  }
  for (var k = 0; k < buttons.length; k++) {
    buttons[k].addEventListener('click', function () { show(this.getAttribute('data-target')); });
  }
  var saved = null;
  try { saved = localStorage.getItem('ashuTab'); } catch (e) { saved = null; }
  if (saved && document.getElementById(saved)) show(saved);
})();
