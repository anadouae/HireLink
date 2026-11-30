/* Espace administration — vue d’ensemble, entreprises, comptes, offres, formules, journaux */
(function () {
  const App = HireLinkApp;
  const session = App.mount({});
  if (!session) return;

  const esc = App.esc;
  const VIEWS = ["dash", "users", "orgs", "offers", "apps", "prep", "billing", "logs", "settings", "support", "catalog"];
  /** Un seul fichier pour plusieurs vues : l'onglet du navigateur dit laquelle est ouverte. */
  const VIEW_TITLE = {
    dash: "Aperçu", users: "Utilisateurs", orgs: "Entreprises", offers: "Offres", apps: "Candidatures",
    prep: "Préparation & experts",
    billing: "Facturation", logs: "Journaux", settings: "Réglages",
    support: "Messages du support", catalog: "Valeurs proposées",
  };
  const VIEW_ALIASES = {
    plans: "billing", audit: "logs", emails: "logs", external: "settings",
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
  const PAY_FR = { NON_PAYEE: "Non payée", PAYEE: "Payée", EMISE: "Non payée", REGLEE: "Payée", OFFERTE: "Payée" };
  const ROLE_FR = { CANDIDAT: "Candidat", RECRUTEUR: "Recruteur", ADMINISTRATEUR: "Administrateur" };
  const ORG_ROLE_FR = { OWNER: "Créateur", RECRUTEUR: "Recruteur", HIRING_MANAGER: "Accès limité" };
  const ORG_ROLE_TONE = { OWNER: "rc-pill--rose", RECRUTEUR: "", HIRING_MANAGER: "rc-pill--info" };
  /** Filtre de rôle : rôle plateforme, rôle dans l'entreprise (OWNER) ou comptes désactivés. */
  function userMatches(u, f) {
    if (f === "all") return true;
    if (f === "inactive") return u.active === false;
    if (f === "OWNER") return u.orgRole === f;
    return u.role === f;
  }

  const state = { orgs: [], plans: [], invoices: [], users: [], aiUsage: {}, overview: null, charts: null, granularity: "week", orgFilter: "all", userFilter: "all", offers: [], reports: { queue: [], handled: [] }, offerFilter: "all", invoiceFilter: "all", planPane: "plans", logPane: "audit", prepPane: "reservations", prepResFilter: "", trainers: [], packs: [] };

  const money = (n) => Number(n || 0).toLocaleString("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + " MAD";
  const mad = (n) => Math.round(Number(n || 0)).toLocaleString("fr-FR") + " MAD";
  const num = (n) => Number(n || 0).toLocaleString("fr-FR");
  const planLabel = (code) => (state.plans.find((p) => p.code === code) || {}).label || ({ ACCES: "Essentiel", PREMIUM: "Professionnel" })[code] || code;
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
    if (sub) setTimeout(() => {
      const bar = $(({ orgs: "org-filter", users: "user-filter", offers: "offer-filter" })[view] || "");
      const chip = bar && bar.querySelector('[data-f="' + sub + '"]');
      if (chip) chip.click();
      if (view === "billing") {
        const pane = sub === "pending" ? "invoices" : (["plans", "invoices", "ai"].indexOf(sub) >= 0 ? sub : state.planPane);
        if (sub === "pending") state.invoiceFilter = "NON_PAYEE";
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
    if (view === "settings") loadExternal();
    if (view === "apps") paintApps();
    if (view === "billing") setPlanPane(state.planPane);
    if (view === "catalog") loadCatalogTerms();
    if (view === "support") loadSupport();
    if (view === "prep") {
      setPrepPane(state.prepPane);
      loadPrep();
    }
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
    const fmt = (iso) => {
      const d = new Date(iso + "T00:00:00");
      return granularity === "month"
        ? d.toLocaleDateString("fr-FR", { month: "short" }).replace(".", "")
        : d.toLocaleDateString("fr-FR", { day: "numeric", month: "short" }).replace(".", "");
    };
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
    $("dash-kpis").innerHTML =
      kpi("Revenu mensuel des formules actives", mad(rev.monthlyActive), "Somme des prix mensuels des abonnements en cours", "#billing/plans", "is-money") +
      kpi("Encaissé sur 30 jours", money(rev.collectedLast30Days), "Total encaissé depuis le lancement : " + money(rev.collectedTotal), "#billing/invoices", "is-money") +
      kpi("Entreprises actives", num(co.active), num(co.verified) + " vérifiées · " + num(co.disabled) + " désactivées", "#orgs/all") +
      kpi("Comptes actifs", num(people.active), num(people.seenLast30Days) + " connectés ces 30 derniers jours", "#users/all") +
      kpi("Offres en ligne", num(act.publishedOffers), num(act.offers) + " offres au total", "#offers/online") +
      kpi("Candidatures", num(act.applications), "Toutes offres confondues", "#apps");

    const byPlan = rev.byPlan || [];
    const maxRev = Math.max(0, ...byPlan.map((p) => p.monthlyTotal));
    $("dash-revenue").innerHTML = byPlan.map((p) =>
      '<div class="adm-hbar"><div class="adm-hbar-label"><strong>' + esc(p.label) + "</strong><span>" + esc(p.audience) + " · " + App.plural(p.subscribers, "abonné", "abonnés") + "</span></div>" +
      hbar(p.monthlyTotal, maxRev) + '<div class="adm-hbar-val">' + mad(p.monthlyTotal) + "<small>" + (p.monthlyMad ? mad(p.monthlyMad) + " / mois" : "Gratuite") + "</small></div></div>").join("");
    const collected = (rev.collectedByPlan || []).map((c) => c.label + " " + money(c.amount)).join(" · ");
    $("dash-revenue-note").textContent = "Encaissé par formule depuis le lancement : " + (collected || "aucune facture réglée pour le moment") + ".";

    const dist = o.distribution || {};
    $("dash-plans").innerHTML = donut("Entreprises", dist.companies || [], DONUT_COLORS, "entreprises", "adm-sw-c") +
      donut("Candidats", dist.candidates || [], DONUT_COLORS_CAND, "candidats", "adm-sw-k");

    const s = o.signups || { buckets: [] };
    $("dash-signups").innerHTML = histogram(s.buckets || [], s.granularity);

    const tile = (t) => '<a class="db-action' + (!t.count ? " is-zero" : "") + (t.tone && t.count ? " is-" + t.tone : "") + '" href="' + t.href + '"><span class="db-action-ico" aria-hidden="true">' + ico(t.icon) +
      '</span><span class="db-action-txt"><b>' + (t.count ? num(t.count) : "0") + "</b><strong>" + esc(t.title) + "</strong><small>" + esc(t.count ? t.sub : t.calm) + '</small></span><span class="db-go" aria-hidden="true">' + ico("right") + "</span></a>";
    $("db-actions").innerHTML = [
      { icon: "card", title: "Factures non payées", count: pend.unpaidInvoices, tone: "warn", sub: "Reste à recevoir : " + money(pend.unpaidAmount), calm: "Aucune facture non payée", href: "#billing/invoices" },
      { icon: "shield", title: "Entreprises sans badge", count: pend.companiesWithoutBadge, tone: "info", sub: "E-mail professionnel non confirmé", calm: "Toutes les entreprises actives sont vérifiées", href: "#orgs/pending" },
      { icon: "inbox", title: "E-mails en échec", count: pend.failedEmails7Days, tone: "danger", sub: "Ces 7 derniers jours", calm: "Aucun échec d’envoi cette semaine", href: "#logs/emails" },
      { icon: "ban", title: "Offres suspendues", count: pend.suspendedOffers, tone: "warn", sub: "En attente d’une décision", calm: "Aucune offre suspendue", href: "#offers/suspended" },
    ].map(tile).join("");
    paintRevenueTimeline();
    syncNavBadges();
  }

  function paintRevenueTimeline() {
    const box = $("dash-revenue-time");
    const note = $("dash-revenue-time-note");
    if (!box) return;
    const months = [];
    const now = new Date();
    for (let i = 11; i >= 0; i--) {
      const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
      months.push({ key: d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0"), label: d.toLocaleDateString("fr-FR", { month: "short", year: "2-digit" }), total: 0 });
    }
    (state.invoices || []).forEach((inv) => {
      if (inv.status !== "PAYEE") return;
      const m = String(inv.paidAt || inv.issuedAt || "").slice(0, 7);
      const row = months.find((x) => x.key === m);
      if (row) row.total += Number(inv.amountTtc || 0);
    });
    const max = Math.max(0, ...months.map((m) => m.total));
    const w = 520, h = 180, pad = 28, gap = 8;
    const barW = (w - pad * 2 - gap * (months.length - 1)) / months.length;
    box.innerHTML = '<svg viewBox="0 0 ' + w + ' ' + h + '" ' + SVGNS + ' role="img" aria-label="Encaissements mensuels">' +
      months.map((m, i) => {
        const bh = max ? Math.max(2, (m.total / max) * (h - 48)) : 2;
        const x = pad + i * (barW + gap);
        const y = h - 24 - bh;
        return '<rect class="adm-rev-bar" x="' + x.toFixed(1) + '" y="' + y.toFixed(1) + '" width="' + barW.toFixed(1) + '" height="' + bh.toFixed(1) + '" rx="3"></rect>' +
          '<text x="' + (x + barW / 2).toFixed(1) + '" y="' + (h - 8) + '" text-anchor="middle">' + esc(m.label) + "</text>";
      }).join("") + "</svg>";
    if (note) note.textContent = "Total 12 mois : " + money(months.reduce((a, m) => a + m.total, 0)) + ".";
  }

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
      if (!state.charts) state.charts = await HireLinkAPI.api("/admin/charts", { noDedupe: true });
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
    unverify: { title: "Retirer le badge « Entreprise vérifiée » ?", text: "Le badge disparaît des offres et de la page entreprise, et la publication de nouvelles offres est bloquée. L’entreprise ne pourra pas le récupérer seule : vous pourrez relancer la vérification plus tard.", label: "Retirer le badge", danger: true,
      run: (o) => HireLinkAPI.api("/admin/organizations/" + o.id, { method: "PATCH", body: { verified: false } }), done: "Badge retiré" },
    recheck: { title: "Relancer la vérification ?", text: "Le contrôle automatique est refait sur l’e-mail du créateur de l’espace. Le badge revient seulement si cette adresse est professionnelle.", label: "Relancer", danger: false,
      run: (o) => HireLinkAPI.api("/admin/organizations/" + o.id + "/recheck", { method: "POST" }), done: "Vérification relancée" },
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
      (actions.length ? '<div class="adm-org-actions">' + actions.map((a) => '<button type="button" class="btn ' + a[1] + ' btn-sm" data-org-act="' + a[0] + '">' + esc(a[2]) + "</button>").join("") + "</div>" : "");
    let chosen = null;
    const ok = await HireLink.openModal({
      title: org.name, description: "Fiche entreprise", large: true, bodyHtml: body, confirmLabel: "Fermer", hideCancel: true,
      onReady: (api) => {
        api.root.querySelectorAll("[data-org-act]").forEach((b) => {
          b.onclick = () => { chosen = b.dataset.orgAct; HireLink.closeModal(true); };
        });
      },
    });
    if (!ok || !chosen) return;
    const a = ORG_ACTIONS[chosen];
    const sure = await Mascotte.confirm({ title: a.title, description: org.name + " — " + a.text, confirmLabel: a.label, cancelLabel: "Annuler", danger: a.danger });
    if (!sure) return;
    try {
      const res = await a.run(org);
      App.toast(a.done, chosen === "recheck" ? (res && res.verified ? org.name + " est de nouveau vérifiée." : org.name + " : e-mail professionnel non confirmé, pas de badge.") : org.name, "ok");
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
      // La désactivation d'un compte coupe aussi ses sessions.
      const acts = self ? '<span class="rc-cell-sub">Votre compte</span>'
        : '<button type="button" class="btn ' + (u.active ? "btn-ghost btn-danger-ghost" : "btn-soft") + ' btn-sm" data-user="' + u.id + '" data-act="toggle">' + (u.active ? "Désactiver" : "Réactiver") + "</button>";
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
      body.innerHTML = '<tr><td colspan="6"></td></tr>';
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

  /* ------------------------------------------------- recherche transversale */
  function searchGroups(r) {
    return [
      { title: "Comptes", rows: r.users, main: (u) => u.fullName, sub: (u) => (ROLE_FR[u.role] || u.role) + " · " + u.email + (u.active ? "" : " · désactivé"), go: () => ["users", "user-search", r.term] },
      { title: "Entreprises", rows: r.organizations, main: (o) => o.name, sub: (o) => "ICE " + (o.ice || "—") + " · " + (o.city || "—"), go: () => ["orgs", "org-search", r.term] },
      { title: "Offres", rows: r.offers, main: (o) => o.title, sub: (o) => (o.organization || "compte individuel") + " · " + App.offerState(o).label + " · " + App.plural(o.applications, "candidature"), go: () => ["offers", "offer-search", r.term] },
      { title: "Candidatures", rows: r.applications, main: (a) => a.candidate + " → " + a.offerTitle, sub: (a) => (STATUS_FR[a.status] || a.status) + " · " + a.candidateEmail + " · " + App.fmtDate(a.submittedAt), go: () => ["offers", "offer-search", ""] },
    ];
  }

  async function runSearch() {
    const q = ($("gs-query").value || "").trim();
    const box = $("gs-results");
    if (q.length < 2) { box.innerHTML = ""; return; }
    let r;
    try {
      r = await HireLinkAPI.api("/admin/search?q=" + encodeURIComponent(q), { noDedupe: true });
    } catch (err) {
      box.innerHTML = '<p class="rc-muted">' + esc(err.message || "Recherche impossible") + "</p>";
      return;
    }
    state.lastSearch = r;
    const groups = searchGroups(r).filter((g) => g.rows && g.rows.length);
    if (!groups.length) {
      box.innerHTML = '<p class="rc-muted">Rien qui ressemble à « ' + esc(q) + " ».</p>";
      return;
    }
    box.innerHTML = groups.map((g) => '<div class="gs-group"><h3>' + esc(g.title) + " · " + g.rows.length + "</h3>" +
      '<div class="rc-list">' + g.rows.slice(0, 6).map((row, i) =>
        '<div class="rc-item"><div class="rc-item-main"><strong>' + esc(g.main(row)) + '</strong><span class="rc-muted">' + esc(g.sub(row)) +
        '</span></div><button type="button" class="btn btn-soft btn-sm" data-gs="' + groups.indexOf(g) + ":" + i + '">Ouvrir</button></div>').join("") +
      "</div></div>").join("");
  }
  /** Ouvrir le bon onglet avec la recherche déjà posée : l'admin rebondit, il ne recopie pas. */
  $("gs-results").addEventListener("click", (e) => {
    const b = e.target.closest("[data-gs]");
    if (!b) return;
    const [gi, ri] = b.dataset.gs.split(":").map(Number);
    const groups = searchGroups(state.lastSearch || { users: [], organizations: [], offers: [], applications: [], term: "" }).filter((g) => g.rows && g.rows.length);
    const g = groups[gi];
    if (!g) return;
    const [view, inputId, term] = g.go();
    if (inputId) $(inputId).value = term;
    show(view);
    if (view === "orgs") paintOrgs();
    if (view === "users") paintUsers();
    if (view === "offers") paintOffers();
  });
  $("gs-query").addEventListener("input", App.debounce(runSearch, 250));

  /* ------------------------------------------------------- formules et factures */
  function setPlanPane(pane) {
    if (pane === "pending") pane = "invoices";
    if (["plans", "invoices", "ai"].indexOf(pane) < 0) return;
    state.planPane = pane;
    const sw = $("plans-switch");
    if (sw) sw.querySelectorAll("[data-pv]").forEach((b) => {
      const on = b.dataset.pv === pane;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
    document.querySelectorAll("#view-billing [data-pane]").forEach((p) => { p.hidden = p.dataset.pane !== pane; });
    if (pane === "invoices") {
      const chips = $("invoice-filter");
      if (chips) chips.querySelectorAll(".rc-chip").forEach((c) => c.classList.toggle("is-on", c.dataset.f === state.invoiceFilter));
      paintInvoices();
    }
    if (pane === "ai") paintAiUsage();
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

  function paintPlans() {
    $("plan-cards").innerHTML = state.plans.map((p) => {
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


  /* --------------------------------------------------- consommation IA du mois */
  function paintAiUsage() {
    const body = $("ai-usage-body");
    if (!body) return;
    const data = state.aiUsage || {};
    const rows = data.rows || [];
    const used = rows.reduce((a, r) => a + Number(r.credits || 0), 0);
    const envelope = rows.reduce((a, r) => a + Number(r.limit || 0), 0) + Number(data.quietEnvelope || 0);
    const near = rows.filter((r) => r.limit && r.credits / r.limit >= 0.8).length;
    const k = (label, value, hint) => '<div class="adm-kpi"><small>' + esc(label) + "</small><b>" + esc(value) + "</b><span>" + esc(hint) + "</span></div>";
    $("ai-kpis").innerHTML =
      k("Crédits utilisés ce mois", num(used), envelope ? Math.round((used / envelope) * 100) + " % de l’ensemble des crédits disponibles" : "Aucun crédit disponible") +
      k("Comptes qui utilisent l’IA", num(rows.length), App.plural(Number(data.quietOrganizations || 0), "entreprise sans utilisation", "entreprises sans utilisation")) +
      k("Proches de la limite", num(near), "80 % ou plus de leurs crédits du mois");
    if (!rows.length) {
      body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">Aucune utilisation de l’IA ce mois-ci.</td></tr>';
      return;
    }
    body.innerHTML = rows.map((r) => {
      const seats = Math.max(1, Number(r.seats || 0));
      const limit = Number(r.limit || 0);
      const usedR = Number(r.credits || 0);
      const pct = limit ? Math.min(100, Math.round((usedR / limit) * 100)) : 0;
      const tone = pct >= 100 ? " is-out" : pct >= 80 ? " is-high" : "";
      const who = (r.people || []).slice(0, 3).map((p) => esc(r.organization === p.fullName ? p.email : p.fullName) + " (" + p.credits + ")").join(" · ");
      const more = (r.people || []).length > 3 ? " <span class='rc-muted'>+ " + ((r.people || []).length - 3) + "</span>" : "";
      return "<tr><td><strong>" + esc(r.organization) + "</strong>" +
        (who ? "<div class='rc-cell-sub'>" + who + more + "</div>" : "") +
        "</td><td>" + esc(r.planLabel) + "</td><td>" + seats + "</td><td>" + limit + "</td><td>" + r.actions +
        '</td><td><span class="rc-meter-val">' + usedR + " / " + limit + " · " + pct + " %</span><div class=\"rc-meter" + tone + '" data-w="' + pct + '"><i></i></div></td></tr>';
    }).join("");
    // Largeur posée par le CSSOM (aucun style en ligne dans le HTML généré).
    body.querySelectorAll(".rc-meter[data-w]").forEach((m) => m.style.setProperty("--w", m.dataset.w + "%"));
  }

  function paintInvoices() {
    const body = $("invoices-body");
    const q = (($("invoice-q") && $("invoice-q").value) || "").trim().toLowerCase();
    const rows = state.invoices.filter((r) => (state.invoiceFilter === "all" || r.status === state.invoiceFilter)
      && (!q || (r.number + " " + (r.organization || "") + " " + (r.debtorName || "") + " " + (r.debtorEmail || "")).toLowerCase().includes(q)));
    if (!state.invoices.length) {
      body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">Aucune facture.</td></tr>';
      return;
    }
    if (!rows.length) {
      body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">Aucune facture dans ce filtre.</td></tr>';
      return;
    }
    body.innerHTML = rows.map((r) => {
      const tone = r.status === "PAYEE" ? "rc-pill--ok" : r.status === "NON_PAYEE" ? "rc-pill--warn" : "";
      const acts = '<button type="button" class="btn btn-soft btn-sm" data-pdf="' + r.id + '" data-mode="view">Voir</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-pdf="' + r.id + '" data-mode="download">Télécharger</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-pdf="' + r.id + '" data-mode="print">Imprimer</button>';
      return "<tr><td>" + esc(r.number) + "</td><td>" + esc(App.fmtDate(r.issuedAt)) + "</td><td>" + esc(r.organization || "—") +
        "</td><td>" + esc(r.debtorName || "—") + (r.debtorEmail ? '<div class="rc-cell-sub">' + esc(r.debtorEmail) + "</div>" : "") +
        "</td><td>" + money(r.amountTtc) + '</td><td><span class="rc-pill ' + tone + '">' + esc(PAY_FR[r.status] || r.status) + "</span></td>" +
        '<td><div class="rc-row-actions">' + acts + "</div></td></tr>";
    }).join("");
    const paid = state.invoices.filter((r) => r.status === "PAYEE").reduce((s, r) => s + Number(r.amountTtc || 0), 0);
    const due = state.invoices.filter((r) => r.status === "NON_PAYEE").reduce((s, r) => s + Number(r.amountTtc || 0), 0);
    $("invoices-note").textContent = money(paid) + " payés · reste à recevoir " + money(due);
  }
  $("invoice-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.invoiceFilter = b.dataset.f;
    $("invoice-filter").querySelectorAll(".rc-chip").forEach((c) => c.classList.toggle("is-on", c === b));
    paintInvoices();
  });
  if ($("invoice-q")) $("invoice-q").addEventListener("input", paintInvoices);
  async function openInvoicePdf(btn) {
    if (!btn) return;
    try {
      const res = await HireLinkAPI.authFetch("/admin/invoices/" + btn.dataset.pdf + "/pdf");
      if (!res.ok) throw new Error("PDF indisponible");
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      if (btn.dataset.mode === "download") {
        const a = document.createElement("a");
        a.href = url;
        a.download = "facture-" + btn.dataset.pdf + ".pdf";
        a.click();
      } else if (btn.dataset.mode === "view") {
        HireLink.openModal({
          title: "Aperçu de facture",
          description: "Consultez le PDF, puis téléchargez-le ou fermez cette fenêtre.",
          confirmLabel: "Fermer",
          cancelLabel: "Télécharger",
          large: true,
          bodyHtml: '<div class="adm-invoice-preview"><iframe src="' + esc(url) + '" title="Aperçu du PDF"></iframe></div>',
          onCancel: () => {
            const a = document.createElement("a");
            a.href = url;
            a.download = "facture-" + btn.dataset.pdf + ".pdf";
            a.click();
          },
        });
      } else {
        const w = window.open(url);
        if (btn.dataset.mode === "print" && w) w.addEventListener("load", () => { try { w.print(); } catch (_) {} });
      }
      setTimeout(() => URL.revokeObjectURL(url), 60000);
    } catch (err) { fail("Facture", err); }
  }
  if ($("invoices-body")) $("invoices-body").addEventListener("click", (e) => openInvoicePdf(e.target.closest("[data-pdf]")));


  /* --------------------------------------------------- filtres de période partagés */
  const isoDay = (d) => d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0") + "-" + String(d.getDate()).padStart(2, "0");
  function wireRange(prefix, reload) {
    const box = document.querySelector('[data-range="' + prefix + '"]');
    const from = $(prefix + "-from"), to = $(prefix + "-to");
    const mark = (days) => box.querySelectorAll("button").forEach((b) => b.classList.toggle("is-on", days != null && b.dataset.days === String(days)));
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
      reload(true);
    });
    [from, to].forEach((i) => i.addEventListener("change", () => {
      if (from.value && to.value && from.value > to.value) {
        App.toast("Période", "La date de début doit précéder la date de fin.", "warn");
        return;
      }
      mark(null);
      reload(true);
    }));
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
  const TARGET_FR = { USER: "Compte", OFFER: "Offre", ORGANIZATION: "Entreprise", INVOICE: "Facture", APPLICATION: "Candidature", AUDIT_LOG: "Journal", INTERVIEW: "Entretien", SESSION: "Session" };
  const ROLE_SHORT = { CANDIDAT: "candidat", RECRUTEUR: "recruteur", ADMINISTRATEUR: "administration" };
  function targetFr(t) {
    if (!t) return "—";
    const [type, id] = String(t).split(":");
    return (TARGET_FR[type] || "Élément") + (id && id !== "null" ? " n° " + id : "");
  }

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
    body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const r = await HireLinkAPI.api("/admin/audit?page=" + audit.page + "&size=25" + auditQuery(), { noDedupe: true });
      const rows = r.rows || [];
      body.innerHTML = rows.length
        ? rows.map((x) => {
            const info = ACTION_INFO[x.action] || { cat: "other", label: "Autre opération" };
            return "<tr><td>" + esc(App.fmtDateTime(x.at)) + '</td><td><span class="adm-tag adm-tag--' + info.cat + (x.success ? "" : " is-fail") + '">' + esc(info.label) + "</span></td><td>" +
              esc(x.actor || "—") + (x.actorRole ? '<div class="rc-cell-sub">' + esc(ROLE_SHORT[x.actorRole] || "") + "</div>" : "") + "</td><td>" + esc(targetFr(x.target)) +
              '</td><td><span class="adm-result ' + (x.success ? "is-ok" : "is-fail") + '">' + (x.success ? "Réussi" : "Échec") + '</span></td><td class="adm-detail">' + esc(x.detail || "") + "</td></tr>";
          }).join("")
        : '<tr><td colspan="6" class="adm-empty-cell">Aucun évènement pour ces filtres.</td></tr>';
      pager($("audit-pager"), r.page || 0, r.pages, r.total, "évènement", (p) => { audit.page = Math.max(0, p); loadAudit(); });
    } catch (err) {
      body.innerHTML = '<tr><td colspan="6"></td></tr>';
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
      const importedOn = sources.filter((x) => x.enabled && !isLiveSearchKind(x.kind));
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
        const open = x.enabled || (liveSearchOn && isLiveSearchKind(x.kind));
        return "<tr><td><strong>" + esc(x.label) + "</strong>" +
          (x.homeUrl ? '<span class="rc-cell-sub">' + esc(x.homeUrl.replace(/^https?:\/\//, "")) + "</span>" : "") +
          "</td><td>" + esc(role) + "</td><td><span class=\"rc-pill " + (open ? "rc-pill--ok" : "") + "\">" +
          (open ? "Oui" : "Non") + "</span></td></tr>";
      }).join("") : '<tr><td colspan="3" class="adm-empty-cell">Aucune source configurée.</td></tr>';
    } catch (err) {
      boxes.innerHTML = "";
      body.innerHTML = '<tr><td colspan="3"></td></tr>';
      App.errorState(body.firstChild.firstChild, err.message, loadExternal);
    }
  }
  if ($("ext-refresh")) $("ext-refresh").addEventListener("click", loadExternal);

  /* ------------------------------------------------------------------ données */
  const SOURCES = {
    overview: [() => "/admin/overview?granularity=" + state.granularity, (d) => { state.overview = d || null; }],
    orgs: [() => "/admin/organizations", (d) => { state.orgs = d || []; }],
    plans: [() => "/admin/plans", (d) => { state.plans = d || []; }],
    invoices: [() => "/admin/invoices", (d) => { state.invoices = d || []; }],
    users: [() => "/admin/users", (d) => { state.users = d || []; paintUserOrgs(); }],
    aiUsage: [() => "/admin/ai-usage", (d) => { state.aiUsage = d || {}; }],
    offers: [() => "/admin/offers", (d) => { state.offers = d || []; }],
    charts: [() => "/admin/charts", (d) => { state.charts = d || {}; }],
  };
  function paintAll() {
    paintDash();
    paintOrgs();
    paintUsers();
    paintOffers();
    paintPlans();
    paintAiUsage();
    paintInvoices();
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
  const PREP_PAY_FR = { UNPAID: "Non payé", PAID: "Payé", FAILED: "Échec" };
  function setPrepPane(pane) {
    state.prepPane = ["reservations", "applications", "trainers", "earnings", "packs", "ratings"].indexOf(pane) >= 0 ? pane : "reservations";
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
  if ($("prep-res-filter")) $("prep-res-filter").addEventListener("click", (e) => {
    const b = e.target.closest("[data-f]");
    if (!b) return;
    state.prepResFilter = b.dataset.f || "";
    $("prep-res-filter").querySelectorAll(".rc-chip").forEach((x) => x.classList.toggle("is-on", x === b));
    loadPrepReservations();
  });
  async function loadPrep() {
    if (state.prepPane === "packs") return loadPrepPacks();
    if (state.prepPane === "trainers") return loadPrepTrainers();
    if (state.prepPane === "applications") return loadPrepApplications();
    if (state.prepPane === "earnings") return loadPrepEarnings();
    if (state.prepPane === "ratings") return loadPrepRatings();
    return loadPrepReservations();
  }
  async function loadPrepReservations() {
    const body = $("prep-res-body");
    if (!body) return;
    body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const q = state.prepResFilter ? ("?status=" + encodeURIComponent(state.prepResFilter)) : "";
      const rows = await HireLinkAPI.api("/admin/prep/reservations" + q, { noDedupe: true });
      state.trainers = state.trainers.length ? state.trainers : await HireLinkAPI.api("/admin/prep/trainers", { noDedupe: true });
      if (!rows.length) {
        body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">Aucune réservation.</td></tr>';
        return;
      }
      body.innerHTML = rows.map((r) => {
        // Seuls les experts habilités sur ce pack sont proposés.
        const fit = (state.trainers || []).filter((t) => t.id === r.trainerId || (t.active && (t.packIds || []).indexOf(r.packId) >= 0));
        const opts = ['<option value="">—</option>'].concat(fit.map((t) =>
          '<option value="' + t.id + '"' + (r.trainerId === t.id ? " selected" : "") + '>' + esc(t.fullName) + "</option>")).join("");
        const allowed = r.paymentStatus === "PAID"
          ? ["PENDING", "CONFIRMED"].concat(["SCHEDULED", "IN_PROGRESS"].indexOf(r.status) >= 0 ? [r.status] : [], ["COMPLETED", "CANCELLED"])
          : ["PENDING", "CONFIRMED", "CANCELLED"].concat(
              ["IN_PROGRESS", "COMPLETED"].indexOf(r.status) >= 0 ? [r.status] : []);
        const statuses = allowed.map((s) =>
          '<option value="' + s + '"' + (r.status === s ? " selected" : "") + ">" + esc(PREP_STATUS_FR[s]) + "</option>").join("");
        return "<tr><td><strong>" + esc(r.candidateName) + '</strong><div class="rc-cell-sub">' + esc(r.candidateEmail) + "</div></td>" +
          "<td>" + esc(r.packLabel) + '</td><td><select data-prep-status="' + r.id + '">' + statuses + "</select></td>" +
          "<td>" + esc(PREP_PAY_FR[r.paymentStatus] || r.paymentStatus) + "</td>" +
          '<td><select data-prep-assign="' + r.id + '" data-current="' + (r.trainerId || "") + '" data-status="' + r.status + '">' + opts + "</select>" +
          (r.trainerId ? '<div class="rc-cell-sub">' + (r.trainerAccepted ? "Acceptée par l’expert" : "En attente de l’expert") + (r.scheduledAt ? " · " + esc(when(r.scheduledAt)) : "") + "</div>" : "") + "</td>" +
          "<td>" + esc(mad(r.amountTtc)) + '</td><td class="adm-row-actions">' +
          '<button type="button" class="btn btn-soft btn-sm" data-prep-save="' + r.id + '">Enregistrer</button>' +
          (r.trainerId ? '<button type="button" class="btn btn-ghost btn-sm" data-prep-thread="' + r.id + '">Messages</button>' : "") + "</td></tr>";
      }).join("");
    } catch (err) {
      body.innerHTML = '<tr><td colspan="7" class="adm-empty-cell">' + esc(err.message || "Erreur") + "</td></tr>";
    }
  }
  const sharePct = (p) => (p && p.expertSharePct != null ? Number(p.expertSharePct) : 85);
  const VERIFY_FR = { PENDING: "À vérifier", APPROVED: "Vérifié", REJECTED: "Refusé" };
  const shareField = (p) => "<div class='rc-field'><label for='prep-pack-share'>Part expert (%)</label><input id='prep-pack-share' type='number' min='0' max='100' step='1' value='" + sharePct(p) + "' /></div>";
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
        "<tr><td>" + esc(p.code) + "</td><td>" + esc(p.label) + "</td><td>" + esc(mad(p.priceTtcMad)) + "</td>" +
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
        "<td>" + esc(VERIFY_FR[t.verificationStatus] || "Vérifié") + (t.verificationNote ? '<div class="rc-cell-sub">' + esc(t.verificationNote) + "</div>" : "") + "</td>" +
        "<td>" + esc((t.domains || []).join(", ") || "—") + "</td>" +
        "<td>" + esc((t.packIds || []).map(packLabel).join(", ") || "—") + "</td>" +
        "<td>" + (t.published ? "Publié" : "Non publié") + "</td>" +
        "<td>" + (t.userId ? "Lié" : "Sans compte") + "</td>" +
        "<td>" + (t.active ? "Oui" : "Non") + '</td><td class="adm-row-actions">' +
        (t.verificationStatus === "PENDING" || t.verificationStatus === "REJECTED"
          ? '<button type="button" class="btn btn-primary btn-sm" data-prep-trainer-verify="' + t.id + '">Vérifier</button>' : "") +
        (t.verificationStatus === "PENDING"
          ? '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-refuse="' + t.id + '">Refuser</button>' : "") +
        '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-packs="' + t.id + '">Packs</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-invite="' + t.id + '">Lien d’accès</button>' +
        '<button type="button" class="btn btn-ghost btn-sm" data-prep-trainer-edit="' + t.id + '">Modifier</button></td></tr>'
      ).join("") : '<tr><td colspan="8" class="adm-empty-cell">Aucun expert.</td></tr>';
    } catch (err) { body.innerHTML = '<tr><td colspan="8" class="adm-empty-cell">' + esc(err.message) + "</td></tr>"; }
  }

  /* Candidatures experts, liens d'accès et gains */
  const EXPERT_DOMAINS = { CV: "CV optimisé ATS", ENTRETIEN: "Préparation aux entretiens", COMPLET: "Accompagnement premier emploi" };
  const EXPERT_DELIVERY = { VISIO: "Visio", TELEPHONE: "Téléphone", EMAIL: "E-mail", PRESENTIEL: "Présentiel" };
  const APP_STATUS_FR = { PENDING: "À étudier", APPROVED: "Validée", REJECTED: "Refusée" };
  const when = (iso) => (iso ? new Date(iso).toLocaleString("fr-FR", { timeZone: "Africa/Casablanca", dateStyle: "medium", timeStyle: "short" }) : "—");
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
    const text = "Bonjour " + name + ", votre espace expert HireLink est prêt. Ouvrez ce lien personnel, valable 7 jours et utilisable une seule fois : " + invite.link;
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
      title: "Lien d’accès de " + name,
      description: "Lien personnel, valable jusqu’au " + when(invite.expiresAt) + ", utilisable une seule fois. Il n’est plus affiché ensuite : un nouveau lien remplace l’ancien.",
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
        ? "Crée le compte expert, publie son profil sur les packs de ses domaines et génère un lien d’accès à lui transmettre."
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
        "<tr><td><strong>" + esc(g.trainerName || "—") + "</strong></td>" +
        "<td>" + esc(g.packLabel || "—") + '<div class="rc-cell-sub">' + esc(g.candidateName || "") + " · " + esc(when(g.sessionAt || g.createdAt)) + "</div></td>" +
        "<td>" + esc(money(g.grossAmount)) + "</td><td><strong>" + esc(money(g.expertAmount)) + "</strong></td><td>" + esc(money(g.platformAmount)) + "</td>" +
        "<td>" + (g.status === "PAID" ? "Versé" : "À verser") + (g.status === "PAID" ? '<div class="rc-cell-sub">' + esc(when(g.paidAt)) + (g.payoutRef ? " · " + esc(g.payoutRef) : "") + "</div>" : "") + "</td>" +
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
  if ($("prep-res-body")) $("prep-res-body").addEventListener("click", async (e) => {
    const th = e.target.closest("[data-prep-thread]");
    if (th) {
      try {
        const t = await HireLinkAPI.api("/admin/prep/reservations/" + th.getAttribute("data-prep-thread") + "/messages", { noDedupe: true });
        const who = { CANDIDAT: t.candidateName || "Candidat", FORMATEUR: t.expertName || "Expert" };
        const items = (t.items || []).map((m) =>
          "<li><strong>" + esc(who[m.senderRole] || m.senderRole) + "</strong> <span class='rc-cell-sub'>" + esc(when(m.createdAt)) + "</span>" +
          "<p style='margin:.2rem 0 0;white-space:pre-wrap'>" + esc(m.body) + "</p></li>").join("");
        await HireLink.openModal({
          title: "Messages · " + (t.packLabel || ""),
          description: "Lecture seule, réservée à la modération. Chaque consultation est inscrite au journal.",
          confirmLabel: "Fermer",
          large: true,
          bodyHtml: items ? "<ul style='list-style:none;margin:0;padding:0;display:grid;gap:.75rem;max-height:60vh;overflow:auto'>" + items + "</ul>"
            : "<p class='rc-cell-sub'>Aucun message dans ce fil.</p>",
        });
      } catch (err) { fail("Messages", err); }
      return;
    }
    const b = e.target.closest("[data-prep-save]");
    if (!b) return;
    const id = b.getAttribute("data-prep-save");
    const row = b.closest("tr");
    const st = row.querySelector("[data-prep-status]").value;
    const tid = row.querySelector("[data-prep-assign]").value;
    try {
      const sel = row.querySelector("[data-prep-assign]");
      if (st !== sel.getAttribute("data-status")) await HireLinkAPI.api("/admin/prep/reservations/" + id + "/status", { method: "PATCH", body: { status: st } });
      if (tid && tid !== sel.getAttribute("data-current")) await HireLinkAPI.api("/admin/prep/reservations/" + id + "/assign", { method: "POST", body: { trainerId: Number(tid) } });
      App.toast("Réservation mise à jour", "Statut et affectation enregistrés.", "ok");
      loadPrepReservations();
    } catch (err) { fail("Réservation", err); }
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
    try {
      await HireLinkAPI.api("/admin/prep/packs", { method: "POST", body: { code, label, priceTtcMad: price, expertSharePct, sortOrder: 50, description, contentSummary } });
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
    try {
      await HireLinkAPI.api("/admin/prep/packs/" + id, { method: "PATCH", body: {
        label, priceTtcMad: price, active, expertSharePct,
        description: ($("prep-pack-desc").value || "").trim(),
        contentSummary: ($("prep-pack-sum").value || "").trim()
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
          "<div class='rc-field is-full'><label for='prep-verify-note'>" + (approve ? "Note interne (facultatif)" : "Message à l’expert") + "</label>" +
          "<textarea id='prep-verify-note' rows='3' maxlength='500'></textarea></div></div>",
      });
      if (!ok) return;
      const note = ($("prep-verify-note").value || "").trim();
      if (!approve && !note) return App.toast("Refus", "Expliquez brièvement la raison à l’expert.", "warn");
      try {
        await HireLinkAPI.api("/admin/prep/trainers/" + vid + "/verify", { method: "POST", body: { approve, note } });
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
      } catch (err) { fail("Lien d’accès", err); }
      return;
    }
    if (pk) {
      const doms = t.domainCodes || [];
      const ok = await HireLink.openModal({
        title: "Packs de " + t.fullName,
        description: "Seuls les packs des domaines de l’expert peuvent lui être attribués.",
        confirmLabel: "Enregistrer",
        bodyHtml: "<div class='adm-checks'>" + (state.packs || []).map((p) => {
          const allowed = doms.indexOf(p.code) >= 0;
          return "<label" + (allowed ? "" : " class='is-off'") + "><input type='checkbox' name='prep-tr-pack' value='" + p.id + "'" +
            ((t.packIds || []).indexOf(p.id) >= 0 ? " checked" : "") + (allowed ? "" : " disabled") + " /> " + esc(p.label) +
            (allowed ? "" : " <small>hors domaines</small>") + "</label>";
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

  function init() {
    App.skeleton($("dash-kpis"), 2, 80);
    refresh().catch((err) => {
      App.errorState($("dash-kpis"), err.message, init);
    });
  }
  init();
  show((location.hash || "").slice(1));
})();
