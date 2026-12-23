"use strict";
// Seite für die antippbaren Links von Rohrpost (https://<server>/einladung#… und /kontakt#…). Der Code steht nur
// hinter #, den schickt kein Browser an den Server. Dieses Skript reicht ihn nur an die App weiter, sonst nirgends hin.
(function () {
  var code = window.location.hash.slice(1);
  var knopf = document.getElementById("oeffnen");
  if (!/^[A-Za-z0-9_-]{20,4000}$/.test(code)) {
    knopf.hidden = true;
    document.getElementById("kaputt").hidden = false;
    return;
  }
  // Android macht daraus rohrpost:<code> für genau diese App. Ohne App öffnet Chrome Play.
  knopf.href = "intent:" + code + "#Intent;scheme=rohrpost;package=de.m3n5ch.rohrpost;end";
})();
