/** Page Help : filtre Tout / Candidat / Entreprise / Expert (préselection selon la session ou ?for=). */
(function () {
  var root = document.querySelector(".help-audience");
  if (!root) return;
  var role = null;
  try {
    var s = JSON.parse(localStorage.getItem("hirelink.session") || "null");
    if (s && s.role === "CANDIDAT") role = "candidat";
    if (s && s.role === "RECRUTEUR") role = "recruteur";
    if (s && s.role === "FORMATEUR") role = "expert";
  } catch (_) {}
  var asked = new URLSearchParams(location.search).get("for");
  if (asked === "entreprise") asked = "recruteur";
  if (asked === "formateur") asked = "expert";
  var initial = asked || role || "all";
  function apply(aud) {
    root.querySelectorAll("[data-help-aud]").forEach(function (b) {
      var on = b.getAttribute("data-help-aud") === aud;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
    document.querySelectorAll("[data-help-for]").forEach(function (el) {
      el.hidden = el.getAttribute("data-help-for").split(/\s+/).indexOf(aud) < 0;
    });
  }
  root.addEventListener("click", function (e) {
    var b = e.target.closest("[data-help-aud]");
    if (b) apply(b.getAttribute("data-help-aud"));
  });
  if (!root.querySelector('[data-help-aud="' + initial + '"]')) initial = "all";
  apply(initial);
})();

/** Prix des packs et part expert lus depuis le catalogue réel : jamais recopiés à la main. */
(function () {
  var tbody = document.querySelector("[data-pack-prices]");
  var shares = document.querySelectorAll("[data-expert-share]");
  if (!tbody && !shares.length) return;
  var fallback = location.hostname ? location.hostname : "localhost";
  var base = window.HIRELINK_API_BASE || "http://" + fallback + ":8081/api/v1";
  var esc = function (v) {
    return String(v == null ? "" : v).replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  };
  fetch(base.replace(/\/$/, "") + "/prep/packs", { headers: { Accept: "application/json" } })
    .then(function (r) {
      if (!r.ok) throw new Error("HTTP " + r.status);
      return r.json();
    })
    .then(function (packs) {
      if (!Array.isArray(packs)) return;
      var active = packs.filter(function (p) { return p && p.priceTtcMad != null; });
      if (tbody) {
        tbody.innerHTML = active.length
          ? active.map(function (p) {
              var price = Number(p.priceTtcMad);
              var cur = p.currency || "MAD";
              return '<tr><th scope="row">' + esc(p.label || p.code || "Pack") + "</th><td>" +
                esc(price.toLocaleString("fr-FR")) + " " + esc(cur) + "</td></tr>";
            }).join("")
          : '<tr><td colspan="2">Aucun pack actif pour le moment.</td></tr>';
      }
      var pct = null;
      active.some(function (p) {
        if (p.expertSharePct == null) return false;
        pct = Number(p.expertSharePct);
        return true;
      });
      if (pct != null && isFinite(pct)) {
        Array.prototype.forEach.call(shares, function (s) { s.textContent = String(pct); });
      }
    })
    .catch(function () {
      if (tbody) tbody.innerHTML = '<tr><td colspan="2">Les prix sont rappelés sur la page des packs.</td></tr>';
    });
})();
