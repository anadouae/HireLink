(function () {
  const tabC = document.getElementById("price-tab-candidat");
  const tabR = document.getElementById("price-tab-recruteur");
  const panelC = document.getElementById("pricing-candidat");
  const panelR = document.getElementById("pricing-recruteur");
  const titleEl = document.getElementById("pricing-title");
  const leadEl = document.getElementById("pricing-lead");
  if (!tabC || !tabR || !panelC || !panelR) return;

  const copy = {
    candidat: {
      title: "Des formules simples, pour chaque rôle",
      lead: "Candidats : cherchez et postulez gratuitement, passez à Pro pour une longueur d’avance.",
    },
    recruteur: {
      title: "Des formules simples, pour chaque équipe",
      lead: "Entreprises : on vous offre 20 offres par mois ; HireLink Pro pour les meilleurs profils d’abord et des offres mises en avant.",
    },
  };

  function show(which) {
    const isC = which === "candidat";
    tabC.classList.toggle("is-active", isC);
    tabR.classList.toggle("is-active", !isC);
    tabC.setAttribute("aria-selected", isC ? "true" : "false");
    tabR.setAttribute("aria-selected", isC ? "false" : "true");
    panelC.hidden = !isC;
    panelR.hidden = isC;
    const c = copy[which];
    if (c && titleEl) titleEl.textContent = c.title;
    if (c && leadEl) leadEl.textContent = c.lead;
  }

  // Prix réels du catalogue (modifiables dans l'administration) ; le texte statique sert de repli.
  try {
    const base = window.HIRELINK_API_BASE || "http://" + (location.hostname || "localhost") + ":8081/api/v1";
    fetch(base + "/billing/public-plans", { credentials: "omit" })
      .then((r) => (r.ok ? r.json() : []))
      .then((rows) => {
        (Array.isArray(rows) ? rows : []).forEach((p) => {
          document.querySelectorAll('[data-plan-price="' + String(p.code || "").toUpperCase() + '"]').forEach((el) => {
            if (Number(p.monthlyMad) > 0) el.textContent = String(p.monthlyMad);
          });
        });
      })
      .catch(() => {});
  } catch (_) { /* repli : prix affichés dans la page */ }

  tabC.addEventListener("click", () => show("candidat"));
  tabR.addEventListener("click", () => show("recruteur"));
  // Liens « Formules candidats / entreprises » (pied de page) : ouvrent le bon onglet.
  document.querySelectorAll("[data-pricing-open]").forEach((link) => {
    link.addEventListener("click", () => show(link.getAttribute("data-pricing-open") === "recruteur" ? "recruteur" : "candidat"));
  });
})();
