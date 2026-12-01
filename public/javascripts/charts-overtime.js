/*
 * Grafici delle ore di straordinario in relazione alle ore in più
 * (Charts/overtimeOnPositiveResidual.html e Charts/overtimeOnPositiveResidualInYear.html).
 *
 * I dati sono negli attributi data- degli elementi della pagina e non in uno script
 * inline: nel template il nome della persona passa per l'escape HTML di Play, corretto
 * negli attributi ma non nelle stringhe javascript (un apostrofo, come in D'Angelo,
 * interromperebbe la stringa e impedirebbe di disegnare il grafico).
 *
 *   <div data-overtime-chart data-title="..." data-height="900">
 *     <div data-overtime-chart-link></div>
 *     <div data-overtime-chart-canvas></div>
 *     <ul hidden>
 *       <li data-overtime-row data-name="Rossi Mario" data-overtime="10" data-positive="25"></li>
 *     </ul>
 *   </div>
 *
 * Google Charts (loader.js) è caricato da main.html.
 */
(function() {
  var charts = document.querySelectorAll('[data-overtime-chart]');
  if (charts.length === 0 || typeof google === 'undefined' || !google.charts) {
    return;
  }

  google.charts.load('current', {packages: ['corechart']});
  google.charts.setOnLoadCallback(function() {
    Array.prototype.forEach.call(charts, drawChart);
  });

  function drawChart(container) {
    var rows = [['Dipendente', 'Ore di straordinario', 'Ore in più']];
    Array.prototype.forEach.call(container.querySelectorAll('[data-overtime-row]'),
      function(row) {
        rows.push([
          row.getAttribute('data-name'),
          Number(row.getAttribute('data-overtime')),
          Number(row.getAttribute('data-positive'))
        ]);
      });

    var options = {
      title: container.getAttribute('data-title'),
      backgroundColor: 'white',
      fontSize: 16,
      height: Number(container.getAttribute('data-height')),
      width: 1100,
      vAxis: {
        title: 'Dipendenti',
        textStyle: {color: 'black', italic: true},
        baselineColor: 'green'
      },
      hAxis: {
        title: 'Ore',
        textStyle: {color: 'black', italic: true}
      },
      seriesType: 'bars',
      series: {2: {type: 'line'}},
      chartArea: {top: 45},
      bars: 'horizontal'
    };

    var canvas = container.querySelector('[data-overtime-chart-canvas]');
    var link = container.querySelector('[data-overtime-chart-link]');
    var chart = new google.visualization.BarChart(canvas);

    // Disegnato il grafico, lo sostituisce con la sua immagine e aggiunge il link alla
    // versione stampabile.
    google.visualization.events.addListener(chart, 'ready', function() {
      var uri = chart.getImageURI();

      var image = document.createElement('img');
      image.src = uri;
      image.alt = options.title;
      canvas.innerHTML = '';
      canvas.appendChild(image);

      var anchor = document.createElement('a');
      anchor.className = 'center';
      anchor.href = uri;
      anchor.textContent = 'Versione stampabile';
      link.innerHTML = '';
      link.appendChild(anchor);
    });

    chart.draw(google.visualization.arrayToDataTable(rows), options);
  }
})();
