/**
 * Timbratura web (Clocks/show e Clocks/daySituation): impedisce di tornare alla pagina
 * precedente con il pulsante indietro del browser e mostra l'orologio in #clockBase.
 * È in un file separato perché la Content Security Policy non ammette script inline.
 */
(function () {
  function preventBack() {
    window.history.forward();
  }
  setTimeout(preventBack, 0);
  // un gestore di unload esclude la pagina dalla back-forward cache del browser
  window.onunload = function () {};

  function checkTime(i) {
    return i < 10 ? '0' + i : i;
  }

  function startTime() {
    var clock = document.getElementById('clockBase');
    if (!clock) {
      return;
    }
    var today = new Date();
    clock.innerHTML = today.getHours() + ':' + checkTime(today.getMinutes()) + ':'
        + checkTime(today.getSeconds());
    setTimeout(startTime, 500);
  }

  document.addEventListener('DOMContentLoaded', startTime);
})();
