/* Espace administration — vue d’ensemble, entreprises, comptes, offres, formules, journaux */
(function () {
  const App = HireLinkApp;
  const session = App.mount({
    search: {
      placeholder: "Rechercher un compte, une entreprise, une offre, une candidature…",
      onQuery: (q) => runSearch(q),
    },
  });
  if (!session) return;

  const esc = App.esc;
  const VIEWS = ["dash", "users", "orgs", "offers", "apps", "prep", "verification", "billing", "logs", "settings", "sources", "support", "catalog"];
  /** Un seul fichier pour plusieurs vues : l'onglet du navigateur dit laquelle est ouverte. */
  const VIEW_TITLE = {
    dash: "Aperçu", users: "Utilisateurs", orgs: "Entreprises", offers: "Offres", apps: "Candidatures",
    prep: "Préparation & experts", verification: "Vérification",
    billing: "Facturation", logs: "Journaux", settings: "Réglages", sources: "Sources de recherche",
    support: "Messages du support", catalog: "Valeurs proposées",
  };
  const VIEW_ALIASES = {
    plans: "billing", audit: "logs", emails: "logs", external: "sources",
  };
  const SOURCE_ROLE = {
    maroc: "Import catalogue — offres stockées puis proposées aux candidats",
    "web-search": "Recherche instantanée — interrogé à chaque recherche, rien n’est stocké",
    "web-fallback": "Secours web — utilisé si les autres sites ne répondent pas",
    remote: "Import catalogue — offres remote synchronisées",
    ats: "Import catalogue — carrières d’entreprise (Greenhouse, Lever, Ashby…)",
    aggregator: "Import catalogue — agrégateur d’annonces",
    "public-competition": "Import catalogue — concours publics",
    "pending-authorization": "En attente d’accord écrit de l’éditeur — aucune offre importée",
  };
  const STATUS_FR = App.STATUS_FR;
  const ROLE_FR = { CANDIDAT: "Candidat", RECRUTEUR: "Recruteur", ADMINISTRATEUR: "Administrateur", FORMATEUR: "Expert" };
  const ORG_ROLE_FR = { OWNER: "Créateur", RECRUTEUR: "Recruteur", HIRING_MANAGER: "Accès limité" };
  const ORG_ROLE_TONE = { OWNER: "rc-pill--rose", RECRUTEUR: "", HIRING_MANAGER: "rc-pill--info" };
  /** Filtre de rôle : rôle plateforme, rôle dans l'entreprise (OWNER) ou comptes désactivés. */
  function userMatches(u, f) {
    if (f === "all") return true;
    if (f === "inactive") return u.active === false;
    if (f === "OWNER") return u.orgRole === f;
    return u.role === f;
  }

  const state = { orgs: [], plans: [], users: [], aiUsage: {}, overview: null, charts: null, granularity: "week", chartMonths: 12, plansView: "subs", orgFilter: "all", userFilter: "all", offers: [], reports: { queue: [], handled: [] }, offerFilter: "all", invoiceStatus: "ALL", invoicePanel: null, invoiceParty: "", planPane: "plans", billingAud: "ENTREPRISE", logPane: "audit", prepPane: "packs", prepSettings: null, trainers: [], packs: [],
    verif: { overview: null, cases: [], filter: "PENDING", type: "", q: "", selectedId: null, detail: null, evReason: null, specReason: null } };

  const money = (n) => Number(n || 0).toLocaleString("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + " MAD";
  const mad = (n) => Math.round(Number(n || 0)).toLocaleString("fr-FR") + " MAD";
  const num = (n) => Number(n || 0).toLocaleString("fr-FR");
  const planLabel = (code) => (state.plans.find((p) => p.code === code) || {}).label || ({ ACCES: "Gratuit", PREMIUM: "HireLink Pro", ENTREPRISE: "HireLink Pro" })[code] || code;
  const $ = (id) => document.getElementById(id);
  const fail = (title, err) => App.toast(title, (err && err.message) || "Action impossible pour le moment.", "danger");
  const ico = (n) => (window.HLIcons ? HLIcons.svg(n) : "");

  /* ------------------------------------------------------------- navigation */
  function show(view) {
    // Lien contextuel : #orgs/pending, #users/CANDIDAT… ouvre l'onglet déjà filtré.
    const sub = String(view || "").split("/")[1];
    view = String(view || "").split("/")[0];
    if (VIEW_ALIASES[view]) {
      if (view === "emails") state.logPane = "emails";
      if (view === "audit") state.logPane = "audit";
      if (view === "plans" || view === "invoices") state.planPane = view === "invoices" ? "invoices" : "plans";
      view = VIEW_ALIASES[view];
    }
    if (VIEWS.indexOf(view) < 0) view = "dash";
    if (view === "prep" && ["packs", "applications", "trainers", "earnings", "ratings", "settings"].indexOf(sub) >= 0) {
      state.prepPane = sub;
    }
    if (sub) setTimeout(() => {
      const bar = $(({ orgs: "org-filter", users: "user-filter", offers: "offer-filter", verification: "verif-filter" })[view] || "");
      const chip = bar && bar.querySelector('[data-f="' + sub + '"]');
      if (chip) chip.click();
      if (view === "billing") {
        const pane = sub === "pending" ? "invoices" : (["plans", "invoices", "ai"].indexOf(sub) >= 0 ? sub : state.planPane);
        if (sub === "pending") state.invoiceStatus = "NON_PAYEE";
        setPlanPane(pane);
      }
      if (view === "logs") setLogPane(sub === "emails" ? "emails" : "audit");
    }, 0);
    VIEWS.forEach((id) => {
      const el = $("view-" + id);
      if (el) el.hidden = id !== view;
    });
    document.title = (VIEW_TITLE[view] || "Administration") + " · Administration — HireLink";
    App.setActive(view);
    if (view === "logs") {
      setLogPane(state.logPane);
      if (state.logPane === "emails") loadEmails(); else loadAudit();
    }
    if (view === "settings") loadAiProviders();
    if (view === "sources") loadExternal();
    if (view === "apps") paintApps();
    if (view === "billing") setPlanPane(state.planPane);
    if (view === "catalog") loadCatalogTerms();
    if (view === "support") loadSupport();
    if (view === "prep") {
      setPrepPane(state.prepPane);
      loadPrep();
    }
    if (view === "verification" && !sub) loadVerification();
    window.scrollTo(0, 0);
  }
  window.addEventListener("hashchange", () => show((location.hash || "").slice(1)));

  function setLogPane(pane) {
    state.logPane = pane === "emails" ? "emails" : "audit";
    const sw = $("logs-switch");
    if (sw) sw.querySelectorAll("[data-lv]").forEach((b) => {
      const on = b.dataset.lv === state.logPane;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
    document.querySelectorAll("#view-logs [data-log]").forEach((p) => { p.hidden = p.dataset.log !== state.logPane; });
  }
  if ($("logs-switch")) $("logs-switch").addEventListener("click", (e) => {
    const b = e.target.closest("[data-lv]");
    if (!b) return;
    setLogPane(b.dataset.lv);
    if (state.logPane === "emails") loadEmails(); else loadAudit();
  });

  const verifyPill = (o) => '<span class="rc-pill ' + (o.verified ? "rc-pill--ok" : "rc-pill--warn") + '">' + esc(o.verified ? "Vérifiée" : (o.statusLabel || "Non vérifiée")) + "</span>";
  const accessPill = (o) => {
    const st = o.accessStatus || "ACTIVE";
    return '<span class="rc-pill ' + (st === "ACTIVE" ? "rc-pill--ok" : st === "DISABLED" ? "rc-pill--warn" : "rc-pill--danger") + '">' + esc(o.accessLabel || "Active") + "</span>";
  };

  /* ------------------------------------------------------- graphiques (SVG) */
  const SVGNS = 'xmlns="http://www.w3.org/2000/svg"';
  const DONUT_COLORS = ["#d9b98a", "#a8455a", "#7a2032"];
  const DONUT_COLORS_CAND = ["#e8dccd", "#7a2032"];

  function hbar(value, max) {
    const w = max ? Math.max(value ? 2 : 0, Math.round((value / max) * 100)) : 0;
    return "<svg " + SVGNS + ' viewBox="0 0 100 18" preserveAspectRatio="none" aria-hidden="true">' +
      '<rect x="0" y="3" width="100" height="12" rx="6" fill="var(--paper-2, #f3efe9)"></rect>' +
      '<rect x="0" y="3" width="' + w + '" height="12" rx="6" fill="#7a2032"></rect></svg>';
  }

  function donut(title, rows, colors, unit, swatch) {
    const total = rows.reduce((a, r) => a + Number(r.count || 0), 0);
    const R = 52, C = 2 * Math.PI * R;
    let offset = 0;
    const arcs = total ? rows.map((r, i) => {
      const len = (Number(r.count || 0) / total) * C;
      const arc = len > 0 ? '<circle cx="75" cy="75" r="' + R + '" fill="none" stroke="' + colors[i % colors.length] + '" stroke-width="20" stroke-dasharray="' +
        len.toFixed(2) + " " + (C - len).toFixed(2) + '" stroke-dashoffset="' + (-offset).toFixed(2) + '" transform="rotate(-90 75 75)"><title>' + esc(r.label + " : " + r.count) + "</title></circle>" : "";
      offset += len;
      return arc;
    }).join("") : '<circle cx="75" cy="75" r="' + R + '" fill="none" stroke="var(--line)" stroke-width="20"></circle>';
    return '<div class="adm-donut"><h3>' + esc(title) + "</h3><svg " + SVGNS + ' viewBox="0 0 150 150" role="img" aria-label="' + esc(title) + '">' + arcs +
      '<text x="75" y="76" text-anchor="middle" class="adm-donut-total">' + num(total) + '</text><text x="75" y="94" text-anchor="middle" class="adm-donut-sub">' + esc(unit) + "</text></svg>" +
      '<ul class="adm-legend">' + rows.map((r, i) => '<li><i class="' + swatch + i + '"></i>' + esc(r.label) + "<b>" + num(r.count) + "</b></li>").join("") + "</ul></div>";
  }

  function histogram(buckets, granularity) {
    const W = 760, H = 230, padL = 34, padB = 28, padT = 16;
    const n = buckets.length || 1;
    const max = Math.max(1, ...buckets.map((b) => b.candidates + b.recruiters));
    const step = Math.max(1, Math.ceil(max / 4));
    const top = step * 4;
    const plotH = H - padB - padT;
    const slot = (W - padL - 8) / n;
    const bw = Math.min(38, slot * 0.62);
    const y = (v) => padT + plotH - (v / top) * plotH;
    let g = "";
    for (let t = 0; t <= top; t += step) {
      g += '<line class="adm-grid-line" x1="' + padL + '" x2="' + (W - 4) + '" y1="' + y(t).toFixed(1) + '" y2="' + y(t).toFixed(1) + '"></line>' +
        '<text x="' + (padL - 8) + '" y="' + (y(t) + 4).toFixed(1) + '" text-anchor="end">' + t + "</text>";
    }
    const fmt = (iso) => granularity === "month"
      ? window.HireLinkDates.monthShort(iso)
      : window.HireLinkDates.dayMonth(iso);
    const bars = buckets.map((b, i) => {
      const x = padL + i * slot + (slot - bw) / 2;
      const yc = y(b.candidates), yr = y(b.candidates + b.recruiters);
      const label = (granularity === "month" ? "Mois de " : "Semaine du ") + fmt(b.start) + " : " + b.candidates + " candidat(s), " + b.recruiters + " recruteur(s)";
      return "<g><title>" + esc(label) + "</title>" +
        '<rect class="adm-bar-c" x="' + x.toFixed(1) + '" y="' + yc.toFixed(1) + '" width="' + bw.toFixed(1) + '" height="' + (padT + plotH - yc).toFixed(1) + '" rx="3"></rect>' +
        '<rect class="adm-bar-r" x="' + x.toFixed(1) + '" y="' + yr.toFixed(1) + '" width="' + bw.toFixed(1) + '" height="' + (yc - yr).toFixed(1) + '" rx="3"></rect>' +
        (b.candidates + b.recruiters ? '<text class="adm-val" x="' + (x + bw / 2).toFixed(1) + '" y="' + (yr - 5).toFixed(1) + '" text-anchor="middle">' + (b.candidates + b.recruiters) + "</text>" : "") +
        '<text x="' + (x + bw / 2).toFixed(1) + '" y="' + (H - 9) + '" text-anchor="middle">' + esc(fmt(b.start)) + "</text></g>";
    }).join("");
    return "<svg " + SVGNS + ' viewBox="0 0 ' + W + " " + H + '" role="img" aria-label="Inscriptions">' + g +
      '<line class="adm-axis" x1="' + padL + '" x2="' + (W - 4) + '" y1="' + (padT + plotH) + '" y2="' + (padT + plotH) + '"></line>' + bars + "</svg>";
  }

  /* -------------------------------------------------------------- vue d'ensemble */
  function paintDash() {
    const o = state.overview;
    if (!o) return;
    const rev = o.revenue || {}, people = o.people || {}, co = o.companies || {}, act = o.activity || {}, pend = o.pending || {};
    const kpi = (label, value, hint, href, cls) => '<a class="adm-kpi' + (cls ? " " + cls : "") + '" href="' + href + '"><small>' + esc(label) + "</small><b>" + esc(value) + "</b><span>" + esc(hint || "") + "</span></a>";
    const byPlan = rev.byPlan || [];
    const payingSubs = byPlan.filter((p) => Number(p.monthlyMad) > 0).reduce((a, p) => a + Number(p.subscribers || 0), 0);
    $("dash-kpis").innerHTML =
      kpi("Revenu mensuel des formules actives", mad(rev.monthlyActive), App.plural(payingSubs, "abonnement payant", "abonnements payants") + " × prix mensuel de chaque formule → ouvre les formules", "#billing/plans", "is-money") +
      kpi("Encaissé sur 30 jours", money(rev.collectedLast30Days), "Factures réglées ces 30 derniers jours · depuis le lancement : " + money(rev.collectedTotal) + " → ouvre les factures", "#billing/invoices", "is-money") +
      kpi("Entreprises actives", num(co.active), num(co.verified) + " avec badge · " + num(co.disabled) + " désactivées → ouvre les entreprises", "#orgs/all") +
      kpi("Comptes actifs", num(people.active), num(people.seenLast30Days) + " connectés ces 30 derniers jours → ouvre les comptes", "#users/all") +
      kpi("Offres en ligne", num(act.publishedOffers), num(act.offers) + " offres au total → ouvre les offres en ligne", "#offers/online") +
      kpi("Candidatures", num(act.applications), "Toutes offres confondues → ouvre la répartition par statut", "#apps");
    const maxRev = Math.max(0, ...byPlan.map((p) => p.monthlyTotal));
    const packs = rev.packs || [];
    const maxPack = Math.max(0, ...packs.map((p) => Number(p.collected || 0)));
    const packBar = (p) => '<div class="adm-hbar"><div class="adm-hbar-label"><strong>' + esc(p.label) + "</strong><span>Pack · " +
      App.plural(p.sold, "vente", "ventes") + "</span></div>" + hbar(Number(p.collected || 0), maxPack) +
      '<div class="adm-hbar-val">' + mad(p.collected) + "<small>" + App.plural(p.sold, "vente", "ventes") + "</small></div></div>";
    $("dash-revenue").innerHTML = byPlan.map((p) =>
      '<div class="adm-hbar"><div class="adm-hbar-label"><strong>' + esc(p.label) + "</strong><span>" + esc(p.audience) + " · " + App.plural(p.subscribers, "abonné", "abonnés") + "</span></div>" +
      hbar(p.monthlyTotal, maxRev) + '<div class="adm-hbar-val">' + mad(p.monthlyTotal) + "<small>" + (p.monthlyMad ? mad(p.monthlyMad) + " / mois" : "Gratuite") + "</small></div></div>").join("") +
      (packs.length ? '<div class="adm-hbar-sep">Packs ponctuels — achats uniques</div>' + packs.map(packBar).join("") : "");
    const collected = (rev.collectedByPlan || []).map((c) => c.label + " " + money(c.amount)).join(" · ");
    $("dash-revenue-note").textContent = "Encaissé des abonnements depuis le lancement : " + (collected || "aucune facture réglée pour le moment") + "." +
      (packs.length ? " Packs : " + money(rev.packsCollected) + " sur " + App.plural(rev.packsSold, "achat", "achats") + "." : "");

    paintPlanDist();

    const s = o.signups || { buckets: [] };
    $("dash-signups").innerHTML = histogram(s.buckets || [], s.granularity);

    const tile = (t) => '<a class="db-action' + (!t.count ? " is-zero" : "") + (t.tone && t.count ? " is-" + t.tone : "") + '" href="' + t.href + '"><span class="db-action-ico" aria-hidden="true">' + ico(t.icon) +
      '</span><span class="db-action-txt"><b>' + (t.count ? num(t.count) : "0") + "</b><strong>" + esc(t.title) + "</strong><small>" + esc(t.count ? t.sub : t.calm) + '</small></span><span class="db-go" aria-hidden="true">' + ico("right") + "</span></a>";
    $("db-actions").innerHTML = [
      { icon: "card", title: "Factures non payées", count: pend.unpaidInvoices, tone: "warn", sub: "Reste à recevoir : " + money(pend.unpaidAmount), calm: "Aucune facture non payée", href: "#billing/invoices" },
      { icon: "shield", title: "Entreprises sans badge", count: pend.companiesWithoutBadge, tone: "info", sub: "Sans dossier de vérification approuvé", calm: "Toutes les entreprises actives sont vérifiées", href: "#orgs/pending" },
      { icon: "inbox", title: "E-mails en échec", count: pend.failedEmails7Days, tone: "danger", sub: "Ces 7 derniers jours", calm: "Aucun échec d’envoi cette semaine", href: "#logs/emails" },
      { icon: "ban", title: "Offres suspendues", count: pend.suspendedOffers, tone: "warn", sub: "En attente d’une décision", calm: "Aucune offre suspendue", href: "#offers/suspended" },
    ].map(tile).join("");
    paintRevenueTimeline();
    syncNavBadges();
  }

  async function paintRevenueTimeline() {
    const box = $("dash-revenue-time");
    const note = $("dash-revenue-time-note");
    if (!box) return;
    if (!state.charts) {
      try {
        state.charts = await HireLinkAPI.api("/admin/charts?months=" + state.chartMonths, { noDedupe: true });
      } catch (err) {
        box.innerHTML = '<p class="adm-empty-cell">Encaissements indisponibles.</p>';
        if (note) note.textContent = err.message || "";
        return;
      }
    }
    const months = (state.charts && state.charts.revenueByMonth) || [];
    const span = Number((state.charts && state.charts.months) || state.chartMonths);
    const totals = months.map((m) => Number(m.totalTtc || 0));
    const sum = totals.reduce((a, b) => a + b, 0);
    if (!months.length || sum === 0) {
      box.innerHTML = '<p class="adm-empty-cell">Aucun encaissement sur les ' + span + " derniers mois.</p>";
      if (note) note.textContent = "Les factures payées apparaissent ici dès leur règlement.";
      return;
    }
    const max = Math.max(0, ...totals);
    // Axe des montants : graduations rondes (0, 2 000, 4 000…) pour lire les barres sans survol.
    const raw = max / 4;
    const pow = Math.pow(10, Math.floor(Math.log10(raw || 1)));
    const n = raw / pow;
    const step = Math.max(1, (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * pow);
    const top = max ? Math.ceil(max / step) * step : 0;
    const ticks = [];
    for (let t = 0; t <= top + 1e-9; t += step) ticks.push(t);
    const w = 560, h = 190, padL = 56, padR = 8, padT = 12, padB = 30;
    const base = h - padB, plotH = base - padT, gap = 10;
    const barW = (w - padL - padR - gap * (months.length - 1)) / months.length;
    const yOf = (v) => base - (top ? (v / top) * plotH : 0);
    const bar = (cls, x, y, hh, title) => '<rect class="' + cls + '" x="' + x.toFixed(1) + '" y="' + y.toFixed(1) +
      '" width="' + barW.toFixed(1) + '" height="' + Math.max(1.5, hh).toFixed(1) + '" rx="3"><title>' + esc(title) + "</title></rect>";
    const packs = months.reduce((a, m) => a + Number(m.packTtc || 0), 0);
    const subs = months.reduce((a, m) => a + Number(m.subscriptionTtc || 0), 0);
    box.innerHTML = '<svg viewBox="0 0 ' + w + " " + h + '" ' + SVGNS + ' role="img" aria-label="Encaissements mensuels, abonnements et packs séparés">' +
      ticks.map((t) => '<line class="adm-grid-line" x1="' + padL + '" x2="' + (w - padR) + '" y1="' + yOf(t).toFixed(1) + '" y2="' + yOf(t).toFixed(1) + '"></line>' +
        '<text x="' + (padL - 8) + '" y="' + (yOf(t) + 4).toFixed(1) + '" text-anchor="end">' + num(t) + "</text>").join("") +
      months.map((m, i) => {
        const x = padL + i * (barW + gap);
        const sub = Number(m.subscriptionTtc || 0);
        const pack = Number(m.packTtc || 0);
        const label = App.fmtMonth(m.month);
        const hSub = top ? (sub / top) * plotH : 0;
        const hPack = top ? (pack / top) * plotH : 0;
        return (hSub ? bar("adm-rev-sub", x, base - hSub, hSub, label + " · abonnements " + money(sub)) : "") +
          (hPack ? bar("adm-rev-pack", x, base - hSub - hPack, hPack, label + " · packs préparatoires " + money(pack)) : "") +
          '<text x="' + (x + barW / 2).toFixed(1) + '" y="' + (h - 8) + '" text-anchor="middle">' + esc(label) + "</text>";
      }).join("") +
      '<line class="adm-axis" x1="' + padL + '" x2="' + (w - padR) + '" y1="' + base + '" y2="' + base + '"></line></svg>' +
      '<div class="adm-hist-legend"><span><i class="c"></i>Abonnements</span><span><i class="r"></i>Packs préparatoires</span></div>';
    if (note) {
      note.textContent = "Total " + span + " mois : " + money(sum) + " · " + money(subs) + " d’abonnements et " + money(packs) + " de packs.";
    }
  }

  /** Répartition : abonnés par formule, ou packs réellement vendus (factures payées). */
  function paintPlanDist() {
    const box = $("dash-plans");
    if (!box) return;
    const sub = $("dash-plans-sub");
    if (state.plansView === "packs") {
      const packs = (state.overview && state.overview.revenue && state.overview.revenue.packs) || [];
      box.classList.add("adm-donuts--single");
      box.innerHTML = donut("Packs vendus", packs.map((p) => ({ label: p.label, count: p.sold })), DONUT_COLORS, "packs vendus", "adm-sw-c") +
        (packs.length ? "" : '<p class="adm-foot-note">Aucun pack payé pour le moment.</p>');
      if (sub) sub.textContent = "Packs payés, par offre — un pack est un achat unique.";
    } else {
      const dist = (state.overview && state.overview.distribution) || {};
      box.classList.remove("adm-donuts--single");
      box.innerHTML = donut("Entreprises", dist.companies || [], DONUT_COLORS, "entreprises", "adm-sw-c") +
        donut("Candidats", dist.candidates || [], DONUT_COLORS_CAND, "candidats", "adm-sw-k");
      if (sub) sub.textContent = "Entreprises et candidats abonnés.";
    }
  }

  /** Période du graphique d'encaissements : le serveur borne (1 à 24) et rend les totaux. */
  if ($("rev-span")) $("rev-span").addEventListener("click", (e) => {
    const b = e.target.closest("[data-m]");
    if (!b) return;
    state.chartMonths = Number(b.dataset.m) || 12;
    state.charts = null;
    $("rev-span").querySelectorAll(".rc-chip").forEach((c) => c.classList.toggle("is-on", c === b));
    refresh("charts");
  });

  function syncNavBadges() {
    if (!App.setNavBadges) return;
    const pend = (state.overview && state.overview.pending) || {};
    const inactive = (state.users || []).filter((u) => u.active === false).length;
    App.setNavBadges({
      users: inactive,
      orgs: Number(pend.companiesWithoutBadge || 0),
      offers: Number(pend.suspendedOffers || 0),
      apps: 0,
      billing: Number(pend.unpaidInvoices || 0),
      logs: Number(pend.failedEmails7Days || 0),
    });
  }

  async function paintApps() {
    const statusBox = $("apps-status");
    const topBody = $("apps-top-body");
    const kpis = $("apps-kpis");
    if (!statusBox) return;
    try {
      if (!state.charts) state.charts = await HireLinkAPI.api("/admin/charts?months=" + state.chartMonths, { noDedupe: true });
    } catch (err) { fail("Candidatures", err); return; }
    const by = (state.charts && state.charts.applicationsByStatus) || {};
    const order = ["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW", "REJECTED", "WITHDRAWN"];
    const keys = order.filter((k) => by[k] != null).concat(Object.keys(by).filter((k) => order.indexOf(k) < 0));
    const rows = keys.map((k) => ({ code: k, label: STATUS_FR[k] || k, count: Number(by[k] || 0) }));
    const total = rows.reduce((a, r) => a + r.count, 0);
    const max = Math.max(0, ...rows.map((r) => r.count));
    const active = rows.filter((r) => App.ACTIVE.indexOf(r.code) >= 0).reduce((a, r) => a + r.count, 0);
    if (kpis) {
      kpis.innerHTML =
        '<div class="adm-kpi"><small>Total candidatures</small><b>' + num(total) + "</b><span>Toutes offres</span></div>" +
        '<div class="adm-kpi"><small>En cours</small><b>' + num(active) + "</b><span>Soumise → entretien</span></div>" +
        '<div class="adm-kpi"><small>Entretiens</small><b>' + num(by.INTERVIEW || 0) + "</b><span>Statut entretien</span></div>" +
        '<div class="adm-kpi"><small>Refus</small><b>' + num(by.REJECTED || 0) + "</b><span>Statut refusée</span></div>";
    }
    statusBox.innerHTML = rows.length
      ? rows.map((r) =>
        '<div class="adm-hbar"><div class="adm-hbar-label"><strong>' + esc(r.label) + "</strong><span>" + num(r.count) + "</span></div>" +
        hbar(r.count, max) + '<div class="adm-hbar-val">' + (total ? Math.round((r.count / total) * 100) : 0) + " %</div></div>").join("")
      : '<p class="rc-muted">Aucune candidature.</p>';
    if (topBody) {
      const top = (state.offers || []).slice().sort((a, b) => Number(b.applications || 0) - Number(a.applications || 0)).slice(0, 12);
      topBody.innerHTML = top.length ? top.map((o) => {
        const st = App.offerState(o);
        return "<tr><td><strong>" + esc(o.title) + "</strong></td><td>" + esc(o.organization || "compte individuel") +
          '</td><td><span class="rc-pill ' + (st.key === "online" ? "rc-pill--ok" : st.key === "suspended" ? "rc-pill--danger" : "") + '">' + esc(st.label) +
          "</span></td><td>" + num(o.applications || 0) + "</td></tr>";
      }).join("") : '<tr><td colspan="4" class="adm-empty-cell">Aucune offre.</td></tr>';
    }
  }

  if ($("apps-refresh")) $("apps-refresh").addEventListener("click", () => {
    state.charts = null;
    refresh("charts", "offers").then(() => paintApps()).catch((err) => fail("Candidatures", err));
  });

  $("dash-refresh").addEventListener("click", () => refresh("overview").catch((err) => fail("Vue d’ensemble", err)));
  $("dash-gran").addEventListener("click", (e) => {
    const b = e.target.closest("[data-g]");
    if (!b || b.dataset.g === state.granularity) return;
    state.granularity = b.dataset.g;
    $("dash-gran").querySelectorAll(".rc-seg-btn").forEach((x) => x.classList.toggle("is-on", x === b));
    refresh("overview").catch((err) => fail("Inscriptions", err));
  });
  if ($("dash-plans-switch")) $("dash-plans-switch").addEventListener("click", (e) => {
    const b = e.target.closest("[data-rp]");
    if (!b || b.dataset.rp === state.plansView) return;
    state.plansView = b.dataset.rp === "packs" ? "packs" : "subs";
    $("dash-plans-switch").querySelectorAll(".rc-seg-btn").forEach((x) => x.classList.toggle("is-on", x === b));
    paintPlanDist();
  });

  /* ------------------------------------------------------------ entreprises */
  const PAID = ["PROFESSIONNEL", "ENTREPRISE", "PREMIUM"];
  function paintOrgs() {
    const q = ($("org-search").value || "").trim();
    const f = state.orgFilter;
    const rows = HireLinkSearch.rank(state.orgs.filter((o) => {
      const st = o.accessStatus || "ACTIVE";
      if (f === "removed") return st === "REMOVED";
      if (st === "REMOVED") return false;
      if (f === "disabled") return st === "DISABLED";
      if (f === "verified") return o.verified;
      if (f === "pending") return !o.verified && st === "ACTIVE";
      if (f === "paid") return PAID.indexOf(o.planTier) >= 0;
      return true;
    }), q, [{ get: (o) => o.name, weight: 3 }, { get: (o) => o.city, weight: 2 }, { get: (o) => o.ownerEmail, weight: 1 }, { get: (o) => o.ice, weight: 2 }]);
    const body = $("orgs-body");
    if (!rows.length) {
      body.innerHTML = '<tr><td colspan="7"></td></tr>';
      HireLinkSearch.emptyState(body.firstChild.firstChild, q, { emptyTitle: "Aucune entreprise ne correspond", onClear: () => { $("org-search").value = ""; paintOrgs(); } });
      return;
    }
    body.innerHTML = rows.map((o) => {
      const logo = o.logoUrl && HireLinkAPI.mediaUrl ? HireLinkAPI.mediaUrl(o.logoUrl) : "";
      return '<tr><td><div class="rc-logo-row"><span class="rc-orgmark rc-orgmark--md">' + (logo ? '<img alt="" loading="lazy" data-initials="' + esc(App.initials(o.name)) + '" src="' + esc(logo) + '" />' : esc(App.initials(o.name))) + "</span>" +
        '<div class="rc-cell-main"><strong>' + esc(o.name) + '</strong><span class="rc-cell-sub">' + esc([o.sector, o.city].filter(Boolean).join(" · ") || o.ownerEmail || "—") + "</span></div></div></td>" +
        "<td>" + esc(o.planLabel || planLabel(o.planTier)) + "</td><td>" + verifyPill(o) + "</td><td>" + accessPill(o) + "</td><td>" + o.memberCount + "</td><td>" + o.offerCount + "</td>" +
        '<td><div class="rc-row-actions"><button type="button" class="btn btn-soft btn-sm" data-open="' + o.id + '">Détails</button></div></td></tr>';
    }).join("");
    body.querySelectorAll("img[data-initials]").forEach((img) => {
      img.addEventListener("error", () => { if (img.parentNode) img.parentNode.textContent = img.dataset.initials; });
    });
    HireLinkSearch.mark(body, q);
  }
  $("orgs-body").addEventListener("click", (e) => {
    const b = e.target.closest("[data-open]");
    if (b) openOrg(Number(b.dataset.open));
  });
  $("org-search").addEventListener("input", App.debounce(paintOrgs, 120));
  $("org-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.orgFilter = b.dataset.f;
    $("org-filter").querySelectorAll(".rc-chip").forEach((c) => c.classList.toggle("is-on", c === b));
    paintOrgs();
  });

  /** Confirmation, appel, rafraîchissement : chaque bouton de gestion passe par ici. */
  const ORG_ACTIONS = {
    unverify: { title: "Retirer le badge « Entreprise vérifiée » ?", text: "Le badge disparaît des offres et de la page entreprise. La publication reste possible avec la mention « Entreprise non vérifiée ». Pour suspendre la publication, utilisez la suspension du dossier dans le centre de vérification.", label: "Retirer le badge", danger: true,
      run: (o) => HireLinkAPI.api("/admin/organizations/" + o.id, { method: "PATCH", body: { verified: false } }), done: "Badge retiré" },
    recheck: { title: "Relancer le contrôle automatique ?", text: "Réservé aux entreprises sans dossier : le contrôle est refait sur l’e-mail du créateur de l’espace. Une entreprise avec dossier se décide dans le centre de vérification.", label: "Relancer", danger: false,
      run: (o) => HireLinkAPI.api("/admin/organizations/" + o.id + "/recheck", { method: "POST" }), done: "Contrôle relancé" },
    disable: { title: "Désactiver cette entreprise ?", text: "Les membres ne peuvent plus se connecter (leurs sessions sont fermées) et les offres en ligne sont retirées de la vitrine. Rien n’est supprimé : la réactivation rétablit les comptes et les offres.", label: "Désactiver", danger: true,
      run: (o) => HireLinkAPI.api("/admin/organizations/" + o.id + "/active", { method: "PATCH", body: { active: false } }), done: "Entreprise désactivée" },
    enable: { title: "Réactiver cette entreprise ?", text: "Les comptes et les offres mis en pause par la désactivation sont rétablis.", label: "Réactiver", danger: false,
      run: (o) => HireLinkAPI.api("/admin/organizations/" + o.id + "/active", { method: "PATCH", body: { active: true } }), done: "Entreprise réactivée" },
    remove: { title: "Retirer définitivement cette entreprise ?", text: "Les membres perdent l’accès et les offres quittent la vitrine. Les factures et l’historique sont conservés. Cette action ne peut pas être annulée depuis l’administration.", label: "Retirer l’entreprise", danger: true,
      run: (o) => HireLinkAPI.api("/admin/organizations/" + o.id, { method: "DELETE" }), done: "Entreprise retirée" },
  };

  async function openOrg(id) {
    let org;
    try { org = await HireLinkAPI.api("/admin/organizations/" + id); } catch (err) { return fail("Entreprise", err); }
    const st = org.accessStatus || "ACTIVE";
    const members = (org.members || []).map((m) =>
      '<li class="rc-item"><div class="rc-item-main"><strong>' + esc(m.fullName) + '</strong><span class="rc-muted">' + esc(m.email) + "</span></div>" +
      '<span class="rc-pill ' + (ORG_ROLE_TONE[m.role] || "") + '">' + esc(ORG_ROLE_FR[m.role] || m.role) + "</span>" +
      (m.active ? "" : ' <span class="rc-pill rc-pill--danger">Désactivé</span>') + "</li>").join("");
    const meta = (k, v) => "<div><dt>" + esc(k) + "</dt><dd>" + v + "</dd></div>";
    const actions = [];
    if (st !== "REMOVED") {
      if (org.verified) actions.push(["unverify", "btn-ghost btn-danger-ghost", "Retirer la vérification"]);
      else if (st === "ACTIVE") actions.push(["recheck", "btn-soft", "Relancer la vérification"]);
      actions.push(st === "DISABLED" ? ["enable", "btn-soft", "Réactiver l’entreprise"] : ["disable", "btn-ghost", "Désactiver l’entreprise"]);
      actions.push(["remove", "btn-ghost btn-danger-ghost", "Retirer l’entreprise"]);
    }
    const body =
      '<dl class="adm-org-meta">' +
      meta("Badge", verifyPill(org)) + meta("État", accessPill(org)) +
      meta("Créateur de l’espace", esc(org.ownerName || "—") + '<br><span class="rc-muted">' + esc(org.ownerEmail || "") + "</span>") +
      meta("Domaine de l’e-mail", esc(org.emailDomain || "—")) +
      meta("Formule", esc(org.planLabel || planLabel(org.planTier))) + meta("Offres", esc(String(org.offerCount))) +
      meta("ICE", esc(org.ice || "Non renseigné")) + meta("Inscrite le", esc(org.createdAt ? App.fmtDate(org.createdAt) : "—")) +
      "</dl>" +
      '<h4 class="adm-section-title">Équipe</h4><ul class="rc-list adm-members">' + (members || "<li class='rc-muted'>Aucun membre actif.</li>") + "</ul>" +
      '<p class="adm-note">La formule est en lecture seule : un passage à une formule payante se fait par le règlement de la facture.</p>' +
      '<h4 class="adm-section-title">Facturation</h4>' +
      '<p class="adm-note">' + esc((org.billing && org.billing.statusLabel) || "Sans abonnement payant") + " · " +
        App.plural(Number((org.billing && org.billing.invoiceCount) || 0), "facture", "factures") +
        " · " + money((org.billing || {}).paidTtc) + " encaissés · reste à recevoir " + money((org.billing || {}).dueTtc) + ".</p>" +
      '<p class="adm-note">Choisissez un mois pour afficher les factures de cette entreprise sur cette période.</p>' +
      '<div id="org-invoices"></div>' +
      (actions.length ? '<div class="adm-org-actions">' + actions.map((a) => '<button type="button" class="btn ' + a[1] + ' btn-sm" data-org-act="' + a[0] + '">' + esc(a[2]) + "</button>").join("") + "</div>" : "");
    let chosen = null;
    const ok = await HireLink.openModal({
      title: org.name, description: "Fiche entreprise", large: true, bodyHtml: body, confirmLabel: "Fermer", hideCancel: true,
      onReady: (api) => {
        api.root.querySelectorAll("[data-org-act]").forEach((b) => {
          b.onclick = () => { chosen = b.dataset.orgAct; HireLink.closeModal(true); };
        });
        const host = api.root.querySelector("#org-invoices");
        HireLinkInvoices.mount(host, null, {
          base: "/admin/invoices",
          extra: "organizationId=" + encodeURIComponent(id),
          tabPreview: true,
          totals: true,
          monthly: true,
          size: 10,
          emptyText: "Aucune facture pour cette entreprise.",
        });
      },
    });
    if (!ok || !chosen) return;
    const a = ORG_ACTIONS[chosen];
    const sure = await Mascotte.confirm({ title: a.title, description: org.name + " — " + a.text, confirmLabel: a.label, cancelLabel: "Annuler", danger: a.danger });
    if (!sure) return;
    try {
      const res = await a.run(org);
      App.toast(a.done, chosen === "recheck" ? (res && res.verified ? org.name + " est de nouveau vérifiée." : org.name + " : contrôle non concluant, pas de badge.") : org.name, "ok");
      await refresh("orgs", "users", "overview", "offers");
    } catch (err) { fail("Entreprise", err); }
  }

  /* ----------------------------------------------------------------- comptes */
  function paintUsers() {
    const q = ($("user-search").value || "").trim();
    const org = ($("user-org").value || "");
    const rows = HireLinkSearch.rank(state.users.filter((u) => userMatches(u, state.userFilter) && (!org || String(u.orgId) === org)), q,
      [{ get: (u) => u.fullName, weight: 3 }, { get: (u) => u.email, weight: 2 }, { get: (u) => u.orgName, weight: 1 }]);
    const body = $("users-body");
    if (!rows.length) {
      body.innerHTML = '<tr><td colspan="6"></td></tr>';
      HireLinkSearch.emptyState(body.firstChild.firstChild, q, { emptyTitle: "Aucun compte ne correspond", onClear: () => { $("user-search").value = ""; $("user-org").value = ""; paintUsers(); } });
      return;
    }
    body.innerHTML = rows.map((u) => {
      const self = u.id === session.userId;
      // La désactivation d'un compte coupe aussi ses sessions ; le dossier reste consultable pour tous.
      const toggle = self ? ""
        : '<button type="button" class="btn ' + (u.active ? "btn-ghost btn-danger-ghost" : "btn-soft") + ' btn-sm" data-user="' + u.id + '" data-act="toggle">' + (u.active ? "Désactiver" : "Réactiver") + "</button>";
      const acts = '<button type="button" class="btn btn-soft btn-sm" data-dossier="' + u.id + '">Dossier</button>' + toggle;
      return '<tr><td><div class="rc-logo-row"><span class="rc-orgmark">' + esc(App.initials(u.fullName)) + '</span><div class="rc-cell-main"><strong>' + esc(u.fullName) + (self ? " (vous)" : "") +
        '</strong><span class="rc-cell-sub">' + esc(u.email) + "</span></div></div></td><td>" + esc(ROLE_FR[u.role] || u.role) +
        (u.orgRole ? ' <span class="rc-pill ' + (ORG_ROLE_TONE[u.orgRole] || "") + '">' + esc(ORG_ROLE_FR[u.orgRole] || u.orgRole) + "</span>" : "") + "</td>" +
        "<td>" + (u.orgName ? esc(u.orgName) : '<span class="rc-cell-sub">—</span>') + "</td>" +
        "<td>" + esc(u.createdAt ? App.fmtDate(u.createdAt) : "—") + "</td>" +
        '<td><span class="rc-pill ' + (u.active ? "rc-pill--ok" : "rc-pill--danger") + '">' + (u.active ? "Actif" : "Désactivé") + "</span>" +
        (u.mustSetPassword ? ' <span class="rc-pill rc-pill--info">Invitation en attente</span>' : "") + "</td>" +
        '<td><div class="rc-row-actions">' + acts + "</div></td></tr>";
    }).join("");
    HireLinkSearch.mark(body, q);
  }
  $("users-body").addEventListener("click", async (e) => {
    const sheet = e.target.closest("[data-dossier]");
    if (sheet) { openDossier(Number(sheet.dataset.dossier)); return; }
    const b = e.target.closest("[data-user]");
    const u = b && state.users.find((x) => String(x.id) === b.dataset.user);
    if (!u) return;
    const ok = await Mascotte.confirm({
      title: u.active ? "Désactiver ce compte ?" : "Réactiver ce compte ?",
      description: u.fullName + " · " + u.email + (u.active ? " — la personne est déconnectée et ne peut plus se connecter." : " — la personne pourra de nouveau se connecter."),
      confirmLabel: u.active ? "Désactiver" : "Réactiver", cancelLabel: "Annuler", danger: !!u.active,
    });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/admin/users/" + u.id + "/active", { method: "PATCH", body: { active: !u.active } });
      App.toast(u.active ? "Compte désactivé" : "Compte réactivé", u.email, "ok");
      await refresh("users", "overview");
    } catch (err) { fail("Compte", err); }
  });

  /** Fiche détail d'un compte : identité, formule, candidatures, packs, factures filtrables, historique. */
  async function openDossier(id) {
    let d;
    try { d = await HireLinkAPI.api("/admin/users/" + id + "/dossier"); } catch (err) { return fail("Dossier", err); }
    const p = d.identity, bill = d.billing || {};
    const meta = (k, v) => "<div><dt>" + esc(k) + "</dt><dd>" + v + "</dd></div>";
    const list = (rows, render, empty) => rows.length ? '<ul class="rc-list adm-members">' + rows.map(render).join("") + "</ul>"
      : '<p class="rc-muted">' + esc(empty) + "</p>";
    const apps = d.applications || [], packs = d.reservations || [];
    const body =
      '<dl class="adm-org-meta">' +
      meta("Identité", esc(p.fullName) + '<br><span class="rc-muted">' + esc(p.email) + "</span>") +
      meta("Rôle", esc(p.roleLabel)) +
      meta("Statut", '<span class="rc-pill ' + (p.active ? "rc-pill--ok" : "rc-pill--danger") + '">' + esc(p.statusLabel) + "</span>" +
        (p.emailVerified ? "" : ' <span class="rc-pill rc-pill--warn">E-mail non confirmé</span>')) +
      meta("Formule", esc(bill.statusLabel || "Sans abonnement payant") + '<br><span class="rc-muted">' + esc(bill.planLabel || "") + "</span>") +
      meta("Entreprise", p.orgName ? esc(p.orgName) + (p.orgRoleLabel ? ' <span class="rc-muted">· ' + esc(p.orgRoleLabel) + "</span>" : "") : '<span class="rc-muted">hors entreprise</span>') +
      meta("Ville", esc(p.city || "Non renseignée")) +
      meta("Téléphone", esc(p.phone || "Non renseigné")) +
      meta("Inscrit le", esc(p.createdAtText || "—")) +
      "</dl>" +
      '<h4 class="adm-section-title">Facturation</h4>' +
      '<p class="adm-note">' + App.plural(Number(bill.invoiceCount || 0), "facture", "factures") +
        " · " + money(bill.paidTtc) + " encaissés · reste à recevoir " + money(bill.dueTtc) + ".</p>" +
      '<div id="dossier-invoices"></div>' +
      '<h4 class="adm-section-title">' + App.plural(apps.length, "Candidature", "Candidatures") + "</h4>" +
      list(apps, (a) => '<li class="rc-item"><div class="rc-item-main"><strong>' + esc(a.offerTitle) + "</strong>" +
        '<span class="rc-muted">' + esc(a.organization) + " · " + esc(a.submittedAtText || App.fmtDate(a.submittedAt)) + "</span></div>" +
        '<span class="rc-pill">' + esc(STATUS_FR[a.status] || a.status) + "</span></li>",
        "Ce compte n'a encore postulé à aucune offre.") +
      '<h4 class="adm-section-title">Packs de préparation achetés</h4>' +
      list(packs, (r) => '<li class="rc-item"><div class="rc-item-main"><strong>' + esc(r.packLabel) + "</strong>" +
        '<span class="rc-muted">' + esc(r.createdAtText) + (r.trainer ? " · " + esc(r.trainer) : " · sans expert") + "</span></div>" +
        '<span class="rc-pill">' + esc(PREP_STATUS_FR[r.status] || r.status) + "</span> " +
        '<span class="rc-pill ' + (r.paymentStatus === "PAID" ? "rc-pill--ok" : "") + '">' + esc(PREP_PAY_FR[r.paymentStatus] || r.paymentStatus) + "</span></li>",
        "Aucun pack réservé par ce compte.");
    await HireLink.openModal({
      title: p.fullName, description: "Dossier du compte · lecture seule", large: true,
      bodyHtml: body, confirmLabel: "Fermer", hideCancel: true,
      onReady: (api) => {
        const host = api.root.querySelector("#dossier-invoices");
        HireLinkInvoices.mount(host, null, {
          base: "/admin/invoices",
          extra: "debtorId=" + encodeURIComponent(id),
          tabPreview: true,
          totals: true,
          plain: true,
          size: 10,
          emptyText: "Aucune facture pour ce compte.",
        });
      },
    });
  }
  $("user-search").addEventListener("input", App.debounce(paintUsers, 120));
  $("user-org").addEventListener("change", paintUsers);
  /** Liste des entreprises présentes parmi les comptes (filtre). */
  function paintUserOrgs() {
    const sel = $("user-org"), keep = sel.value, seen = new Map();
    state.users.forEach((u) => { if (u.orgId && !seen.has(u.orgId)) seen.set(u.orgId, u.orgName); });
    sel.innerHTML = '<option value="">Toutes les entreprises</option>' + [...seen].sort((a, b) => String(a[1]).localeCompare(String(b[1]), "fr"))
      .map(([id, n]) => '<option value="' + id + '">' + esc(n) + "</option>").join("");
    sel.value = keep && seen.has(Number(keep)) ? keep : "";
  }
  $("user-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.userFilter = b.dataset.f;
    $("user-filter").querySelectorAll(".rc-chip").forEach((c) => c.classList.toggle("is-on", c === b));
    paintUsers();
  });

  /* ------------------------------------------------------------------ offres */
  function paintOffers() {
    const q = ($("offer-search").value || "").trim();
    const f = state.offerFilter;
    const rows = HireLinkSearch.rank(state.offers.filter((o) => {
      if (f === "all") return true;
      return App.offerState(o).key === f;
    }), q, [{ get: (o) => o.title, weight: 3 }, { get: (o) => o.organization, weight: 2 }, { get: (o) => o.recruiter, weight: 2 }, { get: (o) => o.location, weight: 1 }]);
    const body = $("offers-body");
    if (!rows.length) {
      body.innerHTML = '<tr><td colspan="7"></td></tr>';
      HireLinkSearch.emptyState(body.firstChild.firstChild, q, { emptyTitle: "Aucune offre ne correspond", onClear: () => { $("offer-search").value = ""; paintOffers(); } });
      return;
    }
    body.innerHTML = rows.map((o) => {
      const st = App.offerState(o);
      const acts = st.key === "suspended"
        ? '<button type="button" class="btn btn-soft btn-sm" data-offer="restore" data-id="' + o.id + '">Rétablir</button>'
        : o.published
          ? '<button type="button" class="btn btn-ghost btn-sm" data-offer="unpublish" data-id="' + o.id + '">Dépublier</button>' +
            '<button type="button" class="btn btn-ghost btn-sm" data-offer="suspend" data-id="' + o.id + '">Suspendre</button>'
          : "";
      return '<tr><td><div class="rc-cell-main"><strong>' + esc(o.title) + "</strong>" +
        '<span class="rc-cell-sub">' + esc([o.recruiter, o.location].filter(Boolean).join(" · ") || "—") + "</span></div></td>" +
        "<td>" + (o.organization ? esc(o.organization) : '<span class="rc-cell-sub">compte individuel</span>') + "</td>" +
        "<td>" + esc(o.createdAt ? App.fmtDate(o.createdAt) : "—") + "</td>" +
        '<td><span class="rc-pill ' + (st.key === "online" ? "rc-pill--ok" : st.key === "suspended" ? "rc-pill--danger" : "") + '"' +
        (o.quarantineReason ? ' title="' + esc(o.quarantineReason) + '"' : "") + ">" + esc(st.label) + "</span></td>" +
        "<td>" + o.applications + "</td>" +
        '<td><div class="rc-row-actions"><button type="button" class="btn btn-soft btn-sm" data-offer="detail" data-id="' + o.id + '">Voir les détails</button>' + acts + "</div></td></tr>";
    }).join("");
    HireLinkSearch.mark(body, q);
  }

  function openOfferDetail(offer) {
    if (!offer) return;
    const st = App.offerState(offer);
    const html =
      '<dl class="admin-detail">' +
      "<div><dt>Titre</dt><dd>" + esc(offer.title) + "</dd></div>" +
      "<div><dt>Entreprise</dt><dd>" + esc(offer.organization || "compte individuel") + "</dd></div>" +
      "<div><dt>Recruteur</dt><dd>" + esc(offer.recruiter || "—") + "</dd></div>" +
      "<div><dt>Lieu</dt><dd>" + esc(offer.location || "—") + "</dd></div>" +
      "<div><dt>État</dt><dd>" + esc(st.label) + "</dd></div>" +
      "<div><dt>Candidatures</dt><dd>" + esc(String(offer.applications || 0)) + "</dd></div>" +
      (offer.quarantineReason ? "<div><dt>Motif de suspension</dt><dd>" + esc(offer.quarantineReason) + "</dd></div>" : "") +
      (offer.description ? "<div><dt>Description</dt><dd class='admin-detail-body'>" + esc(offer.description).replace(/\n/g, "<br/>") + "</dd></div>" : "") +
      "</dl>";
    HireLink.openModal({
      title: "Détail de l’offre",
      description: "Lecture seule avant décision de modération.",
      bodyHtml: html,
      confirmLabel: "Fermer",
      hideCancel: true,
      large: true,
    });
  }

  $("offers-body").addEventListener("click", async (e) => {
    const btn = e.target.closest("[data-offer]");
    const id = btn && Number(btn.dataset.id);
    if (!id) return;
    const offer = state.offers.find((o) => o.id === id);
    if (!offer) return;
    try {
      if (btn.dataset.offer === "detail") {
        openOfferDetail(offer);
        return;
      }
      if (btn.dataset.offer === "suspend") {
        const reason = await Mascotte.confirm({
          title: "Suspendre cette offre ?",
          description: "« " + offer.title + " » quitte la vitrine. Le recruteur reçoit le motif que vous indiquez.",
          confirmLabel: "Suspendre", cancelLabel: "Y renoncer", danger: true,
          field: { label: "Motif visible par le recruteur", placeholder: "Coordonnées bancaires demandées dans l'annonce", maxlength: 200, required: true },
        });
        if (!reason) return;
        await HireLinkAPI.api("/admin/offers/" + id + "/suspend", { method: "POST", body: { reason } });
        App.toast("Offre suspendue", offer.title, "danger");
      } else if (btn.dataset.offer === "restore") {
        const ok = await Mascotte.confirm({
          title: "Rétablir cette offre ?",
          description: "« " + offer.title + " » n'est plus suspendue. Elle reste hors ligne jusqu'à ce que le recruteur la publie.",
          confirmLabel: "Rétablir", cancelLabel: "Garder suspendue",
        });
        if (!ok) return;
        await HireLinkAPI.api("/admin/offers/" + id + "/restore", { method: "POST" });
        App.toast("Offre rétablie", offer.title, "ok");
      } else {
        const ok = await Mascotte.confirm({
          title: "Retirer cette offre de la vitrine ?",
          description: "Les candidats ne la voient plus ; le recruteur peut la republier lui-même.",
          confirmLabel: "Dépublier", cancelLabel: "Laisser en ligne",
        });
        if (!ok) return;
        await HireLinkAPI.api("/admin/offers/" + id + "/unpublish", { method: "POST" });
        App.toast("Offre dépubliée", offer.title, "warn");
      }
      await refresh("offers", "reports");
    } catch (err) { fail("Offre", err); }
  });
  $("offer-search").addEventListener("input", App.debounce(paintOffers, 120));
  $("offer-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.offerFilter = b.dataset.f;
    $("offer-filter").querySelectorAll(".rc-chip").forEach((c) => c.classList.toggle("is-on", c === b));
    paintOffers();
  });
  /** Période des offres : filtre serveur (jours locaux), les chips de statut restent locales. */
  const offerRange = wireRange("offer", () => refresh("offers"));

  /* ------------------------------------------------- recherche transversale */
  /** Résultats groupés sous la barre du haut : l'admin consulte sans quitter sa page. */
  function searchGroups(r) {
    return [
      { title: "Comptes", rows: r.users, main: (u) => u.fullName, sub: (u) => (ROLE_FR[u.role] || u.role) + " · " + u.email + (u.active === false ? " · désactivé" : ""), go: () => ["users", "user-search", r.term] },
      { title: "Entreprises", rows: r.organizations, main: (o) => o.name, sub: (o) => "ICE " + (o.ice || "—") + " · " + (o.city || "—"), go: () => ["orgs", "org-search", r.term] },
      { title: "Offres", rows: r.offers, main: (o) => o.title, sub: (o) => (o.organization || "compte individuel") + " · " + App.offerState(o).label + " · " + App.plural(o.applications, "candidature"), go: () => ["offers", "offer-search", r.term] },
      { title: "Candidatures", rows: r.applications, main: (a) => a.candidate + " → " + a.offerTitle, sub: (a) => (STATUS_FR[a.status] || a.status) + " · " + a.candidateEmail + " · " + App.fmtDate(a.submittedAt), open: (a) => a.candidateId && openDossier(a.candidateId), go: () => ["offers", "offer-search", ""] },
    ];
  }

  const gsPop = document.createElement("div");
  gsPop.className = "rc-pop gs-pop";
  gsPop.id = "gs-pop";
  gsPop.setAttribute("role", "dialog");
  gsPop.setAttribute("aria-label", "Résultats de la recherche");
  document.body.appendChild(gsPop);

  let gsSeq = 0;
  const gsOpen = () => gsPop.classList.contains("is-open");
  function closeGsPop() { gsPop.classList.remove("is-open"); }
  function placeGsPop() {
    const anchor = $("rc-search");
    if (!anchor) return;
    const r = anchor.getBoundingClientRect();
    const w = Math.min(560, window.innerWidth - 24);
    gsPop.style.width = w + "px";
    gsPop.style.top = Math.round(r.bottom + 8) + "px";
    gsPop.style.left = Math.max(12, Math.min(window.innerWidth - w - 12, Math.round(r.left))) + "px";
  }
  const gsGroups = () => searchGroups(state.lastSearch || { users: [], organizations: [], offers: [], applications: [], term: "" })
    .filter((g) => g.rows && g.rows.length);

  async function runSearch(term) {
    const q = String(term || "").trim();
    if (q.length < 2) { gsSeq++; closeGsPop(); gsPop.innerHTML = ""; return; }
    placeGsPop();
    gsPop.classList.add("is-open");
    gsPop.innerHTML = '<div class="rc-pop-head"><span>Recherche…</span></div>';
    const seq = ++gsSeq;
    let r;
    try {
      r = await HireLinkAPI.api("/admin/search?q=" + encodeURIComponent(q), { noDedupe: true });
    } catch (err) {
      if (seq !== gsSeq) return;
      gsPop.innerHTML = '<div class="rc-pop-head"><span>Recherche</span><button type="button" data-gs-close="1">Fermer</button></div>' +
        '<div class="rc-pop-body"><p class="rc-muted">' + esc(err.message || "Recherche impossible") + "</p></div>";
      return;
    }
    if (seq !== gsSeq) return;
    state.lastSearch = r;
    const groups = gsGroups();
    const total = groups.reduce((a, g) => a + g.rows.length, 0);
    const head = total ? App.plural(total, "résultat", "résultats") + " pour « " + esc(q) + " »" : "Aucun résultat pour « " + esc(q) + " »";
    gsPop.innerHTML = '<div class="rc-pop-head"><span>' + head + '</span><button type="button" data-gs-close="1">Fermer</button></div>' +
      '<div class="rc-pop-body">' + (groups.length ? groups.map((g) => '<div class="gs-group"><h3>' + esc(g.title) + " · " + g.rows.length + "</h3>" +
        g.rows.slice(0, 5).map((row, i) =>
          '<div class="rc-item"><div class="rc-item-main"><strong>' + esc(g.main(row)) + '</strong><span class="rc-muted">' + esc(g.sub(row)) +
          '</span></div><button type="button" class="btn btn-soft btn-sm" data-gs="' + groups.indexOf(g) + ":" + i + '">' + (g.open ? "Dossier" : "Ouvrir") + "</button></div>").join("") +
        "</div>").join("") : '<p class="rc-muted">Rien qui ressemble à « ' + esc(q) + " ».") + "</div>";
  }
  /** Ouvrir le bon onglet avec la recherche déjà posée : l'admin rebondit, il ne recopie pas. */
  gsPop.addEventListener("click", (e) => {
    if (e.target.closest("[data-gs-close]")) return closeGsPop();
    const b = e.target.closest("[data-gs]");
    if (!b) return;
    const [gi, ri] = b.dataset.gs.split(":").map(Number);
    const g = gsGroups()[gi];
    if (!g) return;
    const row = g.rows[ri];
    closeGsPop();
    if (g.open && row && g.open(row)) return;
    const [view, inputId, term] = g.go();
    if (inputId) $(inputId).value = term;
    show(view);
    if (view === "orgs") paintOrgs();
    if (view === "users") paintUsers();
    if (view === "offers") paintOffers();
  });
  document.addEventListener("mousedown", (e) => {
    if (!gsOpen()) return;
    if (gsPop.contains(e.target) || (e.target.closest && e.target.closest("#rc-search"))) return;
    closeGsPop();
  });
  document.addEventListener("keydown", (e) => { if (e.key === "Escape" && gsOpen()) closeGsPop(); });
  window.addEventListener("resize", () => { if (gsOpen()) placeGsPop(); });

  /* ------------------------------------------------------- formules et factures */
  function setPlanPane(pane) {
    if (pane === "pending") pane = "invoices";
    if (["plans", "invoices", "ai", "pro"].indexOf(pane) < 0) return;
    state.planPane = pane;
    const sw = $("plans-switch");
    if (sw) sw.querySelectorAll("[data-pv]").forEach((b) => {
      const on = b.dataset.pv === pane;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
    document.querySelectorAll("#view-billing [data-pane]").forEach((p) => { p.hidden = p.dataset.pane !== pane; });
    syncBillingAudUi();
    if (pane === "invoices") {
      openInvoicePane(state.invoiceStatus);
      state.invoiceStatus = "";
    }
    if (pane === "ai") { paintAiUsage(); loadAiProviders(); }
    if (pane === "pro") loadProUsage();
    if (pane === "plans") paintPlans();
  }
  if ($("plans-switch")) $("plans-switch").addEventListener("click", (e) => {
    const b = e.target.closest("[data-pv]");
    if (b) setPlanPane(b.dataset.pv);
  });

  function subscribersOf(code) {
    const dist = (state.overview && state.overview.distribution) || {};
    const row = (dist.companies || []).concat(dist.candidates || []).find((r) => r.code === code);
    return row ? row.count : null;
  }

  /** Périmètre de la facturation : formules, factures, abonnés Pro et consommation IA d'un seul public. */
  function syncBillingAudUi() {
    if ($("billing-aud")) $("billing-aud").querySelectorAll("[data-au]").forEach((b) => {
      const on = b.dataset.au === state.billingAud;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
    if ($("billing-aud-note")) $("billing-aud-note").textContent = state.billingAud === "CANDIDAT"
      ? "Formules, factures, abonnés Pro et consommation IA des candidats."
      : "Formules, factures, abonnés Pro et consommation IA des entreprises.";
    if ($("invoices-org-row")) $("invoices-org-row").hidden = state.billingAud === "CANDIDAT";
  }
  function setBillingAud(aud) {
    state.billingAud = aud === "CANDIDAT" ? "CANDIDAT" : "ENTREPRISE";
    syncBillingAudUi();
    if (state.billingAud === "CANDIDAT" && $("invoices-org") && $("invoices-org").value) {
      $("invoices-org").value = "";
      state.invoiceParty = "";
    }
    if (state.planPane === "plans") paintPlans();
    if (state.planPane === "invoices") {
      state.invoicePanel = null;
      openInvoicePane("");
    }
    if (state.planPane === "ai") paintAiUsage();
    if (state.planPane === "pro") { if (state.proUsage) paintProPane(); else loadProUsage(); }
  }
  if ($("billing-aud")) $("billing-aud").addEventListener("click", (e) => {
    const b = e.target.closest("[data-au]");
    if (b) setBillingAud(b.dataset.au);
  });

  function paintPlans() {
    $("plan-cards").innerHTML = state.plans.filter((p) => (p.audience === "CANDIDAT" ? "CANDIDAT" : "ENTREPRISE") === state.billingAud).map((p) => {
      const count = subscribersOf(p.code);
      const feats = String(p.features || "").split("\n").map((l) => l.trim()).filter(Boolean);
      const who = p.audience === "CANDIDAT" ? "candidat" : "entreprise";
      return '<article class="rc-card rc-fade"><div class="rc-card-head"><div><h2>' + esc(p.label) + "</h2><p>" + (p.audience === "CANDIDAT" ? "Candidats" : "Entreprises") +
        '</p></div><button type="button" class="btn btn-soft btn-sm" data-plan="' + esc(p.code) + '">Modifier</button></div><div class="rc-card-body">' +
        "<p class='adm-plan-price'><strong>" + (p.monthlyMad ? p.monthlyMad + "</strong> MAD / mois <span class='rc-muted'>· " + p.yearlyMad + " MAD / an" : "Gratuite</strong> <span class='rc-muted'>") + " · " + p.credits + " crédits IA / mois</span></p>" +
        "<ul class='adm-plan-feats'>" + (feats.map((f) => "<li>" + esc(f) + "</li>").join("") || "<li class='rc-muted'>Aucune ligne de description</li>") + "</ul>" +
        (count == null ? "" : "<p class='rc-muted adm-plan-count'>" + App.plural(count, who + " active", who + "s actives") + " sur cette formule</p>") + "</div></article>";
    }).join("");
  }
  $("plan-cards").addEventListener("click", (e) => {
    const b = e.target.closest("[data-plan]");
    if (b) editPlan(b.dataset.plan);
  });

  async function editPlan(code) {
    const p = state.plans.find((x) => x.code === code);
    if (!p) return;
    const ok = await HireLink.openModal({
      title: "Modifier « " + p.label + " »", description: "Nom, prix, crédits IA et fonctionnalités.", confirmLabel: "Enregistrer", large: true,
      bodyHtml: "<div class='rc-form'><div class='rc-field is-full'><label for='plan-label'>Nom</label><input id='plan-label' value='" + esc(p.label) + "' /></div>" +
        "<div class='rc-field'><label for='plan-month'>Prix mensuel (MAD)</label><input id='plan-month' type='number' min='0' value='" + p.monthlyMad + "' /></div>" +
        "<div class='rc-field'><label for='plan-year'>Prix annuel (MAD)</label><input id='plan-year' type='number' min='0' value='" + p.yearlyMad + "' /></div>" +
        "<div class='rc-field'><label for='plan-credits'>Crédits IA</label><input id='plan-credits' type='number' min='0' value='" + p.credits + "' /></div>" +
        "<div class='rc-field is-full'><label for='plan-features'>Fonctionnalités (une par ligne)</label><textarea id='plan-features' rows='5'>" + esc(p.features || "") + "</textarea></div></div>",
    });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/admin/plans/" + code, { method: "PATCH", body: {
        label: $("plan-label").value, monthlyMad: Number($("plan-month").value || 0), yearlyMad: Number($("plan-year").value || 0),
        credits: Number($("plan-credits").value || 0), features: $("plan-features").value } });
      App.toast("Plan enregistré", p.label, "ok");
      await refresh("plans", "aiUsage");
    } catch (err) { fail("Plan", err); }
  }


  /* ------------------------------------------- abonnés Pro et vues sponsorisées */
  async function loadProUsage() {
    const orgBody = $("pro-orgs-body");
    const candBody = $("pro-cands-body");
    if (!orgBody || !candBody) return;
    let d;
    try { d = await HireLinkAPI.api("/admin/pro-usage", { noDedupe: true }); } catch (err) { return fail("Abonnés Pro", err); }
    state.proUsage = d;
    paintProPane();
  }
  function paintProPane() {
    const d = state.proUsage || {};
    const orgBody = $("pro-orgs-body"), candBody = $("pro-cands-body");
    if (!orgBody || !candBody) return;
    const orgs = d.organizations || [];
    const cands = d.candidates || [];
    const aud = state.billingAud;
    if ($("pro-orgs-card")) $("pro-orgs-card").hidden = aud !== "ENTREPRISE";
    if ($("pro-cands-card")) $("pro-cands-card").hidden = aud !== "CANDIDAT";
    const k = (label, value, hint) => '<div class="adm-kpi"><small>' + esc(label) + "</small><b>" + esc(value) + "</b><span>" + esc(hint) + "</span></div>";
    $("pro-kpis").innerHTML = aud === "CANDIDAT"
      ? k("Candidats Pro", num(cands.length), "Mois " + esc(d.period || "")) +
        k("Résiliations demandées", num(cands.filter((c) => c.cancelAtPeriodEnd).length), "Prennent effet à l’échéance") +
        k("Crédits IA consommés", num(cands.reduce((a, c) => a + Number(c.credits || 0), 0)), "Tous candidats Pro confondus")
      : k("Entreprises HireLink Pro", num(orgs.length), "Mois " + esc(d.period || "")) +
        k("Vues sponsorisées consommées", num(orgs.reduce((a, r) => a + Number(r.used || 0), 0)), "Toutes entreprises Pro confondues") +
        k("Stock de vues restant", num(orgs.reduce((a, r) => a + Number(r.remaining || 0), 0)), "Toutes entreprises Pro confondues");
    if ($("pro-orgs-note")) $("pro-orgs-note").textContent = "Stock de " + num(orgs.length ? orgs[0].monthlyAllowance : 2000) + " vues par mois et par entreprise · IA : " +
      d.recruiterProWeeklyCredits + " crédits / semaine + " + d.recruiterProMonthlyBonus + " crédits bonus / mois.";
    orgBody.innerHTML = orgs.length ? orgs.map((r) => {
      const allow = Number(r.monthlyAllowance || 0);
      const pct = allow ? Math.min(100, Math.round((Number(r.used || 0) / allow) * 100)) : 0;
      const tone = pct >= 100 ? " is-out" : pct >= 80 ? " is-high" : "";
      return "<tr><td><strong>" + esc(r.name) + "</strong></td><td>" + num(r.liveBoostedOffers) + " visibles <span class='rc-cell-sub'>sur " + num(r.boostedOffers) + " activées</span></td><td>" + num(r.offerViews) +
        '</td><td><span class="rc-meter-val">' + num(r.used) + " / " + num(allow) + " · reste " + num(r.remaining) + '</span><div class="rc-meter' + tone + '" data-w="' + pct + '"><i></i></div></td></tr>';
    }).join("") : '<tr><td colspan="4" class="adm-empty-cell">Aucune entreprise sur HireLink Pro.</td></tr>';
    orgBody.querySelectorAll(".rc-meter[data-w]").forEach((m) => m.style.setProperty("--w", m.dataset.w + "%"));
    candBody.innerHTML = cands.length ? cands.map((c) => {
      const date = c.renewsAt ? App.fmtDate(c.renewsAt) : '<span class="rc-pill rc-pill--warn">Non renseignée</span>';
      const ended = c.renewsAt ? new Date(c.renewsAt).getTime() < Date.now() : false;
      const state = ended
        ? '<span class="rc-pill rc-pill--warn">Échu</span>'
        : (c.cancelAtPeriodEnd ? '<span class="rc-pill rc-pill--warn">Se termine à l’échéance</span>' : '<span class="rc-pill rc-pill--ok">Abonnement actif</span>');
      return "<tr><td><strong>" + esc(c.fullName) + "</strong><div class='rc-cell-sub'>" + esc(c.email) + "</div></td><td>" + date + "</td><td>" +
        state + "</td><td>" + num(c.credits) + " / " + num(c.limit) + "</td></tr>";
    }).join("") : '<tr><td colspan="4" class="adm-empty-cell">Aucun candidat Pro.</td></tr>';
  }

  /* --------------------------------------------------- consommation IA du mois */
  function paintAiUsage() {
    const body = $("ai-usage-body");
    if (!body) return;
    const data = state.aiUsage || {};
    const allRows = data.rows || [];
    const rows = allRows.filter((r) => (r.audience === "CANDIDAT" ? "CANDIDAT" : "ENTREPRISE") === state.billingAud);
    const aud = state.billingAud;
    const used = rows.reduce((a, r) => a + Number(r.credits || 0), 0);
    // ENTREPRISE : enveloppe = lignes affichées + entreprises sans usage (quietEnvelope).
    // CANDIDAT : candidateEnvelope couvre déjà tous les comptes, consommateurs compris (pas d'addition).
    const envelope = aud === "ENTREPRISE"
      ? rows.reduce((a, r) => a + Number(r.limit || 0), 0) + Number(data.quietEnvelope || 0)
      : Number(data.candidateEnvelope || 0);
    const near = rows.filter((r) => r.limit && r.credits / r.limit >= 0.8).length;
    const k = (label, value, hint) => '<div class="adm-kpi"><small>' + esc(label) + "</small><b>" + esc(value) + "</b><span>" + esc(hint) + "</span></div>";
    const pctAll = envelope ? Math.round((used / envelope) * 100) : 0;
    const pctAllTxt = used > 0 && pctAll === 0 ? "moins de 1" : String(pctAll);
    $("ai-kpis").innerHTML =
      k("Crédits utilisés ce mois", num(used), envelope
        ? "sur " + num(envelope) + " disponibles · " + pctAllTxt + " %"
        : "Aucun crédit disponible sur ce périmètre") +
      k("Comptes consommateurs", num(rows.length), "ont lancé au moins une action IA ce mois") +
      (aud === "ENTREPRISE"
        ? k("Entreprises sans usage", num(data.quietOrganizations || 0), "aucune action IA ce mois")
        : "") +
      k("Proches de la limite", num(near), "80 % ou plus de leur plafond mensuel");
    const head = $("ai-usage-head");
    if (head) {
      head.innerHTML = aud === "ENTREPRISE"
        ? "<tr><th>Entreprise</th><th>Formule</th><th>Sièges</th><th>Actions IA</th><th>Crédits utilisés</th><th>Consommation</th></tr>"
        : "<tr><th>Candidat</th><th>Formule</th><th>Actions IA</th><th>Crédits utilisés</th><th>Consommation</th></tr>";
    }
    const cols = aud === "ENTREPRISE" ? 6 : 5;
    if (!rows.length) {
      body.innerHTML = '<tr><td colspan="' + cols + '" class="adm-empty-cell">Aucune utilisation de l’IA ce mois-ci.</td></tr>';
      return;
    }
    body.innerHTML = rows.map((r) => {
      const seats = Math.max(1, Number(r.seats || 0));
      const limit = Number(r.limit || 0);
      const usedR = Number(r.credits || 0);
      const pct = limit ? Math.min(100, Math.round((usedR / limit) * 100)) : 0;
      const tone = pct >= 100 ? " is-out" : pct >= 80 ? " is-high" : "";
      const people = r.people || [];
      const who = aud === "ENTREPRISE"
        ? people.slice(0, 3).map((p) => esc(r.organization === p.fullName ? p.email : p.fullName) + " (" + p.credits + ")").join(" · ")
        : esc((people[0] && people[0].email) || "");
      const more = aud === "ENTREPRISE" && people.length > 3 ? " <span class='rc-muted'>+ " + (people.length - 3) + "</span>" : "";
      return "<tr><td><strong>" + esc(r.organization) + "</strong>" +
        (who ? "<div class='rc-cell-sub'>" + who + more + "</div>" : "") +
        "</td><td>" + esc(r.planLabel) + "</td>" +
        (aud === "ENTREPRISE" ? "<td>" + seats + " <span class='rc-muted'>× " + Number(r.limitPerSeat || 0) + "</span></td>" : "") +
        "<td>" + num(r.actions) + "</td><td>" + num(usedR) +
        '</td><td><span class="rc-meter-val">' + num(usedR) + " / " + num(limit) + " · " + pct + " %</span><div class=\"rc-meter" + tone + '" data-w="' + pct + '"><i></i></div></td></tr>';
    }).join("");
    // Largeur posée par le CSSOM (aucun style en ligne dans le HTML généré).
    body.querySelectorAll(".rc-meter[data-w]").forEach((m) => m.style.setProperty("--w", m.dataset.w + "%"));
  }

  /* Les filtres, totaux et pages des factures viennent du serveur : même composant que candidat et entreprise. */
  /* L'entreprise impose un périmètre serveur : lignes et totaux suivent, jamais le filtre d'une page. */
  function syncInvoiceOrgFilter() {
    const sel = $("invoices-org");
    if (!sel || sel.dataset.filled === String(state.orgs.length)) return;
    const keep = sel.value;
    const names = state.orgs.slice().sort((a, b) => String(a.name).localeCompare(String(b.name), "fr"));
    sel.innerHTML = '<option value="">Toutes les entreprises</option>' +
      names.map((o) => '<option value="' + o.id + '">' + esc(o.name) + "</option>").join("");
    sel.dataset.filled = String(state.orgs.length);
    if (keep && sel.querySelector('option[value="' + keep + '"]')) sel.value = keep;
    else state.invoiceParty = "";
  }

  function openInvoicePane(status) {
    const host = $("invoices-panel");
    if (!host) return;
    syncInvoiceOrgFilter();
    if (state.invoicePanel) {
      if (status) state.invoicePanel.then((api) => api && api.setStatus(status));
      return;
    }
    state.invoicePanel = HireLinkInvoices.mount(host, null, {
      base: "/admin/invoices",
      extra: [state.invoiceParty, "audience=" + state.billingAud].filter(Boolean).join("&"),
      columns: "party",
      print: true,
      totals: true,
      status: status || "ALL",
      searchHint: "N° de facture, entreprise, débiteur…",
    });
  }

  if ($("invoices-org")) $("invoices-org").addEventListener("change", () => {
    const id = $("invoices-org").value;
    state.invoiceParty = id ? "organizationId=" + encodeURIComponent(id) : "";
    state.invoicePanel = null;
    openInvoicePane("");
  });


  /* --------------------------------------------------- filtres de période partagés */
  const isoDay = (d) => d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0") + "-" + String(d.getDate()).padStart(2, "0");
  function wireRange(prefix, reload) {
    const box = document.querySelector('[data-range="' + prefix + '"]');
    const from = $(prefix + "-from"), to = $(prefix + "-to");
    const note = document.querySelector('[data-range-note="' + prefix + '"]');
    const mark = (days) => box.querySelectorAll("button").forEach((b) => b.classList.toggle("is-on", days != null && b.dataset.days === String(days)));
    const noteText = () => {
      if (!note) return;
      note.textContent = from.value && to.value
        ? "Du " + App.fmtDate(from.value) + " au " + App.fmtDate(to.value) + " (bornes incluses)."
        : "Toute la période, sans limite de date.";
    };
    box.addEventListener("click", (e) => {
      const b = e.target.closest("[data-days]");
      if (!b) return;
      const days = Number(b.dataset.days);
      if (days) {
        const start = new Date();
        start.setDate(start.getDate() - (days - 1));
        from.value = isoDay(start);
        to.value = isoDay(new Date());
      } else { from.value = ""; to.value = ""; }
      mark(days);
      noteText();
      reload(true);
    });
    [from, to].forEach((i) => i.addEventListener("change", () => {
      if (from.value && to.value && from.value > to.value) {
        App.toast("Période", "La date de début doit précéder la date de fin.", "warn");
        return;
      }
      mark(null);
      noteText();
      reload(true);
    }));
    noteText();
    if (!from.value && !to.value) mark(0);
    return { mark, qs: () => (from.value ? "&from=" + from.value : "") + (to.value ? "&to=" + to.value : "") };
  }

  function pager(el, page, pages, total, unit, go) {
    const p = Math.max(1, pages || 1);
    el.innerHTML = "<span>" + App.plural(total || 0, unit, unit + "s") + (total ? " · page " + (page + 1) + " sur " + p : "") + "</span>" +
      '<span class="adm-pager-nav"><button type="button" class="btn btn-ghost btn-sm" data-pg="prev"' + (page > 0 ? "" : " disabled") + ">Précédente</button>" +
      '<button type="button" class="btn btn-ghost btn-sm" data-pg="next"' + (page + 1 < p ? "" : " disabled") + ">Suivante</button></span>";
    el.querySelector('[data-pg="prev"]').onclick = () => go(page - 1);
    el.querySelector('[data-pg="next"]').onclick = () => go(page + 1);
  }

  /* ----------------------------------------------------------- journal d'audit */
  const AUDIT_CATS = [
    { key: "", label: "Tout", cls: "other" },
    { key: "auth", label: "Connexions et sécurité", cls: "auth" },
    { key: "account", label: "Comptes", cls: "account" },
    { key: "org", label: "Équipes", cls: "org" },
    { key: "offer", label: "Offres et candidatures", cls: "offer" },
    { key: "billing", label: "Facturation", cls: "billing" },
    { key: "admin", label: "Administration", cls: "admin" },
  ];
  const AUDIT_FR = {
    auth: {
      LOGIN_SUCCESS: "Connexion", LOGIN_FAILURE: "Connexion refusée", LOGIN_LOCKED: "Connexion bloquée temporairement", LOGOUT: "Déconnexion",
      LOGOUT_ALL: "Déconnexion de tous les appareils", OTP_FAILURE: "Code de connexion erroné", MFA_FAILURE: "Double authentification refusée",
      MFA_ENABLED: "Double authentification activée", MFA_DISABLED: "Double authentification désactivée", MFA_BACKUP_CODE_USED: "Code de secours utilisé",
      MFA_BACKUP_CODES_REGENERATED: "Codes de secours renouvelés", PASSKEY_ADDED: "Clé d’accès ajoutée", PASSKEY_ENROLL: "Clé d’accès enregistrée",
      PASSKEY_REMOVED: "Clé d’accès supprimée", SESSION_REVOKED: "Appareil déconnecté", SESSION_TOKEN_REUSE: "Session suspecte bloquée",
      REAUTH_FAILURE: "Confirmation d’identité refusée", PASSWORD_CHANGE: "Mot de passe modifié", PASSWORD_RESET: "Mot de passe réinitialisé",
      PASSWORD_RESET_REQUEST: "Réinitialisation demandée", PASSWORD_SET: "Mot de passe défini", ACCESS_DENIED: "Accès refusé",
    },
    account: {
      REGISTER: "Inscription", PROFILE_UPDATED: "Profil modifié", EMAIL_CHANGED: "E-mail modifié", EMAIL_CHANGE_REQUESTED: "Changement d’e-mail demandé",
      AVATAR_UPDATED: "Photo modifiée", AVATAR_REMOVED: "Photo supprimée", CONSENT_ACCEPTED: "Conditions acceptées", DATA_EXPORT: "Export des données personnelles",
      ACCOUNT_DEACTIVATED: "Compte fermé par son titulaire", ACCOUNT_ERASED: "Compte supprimé", ROLE_CHANGE: "Rôle modifié",
    },
    org: {
      MEMBER_INVITED: "Membre invité", MEMBER_JOINED: "Membre arrivé", MEMBER_REINSTATED: "Membre rétabli", MEMBER_RELEASED: "Membre libéré",
      MEMBER_REMOVED: "Membre retiré", MEMBER_ROLE_CHANGED: "Rôle d’équipe modifié", MEMBER_SUSPENDED: "Membre suspendu", INVITATION_SENT: "Invitation envoyée",
      INVITATION_REVOKED: "Invitation annulée", OWNER_TRANSFERRED: "Espace transmis à un autre créateur",
    },
    offer: {
      OFFER_PUBLISHED: "Offre publiée", OFFER_UPDATED: "Offre modifiée", OFFER_CLOSED: "Offre clôturée", OFFER_REOPENED: "Offre rouverte",
      OFFER_ARCHIVED: "Offre archivée", OFFER_UNARCHIVED: "Offre désarchivée", OFFER_DELETED: "Offre supprimée", OFFER_DUPLICATED: "Offre dupliquée",
      OFFER_DEADLINE_EXTENDED: "Date limite prolongée", OFFER_SUSPENDED: "Offre suspendue", OFFER_RESTORED: "Offre rétablie", OFFER_UNPUBLISHED: "Offre retirée de la vitrine",
  APPLICATION_REFUSED: "Candidature refusée", STAGE_CHANGE: "Étape de candidature modifiée",
      INTERVIEW_CANCELLED: "Entretien annulé",
    },
    billing: {
      INVOICE_CREATED: "Facture émise", INVOICE_STATUS_CHANGED: "Statut de facture modifié", PAYMENT_SUCCEEDED: "Paiement accepté", PAYMENT_FAILED: "Paiement échoué",
      PAYMENT_DENIED: "Paiement refusé", SUBSCRIPTION_ACTIVATED: "Formule activée", SUBSCRIPTION_CANCEL_REQUESTED: "Résiliation demandée", SUBSCRIPTION_ENDED: "Formule terminée",
    },
    admin: {
      USER_SUSPENDED: "Compte désactivé par l’administration", USER_REACTIVATED: "Compte réactivé par l’administration", ADMIN_REVOKE_SESSIONS: "Compte déconnecté par l’administration",
      ORG_VERIFIED: "Entreprise vérifiée", ORG_VERIFICATION_REMOVED: "Badge d’entreprise retiré", ORG_VERIFICATION_RECHECKED: "Vérification relancée",
      ORG_DEACTIVATED: "Entreprise désactivée", ORG_REACTIVATED: "Entreprise réactivée", ORG_REMOVED: "Entreprise retirée", AUDIT_EXPORTED: "Export du journal",
    },
  };
  const ACTION_INFO = {};
  Object.keys(AUDIT_FR).forEach((cat) => Object.keys(AUDIT_FR[cat]).forEach((code) => { ACTION_INFO[code] = { cat, label: AUDIT_FR[cat][code] }; }));
  const ROLE_SHORT = { CANDIDAT: "candidat", RECRUTEUR: "recruteur", ADMINISTRATEUR: "administration" };

  const audit = { page: 0, cat: "" };
  $("audit-cat").innerHTML = AUDIT_CATS.map((c, i) => '<button type="button" class="rc-chip' + (i ? "" : " is-on") + '" data-cat="' + c.key + '">' + esc(c.label) + "</button>").join("");
  $("audit-cat").addEventListener("click", (e) => {
    const b = e.target.closest("[data-cat]");
    if (!b) return;
    audit.cat = b.dataset.cat;
    $("audit-cat").querySelectorAll(".rc-chip").forEach((c) => c.classList.toggle("is-on", c === b));
    loadAudit(true);
  });
  function auditQuery() {
    const codes = audit.cat ? Object.keys(AUDIT_FR[audit.cat]) : [];
    const q = ($("audit-q").value || "").trim();
    return (codes.length ? "&actions=" + encodeURIComponent(codes.join(",")) : "") + auditRange.qs() +
      ($("audit-result").value ? "&result=" + $("audit-result").value : "") + (q ? "&q=" + encodeURIComponent(q) : "");
  }
  async function loadAudit(reset) {
    if (reset === true) audit.page = 0;
    const body = $("audit-body");
    body.innerHTML = '<tr><td colspan="5" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const r = await HireLinkAPI.api("/admin/audit?page=" + audit.page + "&size=25" + auditQuery(), { noDedupe: true });
      const rows = r.rows || [];
      body.innerHTML = rows.length
        ? rows.map((x) => {
            const info = ACTION_INFO[x.action] || { cat: "other", label: "Autre opération" };
            return "<tr><td>" + esc(App.fmtDateTime(x.at)) + '</td><td><span class="adm-tag adm-tag--' + info.cat + (x.success ? "" : " is-fail") + '">' + esc(info.label) + "</span></td><td>" +
              esc(x.actor || "—") + (x.actorRole ? '<div class="rc-cell-sub">' + esc(ROLE_SHORT[x.actorRole] || "") + "</div>" : "") +
              '</td><td><span class="adm-result ' + (x.success ? "is-ok" : "is-fail") + '">' + (x.success ? "Réussi" : "Échec") + '</span></td><td class="adm-detail">' + esc(x.detail || "") + "</td></tr>";
          }).join("")
        : '<tr><td colspan="5" class="adm-empty-cell">Aucun évènement pour ces filtres.</td></tr>';
      pager($("audit-pager"), r.page || 0, r.pages, r.total, "évènement", (p) => { audit.page = Math.max(0, p); loadAudit(); });
    } catch (err) {
      body.innerHTML = '<tr><td colspan="5"></td></tr>';
      App.errorState(body.firstChild.firstChild, err.message, loadAudit);
    }
  }
  const auditRange = wireRange("audit", loadAudit);
  $("audit-result").addEventListener("change", () => loadAudit(true));
  $("audit-q").addEventListener("input", App.debounce(() => loadAudit(true), 300));
  $("audit-refresh").addEventListener("click", () => loadAudit());
  /** authFetch, pas un lien : l'en-tête d'autorisation ne voyage pas dans une navigation. */
  $("audit-export").addEventListener("click", async () => {
    const btn = $("audit-export");
    btn.disabled = true;
    try {
      const res = await HireLinkAPI.authFetch("/admin/audit/export?x=1" + auditQuery());
      if (!res.ok) throw new Error("Export impossible pour le moment.");
      const url = URL.createObjectURL(await res.blob());
      const a = document.createElement("a");
      a.href = url;
      a.download = "journal-audit-hirelink-" + App.localDate() + ".csv";
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 5000);
      App.toast("Export prêt", "Jusqu’à 2 000 évènements, filtres en cours inclus.", "ok");
      loadAudit();
    } catch (err) {
      fail("Export", err);
    }
    btn.disabled = false;
  });

  /* ------------------------------------------------------------ journal des e-mails */
  const MAIL_STATE = { SENT: ["Envoyé", "ok"], LOGGED: ["Non envoyé", "warn"], FAILED: ["Échec", "danger"] };
  const MAIL_KIND = { SECURITY: "Sécurité", ACCOUNT: "Compte", APPLICATION: "Candidature", INTERVIEW: "Entretien" };
  const mail = { page: 0, status: "", kindsLoaded: false };
  function paintMailChips(counts) {
    const c = counts || {};
    const all = Object.keys(c).reduce((a, k) => a + Number(c[k] || 0), 0);
    const chips = [["", "Tous", all]].concat(Object.keys(MAIL_STATE).map((k) => [k, MAIL_STATE[k][0], c[k] || 0]));
    $("mail-status").innerHTML = chips.map((x) => '<button type="button" class="rc-chip' + (mail.status === x[0] ? " is-on" : "") + '" data-st="' + x[0] + '">' + esc(x[1]) +
      '<span class="adm-chip-count">' + num(x[2]) + "</span></button>").join("");
  }
  $("mail-status").addEventListener("click", (e) => {
    const b = e.target.closest("[data-st]");
    if (!b) return;
    mail.status = b.dataset.st;
    loadEmails(true);
  });
  async function loadEmails(reset) {
    if (reset === true) mail.page = 0;
    const body = $("mail-body");
    body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">Chargement…</td></tr>';
    const q = ($("mail-q").value || "").trim();
    const kind = $("mail-kind").value;
    try {
      const r = await HireLinkAPI.api("/admin/emails?page=" + mail.page + "&size=25" + mailRange.qs() + (mail.status ? "&status=" + mail.status : "") +
        (kind ? "&kind=" + encodeURIComponent(kind) : "") + (q ? "&q=" + encodeURIComponent(q) : ""), { noDedupe: true });
      if (!mail.kindsLoaded) {
        $("mail-kind").innerHTML = '<option value="">Tous les types</option>' + (r.kinds || []).map((k) => '<option value="' + esc(k) + '">' + esc(MAIL_KIND[k] || "Autre") + "</option>").join("");
        mail.kindsLoaded = true;
      }
      paintMailChips(r.counts);
      const rows = r.rows || [];
      body.innerHTML = rows.length
        ? rows.map((x) => {
            const st = MAIL_STATE[x.status] || ["Autre", ""];
            return "<tr><td>" + esc(App.fmtDateTime(x.at)) + "</td><td>" + esc(x.recipient) + "</td><td>" + esc(x.subject) + "</td><td>" + esc(MAIL_KIND[x.kind] || "Autre") +
              '</td><td><span class="rc-pill' + (st[1] ? " rc-pill--" + st[1] : "") + '">' + esc(st[0]) + "</span>" +
              (x.status === "FAILED" && x.error ? '<div class="rc-cell-sub">Envoi refusé par le service de messagerie</div>' : "") + "</td><td>" +
              (x.hasBody ? '<button type="button" class="btn btn-ghost btn-sm" data-mail="' + x.id + '">Voir</button>' : '<span class="rc-cell-sub">Contenu non conservé</span>') + "</td></tr>";
          }).join("")
        : '<tr><td colspan="6" class="adm-empty-cell">Aucun e-mail pour ces filtres.</td></tr>';
      pager($("mail-pager"), r.page || 0, r.pages, r.total, "e-mail", (p) => { mail.page = Math.max(0, p); loadEmails(); });
    } catch (err) {
      body.innerHTML = '<tr><td colspan="6"></td></tr>';
      App.errorState(body.firstChild.firstChild, err.message, loadEmails);
    }
  }
  const mailRange = wireRange("mail", loadEmails);
  $("mail-kind").addEventListener("change", () => loadEmails(true));
  $("mail-q").addEventListener("input", App.debounce(() => loadEmails(true), 300));
  $("mail-refresh").addEventListener("click", () => loadEmails());
  $("mail-body").addEventListener("click", async (e) => {
    const b = e.target.closest("[data-mail]");
    if (!b) return;
    try {
      const m = await HireLinkAPI.api("/admin/emails/" + b.dataset.mail);
      // Aperçu isolé : aucun script ni lien actif ne peut s'exécuter dans le message.
      const frame = document.createElement("iframe");
      frame.setAttribute("sandbox", "");
      frame.title = m.subject;
      frame.className = "mail-preview";
      frame.srcdoc = m.html;
      HireLink.openModal({ title: m.subject, bodyHtml: '<div id="mail-slot"></div>', confirmLabel: "Fermer", hideCancel: true, large: true,
        onReady: (api) => api.root.querySelector("#mail-slot").appendChild(frame) });
    } catch (err) { fail("E-mail", err); }
  });

  /* ------------------------------------------------------------ messages du support */
  const SUP_TOPIC = { QUESTION: "Question", COMPTE: "Compte", ENTREPRISE: "Entreprise", AUTRE: "Autre" };
  const SUP_TONE = { COMPTE: "rc-pill--info", ENTREPRISE: "rc-pill--rose" };
  const sup = { page: 0, status: "NOUVEAU", rows: [] };
  function paintSupChips(open) {
    const chips = [["NOUVEAU", "À traiter", open], ["TRAITE", "Traités", null], ["", "Tous", null]];
    $("sup-filter").innerHTML = chips.map((x) => '<button type="button" class="rc-chip' + (sup.status === x[0] ? " is-on" : "") + '" data-st="' + x[0] + '">' + esc(x[1]) +
      (x[2] != null ? '<span class="adm-chip-count">' + num(x[2]) + "</span>" : "") + "</button>").join("");
  }
  if ($("sup-filter")) $("sup-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-st]");
    if (!b) return;
    sup.status = b.dataset.st;
    sup.page = 0;
    loadSupport();
  });
  const supReply = (x) => "mailto:" + encodeURIComponent(x.email || "") + "?subject=" + encodeURIComponent("Re : " + (x.subject || "votre message"));
  async function loadSupport() {
    const body = $("sup-body");
    body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const r = await HireLinkAPI.api("/admin/support?page=" + sup.page + "&size=25" + (sup.status ? "&status=" + sup.status : ""), { noDedupe: true });
      paintSupChips(r.openCount || 0);
      sup.rows = r.items || [];
      body.innerHTML = sup.rows.length
        ? sup.rows.map((x) => {
            const done = x.status === "TRAITE";
            const who = x.userRole ? (ROLE_FR[x.userRole] || "Membre") : "Visiteur";
            const excerpt = String(x.message || "").length > 110 ? String(x.message).slice(0, 110) + "…" : String(x.message || "");
            return "<tr><td>" + esc(App.fmtDateTime(x.createdAt)) + "</td><td><strong>" + esc(x.name) + '</strong><div class="rc-cell-sub">' + esc(x.email) + " · " + esc(who) + "</div></td>" +
              '<td><span class="rc-pill ' + (SUP_TONE[x.topic] || "") + '">' + esc(SUP_TOPIC[x.topic] || "Autre") + "</span><div>" + esc(x.subject) + "</div></td>" +
              "<td>" + esc(excerpt) + "</td>" +
              '<td><span class="rc-pill ' + (done ? "rc-pill--ok" : "rc-pill--warn") + '">' + (done ? "Traité" : "À traiter") + "</span></td>" +
              '<td class="adm-row-actions"><button type="button" class="btn btn-ghost btn-sm" data-sup-read="' + x.id + '">Lire</button>' +
              '<button type="button" class="btn btn-soft btn-sm" data-sup-set="' + x.id + '" data-to="' + (done ? "NOUVEAU" : "TRAITE") + '">' + (done ? "Rouvrir" : "Marquer traité") + "</button></td></tr>";
          }).join("")
        : '<tr><td colspan="6" class="adm-empty-cell">' + (sup.status === "NOUVEAU" ? "Aucun message en attente." : "Aucun message.") + "</td></tr>";
      pager($("sup-pager"), sup.page, r.totalPages, r.totalElements, "message", (p) => { sup.page = Math.max(0, p); loadSupport(); });
    } catch (err) {
      body.innerHTML = '<tr><td colspan="6"></td></tr>';
      App.errorState(body.firstChild.firstChild, err.message, loadSupport);
    }
  }
  async function setSupportStatus(id, to) {
    try {
      await HireLinkAPI.api("/admin/support/" + id, { method: "PATCH", body: { status: to } });
      App.toast(to === "TRAITE" ? "Message traité" : "Message rouvert", "", "ok");
      loadSupport();
    } catch (err) { fail("Support", err); }
  }
  if ($("sup-refresh")) $("sup-refresh").addEventListener("click", () => loadSupport());
  if ($("sup-body")) $("sup-body").addEventListener("click", (e) => {
    const set = e.target.closest("[data-sup-set]");
    if (set) { setSupportStatus(set.dataset.supSet, set.dataset.to); return; }
    const read = e.target.closest("[data-sup-read]");
    if (!read) return;
    const x = sup.rows.find((r) => String(r.id) === read.dataset.supRead);
    if (!x) return;
    const done = x.status === "TRAITE";
    HireLink.openModal({
      title: x.subject || "Message",
      large: true,
      bodyHtml: '<div class="adm-sup-meta"><span class="rc-pill ' + (SUP_TONE[x.topic] || "") + '">' + esc(SUP_TOPIC[x.topic] || "Autre") + "</span>" +
        "<span>" + esc(x.name) + " · " + esc(x.email) + "</span><span>" + esc(App.fmtDateTime(x.createdAt)) + "</span></div>" +
        '<p class="adm-sup-text">' + esc(x.message) + "</p>" +
        (x.reference ? '<p class="rc-muted">Élément concerné : ' + esc(x.reference) + "</p>" : "") +
        '<p><a class="btn btn-soft btn-sm" href="' + esc(supReply(x)) + '">Répondre par e-mail</a></p>',
      confirmLabel: done ? "Rouvrir" : "Marquer traité",
      cancelLabel: "Fermer",
      onConfirm: () => setSupportStatus(x.id, done ? "NOUVEAU" : "TRAITE"),
    });
  });

  /* -------------------------------------------------- validation du catalogue */
  async function loadCatalogTerms() {
    const body = $("catalog-terms-body");
    body.innerHTML = '<tr><td colspan="4" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const rows = await HireLinkAPI.api("/admin/catalog-terms", { noDedupe: true });
      body.innerHTML = rows.length ? rows.map((row) =>
        "<tr><td>" + esc(row.kind) + "</td><td><strong>" + esc(row.label) + "</strong></td><td>" +
        esc(App.fmtDateTime(row.submitted_at)) + '</td><td class="adm-row-actions">' +
        '<button type="button" class="btn btn-soft btn-sm" data-catalog-review="' + row.id + '" data-decision="approve">Valider</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-catalog-review="' + row.id + '" data-decision="reject">Refuser</button></td></tr>'
      ).join("") : '<tr><td colspan="4" class="adm-empty-cell">Aucune valeur à valider.</td></tr>';
    } catch (err) {
      body.innerHTML = '<tr><td colspan="4"></td></tr>';
      App.errorState(body.firstChild.firstChild, err.message, loadCatalogTerms);
    }
  }
  if ($("catalog-terms-refresh")) $("catalog-terms-refresh").addEventListener("click", loadCatalogTerms);
  if ($("catalog-terms-body")) $("catalog-terms-body").addEventListener("click", async (e) => {
    const button = e.target.closest("[data-catalog-review]");
    if (!button) return;
    button.disabled = true;
    try {
      const result = await HireLinkAPI.api("/admin/catalog-terms/" + button.dataset.catalogReview, {
        method: "PATCH",
        body: { decision: button.dataset.decision },
      });
      App.toast(result.status === "APPROVED" ? "Valeur validée" : "Proposition refusée", "", "ok");
      loadCatalogTerms();
    } catch (err) {
      button.disabled = false;
      fail("Catalogue", err);
    }
  });

  /* ----------------------------------------------- sources de recherche */
  function isLiveSearchKind(kind) {
    return kind === "web-search" || kind === "web-fallback";
  }
  async function loadExternal() {
    const boxes = $("ext-boxes"), body = $("ext-body");
    if (!boxes || !body) return;
    try {
      const s = await HireLinkAPI.api("/admin/external-offers/status", { noDedupe: true });
      const web = s.webDirectSearch || {};
      const sources = s.sources || [];
      const liveSearchOn = !!web.enabled;
      const isOn = (x) => (typeof x.active === "boolean" ? x.active : !!x.enabled);
      const importedOn = sources.filter((x) => isOn(x) && !isLiveSearchKind(x.kind));
      const importOn = importedOn.length > 0;
      const chips = (names) => names.length
        ? '<div class="adm-provider-list">' + names.map((n) => "<span>" + esc(n) + "</span>").join("") + "</div>"
        : "";
      const box = (on, title, text, extra) =>
        '<article class="adm-source ' + (on ? "is-on" : "is-off") + '"><div class="adm-source-head"><h2>' + esc(title) + "</h2>" +
        '<span class="rc-pill ' + (on ? "rc-pill--ok" : "") + '">' + (on ? "Disponible" : "Indisponible") + "</span></div><p>" + esc(text) + "</p>" + (extra || "") + "</article>";
      boxes.innerHTML =
        box(liveSearchOn, "Recherche instantanée",
          liveSearchOn
            ? "À chaque recherche, HireLink interroge des sites d’emploi publics. Les résultats ne sont pas stockés : le candidat postule sur le site d’origine."
            : "La recherche instantanée est désactivée. Les candidats voient les offres HireLink et, le cas échéant, le catalogue importé.",
          chips(web.providers || [])) +
        box(importOn, "Offres importées",
          importOn
            ? "Catalogue synchronisé depuis les sources activées. Les annonces sont stockées puis proposées aux candidats."
            : "Aucune source d’import n’est activée pour le moment.",
          chips(importedOn.map((x) => x.label)));
      const rows = sources.filter((x) => x.kind !== "web-fallback");
      body.innerHTML = rows.length ? rows.map((x) => {
        const role = SOURCE_ROLE[x.kind] || "Source externe";
        const open = isOn(x);
        return "<tr><td><strong>" + esc(x.label) + "</strong>" +
          (x.homeUrl ? '<span class="rc-cell-sub">' + esc(x.homeUrl.replace(/^https?:\/\//, "")) + "</span>" : "") +
          "</td><td>" + esc(role) + "</td><td><span class=\"rc-pill " + (open ? "rc-pill--ok" : "") + "\">" +
          (open ? "Activée" : "Désactivée") + "</span></td></tr>";
      }).join("") : '<tr><td colspan="3" class="adm-empty-cell">Aucune source configurée.</td></tr>';
      const runsBody = $("ext-runs-body");
      const runsSummary = $("ext-runs-summary");
      if (runsBody) {
        try {
          const runs = await HireLinkAPI.api("/admin/external-offers/runs?limit=30", { noDedupe: true });
          if (runsSummary) {
            runsSummary.innerHTML = runs.length
              ? '<p class="rc-muted">' + runs.length + " synchronisation" + (runs.length > 1 ? "s" : "") +
                " enregistrée" + (runs.length > 1 ? "s" : "") + ". Dernière le " + esc(App.fmtDateTime(runs[0].finishedAt)) + ".</p>"
              : '<p class="rc-muted">Aucun import enregistré pour le moment. L’historique se remplit à chaque synchronisation d’une source activée.</p>';
          }
          runsBody.innerHTML = runs.length ? runs.map((r) =>
            "<tr><td>" + esc(App.fmtDateTime(r.finishedAt)) + "</td><td><strong>" + esc(r.sourceLabel || r.source) + "</strong></td>" +
            "<td>" + Number(r.created || 0) + "</td><td>" + Number(r.updated || 0) + "</td><td>" + Number(r.withdrawn || 0) + "</td>" +
            "<td>" + Number(r.rejected || 0) + "</td><td>" + Number(r.duplicates || 0) + "</td>" +
            "<td>" + esc(r.message || "—") + "</td></tr>"
          ).join("") : '<tr><td colspan="8" class="adm-empty-cell">Aucun import enregistré.</td></tr>';
        } catch (err) {
          if (runsSummary) runsSummary.innerHTML = "";
          runsBody.innerHTML = '<tr><td colspan="8" class="adm-empty-cell">Historique indisponible : ' + esc(err.message || "erreur serveur") + "</td></tr>";
        }
      }
    } catch (err) {
      boxes.innerHTML = "";
      body.innerHTML = '<tr><td colspan="3"></td></tr>';
      App.errorState(body.firstChild.firstChild, err.message, loadExternal);
    }
  }
  if ($("ext-refresh")) $("ext-refresh").addEventListener("click", loadExternal);

  /* ----------------------------------------- fournisseur IA réellement configuré */
  async function loadAiProviders() {
    const hosts = ["ai-providers-billing", "ai-providers-settings"].map($).filter(Boolean);
    if (!hosts.length) return;
    let d;
    try { d = await HireLinkAPI.api("/admin/ai/providers", { noDedupe: true }); }
    catch (err) {
      hosts.forEach((h) => { h.innerHTML = '<p class="rc-muted">' + esc(err.message || "Configuration IA indisponible.") + "</p>"; });
      return;
    }
    const providers = d.providers || [];
    const label = (id) => ((providers.find((p) => p.id === id) || {}).label) || id;
    const active = providers.find((p) => p.id === d.primary) || { label: label(d.primary) };
    const chain = (d.chain || []).map(label);
    const html =
      '<div class="adm-provider-active"><span class="rc-pill rc-pill--ok">Fournisseur actif</span>' +
        "<div><strong>" + esc(active.label) + "</strong>" +
        '<span class="rc-cell-sub">' + esc(d.primaryModel || "modèle non précisé") + " · " +
        (d.primaryConfigured ? "clé serveur présente" : "aucune clé : repli local") + "</span></div></div>" +
      '<p class="adm-provider-note">' + (chain.length ? "Ordre d’essai : " + esc(chain.join(" → ")) + ". " : "") +
        "Si aucun fournisseur ne répond, les règles locales prennent le relais. Aucune clé n’est affichée ici.</p>" +
      '<ul class="adm-provider-chain">' + providers.map((p) =>
        "<li>" + (p.id === d.primary ? '<span class="rc-pill rc-pill--info">Principal</span> ' : "") + "<strong>" + esc(p.label) + "</strong>" +
        '<span class="rc-cell-sub">' + esc(p.model || "—") + " · " + (p.configured ? "clé configurée" : "sans clé") + "</span></li>").join("") + "</ul>";
    hosts.forEach((h) => { h.innerHTML = html; });
  }

  /* ------------------------------------------------------------------ données */
  const SOURCES = {
    overview: [() => "/admin/overview?granularity=" + state.granularity, (d) => { state.overview = d || null; }],
    orgs: [() => "/admin/organizations", (d) => { state.orgs = d || []; }],
    plans: [() => "/admin/plans", (d) => { state.plans = d || []; }],
    users: [() => "/admin/users", (d) => { state.users = d || []; paintUserOrgs(); }],
    aiUsage: [() => "/admin/ai-usage", (d) => { state.aiUsage = d || {}; }],
    offers: [() => "/admin/offers?" + offerRange.qs(), (d) => { state.offers = d || []; }],
    charts: [() => "/admin/charts?months=" + state.chartMonths, (d) => { state.charts = d || {}; }],
  };
  function paintAll() {
    paintDash();
    paintOrgs();
    paintUsers();
    paintOffers();
    paintPlans();
    paintAiUsage();
    paintApps();
    syncNavBadges();
  }
  async function refresh(...names) {
    const list = names.length ? names : Object.keys(SOURCES);
    await Promise.all(list.map(async (k) => {
      if (!SOURCES[k]) return;
      SOURCES[k][1](await HireLinkAPI.api(SOURCES[k][0](), { noDedupe: true }));
    }));
    paintAll();
  }

  /* ------------------------------------------------ T10/T11 préparation */
  const PREP_STATUS_FR = { PENDING: "En attente", CONFIRMED: "Confirmée", SCHEDULED: "Séance réservée", IN_PROGRESS: "En cours", COMPLETED: "Terminée", CANCELLED: "Annulée" };
  const PREP_PAY_FR = { UNPAID: "Non payé", AUTHORIZED: "Débit en cours", PAID: "Payé", RELEASED: "Libéré", FAILED: "Échec" };
  function setPrepPane(pane) {
    state.prepPane = ["packs", "applications", "trainers", "earnings", "ratings", "settings"].indexOf(pane) >= 0 ? pane : "packs";
    const sw = $("prep-switch");
    if (sw) sw.querySelectorAll("[data-pv]").forEach((b) => {
      const on = b.dataset.pv === state.prepPane;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
    document.querySelectorAll("#view-prep [data-prep]").forEach((p) => { p.hidden = p.dataset.prep !== state.prepPane; });
  }
  if ($("prep-switch")) $("prep-switch").addEventListener("click", (e) => {
    const b = e.target.closest("[data-pv]");
    if (!b) return;
    setPrepPane(b.dataset.pv);
    loadPrep();
  });
  async function loadPrep() {
    if (state.prepPane === "trainers") return loadPrepTrainers();
    if (state.prepPane === "applications") return loadPrepApplications();
    if (state.prepPane === "earnings") return loadPrepEarnings();
    if (state.prepPane === "ratings") return loadPrepRatings();
    if (state.prepPane === "settings") return loadPrepSettings();
    return loadPrepPacks();
  }
  const sharePct = (p) => (p && p.expertSharePct != null ? Number(p.expertSharePct) : 85);
  const VERIFY_FR = { PENDING: "À vérifier", APPROVED: "Vérifié", REJECTED: "Refusé" };
  const shareField = (p) => "<div class='rc-field'><label for='prep-pack-share'>Part expert (%)</label><input id='prep-pack-share' type='number' min='0' max='100' step='1' value='" + sharePct(p) + "' /></div>";
  function packLifecycleFields(p) {
    p = p || {};
    const sess = p.sessionCount != null ? Number(p.sessionCount) : 1;
    const mins = p.sessionMinutes != null ? Number(p.sessionMinutes) : 60;
    const weeks = p.durationWeeks != null ? Number(p.durationWeeks) : 2;
    const lead = p.leadTimeHours != null ? String(p.leadTimeHours) : "";
    return "<div class='rc-field'><label for='prep-pack-sessions'>Nombre de séances</label><input id='prep-pack-sessions' type='number' min='1' max='10' step='1' value='" + sess + "' required /></div>" +
      "<div class='rc-field'><label for='prep-pack-minutes'>Durée d’une séance (min)</label><input id='prep-pack-minutes' type='number' min='15' max='240' step='15' value='" + mins + "' required /></div>" +
      "<div class='rc-field'><label for='prep-pack-weeks'>Étalement (semaines)</label><input id='prep-pack-weeks' type='number' min='1' max='12' step='1' value='" + weeks + "' required /></div>" +
      "<div class='rc-field'><label for='prep-pack-lead'>Préavis minimum (h, facultatif)</label><input id='prep-pack-lead' type='number' min='12' max='168' step='12' value='" + esc(lead) + "' placeholder='12 (défaut)' /></div>";
  }
  function readPackLifecycleFields() {
    const sessionCount = Number($("prep-pack-sessions").value);
    const sessionMinutes = Number($("prep-pack-minutes").value);
    const durationWeeks = Number($("prep-pack-weeks").value);
    const leadRaw = ($("prep-pack-lead").value || "").trim();
    if (!Number.isInteger(sessionCount) || sessionCount < 1 || sessionCount > 10) return { error: "Nombre de séances : de 1 à 10." };
    if (!Number.isInteger(sessionMinutes) || sessionMinutes < 15 || sessionMinutes > 240) return { error: "Durée d’une séance : de 15 à 240 minutes." };
    if (!Number.isInteger(durationWeeks) || durationWeeks < 1 || durationWeeks > 12) return { error: "Étalement : de 1 à 12 semaines." };
    let leadTimeHours = null;
    if (leadRaw !== "") {
      const h = Number(leadRaw);
      if (!Number.isInteger(h) || h < 12 || h > 168) return { error: "Préavis : de 12 à 168 heures." };
      leadTimeHours = h;
    }
    return { sessionCount, sessionMinutes, durationWeeks, leadTimeHours };
  }
  function readShare() {
    const v = Number($("prep-pack-share").value);
    return Number.isInteger(v) && v >= 0 && v <= 100 ? v : null;
  }
  async function loadPrepPacks() {
    const body = $("prep-packs-body");
    if (!body) return;
    try {
      state.packs = await HireLinkAPI.api("/admin/prep/packs", { noDedupe: true });
      body.innerHTML = state.packs.length ? state.packs.map((p) =>
        "<tr><td>" + esc(p.code) + "</td><td>" + esc(p.label) +
        '<div class="rc-cell-sub">' + esc(p.sessionCount + (p.sessionCount > 1 ? " séances" : " séance") + " · " + p.sessionMinutes + " min · " + p.durationWeeks + (p.durationWeeks > 1 ? " semaines" : " semaine") + (p.leadTimeHours ? " · préavis " + p.leadTimeHours + " h" : "")) + "</div></td>" +
        "<td>" + esc(mad(p.priceTtcMad)) + "</td>" +
        "<td>" + esc(String(sharePct(p))) + ' %<div class="rc-cell-sub">HireLink ' + esc(String(100 - sharePct(p))) + " %</div></td>" +
        "<td>" + (p.active ? "Oui" : "Non") + '</td><td class="adm-row-actions">' +
        '<button type="button" class="btn btn-ghost btn-sm" data-prep-pack-edit="' + p.id + '">Modifier</button></td></tr>'
      ).join("") : '<tr><td colspan="6" class="adm-empty-cell">Aucun pack.</td></tr>';
    } catch (err) { body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">' + esc(err.message) + "</td></tr>"; }
  }
  async function loadPrepTrainers() {
    const body = $("prep-trainers-body");
    if (!body) return;
    try {
      const [trainers, packs] = await Promise.all([
        HireLinkAPI.api("/admin/prep/trainers", { noDedupe: true }),
        state.packs.length ? state.packs : HireLinkAPI.api("/admin/prep/packs", { noDedupe: true }),
      ]);
      state.trainers = trainers;
      state.packs = packs;
      const packLabel = (id) => ((state.packs || []).find((p) => p.id === id) || {}).label || ("#" + id);
      body.innerHTML = state.trainers.length ? state.trainers.map((t) =>
        "<tr><td><strong>" + esc(t.fullName) + '</strong><div class="rc-cell-sub">' + esc(t.email || t.userEmail || "—") + (t.phone ? " · " + esc(t.phone) : "") + "</div>" +
          (t.ratingCount ? '<div class="rc-cell-sub">★ ' + esc(Number(t.ratingAverage).toLocaleString("fr-FR", { maximumFractionDigits: 1 })) + " / 5 · " + esc(String(t.ratingCount)) + " avis</div>" : "") + "</td>" +
        "<td>" + esc(VERIFY_FR[t.verificationStatus] || "Vérifié") + (t.verificationNote ? '<div class="rc-cell-sub">' + esc(t.verificationNote) + "</div>" : "") +
          '<div class="rc-cell-sub">' + App.plural(Number(t.proofCount || 0), "justificatif", "justificatifs") + "</div></td>" +
        "<td>" + esc((t.domains || []).join(", ") || "—") + "</td>" +
        "<td>" + esc((t.packIds || []).map(packLabel).join(", ") || "—") + "</td>" +
        "<td>" + (t.published ? "Publié" : "Non publié") + "</td>" +
        "<td>" + (t.userId ? "Lié" : "Sans compte") + "</td>" +
        "<td>" + (t.active ? "Oui" : "Non") +
          (t.suspended ? '<div class="rc-cell-sub"><span class="rc-pill rc-pill--danger">Suspendu</span></div>'
            : (Number(t.penaltyStrikes || 0) > 0 ? '<div class="rc-cell-sub">' + esc(String(t.penaltyStrikes)) + "/3 pénalité(s)" + (t.reducedVisibility ? " · visibilité réduite" : "") + "</div>" : "")) +
          (t.commitmentAccepted === false ? '<div class="rc-cell-sub">Engagement non accepté</div>' : "") +
        '</td><td class="adm-row-actions">' +
        (t.verificationStatus === "PENDING" || t.verificationStatus === "REJECTED"
          ? '<button type="button" class="btn btn-primary btn-sm" data-prep-trainer-verify="' + t.id + '">Examiner et valider</button>' : "") +
        (t.verificationStatus === "PENDING" || t.verificationStatus === "APPROVED"
          ? '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-refuse="' + t.id + '">' + (t.verificationStatus === "APPROVED" ? "Retirer la validation" : "Refuser") + "</button>" : "") +
        '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-packs="' + t.id + '">Packs</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-invite="' + t.id + '">Activer le compte</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-edit="' + t.id + '">Modifier</button></td></tr>'
      ).join("") : '<tr><td colspan="8" class="adm-empty-cell">Aucun expert.</td></tr>';
    } catch (err) { body.innerHTML = '<tr><td colspan="8" class="adm-empty-cell">' + esc(err.message) + "</td></tr>"; }
  }

  /* Candidatures experts, liens d'accès et gains */
  const EXPERT_DOMAINS = { CV: "CV optimisé ATS", ENTRETIEN: "Préparation aux entretiens", COMPLET: "Accompagnement premier emploi" };
  const EXPERT_DELIVERY = { VISIO: "Visio", PRESENTIEL: "Présentiel" };
  const APP_STATUS_FR = { PENDING: "À étudier", APPROVED: "Validée", REJECTED: "Refusée" };
  const when = (iso) => (iso ? window.HireLinkDates.dateTime(iso, "Africa/Casablanca") : "—");
  const checksHtml = (name, catalog, chosen) => "<div class='adm-checks'>" + Object.keys(catalog).map((c) =>
    "<label><input type='checkbox' name='" + name + "' value='" + c + "'" + ((chosen || []).indexOf(c) >= 0 ? " checked" : "") + " /> " + esc(catalog[c]) + "</label>").join("") + "</div>";
  const picked = (name) => Array.prototype.map.call(document.querySelectorAll("input[name='" + name + "']:checked"), (i) => i.value);
  state.prepAppFilter = "PENDING";
  state.prepEarnFilter = "DUE";
  state.applications = [];
  state.earnings = [];

  async function loadPrepApplications() {
    const body = $("prep-app-body");
    if (!body) return;
    body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const q = state.prepAppFilter ? "?status=" + encodeURIComponent(state.prepAppFilter) : "";
      state.applications = await HireLinkAPI.api("/admin/prep/expert-applications" + q, { noDedupe: true });
      body.innerHTML = state.applications.length ? state.applications.map((a) =>
        "<tr><td><strong>" + esc(a.fullName) + '</strong><div class="rc-cell-sub">' + esc(a.email) + (a.phone ? " · " + esc(a.phone) : "") + "</div>" +
          (a.profileUrl ? '<div class="rc-cell-sub"><a href="' + esc(a.profileUrl) + '" target="_blank" rel="noopener noreferrer">Profil</a></div>' : "") +
          '<div class="rc-cell-sub">Reçue le ' + esc(when(a.createdAt)) + "</div></td>" +
        "<td>" + esc((a.domains || []).join(", ")) + "</td>" +
        "<td>" + esc((a.deliveryMethods || []).join(", ")) + "</td>" +
        '<td><div class="adm-clip" title="' + esc(a.bio || "") + '">' + esc(a.bio || "") + "</div></td>" +
        '<td><button type="button" class="btn btn-ghost btn-sm" data-app-proof="' + a.id + '">' + esc(a.proofName || "Justificatif") + "</button></td>" +
        "<td>" + esc(APP_STATUS_FR[a.status] || a.status) + (a.adminNote ? '<div class="rc-cell-sub">' + esc(a.adminNote) + "</div>" : "") + "</td>" +
        '<td class="adm-row-actions">' + (a.status === "PENDING"
          ? '<button type="button" class="btn btn-primary btn-sm" data-app-approve="' + a.id + '">Valider</button><button type="button" class="btn btn-ghost btn-sm" data-app-reject="' + a.id + '">Refuser</button>'
          : "—") + "</td></tr>"
      ).join("") : '<tr><td colspan="7" class="adm-empty-cell">Aucune candidature dans ce filtre.</td></tr>';
    } catch (err) { body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">' + esc(err.message) + "</td></tr>"; }
  }

  function waNumber(phone) {
    let d = String(phone || "").replace(/\D/g, "");
    if (d.indexOf("00") === 0) d = d.slice(2);
    if (d.length === 10 && d[0] === "0") d = "212" + d.slice(1);
    return d;
  }

  async function showInvite(name, invite) {
    const text = "Bonjour " + name + ", votre compte expert HireLink est créé. Ouvrez ce lien personnel pour choisir votre mot de passe et entrer dans votre espace. Il est valable 7 jours et utilisable une seule fois : " + invite.link;
    const mail = "mailto:" + encodeURIComponent(invite.email || "") + "?subject=" + encodeURIComponent("Votre espace expert HireLink") + "&body=" + encodeURIComponent(text);
    const wa = "https://wa.me/" + waNumber(invite.phone) + "?text=" + encodeURIComponent(text);
    const copy = (e) => {
      if (!e.target.closest("[data-copy-invite]")) return;
      const input = $("prep-invite-link");
      (navigator.clipboard ? navigator.clipboard.writeText(invite.link) : Promise.reject())
        .then(() => App.toast("Lien copié", "Envoyez-le à l’expert par e-mail ou WhatsApp.", "ok"))
        .catch(() => { input.select(); App.toast("Copie", "Sélectionnez le lien puis copiez-le.", "warn"); });
    };
    document.addEventListener("click", copy);
    await HireLink.openModal({
      title: "Activer le compte de " + name,
      description: "Le compte expert existe déjà : ce lien personnel lui permet de choisir son mot de passe, puis d’entrer dans son espace. Valable jusqu’au " + when(invite.expiresAt) + ", utilisable une seule fois ; un nouveau lien remplace l’ancien et l’ancien cesse de fonctionner.",
      confirmLabel: "Fermer",
      bodyHtml: "<div class='rc-form'><div class='rc-field is-full'><label for='prep-invite-link'>Lien</label><input id='prep-invite-link' readonly value='" + esc(invite.link) + "' /></div>" +
        "<div class='adm-row-actions'><button type='button' class='btn btn-primary btn-sm' data-copy-invite='1'>Copier le lien</button>" +
        "<a class='btn btn-soft btn-sm' href='" + esc(mail) + "'>Préparer un e-mail</a>" +
        "<a class='btn btn-soft btn-sm' href='" + esc(wa) + "' target='_blank' rel='noopener noreferrer'>Préparer un message WhatsApp</a></div></div>",
    });
    document.removeEventListener("click", copy);
  }

  if ($("prep-app-filter")) $("prep-app-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.prepAppFilter = b.dataset.f || "";
    $("prep-app-filter").querySelectorAll(".rc-chip").forEach((x) => x.classList.toggle("is-on", x === b));
    loadPrepApplications();
  });
  if ($("prep-app-body")) $("prep-app-body").addEventListener("click", async (e) => {
    const proof = e.target.closest("[data-app-proof]");
    if (proof) {
      HireLinkAPI.openFile("/admin/prep/expert-applications/" + proof.getAttribute("data-app-proof") + "/proof").catch((err) => fail("Justificatif", err));
      return;
    }
    const ap = e.target.closest("[data-app-approve]");
    const rj = e.target.closest("[data-app-reject]");
    if (!ap && !rj) return;
    const id = Number((ap || rj).getAttribute(ap ? "data-app-approve" : "data-app-reject"));
    const a = state.applications.find((x) => x.id === id) || {};
    const ok = await HireLink.openModal({
      title: ap ? "Valider " + (a.fullName || "la candidature") : "Refuser " + (a.fullName || "la candidature"),
      description: ap
        ? "Crée le compte expert, publie son profil sur les packs de ses domaines et génère un lien d’activation (choix du mot de passe) à lui transmettre."
        : "La candidature est classée. Aucun message n’est envoyé automatiquement.",
      confirmLabel: ap ? "Valider" : "Refuser",
      bodyHtml: "<div class='rc-form'><div class='rc-field is-full'><label for='prep-app-note'>Note interne (facultative)</label><textarea id='prep-app-note' rows='2' maxlength='500'></textarea></div></div>",
    });
    if (!ok) return;
    const note = ($("prep-app-note").value || "").trim();
    try {
      const res = await HireLinkAPI.api("/admin/prep/expert-applications/" + id + (ap ? "/approve" : "/reject"), { method: "POST", body: { note } });
      loadPrepApplications();
      state.trainers = [];
      if (ap && res && res.invite) await showInvite(a.fullName || "l’expert", res.invite);
      else App.toast("Candidature refusée", a.fullName || "", "ok");
    } catch (err) { fail("Candidature", err); }
  });

  async function loadPrepEarnings() {
    const body = $("prep-earn-body");
    if (!body) return;
    body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      state.earnings = await HireLinkAPI.api("/admin/prep/earnings", { noDedupe: true });
      const rows = state.earnings.filter((g) => !state.prepEarnFilter || g.status === state.prepEarnFilter);
      const due = state.earnings.filter((g) => g.status === "DUE").reduce((s, g) => s + Number(g.expertAmount || 0), 0);
      $("prep-earn-total").textContent = "Total à verser aux experts : " + money(due);
      body.innerHTML = rows.length ? rows.map((g) =>
        "<tr><td><strong>" + esc(g.trainerName || "—") + "</strong>" +
          '<div class="rc-cell-sub">' + (g.trainerVerificationStatus === "APPROVED" ? '<span class="rc-pill rc-pill--ok">Expert vérifié</span>' : '<span class="rc-pill rc-pill--warn">Expert non vérifié</span>') + "</div></td>" +
        "<td>" + esc(g.packLabel || "—") + '<div class="rc-cell-sub">Clôturé le ' + esc(when(g.finalizedAt || g.createdAt)) + " · " + esc(g.candidateName || "") + "</div></td>" +
        "<td>" + esc(money(g.grossAmount)) + "</td><td><strong>" + esc(money(g.expertAmount)) + "</strong></td><td>" + esc(money(g.platformAmount)) + "</td>" +
        "<td>" + (g.status === "PAID" ? "Versé" : "À verser") + (g.status === "PAID" ? '<div class="rc-cell-sub">' + esc(when(g.paidAt)) + (g.payoutRef ? " · " + esc(g.payoutRef) : "") + "</div>" : '<div class="rc-cell-sub">En attente du virement</div>') + "</td>" +
        '<td class="adm-row-actions">' + (g.status === "DUE" ? '<button type="button" class="btn btn-soft btn-sm" data-earn-paid="' + g.id + '">Marquer versé</button>' : "—") + "</td></tr>"
      ).join("") : '<tr><td colspan="7" class="adm-empty-cell">Aucun gain dans ce filtre.</td></tr>';
    } catch (err) { body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">' + esc(err.message) + "</td></tr>"; }
  }
  if ($("prep-earn-filter")) $("prep-earn-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.prepEarnFilter = b.dataset.f || "";
    $("prep-earn-filter").querySelectorAll(".rc-chip").forEach((x) => x.classList.toggle("is-on", x === b));
    loadPrepEarnings();
  });
  if ($("prep-earn-body")) $("prep-earn-body").addEventListener("click", async (e) => {
    const b = e.target.closest("[data-earn-paid]");
    if (!b) return;
    const g = state.earnings.find((x) => x.id === Number(b.getAttribute("data-earn-paid"))) || {};
    const ok = await HireLink.openModal({
      title: "Marquer comme versé",
      description: money(g.expertAmount) + " pour " + (g.trainerName || "l’expert") + ". L’expert est prévenu par notification.",
      confirmLabel: "Marquer versé",
      bodyHtml: "<div class='rc-form'><div class='rc-field is-full'><label for='prep-earn-ref'>Référence du virement (facultative)</label><input id='prep-earn-ref' maxlength='120' /></div></div>",
    });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/admin/prep/earnings/" + g.id + "/paid", { method: "POST", body: { reference: ($("prep-earn-ref").value || "").trim() } });
      App.toast("Gain versé", g.trainerName || "", "ok");
      loadPrepEarnings();
    } catch (err) { fail("Gain", err); }
  });
  if ($("prep-pack-new")) $("prep-pack-new").addEventListener("click", async () => {
    const ok = await HireLink.openModal({
      title: "Nouveau pack",
      description: "Prestation ponctuelle, distincte des abonnements HireLink. Tarif configurable.",
      confirmLabel: "Créer",
      bodyHtml: "<div class='rc-form'>" +
        "<div class='rc-field'><label for='prep-pack-code'>Code</label><input id='prep-pack-code' maxlength='32' placeholder='CV' required /></div>" +
        "<div class='rc-field is-full'><label for='prep-pack-label'>Libellé</label><input id='prep-pack-label' maxlength='120' placeholder='Pack CV' required /></div>" +
        "<div class='rc-field'><label for='prep-pack-price'>Tarif TTC (MAD)</label><input id='prep-pack-price' type='number' min='0' max='100000' value='299' required /></div>" +
        shareField(null) +
        packLifecycleFields(null) +
        "<div class='rc-field is-full'><label for='prep-pack-desc'>Description</label><textarea id='prep-pack-desc' rows='2' maxlength='2000'></textarea></div>" +
        "<div class='rc-field is-full'><label for='prep-pack-sum'>Contenu</label><textarea id='prep-pack-sum' rows='2' maxlength='2000' placeholder='Ce que comprend le pack'></textarea></div></div>"
    });
    if (!ok) return;
    const code = ($("prep-pack-code").value || "").trim();
    const label = ($("prep-pack-label").value || "").trim();
    const price = Number($("prep-pack-price").value);
    const description = ($("prep-pack-desc").value || "").trim() || label;
    const contentSummary = ($("prep-pack-sum").value || "").trim() || "Configurable";
    const expertSharePct = readShare();
    if (!code || !label) return App.toast("Pack", "Code et libellé requis.", "danger");
    if (!Number.isFinite(price) || price < 0) return App.toast("Tarif invalide", "", "danger");
    if (expertSharePct == null) return App.toast("Part expert", "Indiquez un pourcentage entier entre 0 et 100.", "danger");
    const life = readPackLifecycleFields();
    if (life.error) return App.toast("Pack", life.error, "danger");
    try {
      await HireLinkAPI.api("/admin/prep/packs", { method: "POST", body: {
        code, label, priceTtcMad: price, expertSharePct, sortOrder: 50, description, contentSummary,
        sessionCount: life.sessionCount, sessionMinutes: life.sessionMinutes, durationWeeks: life.durationWeeks,
        leadTimeHours: life.leadTimeHours
      } });
      App.toast("Pack créé", label, "ok");
      loadPrepPacks();
    } catch (err) { fail("Pack", err); }
  });
  if ($("prep-packs-body")) $("prep-packs-body").addEventListener("click", async (e) => {
    const b = e.target.closest("[data-prep-pack-edit]");
    if (!b) return;
    const id = Number(b.getAttribute("data-prep-pack-edit"));
    const p = (state.packs || []).find((x) => x.id === id);
    if (!p) return;
    const ok = await HireLink.openModal({
      title: "Modifier le pack",
      description: esc(p.code) + " — prestation ponctuelle (hors abonnement).",
      confirmLabel: "Enregistrer",
      bodyHtml: "<div class='rc-form'>" +
        "<div class='rc-field is-full'><label for='prep-pack-label'>Libellé</label><input id='prep-pack-label' maxlength='120' value='" + esc(p.label) + "' /></div>" +
        "<div class='rc-field'><label for='prep-pack-price'>Tarif TTC (MAD)</label><input id='prep-pack-price' type='number' min='0' max='100000' value='" + Number(p.priceTtcMad || 0) + "' /></div>" +
        shareField(p) +
        packLifecycleFields(p) +
        "<div class='rc-field is-full'><label for='prep-pack-desc'>Description</label><textarea id='prep-pack-desc' rows='2' maxlength='2000'>" + esc(p.description || "") + "</textarea></div>" +
        "<div class='rc-field is-full'><label for='prep-pack-sum'>Contenu</label><textarea id='prep-pack-sum' rows='2' maxlength='2000'>" + esc(p.contentSummary || "") + "</textarea></div>" +
        "<div class='rc-field'><label for='prep-pack-active'>Actif</label><select id='prep-pack-active'><option value='true'" + (p.active ? " selected" : "") + ">Oui</option><option value='false'" + (!p.active ? " selected" : "") + ">Non</option></select></div></div>"
    });
    if (!ok) return;
    const label = ($("prep-pack-label").value || "").trim();
    const price = Number($("prep-pack-price").value);
    const active = $("prep-pack-active").value === "true";
    const expertSharePct = readShare();
    if (!label) return App.toast("Pack", "Libellé requis.", "danger");
    if (!Number.isFinite(price) || price < 0) return App.toast("Tarif invalide", "", "danger");
    if (expertSharePct == null) return App.toast("Part expert", "Indiquez un pourcentage entier entre 0 et 100.", "danger");
    const life = readPackLifecycleFields();
    if (life.error) return App.toast("Pack", life.error, "danger");
    try {
      await HireLinkAPI.api("/admin/prep/packs/" + id, { method: "PATCH", body: {
        label, priceTtcMad: price, active, expertSharePct,
        description: ($("prep-pack-desc").value || "").trim(),
        contentSummary: ($("prep-pack-sum").value || "").trim(),
        sessionCount: life.sessionCount, sessionMinutes: life.sessionMinutes, durationWeeks: life.durationWeeks,
        leadTimeHours: life.leadTimeHours
      } });
      App.toast("Pack modifié", label, "ok");
      loadPrepPacks();
    } catch (err) { fail("Pack", err); }
  });
  function trainerForm(t) {
    t = t || {};
    const st = t.status || "ACTIVE";
    const v = (x) => esc(x || "");
    return "<div class='rc-form'>" +
      "<div class='rc-field is-full'><label for='prep-tr-name'>Nom</label><input id='prep-tr-name' maxlength='120' value='" + v(t.fullName) + "' required /></div>" +
      "<div class='rc-field'><label for='prep-tr-mail'>E-mail de contact</label><input id='prep-tr-mail' type='email' maxlength='180' value='" + v(t.email) + "' placeholder='expert@exemple.ma' /></div>" +
      "<div class='rc-field'><label for='prep-tr-phone'>Téléphone ou WhatsApp</label><input id='prep-tr-phone' maxlength='40' value='" + v(t.phone) + "' /></div>" +
      "<div class='rc-field is-full'><label for='prep-tr-email'>E-mail du compte expert</label><input id='prep-tr-email' type='email' maxlength='180' value='" + v(t.userEmail) + "' placeholder='Compte existant de rôle expert, facultatif' /></div>" +
      "<div class='rc-field is-full'><label>Domaines</label>" + checksHtml("prep-tr-dom", EXPERT_DOMAINS, t.domainCodes) + "</div>" +
      "<div class='rc-field is-full'><label>Accompagnement</label>" + checksHtml("prep-tr-del", EXPERT_DELIVERY, t.deliveryCodes) + "</div>" +
      "<div class='rc-field is-full'><label for='prep-tr-bio'>Présentation</label><textarea id='prep-tr-bio' rows='3' maxlength='1500'>" + v(t.bio) + "</textarea></div>" +
      "<div class='rc-field is-full'><label for='prep-tr-avail'>Note de disponibilité</label><input id='prep-tr-avail' maxlength='500' value='" + v(t.availabilityNote) + "' placeholder='Soirs et week-ends' /></div>" +
      "<div class='rc-field'><label for='prep-tr-status'>Statut</label><select id='prep-tr-status'>" +
      ["ACTIVE", "BUSY", "INACTIVE"].map((s) => "<option value='" + s + "'" + (st === s ? " selected" : "") + ">" + ({ ACTIVE: "Actif", BUSY: "Occupé", INACTIVE: "Inactif" })[s] + "</option>").join("") +
      "</select></div>" +
      "<div class='rc-field'><label for='prep-tr-pub'>Profil publié</label><select id='prep-tr-pub'><option value='true'" + (t.published ? " selected" : "") + ">Oui</option><option value='false'" + (!t.published ? " selected" : "") + ">Non</option></select></div>" +
      "<div class='rc-field'><label for='prep-tr-active'>Actif</label><select id='prep-tr-active'><option value='true'" + (t.active !== false ? " selected" : "") + ">Oui</option><option value='false'" + (t.active === false ? " selected" : "") + ">Non</option></select></div></div>";
  }

  function trainerBody() {
    return {
      fullName: ($("prep-tr-name").value || "").trim(),
      email: ($("prep-tr-mail").value || "").trim(),
      phone: ($("prep-tr-phone").value || "").trim(),
      userEmail: ($("prep-tr-email").value || "").trim(),
      domains: picked("prep-tr-dom"),
      deliveryMethods: picked("prep-tr-del"),
      bio: ($("prep-tr-bio").value || "").trim(),
      availabilityNote: ($("prep-tr-avail").value || "").trim(),
      status: $("prep-tr-status").value || "ACTIVE",
      published: $("prep-tr-pub").value === "true",
      active: $("prep-tr-active").value === "true",
    };
  }

  if ($("prep-trainer-notify")) $("prep-trainer-notify").addEventListener("click", async () => {
    if (!state.trainers.length) state.trainers = await HireLinkAPI.api("/admin/prep/trainers", { noDedupe: true }).catch(() => []);
    const opts = "<option value=''>Tous les experts avec un compte</option>" + (state.trainers || []).filter((t) => t.userId)
      .map((t) => "<option value='" + t.id + "'>" + esc(t.fullName) + "</option>").join("");
    const ok = await HireLink.openModal({
      title: "Message aux experts",
      description: "Envoyé dans les notifications de l’espace expert.",
      confirmLabel: "Envoyer",
      bodyHtml: "<div class='rc-form'>" +
        "<div class='rc-field is-full'><label for='prep-notify-to'>Destinataire</label><select id='prep-notify-to'>" + opts + "</select></div>" +
        "<div class='rc-field is-full'><label for='prep-notify-title'>Titre</label><input id='prep-notify-title' maxlength='120' /></div>" +
        "<div class='rc-field is-full'><label for='prep-notify-body'>Message</label><textarea id='prep-notify-body' rows='4' maxlength='1000'></textarea></div></div>",
    });
    if (!ok) return;
    const to = $("prep-notify-to").value;
    const title = ($("prep-notify-title").value || "").trim();
    const body = ($("prep-notify-body").value || "").trim();
    if (title.length < 2 || !body) return App.toast("Message", "Titre et message requis.", "warn");
    try {
      const r = await HireLinkAPI.api("/admin/prep/notify", { method: "POST", body: { trainerId: to ? Number(to) : null, title, body } });
      App.toast("Message envoyé", (r.sent || 0) + " expert(s) prévenu(s).", "ok");
    } catch (err) { fail("Message", err); }
  });
  async function loadPrepRatings() {
    const body = $("prep-ratings-body");
    if (!body) return;
    body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const rows = await HireLinkAPI.api("/admin/prep/ratings", { noDedupe: true });
      body.innerHTML = rows.length ? rows.map((r) =>
        "<tr><td>" + esc(r.trainerName || "—") + "</td><td>" + esc(r.candidateName || "—") + "</td><td>" + esc(r.packLabel || "—") + "</td>" +
        "<td>" + esc(String(r.stars)) + " / 5</td>" +
        '<td><div class="adm-clip" title="' + esc(r.comment || "") + '">' + esc(r.comment || "—") + "</div></td>" +
        "<td>" + esc(when(r.createdAt)) + (r.hidden ? '<div class="rc-cell-sub">Masqué</div>' : "") + "</td>" +
        '<td class="adm-row-actions"><button type="button" class="btn btn-ghost btn-sm" data-prep-rating="' + r.id + '" data-hidden="' + (r.hidden ? "1" : "0") + '">' +
        (r.hidden ? "Afficher" : "Masquer") + "</button></td></tr>").join("")
        : '<tr><td colspan="7" class="adm-empty-cell">Aucun avis pour le moment.</td></tr>';
    } catch (err) { body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">' + esc(err.message) + "</td></tr>"; }
  }
  if ($("prep-ratings-body")) $("prep-ratings-body").addEventListener("click", async (e) => {
    const b = e.target.closest("[data-prep-rating]");
    if (!b) return;
    try {
      await HireLinkAPI.api("/admin/prep/ratings/" + b.getAttribute("data-prep-rating"), { method: "PATCH", body: { hidden: b.getAttribute("data-hidden") !== "1" } });
      loadPrepRatings();
    } catch (err) { fail("Avis", err); }
  });

  /* ---------------- réglages du cycle de vie ---------------- */
  async function loadPrepSettings() {
    const form = $("prep-settings-form");
    if (!form) return;
    try {
      state.prepSettings = await HireLinkAPI.api("/admin/prep/settings", { noDedupe: true });
      $("prep-min-hours").value = state.prepSettings.minWeeklyHours != null ? String(state.prepSettings.minWeeklyHours) : "6";
      $("prep-settings-note").textContent = "Valeur actuelle : " + (state.prepSettings.minWeeklyHoursLabel || (state.prepSettings.minWeeklyHours + " h")) + " d’heures ouvertes par semaine.";
    } catch (err) { fail("Réglages", err); }
  }
  if ($("prep-settings-form")) $("prep-settings-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const h = Number($("prep-min-hours").value);
    if (!Number.isFinite(h) || h < 0 || h > 168) return App.toast("Réglages", "Indiquez un nombre d’heures entre 0 et 168.", "warn");
    try {
      state.prepSettings = await HireLinkAPI.api("/admin/prep/settings", { method: "PATCH", body: { minWeeklyHours: h } });
      $("prep-min-hours").value = String(state.prepSettings.minWeeklyHours);
      $("prep-settings-note").textContent = "Valeur actuelle : " + (state.prepSettings.minWeeklyHoursLabel || (state.prepSettings.minWeeklyHours + " h")) + " d’heures ouvertes par semaine.";
      App.toast("Réglages", "Minimum enregistré.", "ok");
    } catch (err) { fail("Réglages", err); }
  });
  if ($("prep-lifecycle-run")) $("prep-lifecycle-run").addEventListener("click", async () => {
    try {
      const r = await HireLinkAPI.api("/admin/prep/lifecycle/run", { method: "POST", body: {} });
      App.toast("Contrôle automatique", "Traitement terminé : " + (r.autoValidated != null ? r.autoValidated : 0) + " validée(s), " + (r.expired != null ? r.expired : 0) + " expirée(s).", "ok");
    } catch (err) { fail("Contrôle automatique", err); }
  });
  if ($("prep-trainer-new")) $("prep-trainer-new").addEventListener("click", async () => {
    const ok = await HireLink.openModal({
      title: "Nouvel expert",
      description: "Les experts créent normalement leur compte eux-mêmes, puis vous vérifiez leur profil. Ici : fiche créée par l’équipe, packs et lien d’accès ensuite.",
      confirmLabel: "Créer",
      large: true,
      bodyHtml: trainerForm(null),
    });
    if (!ok) return;
    const body = trainerBody();
    if (!body.fullName) return App.toast("Expert", "Nom requis.", "danger");
    if (!body.domains.length) return App.toast("Expert", "Choisissez au moins un domaine.", "danger");
    if (!body.deliveryMethods.length) return App.toast("Expert", "Choisissez au moins une façon d’accompagner.", "danger");
    try {
      await HireLinkAPI.api("/admin/prep/trainers", { method: "POST", body });
      App.toast("Expert créé", body.fullName, "ok");
      loadPrepTrainers();
    } catch (err) { fail("Expert", err); }
  });
  if ($("prep-trainers-body")) $("prep-trainers-body").addEventListener("click", async (e) => {
    const ver = e.target.closest("[data-prep-trainer-verify]") || e.target.closest("[data-prep-trainer-refuse]");
    if (ver) {
      const approve = ver.hasAttribute("data-prep-trainer-verify");
      const vid = Number(ver.getAttribute(approve ? "data-prep-trainer-verify" : "data-prep-trainer-refuse"));
      const vt = (state.trainers || []).find((x) => x.id === vid);
      if (!vt) return;
      let proofs = [];
      try { proofs = await HireLinkAPI.api("/admin/prep/trainers/" + vid + "/proofs", { noDedupe: true }); } catch (_) { proofs = []; }
      const proofHtml = "<div class='rc-field is-full'><label>Justificatifs (" + proofs.length + ")</label>" + (proofs.length
        ? "<ul class='adm-proofs'>" + proofs.map((p) => "<li><strong>" + esc(p.kindLabel) + "</strong> · " + esc(p.label) +
          (p.url ? " · <a href='" + esc(p.url) + "' target='_blank' rel='noopener noreferrer'>ouvrir le lien</a>" : "") +
          (p.hasFile ? " · <button type='button' class='btn btn-ghost btn-sm' data-proof-file='" + p.id + "'>" + esc(p.fileName || "fichier") + "</button>" : "") + "</li>").join("") + "</ul>"
        : "<p class='rc-cell-sub'>Aucun justificatif déposé : demandez-en avant de valider.</p>") + "</div>" +
        (vt.yearsExperience ? "<div class='rc-field is-full'><label>Expérience</label><p class='rc-cell-sub'>" + esc(String(vt.yearsExperience)) + " ans" + (vt.headline ? " · " + esc(vt.headline) : "") + "</p></div>" : "");
      const DOSSIER = [
        { key: "identity", label: "Identité", kinds: ["IDENTITY"] },
        { key: "qualification", label: "Qualification", kinds: ["DIPLOMA", "CERTIFICATION"] },
        { key: "experience", label: "Expérience", kinds: ["REFERENCE", "PORTFOLIO"] },
      ];
      const hasKind = (kinds) => proofs.some((p) => kinds.indexOf(p.kind) >= 0);
      const priorChecks = (vt.checks) || {};
      const checklistHtml = approve
        ? "<fieldset class='rc-field is-full adm-verify'><legend>Points vérifiés *</legend><p class='rc-cell-sub'>Cochez chaque point après avoir consulté les justificatifs. Les trois sont obligatoires pour valider.</p>" +
          DOSSIER.map((d) => "<label><input type='checkbox' id='prep-check-" + d.key + "'" + (priorChecks[d.key] ? " checked" : "") + " /> " +
            esc(d.label) + " <span class='rc-cell-sub'>" + (hasKind(d.kinds) ? "· document reçu" : "· document manquant") + "</span></label>").join("") + "</fieldset>"
        : "";
      const onProofClick = (ev) => {
        const fb = ev.target.closest("[data-proof-file]");
        if (fb) HireLinkAPI.openFile("/prep/proofs/" + fb.getAttribute("data-proof-file") + "/file").catch((err) => fail("Justificatif", err));
      };
      document.addEventListener("click", onProofClick);
      const ok = await HireLink.openModal({
        title: (approve ? "Valider le profil de " : "Refuser le profil de ") + vt.fullName,
        description: approve
          ? "Le profil devient visible des candidats et l’expert peut recevoir des demandes. Il est prévenu dans ses notifications."
          : "Le profil reste invisible. L’expert voit votre message dans son espace.",
        confirmLabel: approve ? "Valider" : "Refuser",
        danger: !approve,
        bodyHtml: "<div class='rc-form'>" +
          (vt.bio ? "<div class='rc-field is-full'><label>Présentation</label><p class='rc-cell-sub'>" + esc(vt.bio) + "</p></div>" : "") +
          (vt.profileUrl ? "<div class='rc-field is-full'><label>Lien de profil</label><a href='" + esc(vt.profileUrl) + "' target='_blank' rel='noopener noreferrer'>" + esc(vt.profileUrl) + "</a></div>" : "") +
          proofHtml + checklistHtml +
          "<div class='rc-field is-full'><label for='prep-verify-note'>" + (approve ? "Note interne (facultatif)" : "Message à l’expert") + "</label>" +
          "<textarea id='prep-verify-note' rows='3' maxlength='500'></textarea></div></div>",
      });
      document.removeEventListener("click", onProofClick);
      if (!ok) return;
      const note = ($("prep-verify-note").value || "").trim();
      if (!approve && !note) return App.toast("Refus", "Expliquez brièvement la raison à l’expert.", "warn");
      const checks = {};
      if (approve) {
        DOSSIER.forEach((d) => { const el = $("prep-check-" + d.key); checks[d.key] = !!(el && el.checked); });
        if (!checks.identity || !checks.qualification || !checks.experience) {
          return App.toast("Vérification", "Cochez les trois points vérifiés avant de valider.", "warn");
        }
      }
      try {
        await HireLinkAPI.api("/admin/prep/trainers/" + vid + "/verify", { method: "POST", body: approve ? { approve, note, checks } : { approve, note } });
        App.toast(approve ? "Profil validé" : "Profil refusé", vt.fullName, "ok");
        state.trainers = [];
        loadPrepTrainers();
      } catch (err) { fail("Vérification", err); }
      return;
    }
    const inv = e.target.closest("[data-prep-trainer-invite]");
    const pk = e.target.closest("[data-prep-trainer-packs]");
    const ed = e.target.closest("[data-prep-trainer-edit]");
    const b = inv || pk || ed;
    if (!b) return;
    const id = Number(b.getAttribute(inv ? "data-prep-trainer-invite" : pk ? "data-prep-trainer-packs" : "data-prep-trainer-edit"));
    const t = (state.trainers || []).find((x) => x.id === id);
    if (!t) return;
    if (inv) {
      const ok = await HireLink.openModal({
        title: "Nouveau lien d’accès",
        description: "Génère un lien personnel pour " + t.fullName + ". Les liens encore ouverts sont annulés.",
        confirmLabel: "Générer",
      });
      if (!ok) return;
      try {
        const invite = await HireLinkAPI.api("/admin/prep/trainers/" + id + "/invite", { method: "POST", body: {} });
        loadPrepTrainers();
        await showInvite(t.fullName, invite);
      } catch (err) { fail("Activation du compte", err); }
      return;
    }
    if (pk) {
      const ok = await HireLink.openModal({
        title: "Packs de " + t.fullName,
        description: "L’expert choisit ses packs depuis son espace. Ici, vous pouvez seulement l’en retirer.",
        confirmLabel: "Enregistrer",
        bodyHtml: "<div class='adm-checks'>" + (state.packs || []).map((p) => {
          const chosen = (t.packIds || []).indexOf(p.id) >= 0;
          return "<label" + (chosen ? "" : " class='is-off'") + "><input type='checkbox' name='prep-tr-pack' value='" + p.id + "'" +
            (chosen ? " checked" : "") + (chosen ? "" : " disabled") + " /> " + esc(p.label) +
            (chosen ? "" : " <small>non choisi par l’expert</small>") + "</label>";
        }).join("") + "</div>",
      });
      if (!ok) return;
      try {
        await HireLinkAPI.api("/admin/prep/trainers/" + id + "/packs", { method: "PUT", body: { packIds: picked("prep-tr-pack").map(Number) } });
        App.toast("Packs enregistrés", t.fullName, "ok");
        loadPrepTrainers();
      } catch (err) { fail("Packs", err); }
      return;
    }
    const ok = await HireLink.openModal({
      title: "Modifier l’expert",
      description: "Retirer un domaine retire aussi les packs correspondants.",
      confirmLabel: "Enregistrer",
      large: true,
      bodyHtml: trainerForm(t),
    });
    if (!ok) return;
    const body = trainerBody();
    if (!body.fullName) return App.toast("Expert", "Nom requis.", "danger");
    if (!body.domains.length) return App.toast("Expert", "Choisissez au moins un domaine.", "danger");
    if (!body.deliveryMethods.length) return App.toast("Expert", "Choisissez au moins une façon d’accompagner.", "danger");
    try {
      await HireLinkAPI.api("/admin/prep/trainers/" + id, { method: "PATCH", body });
      App.toast("Expert modifié", body.fullName, "ok");
      loadPrepTrainers();
    } catch (err) { fail("Expert", err); }
  });
  if ($("prep-refresh")) $("prep-refresh").addEventListener("click", () => loadPrep());

  /* ------------------------------------------------ centre de vérification */
  const VF_LABEL = { NOT_STARTED: "Non commencé", DRAFT: "Brouillon", PENDING: "À examiner", CHANGES_REQUESTED: "Corrections demandées", APPROVED: "Approuvé", REJECTED: "Refusé", SUSPENDED: "Suspendu" };
  const vfLabel = (s) => VF_LABEL[s] || s || "—";
  const vfTone = (s) => s === "APPROVED" ? "rc-pill--ok" : (s === "REJECTED" || s === "SUSPENDED") ? "rc-pill--danger" : s === "PENDING" ? "rc-pill--info" : "rc-pill--warn";
  const vfPill = (s) => '<span class="rc-pill ' + vfTone(s) + '">' + esc(vfLabel(s)) + "</span>";
  const VF_SCOPE = { CASE: "Dossier professionnel", ORGANIZATION: "Organisation", REPRESENTATIVE: "Représentant", SPECIALTY: "Spécialité" };
  const VF_ACT = {
    SUBMITTED: "Dossier soumis", APPROVE: "Dossier approuvé", REJECT: "Dossier refusé",
    REQUEST_CHANGES: "Corrections demandées", SUSPEND: "Dossier suspendu", REOPEN: "Dossier réouvert",
    EVIDENCE_VALIDATE: "Justificatif validé", EVIDENCE_REFUSE: "Justificatif refusé", EVIDENCE_REQUEST_INFO: "Complément demandé",
    EVIDENCE_REPLACED: "Nouvelle version déposée",
    SPECIALTY_APPROVE: "Spécialité approuvée", SPECIALTY_REJECT: "Spécialité refusée", SPECIALTY_SUSPEND: "Spécialité suspendue",
  };
  const VF_EV_STATUS = { FOURNI: "Fourni", EN_COURS_DE_VERIFICATION: "En cours", VALIDE: "Validé", REFUSE: "Refusé", EXPIRE: "Expiré", REMPLACE: "Remplacé" };
  const vfEvLabel = (s) => VF_EV_STATUS[s] || s || "—";
  const VF_CHECKS = {
    RECRUITER: [["organization", "Organisation"], ["representative", "Représentant"], ["documents", "Documents"]],
    EXPERT: [["identity", "Identité"], ["qualification", "Qualification"], ["experience", "Expérience"], ["documents", "Documents"]],
  };
  const VF_DECISIONS = [["APPROVE", "Approuver le dossier"], ["REQUEST_CHANGES", "Demander des corrections"], ["REJECT", "Refuser"], ["SUSPEND", "Suspendre"], ["REOPEN", "Rouvrir (remettre à l'examen)"]];

  function vfCasesUrl() {
    const p = [];
    if (state.verif.filter) p.push("status=" + encodeURIComponent(state.verif.filter));
    if (state.verif.type) p.push("type=" + encodeURIComponent(state.verif.type));
    if (state.verif.q) p.push("q=" + encodeURIComponent(state.verif.q));
    return "/admin/verification/cases" + (p.length ? "?" + p.join("&") : "");
  }

  function paintVerifBadge(ov) {
    if (!ov) return;
    App.setNavBadges({ verification: Number(ov.pending || 0) + Number(ov.changesRequested || 0) });
  }

  async function loadVerification() {
    try {
      const [ov, cases] = await Promise.all([
        HireLinkAPI.api("/admin/verification/overview", { noDedupe: true }),
        HireLinkAPI.api(vfCasesUrl(), { noDedupe: true }),
      ]);
      state.verif.overview = ov;
      state.verif.cases = Array.isArray(cases) ? cases : [];
      paintVerifBadge(ov);
      renderVerifKpis();
      renderVerifList();
      const keep = state.verif.selectedId && state.verif.cases.some((c) => c.id === state.verif.selectedId) ? state.verif.selectedId : null;
      const id = keep || (state.verif.cases[0] && state.verif.cases[0].id);
      if (id) await selectVerifCase(id);
      else { state.verif.selectedId = null; state.verif.detail = null; renderVerifDetail(); }
    } catch (err) {
      fail("Centre de vérification", err);
    }
  }

  async function selectVerifCase(id) {
    state.verif.selectedId = id;
    state.verif.evReason = null;
    state.verif.specReason = null;
    renderVerifList();
    try {
      state.verif.detail = await HireLinkAPI.api("/admin/verification/cases/" + id, { noDedupe: true });
    } catch (err) {
      state.verif.detail = null;
      fail("Dossier", err);
    }
    renderVerifDetail();
  }

  function renderVerifKpis() {
    const ov = state.verif.overview || {};
    const k = (label, value, hint, sub) => '<a class="adm-kpi" href="#verification/' + sub + '"><small>' + esc(label) + "</small><b>" + esc(num(value || 0)) + "</b><span>" + esc(hint) + "</span></a>";
    $("verif-kpis").innerHTML =
      k("À examiner", ov.pending, "Dossiers soumis, en attente de décision", "PENDING") +
      k("Corrections", ov.changesRequested, "Le titulaire doit compléter son dossier", "CHANGES_REQUESTED") +
      k("Approuvés", ov.approved, "Droit d'exercer accordé", "APPROVED") +
      k("Refusés", ov.rejected, "Décision motivée et notifiée", "REJECTED") +
      k("Suspendus", ov.suspended, "Droit retiré jusqu'à réexamen", "SUSPENDED");
  }

  function vfCaseName(c) {
    return c.organizationName || c.expertName || c.userName || "Dossier #" + c.id;
  }

  function renderVerifList() {
    const rows = state.verif.cases || [];
    $("verif-count").textContent = rows.length + (rows.length > 1 ? " dossiers affichés" : " dossier affiché");
    const list = $("verif-list");
    if (!rows.length) {
      list.innerHTML = '<div class="adm-empty-cell">Aucun dossier pour ce filtre.</div>';
      return;
    }
    list.innerHTML = rows.map((c) => {
      const on = c.id === state.verif.selectedId;
      const who = [c.userName, c.userEmail].filter(Boolean).join(" · ");
      const stats = c.evidenceTotal
        ? App.plural(c.evidenceTotal, "justificatif", "justificatifs") + " · " + c.evidenceValid + " validé" + (c.evidenceValid > 1 ? "s" : "") +
          " · " + c.evidencePending + " à vérifier"
        : "";
      return '<button type="button" class="adm-vf-case' + (on ? " is-on" : "") + '" data-vf-case="' + c.id + '">' +
        '<span class="adm-vf-case-top"><strong>' + esc(vfCaseName(c)) + "</strong>" + vfPill(c.status) + "</span>" +
        '<span class="adm-vf-case-sub">' + esc(who || "Compte inconnu") + "</span>" +
        '<span class="adm-vf-case-meta">' + esc(c.typeLabel || (c.type === "EXPERT" ? "Expert" : "Recruteur")) + " · mis à jour le " + esc(App.fmtDate(c.updatedAt)) + "</span>" +
        (stats ? '<span class="adm-vf-case-meta">' + esc(stats) + "</span>" : "") +
        "</button>";
    }).join("");
  }

  function vfHistory(d) {
    const rows = (d.history || []).slice().reverse();
    if (!rows.length) return '<p class="rc-cell-sub">Aucune décision enregistrée.</p>';
    return '<ol class="adm-vf-history">' + rows.map((h) => {
      const meta = [App.fmtDateTime(h.at)];
      if (h.fromStatus || h.toStatus) meta.push((h.fromStatus ? vfLabel(h.fromStatus) : "—") + " → " + vfLabel(h.toStatus));
      if (h.evidenceLabel) meta.push("Justificatif : " + h.evidenceLabel);
      if (h.specialtyCode) meta.push("Spécialité : " + h.specialtyCode);
      if (h.checkedItems) meta.push("Points vérifiés : " + h.checkedItems);
      return "<li><strong>" + esc(VF_ACT[h.action] || h.action) + "</strong>" +
        '<p class="rc-cell-sub">' + esc(meta.filter(Boolean).join(" · ")) + "</p>" +
        (h.reason ? '<p class="adm-vf-reason">' + esc(h.reason) + "</p>" : "") + "</li>";
    }).join("") + "</ol>";
  }

  function vfEvidenceRow(e) {
    const archived = e.status === "REMPLACE";
    const meta = [VF_SCOPE[e.scope] || e.scope, App.fmtDate(e.createdAt)].filter(Boolean).join(" · ");
    const spec = e.specialtyCode ? " · " + e.specialtyCode : "";
    const history = e.replacedBy ? " · version reprise par #" + e.replacedBy : (e.replaces ? " · remplace #" + e.replaces : "");
    const bank = e.bankDetail ? " · relevé bancaire : lecture tracée" : "";
    const open = (e.hasFile || e.link)
      ? '<button type="button" class="btn btn-ghost btn-sm" data-vf-ev-open="' + e.id + '">Ouvrir</button>'
      : '<span class="rc-cell-sub">Aucun fichier</span>';
    const decide = archived
      ? '<span class="rc-cell-sub">Version archivée</span>'
      : '<button type="button" class="btn btn-soft btn-sm" data-vf-ev-validate="' + e.id + '">Valider</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-vf-ev-refuse="' + e.id + '">Refuser</button>';
    const form = state.verif.evReason === e.id
      ? '<div class="adm-vf-inline"><label class="rc-field">Motif du refus (obligatoire)' +
          '<textarea id="vf-ev-reason-' + e.id + '" rows="2" maxlength="500"></textarea></label>' +
          '<div class="adm-vf-inline-actions"><button type="button" class="btn btn-ghost btn-sm" data-vf-ev-cancel="1">Annuler</button>' +
          '<button type="button" class="btn btn-danger btn-sm" data-vf-ev-refuse-ok="' + e.id + '">Confirmer le refus</button></div></div>'
      : "";
    return '<li class="adm-vf-ev' + (archived ? " adm-vf-ev--archived" : "") + '">' +
      '<div class="adm-vf-ev-main"><div class="adm-vf-ev-title"><strong>' + esc(e.label || "Justificatif") + "</strong>" +
        '<span class="rc-pill">' + esc(e.kindLabel || e.kind) + "</span>" +
        '<span class="rc-pill ' + (e.status === "VALIDE" ? "rc-pill--ok" : e.status === "REFUSE" ? "rc-pill--danger" : archived ? "" : "rc-pill--warn") + '">' + esc(vfEvLabel(e.status)) + "</span></div>" +
      '<p class="rc-cell-sub">' + esc(meta + spec) + (e.purpose ? " · " + esc(e.purpose) : "") + esc(history + bank) +
        (e.fileName ? " · " + esc(e.fileName) + (e.fileSize ? " (" + (e.fileSize < 1024 ? e.fileSize + " o" : Math.round(e.fileSize / 1024) + " Ko") + ")" : "") : "") + "</p>" +
      (e.refusalReason ? '<p class="adm-vf-reason">Motif : ' + esc(e.refusalReason) + "</p>" : "") + "</div>" +
      '<div class="adm-vf-ev-actions">' + open + decide +
      "</div>" + form + "</li>";
  }

  function vfSpecialtyRow(s) {
    const form = state.verif.specReason && state.verif.specReason.id === s.id
      ? '<div class="adm-vf-inline"><label class="rc-field">Motif (obligatoire)' +
          '<textarea id="vf-spec-reason-' + s.id + '" rows="2" maxlength="500"></textarea></label>' +
          '<div class="adm-vf-inline-actions"><button type="button" class="btn btn-ghost btn-sm" data-vf-spec-cancel="1">Annuler</button>' +
          '<button type="button" class="btn btn-danger btn-sm" data-vf-spec-ok="' + s.id + '">Confirmer</button></div></div>'
      : "";
    const action = state.verif.specReason && state.verif.specReason.id === s.id ? state.verif.specReason.action : null;
    return '<li class="adm-vf-ev"><div class="adm-vf-ev-main"><div class="adm-vf-ev-title"><strong>' + esc(s.label || s.code) + "</strong>" +
      '<span class="rc-pill ' + (s.status === "APPROVED" ? "rc-pill--ok" : s.status === "REJECTED" ? "rc-pill--danger" : s.status === "SUSPENDED" ? "rc-pill--danger" : "rc-pill--warn") + '">' + esc(vfLabel(s.status)) + "</span></div>" +
      (s.note ? '<p class="rc-cell-sub">' + esc(s.note) + "</p>" : "") + "</div>" +
      '<div class="adm-vf-ev-actions">' +
        '<button type="button" class="btn btn-soft btn-sm" data-vf-spec="APPROVE" data-vf-spec-id="' + s.id + '">Approuver</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-vf-spec="REJECT" data-vf-spec-id="' + s.id + '">Refuser</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-vf-spec="SUSPEND" data-vf-spec-id="' + s.id + '">Suspendre</button>' +
      "</div>" + form + "</li>";
  }

  function renderVerifDetail() {
    const box = $("verif-detail");
    const d = state.verif.detail;
    if (!d || d.id !== state.verif.selectedId) {
      box.innerHTML = '<div class="adm-empty-cell">Choisissez un dossier dans la liste.</div>';
      return;
    }
    const u = d.user || {};
    const who = [u.fullName, u.email].filter(Boolean).join(" · ");
    const progress = d.progress || { percent: 0, steps: [] };
    const name = d.organization && d.organization.name ? d.organization.name : (u.fullName || "Dossier #" + d.id);
    let html = '<div class="adm-vf-dhead"><div>' +
      '<div class="adm-vf-dtags">' + vfPill(d.status) + '<span class="rc-pill">' + esc(d.typeLabel || d.type) + "</span>" +
      (u.emailVerified ? '<span class="rc-pill rc-pill--ok">E-mail vérifié</span>' : '<span class="rc-pill rc-pill--warn">E-mail non vérifié</span>') + "</div>" +
      "<h2>" + esc(name) + "</h2>" +
      '<p class="rc-cell-sub">' + esc(who || "Compte inconnu") + " · compte créé le " + esc(App.fmtDate(u.createdAt)) + "</p></div>" +
      '<span class="rc-cell-sub">Soumis le ' + esc(App.fmtDate(d.submittedAt)) + (d.nextReviewAt ? " · prochaine revue le " + esc(App.fmtDate(d.nextReviewAt)) : "") + "</span></div>";

    html += '<div class="adm-vf-progress"><div class="adm-vf-progress-head"><strong>Avancement</strong><span>' + esc(progress.percent || 0) + " %</span></div>" +
      '<div class="adm-vf-bar"><span style="width:' + Number(progress.percent || 0) + '%"></span></div>' +
      '<ul class="adm-vf-steps">' + (progress.steps || []).map((s) => '<li class="' + (s.done ? "is-done" : "") + '">' + esc(s.label) + "</li>").join("") + "</ul></div>";

    if (d.decisionNote) html += '<div class="adm-vf-note"><strong>Dernière note communiquée</strong><p>' + esc(d.decisionNote) + "</p></div>";

    html += "<h3>Justificatifs</h3>";
    html += (d.evidence || []).length
      ? '<ul class="adm-vf-evlist">' + d.evidence.map(vfEvidenceRow).join("") + "</ul>"
      : '<p class="rc-cell-sub">Aucun justificatif déposé.</p>';

    if (d.type === "EXPERT") {
      html += "<h3>Spécialités</h3>";
      html += (d.specialties || []).length
        ? '<ul class="adm-vf-evlist">' + d.specialties.map(vfSpecialtyRow).join("") + "</ul>"
        : '<p class="rc-cell-sub">Aucune spécialité demandée.</p>';
    }
    if (d.type === "RECRUITER") {
      const o = d.organization;
      html += "<h3>Organisation</h3>";
      html += o ? '<dl class="adm-vf-org">' +
        [["Nom", o.name], ["Identifiant légal", o.ice], ["Site", o.website], ["Secteur", o.sector], ["Ville", o.city]]
          .filter((r) => r[1]).map((r) => "<dt>" + esc(r[0]) + "</dt><dd>" + esc(r[1]) + "</dd>").join("") + "</dl>"
        : '<p class="rc-cell-sub">Aucune organisation rattachée.</p>';
    }

    html += '<form class="adm-vf-decision" id="verif-decision-form"><h3>Décision sur le dossier</h3>' +
      '<p class="rc-cell-sub">Le motif (5 caractères minimum) est exigé pour refuser, suspendre ou demander une correction ; il est notifié au titulaire et conservé dans l’historique.</p>' +
      '<div class="rc-form"><label class="rc-field">Décision<select id="vf-dec">' +
        VF_DECISIONS.map((x) => '<option value="' + x[0] + '">' + esc(x[1]) + "</option>").join("") + "</select></label>" +
      '<fieldset class="rc-field adm-checks"><legend>Points vérifiés</legend>' +
        (VF_CHECKS[d.type] || []).map((c) => '<label><input type="checkbox" id="vf-check-' + c[0] + '" /> ' + esc(c[1]) + "</label>").join("") +
      "</fieldset>" +
      '<label class="rc-field is-full">Motif / message au titulaire<textarea id="vf-reason" rows="3" maxlength="2000"></textarea></label>' +
      '<div class="rc-field is-full"><button type="submit" class="btn btn-primary btn-sm">Enregistrer la décision</button></div></div></form>';

    html += "<h3>Historique</h3>" + vfHistory(d);
    box.innerHTML = html;
  }

  function vfFindEvidence(id) {
    return ((state.verif.detail && state.verif.detail.evidence) || []).find((e) => String(e.id) === String(id));
  }

  async function openVerifEvidence(id) {
    const e = vfFindEvidence(id);
    if (!e) return;
    if (e.link && !e.hasFile) { window.open(e.link, "_blank", "noopener"); return; }
    if (!e.hasFile) return;
    try {
      const res = await HireLinkAPI.authFetch("/admin/verification/evidence/" + id + "/file");
      if (!res.ok) throw new Error("Justificatif introuvable.");
      const type = res.headers.get("Content-Type") || "";
      const url = URL.createObjectURL(await res.blob());
      const view = /^image\//.test(type)
        ? '<img class="adm-vf-preview-img" src="' + esc(url) + '" alt="' + esc(e.label || "Justificatif") + '" />'
        : '<div class="inv-preview"><iframe src="' + esc(url) + '" title="Aperçu du justificatif"></iframe></div>';
      await HireLink.openModal({
        title: e.label || "Justificatif",
        description: [e.kindLabel || e.kind, e.fileName, vfEvLabel(e.status)].filter(Boolean).join(" · "),
        bodyHtml: view, confirmLabel: "Fermer", hideCancel: true, large: true,
      });
      setTimeout(() => URL.revokeObjectURL(url), 60000);
    } catch (err) { fail("Justificatif", err); }
  }

  async function decideVerifEvidence(id, decision, reason) {
    try {
      state.verif.detail = await HireLinkAPI.api("/admin/verification/evidence/" + id + "/decision", { method: "POST", body: { decision, reason: reason || null } });
      state.verif.evReason = null;
      renderVerifDetail();
      App.toast("Justificatif", decision === "VALIDATE" ? "Justificatif validé." : "Décision enregistrée.", "ok");
    } catch (err) { fail("Justificatif", err); }
  }

  async function decideVerifSpecialty(id, decision, reason) {
    try {
      state.verif.detail = await HireLinkAPI.api("/admin/verification/specialties/" + id + "/decision", { method: "POST", body: { decision, reason: reason || null } });
      state.verif.specReason = null;
      renderVerifDetail();
      App.toast("Spécialité", "Décision enregistrée.", "ok");
    } catch (err) { fail("Spécialité", err); }
  }

  async function decideVerifCase() {
    const id = state.verif.selectedId;
    const d = state.verif.detail;
    if (!id || !d) return;
    const decision = $("vf-dec").value;
    const reason = ($("vf-reason").value || "").trim();
    if (["REJECT", "REQUEST_CHANGES", "SUSPEND"].indexOf(decision) >= 0 && reason.length < 5) {
      return App.toast("Décision", "Un motif d’au moins 5 caractères est requis pour cette décision.", "warn");
    }
    const checks = {};
    (VF_CHECKS[d.type] || []).forEach((c) => { const el = $("vf-check-" + c[0]); if (el) checks[c[0]] = el.checked; });
    const ok = await HireLink.openModal({
      title: "Confirmer la décision",
      description: "La décision est enregistrée dans l’historique, notifiée au titulaire et, si elle l’exige, appliquée aux droits de publication ou de visibilité.",
      confirmLabel: "Confirmer",
      danger: decision === "REJECT" || decision === "SUSPEND",
    });
    if (!ok) return;
    try {
      state.verif.detail = await HireLinkAPI.api("/admin/verification/cases/" + id + "/decision", { method: "POST", body: { decision, reason, checks } });
      App.toast("Dossier mis à jour", vfLabel(state.verif.detail.status), "ok");
      await loadVerification();
    } catch (err) { fail("Décision", err); }
  }

  if ($("verif-filter")) $("verif-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.verif.filter = b.getAttribute("data-f");
    $("verif-filter").querySelectorAll(".rc-chip").forEach((c) => {
      const on = c === b;
      c.classList.toggle("is-on", on);
      c.setAttribute("aria-selected", on ? "true" : "false");
    });
    loadVerification();
  });
  if ($("verif-type")) $("verif-type").addEventListener("click", (e) => {
    const b = e.target.closest("[data-type]");
    if (!b) return;
    state.verif.type = b.dataset.type;
    $("verif-type").querySelectorAll("[data-type]").forEach((x) => {
      const on = x === b;
      x.classList.toggle("is-on", on);
      x.setAttribute("aria-selected", on ? "true" : "false");
    });
    loadVerification();
  });
  if ($("verif-q")) $("verif-q").addEventListener("input", App.debounce(() => { state.verif.q = $("verif-q").value.trim(); loadVerification(); }, 350));
  if ($("verif-refresh")) $("verif-refresh").addEventListener("click", () => loadVerification());

  document.addEventListener("click", (e) => {
    const sel = e.target.closest("[data-vf-case]");
    if (sel) { const id = Number(sel.getAttribute("data-vf-case")); if (id && id !== state.verif.selectedId) selectVerifCase(id); return; }
    const open = e.target.closest("[data-vf-ev-open]");
    if (open) { openVerifEvidence(open.getAttribute("data-vf-ev-open")); return; }
    const val = e.target.closest("[data-vf-ev-validate]");
    if (val) {
      const id = Number(val.getAttribute("data-vf-ev-validate"));
      HireLink.openModal({ title: "Valider ce justificatif ?", description: "Le titulaire du dossier est notifié. L’action est journalisée.", confirmLabel: "Valider" })
        .then((ok) => { if (ok) decideVerifEvidence(id, "VALIDATE", null); });
      return;
    }
    const ref = e.target.closest("[data-vf-ev-refuse]");
    if (ref) { state.verif.evReason = Number(ref.getAttribute("data-vf-ev-refuse")); renderVerifDetail(); return; }
    const refOk = e.target.closest("[data-vf-ev-refuse-ok]");
    if (refOk) {
      const id = Number(refOk.getAttribute("data-vf-ev-refuse-ok"));
      const box = $("vf-ev-reason-" + id);
      const why = ((box && box.value) || "").trim();
      if (why.length < 5) return App.toast("Refus", "Indiquez le motif précis du refus (5 caractères minimum).", "warn");
      decideVerifEvidence(id, "REFUSE", why);
      return;
    }
    if (e.target.closest("[data-vf-ev-cancel]")) { state.verif.evReason = null; renderVerifDetail(); return; }
    const sp = e.target.closest("[data-vf-spec]");
    if (sp) {
      const id = Number(sp.getAttribute("data-vf-spec-id"));
      const action = sp.getAttribute("data-vf-spec");
      if (action === "APPROVE") {
        HireLink.openModal({ title: "Approuver cette spécialité ?", description: "Une spécialité approuvée devient visible dès que le profil expert est publié et le dossier approuvé.", confirmLabel: "Approuver" })
          .then((ok) => { if (ok) decideVerifSpecialty(id, "APPROVE", null); });
      } else {
        state.verif.specReason = { id: id, action: action };
        renderVerifDetail();
      }
      return;
    }
    const spOk = e.target.closest("[data-vf-spec-ok]");
    if (spOk) {
      const id = Number(spOk.getAttribute("data-vf-spec-ok"));
      const box = $("vf-spec-reason-" + id);
      const why = ((box && box.value) || "").trim();
      const action = state.verif.specReason ? state.verif.specReason.action : "REJECT";
      if (why.length < 5) return App.toast("Spécialité", "Indiquez le motif (5 caractères minimum).", "warn");
      decideVerifSpecialty(id, action, why);
      return;
    }
    if (e.target.closest("[data-vf-spec-cancel]")) { state.verif.specReason = null; renderVerifDetail(); }
  });

  document.addEventListener("submit", (e) => {
    if (e.target.id === "verif-decision-form") { e.preventDefault(); decideVerifCase(); }
  });

  function init() {
    App.skeleton($("dash-kpis"), 2, 80);
    refresh().catch((err) => {
      App.errorState($("dash-kpis"), err.message, init);
    });
    HireLinkAPI.api("/admin/verification/overview", { noDedupe: true }).then(paintVerifBadge).catch(() => {});
  }
  init();
  show((location.hash || "").slice(1));
})();
