/**
 * Correspondance avec les critères de l’offre, critère par critère (compétences obligatoires, expérience,
 * langues, formation, bonus des compétences appréciées). Le lieu est affiché comme condition, sans être noté.
 * Le score aide à trier ; il ne prend aucune décision.
 *
 *   HireLinkMatch.panel(breakdown, { audience: "candidate" | "recruiter", compact }) → HTMLElement | null
 *   HireLinkMatch.tier(score, belowHalf) → { cls, label }
 *   HireLinkMatch.tierOf(breakdown) → { cls, label }
 *   HireLinkMatch.barClass(ratioPercent) → classe de barre
 */
(function (global) {
  function el(tag, cls, text) {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  }

  /** Forte 80-100 · Bonne 60-79 · Partielle 40-59 · Faible 0-39. Sous la moitié des obligatoires : au plus Partielle. */
  function tier(score, belowHalf) {
    if (score == null) return { cls: "is-none", label: "Non calculé" };
    const s = Math.round(score);
    if (s >= 80 && !belowHalf) return { cls: "is-high", label: "Forte" };
    if (s >= 60 && !belowHalf) return { cls: "is-good", label: "Bonne" };
    if (s >= 40) return { cls: "is-mid", label: "Partielle" };
    return { cls: "is-low", label: "Faible" };
  }

  function tierOf(b) {
    return b ? tier(b.score, !!b.requiredCoverageBelowHalf) : tier(null);
  }

  function barClass(r) {
    return r >= 80 ? "is-high" : r >= 60 ? "is-good" : r >= 40 ? "is-mid" : "is-low";
  }

  function fmt(n) {
    return (Math.round(n * 10) / 10).toLocaleString("fr-FR");
  }

  function chips(list, cls) {
    const wrap = el("div", "hm-chips");
    (list || []).forEach((s) => wrap.appendChild(el("span", "hm-chip " + cls, s)));
    return wrap;
  }

  function panel(b, opts) {
    if (!b || !Array.isArray(b.criteria)) return null;
    opts = opts || {};
    const cand = opts.audience === "candidate";
    const t = tierOf(b);
    const root = el("section", "hm-panel " + t.cls + (opts.compact ? " is-compact" : ""));
    root.setAttribute("aria-label", "Détail de la compatibilité");

    const head = el("div", "hm-head");
    const ring = el("div", "hm-ring");
    ring.style.setProperty("--m", Math.max(0, Math.min(100, b.score)));
    ring.appendChild(el("strong", null, Math.round(b.score) + " %"));
    const txt = el("div", "hm-head-txt");
    txt.appendChild(el("h4", null, t.label));
    txt.appendChild(el("p", "muted", cand
      ? "Calculé à partir de votre profil et des exigences de l’offre."
      : "Calculé à partir du profil du candidat et des exigences de l’offre."));
    head.append(ring, txt);
    root.appendChild(head);

    if (b.profileIncomplete) {
      const missing = Array.isArray(b.incompleteCriteria) ? b.incompleteCriteria : [];
      root.appendChild(el("p", "hm-cap",
        "Profil incomplet : " + (missing.length ? missing.join(", ") : "certaines informations")
        + ". Aucun critère demandé mais absent du profil ne reçoit de points."));
    }

    if (b.requiredCoverageBelowHalf) {
      root.appendChild(el("p", "hm-cap",
        "Moins de la moitié des compétences obligatoires sont couvertes ("
        + Math.round(b.requiredCoverage || 0) + " %) : la catégorie affichée est au plus « Partielle »."));
    }

    const list = el("ol", "hm-list");
    const isBonus = (c) => c.code === "NICE";
    const applicable = b.criteria.filter((c) => c.applicable && !isBonus(c));
    const totalW = applicable.reduce((s, c) => s + c.weight, 0) || 1;
    b.criteria.forEach((c) => {
      const li = el("li", "hm-row" + (c.applicable ? "" : " is-na"));
      const top = el("div", "hm-row-top");
      top.appendChild(el("span", "hm-label", c.label));
      const w = c.applicable ? (isBonus(c) ? c.weight : Math.round((100 * c.weight) / totalW)) : 0;
      top.appendChild(el("span", "hm-weight", !c.applicable ? "non pris en compte"
        : isBonus(c) ? "bonus jusqu’à " + w + " points" : "poids " + w + " %"));
      top.appendChild(el("span", "hm-pts", c.applicable ? "+" + fmt(c.points) + " / " + w : "—"));
      li.appendChild(top);
      if (c.applicable) {
        const bar = el("div", "hm-bar");
        const fill = el("i");
        const r = Math.round((c.ratio || 0) * 100);
        fill.style.width = r + "%";
        fill.className = barClass(r);
        bar.appendChild(fill);
        bar.setAttribute("role", "img");
        bar.setAttribute("aria-label", c.label + " : " + r + " %");
        li.appendChild(bar);
      }
      if (c.detail) li.appendChild(el("p", "hm-detail", c.detail));
      if ((c.matched && c.matched.length) || (c.missing && c.missing.length)) {
        const row = el("div", "hm-skill-row");
        if (c.matched && c.matched.length) row.appendChild(chips(c.matched, "is-ok"));
        if (c.missing && c.missing.length) row.appendChild(chips(c.missing, "is-miss"));
        li.appendChild(row);
      }
      list.appendChild(li);
    });
    root.appendChild(list);
    (Array.isArray(b.conditions) ? b.conditions : []).filter((c) => c.applicable).forEach((c) => {
      root.appendChild(el("p", "hm-detail", c.label + " (condition, non notée) : " + c.detail));
    });
    const how = document.createElement("details");
    how.className = "hm-toggle";
    const sum = document.createElement("summary");
    sum.textContent = "Comment ce pourcentage est obtenu";
    const body = document.createElement("div");
    body.appendChild(el("p", "hm-detail",
      "Compétences obligatoires 70, expérience 15, langues 10, formation 5. Un critère absent de l’offre est retiré, et les autres se partagent 100 %. Les compétences appréciées ajoutent un bonus de 0 à 10 points ; le total ne dépasse pas 100."));
    body.appendChild(el("p", "hm-detail",
      "Un critère demandé mais absent du profil compte pour zéro et est signalé comme information manquante. Les critères non demandés par l’offre sont retirés."));
    body.appendChild(el("p", "hm-detail",
      "Catégories : Forte 80 à 100, Bonne 60 à 79, Partielle 40 à 59, Faible 0 à 39. Si moins de la moitié des compétences obligatoires sont couvertes, la catégorie est au plus Partielle. Le lieu et le contrat ne sont pas notés."));
    body.appendChild(el("p", "hm-detail",
      "Le score au dépôt est figé au moment de la candidature. Le score actuel est recalculé si le profil change. Aucun des deux n’est une décision."));
    how.append(sum, body);
    root.appendChild(how);
    root.appendChild(el("p", "hm-foot", cand
      ? "Ce score sert uniquement à classer les offres. Le recruteur lit chaque dossier : aucune décision n’est automatique."
      : "Aide au tri uniquement : aucune décision automatique. Lisez le dossier avant de trancher."));
    return root;
  }

  global.HireLinkMatch = { panel, tier, tierOf, barClass };
})(window);
