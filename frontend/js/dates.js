/**
 * Formateur de date central — indépendant de la locale du navigateur.
 * Une seule convention dans toute l'application : JJ/MM/AAAA (et JJ/MM/AAAA HH:mm).
 * Les valeurs « date seule » (AAAA-MM-JJ, champs type="date", LocalDate du serveur) sont
 * construites en heure locale pour qu'aucun fuseau ne décale le jour affiché.
 */
(function (global) {
  "use strict";

  var WEEKDAYS = ["dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi"];
  var MONTHS_SHORT = ["janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."];

  function pad2(n) { return (n < 10 ? "0" : "") + n; }

  function toDate(v) {
    if (v == null || v === "") return null;
    if (v instanceof Date) return isNaN(v.getTime()) ? null : v;
    var s = String(v).trim();
    var day = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s);
    var d = day ? new Date(+day[1], +day[2] - 1, +day[3]) : new Date(s);
    return isNaN(d.getTime()) ? null : d;
  }

  /** Les parties d'une date dans le fuseau demandé (défaut : celui du poste). */
  function parts(v, timeZone) {
    var d = toDate(v);
    if (!d) return null;
    if (!timeZone) {
      return { y: d.getFullYear(), m: d.getMonth() + 1, d: d.getDate(), h: d.getHours(), i: d.getMinutes(), w: d.getDay() };
    }
    var fmt = new Intl.DateTimeFormat("en-GB", {
      timeZone: timeZone, year: "numeric", month: "2-digit", day: "2-digit",
      hour: "2-digit", minute: "2-digit", hour12: false, weekday: "short",
    });
    var out = {};
    fmt.formatToParts(d).forEach(function (p) { out[p.type] = p.value; });
    var wd = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };
    return { y: +out.year, m: +out.month, d: +out.day, h: +out.hour % 24, i: +out.minute, w: wd[out.weekday] };
  }

  /** JJ/MM/AAAA. `empty` remplace la valeur absente ou invalide (défaut : « — »). */
  function date(v, empty, timeZone) {
    var p = parts(v, timeZone);
    return p ? pad2(p.d) + "/" + pad2(p.m) + "/" + p.y : (empty == null ? "—" : empty);
  }

  /** JJ/MM/AAAA HH:mm. */
  function dateTime(v, timeZone, empty) {
    var p = parts(v, timeZone);
    return p ? date(v, empty, timeZone) + " " + pad2(p.h) + ":" + pad2(p.i) : (empty == null ? "—" : empty);
  }

  /** HH:mm. */
  function time(v, timeZone, empty) {
    var p = parts(v, timeZone);
    return p ? pad2(p.h) + ":" + pad2(p.i) : (empty == null ? "—" : empty);
  }

  /** JJ/MM (chips compacts, toujours dans l'année affichée à côté si besoin). */
  function dayMonth(v, timeZone, empty) {
    var p = parts(v, timeZone);
    return p ? pad2(p.d) + "/" + pad2(p.m) : (empty == null ? "—" : empty);
  }

  /** MM/AAAA. */
  function month(v, timeZone, empty) {
    var p = parts(v, timeZone);
    return p ? pad2(p.m) + "/" + p.y : (empty == null ? "—" : empty);
  }

  /** Abréviation de mois pour un axe de graphique (« nov. »), jamais pour une date de document. */
  function monthShort(v, timeZone) {
    var p = parts(v, timeZone);
    return p ? MONTHS_SHORT[p.m - 1] : "—";
  }

  /** « lundi » (jour de la semaine, sans date). */
  function weekday(v, timeZone) {
    var p = parts(v, timeZone);
    return p ? WEEKDAYS[p.w] : "—";
  }

  /** « lun. » pour les en-têtes de colonnes d'un calendrier. */
  function weekdayShort(v, timeZone) {
    var p = parts(v, timeZone);
    return p ? WEEKDAYS[p.w].slice(0, 3) + "." : "—";
  }

  /** « lundi 03/11/2026 » : libellé lisible sans dépendre de la locale. */
  function dateWithWeekday(v, timeZone, empty) {
    var p = parts(v, timeZone);
    if (!p) return empty == null ? "—" : empty;
    return WEEKDAYS[p.w] + " " + date(v, empty, timeZone);
  }

  /** AAAA-MM-JJ pour un champ type="date" (jour local, jamais décalé par UTC). */
  function iso(v) {
    var d = v ? toDate(v) : new Date();
    if (!d) return "";
    return d.getFullYear() + "-" + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate());
  }

  /** Affiche JJ/MM/AAAA à côté de chaque champ type="date", quelle que soit la locale du navigateur. */
  function bindEcho(root) {
    var scope = root || document;
    var inputs = scope.querySelectorAll ? scope.querySelectorAll('input[type="date"]') : [];
    Array.prototype.forEach.call(inputs, function (input) {
      if (input.getAttribute("data-date-echo-bound")) return;
      input.setAttribute("data-date-echo-bound", "1");
      var echo = input.parentNode.querySelector("[data-date-echo]");
      if (!echo) {
        echo = document.createElement("small");
        echo.className = "date-echo";
        echo.setAttribute("data-date-echo", "");
        input.parentNode.insertBefore(echo, input.nextSibling);
      }
      var paint = function () { echo.textContent = input.value ? date(input.value, "") : ""; };
      input.addEventListener("change", paint);
      input.addEventListener("input", paint);
      paint();
    });
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", function () { bindEcho(document); });
  } else {
    bindEcho(document);
  }

  // Les champs date créés par un rendu dynamique (filtres, réservation) reçoivent l'écho au moment où ils apparaissent.
  if (global.MutationObserver) {
    new MutationObserver(function (mutations) {
      mutations.forEach(function (m) {
        Array.prototype.forEach.call(m.addedNodes || [], function (node) {
          if (node.nodeType === 1 && node.querySelector && (node.matches('input[type="date"]') || node.querySelector('input[type="date"]'))) {
            bindEcho(document);
          }
        });
      });
    }).observe(document.body, { childList: true, subtree: true });
  }

  global.HireLinkDates = {
    date: date, dateTime: dateTime, time: time, dayMonth: dayMonth, month: month,
    monthShort: monthShort, weekday: weekday, weekdayShort: weekdayShort, dateWithWeekday: dateWithWeekday,
    iso: iso, parse: toDate, bindEcho: bindEcho,
  };
})(window);
