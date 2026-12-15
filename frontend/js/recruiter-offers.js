/** Offres : liste de l'organisation, filtres, publication et assistant de création. */
(function () {
  const RC = HireLinkApp;
  const session = RC.mount({
    active: "offers",
    title: "Offres",
    search: { placeholder: "Titre, lieu, compétences…", onQuery: () => paint() },
  });
  if (!session) return;
  const $ = (id) => document.getElementById(id);
  const esc = RC.esc;
  let offers = [];
  let apps = [];
  let departments = [];
  let view = "all";
  let deptFilter = "all";
  let loaded = false;

  function counts() {
    const c = {};
    apps.forEach((a) => { c[a.jobOfferId] = (c[a.jobOfferId] || 0) + 1; });
    return c;
  }

  /** Un seul test de filtre pour les compteurs et pour la liste : ils ne peuvent plus se contredire. */
  function inView(filter, state, apps) {
    if (filter === "archived") return state === "archived";
    if (state === "archived") return false;
    if (filter === "all") return true;
    if (filter === "published") return state === "online";
    if (filter === "draft") return state === "draft" || state === "suspended";
    if (filter === "closed") return state === "closed";
    if (filter === "with") return apps > 0;
    return true;
  }

  function paint() {
    if (!$("offers-grid")) return;
    if (!loaded) return;
    const c = counts();
    const q = (($("rc-search") || {}).value || "").trim();
    const searched = HireLinkSearch.rank(offers, q, [
      { get: (o) => o.title, weight: 3 }, { get: (o) => o.requiredSkills, weight: 2 },
      { get: (o) => o.location + " " + o.contractType, weight: 2 },
      { get: (o) => o.departmentName || "", weight: 2 },
      { get: (o) => o.description, weight: 1 },
    ]);
    function inDept(o) {
      if (deptFilter === "all") return true;
      if (deptFilter === "none") return o.departmentId == null;
      return String(o.departmentId) === String(deptFilter);
    }
    const vc = {};
    $("offer-filter").querySelectorAll("button").forEach((b) => {
      const key = b.dataset.ov;
      vc[key] = searched.reduce((n, o) => n + (inDept(o) && inView(key, stateOf(o).key, c[o.id] || 0) ? 1 : 0), 0);
      b.classList.toggle("is-on", key === view);
      let em = b.querySelector("em");
      if (!em) { em = document.createElement("em"); b.appendChild(em); }
      em.textContent = vc[key] || 0;
    });
    const list = searched.filter((o) => inDept(o) && inView(view, stateOf(o).key, c[o.id] || 0));
    $("offers-summary").textContent = RC.plural(list.length, "offre");
    paintDeptBoxes(searched, c);
    const grid = $("offers-grid");
    grid.replaceChildren();
    if (!list.length) {
      if (q) { HireLinkSearch.emptyState(grid, q, { onClear: () => { $("rc-search").value = ""; paint(); } }); return; }
      RC.empty(grid, offers.length
        ? { title: "Aucune offre pour ce filtre", text: "Modifiez le filtre pour retrouver vos offres." }
        : { title: "Aucune offre pour l’instant", text: "Créez votre première offre : poste, conditions, compétences et ville.", action: null });
      return;
    }
    list.forEach((o) => grid.appendChild(managed(o, c[o.id] || 0)));
    HireLinkSearch.mark(grid, q);
  }

  /** Ce que le candidat verra : la vélocité réellement mesurée, jamais un délai promis. */
  function paintPace() {
    const box = $("rc-pace");
    if (!box) return;
    const src = offers.find((o) => o.responsiveness) || offers[0];
    if (!src) { box.hidden = true; return; }
    const pace = HireLinkOffer.paceOf(src);
    box.hidden = false;
    box.textContent = pace.badge
      ? "Reconnaissance affichée aux candidats : « " + pace.badge + " » — " + pace.sentence
      : "Aucune reconnaissance pour le moment. Elle s’affiche dès que trois premières réponses sont enregistrées sur vos offres.";
  }

  // Trois leviers indépendants — en ligne, close, rangée — réduits à un seul état, partagé avec l'administration.
  const stateOf = RC.offerState;

  function stateLabel(o, n) {
    return stateOf(o).label + " · " + RC.plural(n, "candidature");
  }

  /** Ce que l'on voit d'abord : l'action qui répond à la question du jour. Le reste est dans « ⋯ ». */
  function actionsFor(o, n) {
    const key = stateOf(o).key;
    const menu = [];
    let primary;
    if (key === "online") {
      primary = [{ act: "unpublish", label: "Dépublier", cls: "btn-soft" }, { act: "close", label: "Clôturer", cls: "btn-ghost" }];
      menu.push({ act: "extend", label: "Prolonger la date limite" }, { act: "duplicate", label: "Dupliquer" }, { act: "archive", label: "Archiver" });
    } else if (key === "closed") {
      primary = [{ act: "reopen", label: "Rouvrir les candidatures", cls: "btn-primary" }, { act: "extend", label: "Prolonger", cls: "btn-ghost" }];
      menu.push({ act: "duplicate", label: "Dupliquer" }, { act: "archive", label: "Archiver" });
    } else if (key === "archived") {
      primary = [{ act: "unarchive", label: "Restaurer", cls: "btn-primary" }];
      menu.push({ act: "duplicate", label: "Dupliquer" });
    } else if (key === "suspended") {
      primary = [{ act: "why", label: "Voir le motif", cls: "btn-ghost" }];
      menu.push({ act: "duplicate", label: "Dupliquer" });
    } else if (peutPublier()) {
      primary = [{ act: "publish", label: "Publier", cls: "btn-primary" }];
      menu.push({ act: "duplicate", label: "Dupliquer" });
    } else if (estSuspendue()) {
      primary = [{ act: "orgsuspended", label: "Vérification suspendue", cls: "btn-ghost" }];
      menu.push({ act: "duplicate", label: "Dupliquer" });
    } else {
      primary = [{ act: "profile", label: "Compléter mon profil", cls: "btn-primary" }];
      menu.push({ act: "duplicate", label: "Dupliquer" });
    }
    // Une offre avec des candidatures ne se supprime pas : on archive, l'historique du candidat reste intact.
    if (!n) menu.push({ act: "del", label: "Supprimer", cls: "is-danger" });
    return { primary, menu };
  }

  /** Option B : publier demande un profil professionnel complet et une vérification non suspendue, pas le badge. */
  function peutPublier() {
    const o = RC.getOrg && RC.getOrg();
    if (!o) return true;
    if (o.suspended) return false;
    if (typeof o.canPublish === "boolean") return o.canPublish;
    return o.verified !== false;
  }

  function estSuspendue() {
    const o = RC.getOrg && RC.getOrg();
    return !!(o && o.suspended);
  }

  /** Carte cliquable (détail dans un panneau) et, dessous, les actions de gestion. */
  function managed(o, n) {
    const state = stateOf(o);
    const wrap = document.createElement("div");
    wrap.className = "offer-managed is-" + state.key;
    wrap.dataset.id = o.id;
    wrap.dataset.focus = "offer:" + o.id;
    wrap.appendChild(HireLinkOffer.card(o, {
      href: (x) => "recruiter-offers.html?offer=" + encodeURIComponent(x.id),
      onOpen: (x) => openDetail(x, n),
      statusChip: stateLabel(o, n),
    }));
    const bar = document.createElement("div");
    bar.className = "offer-managed-actions";
    const treat = !RC.canTreatOffer || RC.canTreatOffer(o);
    const apps = document.createElement("a");
    apps.className = "btn btn-soft btn-sm";
    apps.href = pipelineHref(o, treat);
    apps.textContent = treat ? "Candidatures" : "Consulter";
    if (!treat) {
      wrap.classList.add("is-consult");
      const note = document.createElement("p");
      note.className = "dept-consult-note";
      note.textContent = "Consultation · " + (o.departmentName ? "département " + o.departmentName : "sans département") + " · vous ne pouvez pas traiter cette offre";
      bar.append(apps);
      wrap.appendChild(bar);
      wrap.appendChild(note);
      return wrap;
    }
    const edit = document.createElement("button");
    edit.type = "button";
    edit.className = "btn btn-ghost btn-sm";
    edit.dataset.act = "edit";
    edit.textContent = "Modifier";
    const acts = actionsFor(o, n);
    const buttons = acts.primary.map((a) =>
      '<button type="button" class="btn ' + (a.cls || "btn-ghost") + ' btn-sm" data-act="' + a.act + '">' + esc(a.label) + "</button>");
    const more = document.createElement("details");
    more.className = "rc-more";
    more.innerHTML = '<summary class="btn btn-ghost btn-sm" aria-label="Plus d’actions">⋯</summary><div class="rc-more-menu">' +
      acts.menu.map((a) => '<button type="button" data-act="' + a.act + '"' + (a.cls ? ' class="' + a.cls + '"' : "") + ">" + esc(a.label) + "</button>").join("") +
      "</div>";
    bar.append(apps, edit);
    buttons.forEach((html) => bar.insertAdjacentHTML("beforeend", html));
    bar.appendChild(more);
    wrap.appendChild(bar);
    wrap.appendChild(reachRow(o, state.key));
    return wrap;
  }

  /* ---------- Vues et mise en avant (HireLink Pro) ---------- */
  let stock = null;

  function reachRow(o, key) {
    const row = document.createElement("div");
    row.className = "hl-boost-row offer-reach";
    const views = document.createElement("span");
    views.className = "rc-pill";
    const v = Number(o.viewCount || 0);
    views.textContent = v + " vue" + (v > 1 ? "s" : "");
    views.title = "Fiche de l’offre ouverte par des candidats";
    row.appendChild(views);
    if (key !== "online") return row;
    const pro = !!(stock && stock.pro);
    const btn = document.createElement("button");
    btn.type = "button";
    btn.dataset.act = "boost";
    if (pro && o.boosted) {
      const live = o.sponsoredActive !== false && stock.remaining > 0;
      const tag = document.createElement("span");
      tag.className = "hl-sponsored-badge";
      tag.textContent = live ? "Mise en avant active" : "Mise en avant en pause · stock épuisé";
      row.appendChild(tag);
      btn.className = "btn btn-ghost btn-sm";
      btn.textContent = "Retirer la mise en avant";
    } else {
      btn.className = "btn btn-soft btn-sm";
      btn.textContent = "Mettre en avant";
      if (!pro) btn.title = "Inclus dans HireLink Pro";
    }
    row.appendChild(btn);
    return row;
  }

  function paintStock() {
    const box = $("rc-sponsored");
    if (!box) return;
    const org = (RC.getOrg && RC.getOrg()) || {};
    box.replaceChildren();
    if (stock && stock.pro) {
      const n = Array.isArray(stock.boostedOffers) ? stock.boostedOffers.length : Number(stock.boostedOffers || 0);
      box.textContent = "Vues sponsorisées ce mois : " + stock.remaining + " / " + stock.monthlyAllowance + " restantes · " +
        RC.plural(n, "offre") + " mise" + (n > 1 ? "s" : "") + " en avant. " +
        (stock.remaining > 0
          ? "Activez la mise en avant sur autant d’offres que vous voulez : elles passent en tête des recherches pertinentes des candidats et chaque affichage décompte une vue de votre stock."
          : "Stock épuisé : vos offres reviennent au classement normal jusqu’au 1er du mois.");
      box.hidden = false;
      return;
    }
    const limit = Number(org.monthlyPublishLimit);
    const used = Number(org.offersPublishedThisMonth || 0);
    const txt = document.createElement("span");
    txt.textContent = (limit > 0 ? "On vous offre " + limit + " offres publiées chaque mois : " + used + " / " + limit + " utilisées. " : "") +
      "Offres illimitées, score de compatibilité et 2000 vues sponsorisées par mois : ";
    const a = document.createElement("a");
    a.href = "../checkout.html?plan=recruiter&back=recruiter-offers.html";
    a.textContent = "inclus dans HireLink Pro";
    box.append(txt, a);
    box.hidden = !stock;
  }

  function loadStock() {
    return HireLinkAPI.api("/offers/sponsored/stock")
      .then((s) => { stock = s || null; paintStock(); paint(); })
      .catch(() => { stock = null; paintStock(); });
  }

  async function toggleBoost(o, btn) {
    if (!stock || !stock.pro) {
      if (window.HireLinkGrowth) HireLinkGrowth.showPremium("recruiter", "PROFESSIONNEL");
      else location.href = "../checkout.html?plan=recruiter&back=recruiter-offers.html";
      return;
    }
    const on = !o.boosted;
    RC.busy(btn, true);
    try {
      const r = await HireLinkAPI.api("/offers/" + encodeURIComponent(o.id) + "/boost", { method: "PATCH", body: { on: on } });
      o.boosted = !!(r && r.boosted);
      o.sponsoredActive = !!(r && r.effective);
      RC.toast(on ? "Offre mise en avant" : "Mise en avant retirée",
        on ? "Elle passe en tête des recherches pertinentes tant qu’il reste des vues sponsorisées." : "L’offre revient au classement normal.", "ok");
      RC.data.invalidate();
      await loadStock();
    } catch (err) {
      RC.toast("Mise en avant", err.message, "danger");
    } finally {
      RC.busy(btn, false);
    }
  }

  function openDetail(o, n) {
    const body = document.createElement("div");
    body.className = "offer-detail-panel";
    const where = document.createElement("p");
    where.className = "muted";
    const place = HireLinkOffer.placeWithCountry(o);
    where.textContent = [(HireLinkPlaces.flagOf(place) + " " + place).trim(), o.contractType, o.departmentName || null, stateLabel(o, n)].filter(Boolean).join(" · ");
    const text = document.createElement("div");
    text.className = "split-copy";
    text.textContent = o.description;
    const skillsTitle = document.createElement("h3");
    skillsTitle.className = "detail-sub";
    skillsTitle.textContent = "Compétences demandées";
    const boxes = document.createElement("div");
    HireLinkSkills.renderBoxes(boxes, o.requiredSkills, { empty: "Aucune compétence précisée." });
    body.append(where, HireLinkOffer.facts(o), text, skillsTitle, boxes);
    HireLink.openDrawer({ title: o.title, description: o.companyName || "", wide: true, hideCancel: true, confirmLabel: "Fermer",
      bodyHtml: '<div id="offer-detail-slot"></div>',
      onReady: (api) => api.root.querySelector("#offer-detail-slot").appendChild(body) });
  }

  function offerById(id) { return offers.find((o) => String(o.id) === String(id)); }

  /** Chaque geste de gestion a son adresse : rien ne repasse par le formulaire complet de l'offre. */
  const LIFECYCLE = {
    publish: { path: "/publish", done: "Offre publiée", detail: "Les candidats peuvent désormais postuler." },
    unpublish: { path: "/unpublish", done: "Offre dépubliée", detail: "Elle reste dans votre espace, sans être visible." },
    close: { path: "/close", done: "Candidatures clôturées", detail: "Les dossiers reçus sont conservés." },
    reopen: { path: "/reopen", done: "Candidatures rouvertes", detail: "L’offre accepte de nouveau des dossiers." },
    archive: { path: "/archive", done: "Offre archivée", detail: "Retrouvez-la dans le filtre « Archivées »." },
    unarchive: { path: "/unarchive", done: "Offre restaurée", detail: "Elle revient dans votre espace de travail." },
  };

  function confirmFor(act, o, n) {
    if (act === "close") return {
      title: "Clôturer cette offre ?",
      description: "« " + o.title + " » n’acceptera plus de candidature" +
        (n ? " ; vos " + RC.plural(n, "dossier") + " en cours restent accessibles." : "."),
      confirmLabel: "Clôturer", cancelLabel: "Garder ouverte",
    };
    if (act === "archive") return {
      title: "Archiver cette offre ?",
      description: "Elle quitte votre espace de travail et la vitrine des candidats. Rien n’est supprimé.",
      confirmLabel: "Archiver", cancelLabel: "Ne pas archiver",
    };
    if (act === "del") return {
      title: "Supprimer cette offre ?",
      description: "« " + o.title + " » n’a aucune candidature : la suppression est définitive.",
      confirmLabel: "Supprimer", cancelLabel: "Annuler", danger: true,
    };
    return null;
  }

  async function runLifecycle(act, o, btn) {
    const n = counts()[o.id] || 0;
    const ask = confirmFor(act, o, n);
    if (ask) { const ok = await Mascotte.confirm(ask); if (!ok) return; }
    RC.busy(btn, true);
    try {
      const next = await HireLinkAPI.api("/offers/" + o.id + LIFECYCLE[act].path, { method: "POST" });
      if (act === "publish" && !next.published) {
        RC.toast("Publication refusée", next.quarantineReason || "L’offre doit être complétée avant publication.", "warn");
      } else if (act === "publish") {
        if (!Mascotte.celebrate({ cle: "premiere-offre", title: "Votre première offre est en ligne !", description: LIFECYCLE[act].detail }))
          RC.toast("Offre", LIFECYCLE[act].done, "ok");
      } else {
        RC.toast("Offre", LIFECYCLE[act].done + " — " + LIFECYCLE[act].detail, "ok");
      }
      load(true);
    } catch (err) {
      RC.toast("Action impossible", err.message, "danger");
      RC.busy(btn, false);
    }
  }

  async function duplicate(o, btn) {
    RC.busy(btn, true);
    try {
      const copy = await HireLinkAPI.api("/offers/" + o.id + "/duplicate", { method: "POST" });
      RC.toast("Offre", "Copie créée en brouillon — complétez-la puis publiez-la.", "ok");
      load(true);
      HireLinkOfferWizard.edit(copy, () => load(true));
    } catch (err) {
      RC.toast("Duplication impossible", err.message, "danger");
      RC.busy(btn, false);
    }
  }

  async function extendDeadline(o) {
    let chosen = 15;
    const base = o.deadline && new Date(o.deadline) > new Date() ? o.deadline : null;
    await HireLink.openModal({
      title: "Prolonger la date limite",
      description: base
        ? "Date limite actuelle : " + HireLinkOffer.dateFr(base) + ". Le report s’ajoute à cette date."
        : "Aucune date limite en cours : la nouvelle échéance part d’aujourd’hui.",
      bodyHtml: '<label class="rc-muted" style="font-size: var(--text-sm)">Prolonger de<select id="ov-days" class="rc-select" style="width:100%;margin-top:.35rem">' +
        '<option value="7">7 jours</option><option value="15" selected>15 jours</option><option value="30">30 jours</option><option value="60">60 jours</option>' +
        "</select></label>",
      confirmLabel: "Prolonger",
      onReady: (api) => {
        const sel = api.root.querySelector("#ov-days");
        if (sel) sel.addEventListener("change", () => { chosen = Number(sel.value); });
      },
      onConfirm: async () => {
        const next = await HireLinkAPI.api("/offers/" + o.id + "/extend", { method: "POST", body: { days: chosen } });
        RC.toast("Offre", "Date limite repoussée au " + HireLinkOffer.dateFr(next.deadline) + ".", "ok");
        load(true);
      },
    });
  }

  function showSuspension(o) {
    HireLink.openModal({
      title: "Offre suspendue",
      description: o.quarantineReason
        ? o.quarantineReason
        : "Cette offre est suspendue par l’administration.",
      hideCancel: true, confirmLabel: "Compris",
    });
  }

  async function remove(o) {
    const ask = confirmFor("del", o, 0);
    const ok = await Mascotte.confirm(ask);
    if (!ok) return;
    try {
      await HireLinkAPI.api("/offers/" + o.id, { method: "DELETE" });
      RC.toast("Offre", "Offre supprimée", "ok");
      load(true);
    } catch (err) {
      RC.toast("Suppression impossible", err.message, "danger");
    }
  }


  function onGridClick(e) {
    const btn = e.target.closest("button[data-act]");
    if (!btn) return;
    const host = btn.closest(".offer-managed");
    if (!host) return;
    const o = offerById(host.dataset.id);
    if (!o) return;
    const act = btn.dataset.act;
    if (act === "edit") HireLinkOfferWizard.edit(o, () => load(true));
    else if (act === "del") remove(o);
    else if (act === "duplicate") duplicate(o, btn);
    else if (act === "extend") extendDeadline(o);
    else if (act === "why") showSuspension(o);
    else if (act === "verify") location.href = "recruiter-team.html?tab=settings";
    else if (act === "profile") location.href = "parcours.html#profil-recruteur";
    else if (act === "orgsuspended") HireLink.openModal({
      title: "Vérification de l’entreprise suspendue",
      description: "La publication d’offres est désactivée pour votre entreprise. Contactez le support pour faire réexaminer la vérification.",
      hideCancel: true, confirmLabel: "Compris",
    });
    else if (act === "boost") toggleBoost(o, btn);
    else if (LIFECYCLE[act]) runLifecycle(act, o, btn);
  }
  $("offers-grid").addEventListener("click", onGridClick);
  $("offer-filter").addEventListener("click", (e) => {
    const b = e.target.closest("button[data-ov]");
    if (!b) return;
    view = b.dataset.ov;
    paint();
  });
  const deptSel = $("offer-dept");
  if (deptSel) {
    deptSel.addEventListener("change", () => {
      deptFilter = deptSel.value || "all";
      paint();
    });
  }
  $("btn-new-offer").addEventListener("click", () => HireLinkOfferWizard.start(() => load(true)));

  const DEPT_PALETTE = [
    { bg: "#e8f1ff", bd: "#6b8fd4", ink: "#1e3a6e" },
    { bg: "#fff1e6", bd: "#d4894a", ink: "#6a3a12" },
    { bg: "#e7f7f2", bd: "#4aa88a", ink: "#14523e" },
    { bg: "#f3e8ff", bd: "#8b6bc4", ink: "#3d1f6e" },
    { bg: "#e8f4fb", bd: "#5a9ec4", ink: "#16425a" },
    { bg: "#fdecef", bd: "#c45b6c", ink: "#6e1f2c" },
    { bg: "#f4f1e6", bd: "#a09058", ink: "#4a4318" },
  ];
  const DEPT_NONE_TONE = { bg: "#f3f1ee", bd: "#b0aaa3", ink: "#3f3b37" };

  function deptTone(id) {
    if (id == null || id === "none") return DEPT_NONE_TONE;
    const n = Math.abs(Number(id));
    return DEPT_PALETTE[Number.isFinite(n) ? n % DEPT_PALETTE.length : 0];
  }

  function pipelineHref(o, treat) {
    return "recruiter-pipeline.html?offer=" + encodeURIComponent(o.id) + (treat ? "" : "&consultation=1");
  }

  function paintDeptBoxes(searched, countsMap) {
    const root = $("dept-boxes");
    if (!root) return;
    const all = Array.isArray(searched) ? searched : offers;
    const groups = [];
    (departments || []).forEach((d) => {
      groups.push({
        id: d.id,
        name: d.name,
        offers: all.filter((o) => String(o.departmentId) === String(d.id)),
      });
    });
    const none = all.filter((o) => o.departmentId == null);
    if (none.length) groups.push({ id: "none", name: "Sans département", offers: none });
    if (!groups.length) { root.hidden = true; root.replaceChildren(); return; }
    root.hidden = false;
    root.replaceChildren();
    groups.forEach((g) => {
      const treat = !RC.canTreatOffer || RC.canTreatOffer({ departmentId: g.id === "none" ? null : g.id });
      const tone = deptTone(g.id);
      const box = document.createElement("article");
      box.className = "dept-box" + (treat ? " is-unlocked" : " is-locked");
      box.style.setProperty("--dept-bg", tone.bg);
      box.style.setProperty("--dept-bd", tone.bd);
      box.style.setProperty("--dept-ink", tone.ink);
      const lock = treat
        ? ""
        : '<span class="dept-lock" title="Verrouillé" aria-hidden="true"><svg viewBox="0 0 24 24" width="20" height="20"><rect x="5" y="11" width="14" height="10" rx="2" fill="currentColor"/><path d="M8 11V8a4 4 0 018 0v3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg></span>';
      const status = treat
        ? (RC.isCreator && RC.isCreator()
          ? "Accès complet · créateur de l’espace"
          : (RC.canTreatAllDepartments && RC.canTreatAllDepartments()
            ? "Déverrouillé · vous pouvez tout traiter"
            : "Déverrouillé · votre département"))
        : "Verrouillé · consultation seulement";
      const items = g.offers.length
        ? "<ul class='dept-box-offers'>" + g.offers.map((o) => {
            const n = (countsMap && countsMap[o.id]) || 0;
            return "<li><a href='" + pipelineHref(o, treat) + "'>" + esc(o.title) +
              "<small>" + esc(stateOf(o).label) + " · " + RC.plural(n, "candidature") + "</small></a></li>";
          }).join("") + "</ul>"
        : "<p class='dept-box-empty'>Aucune offre pour l’instant.</p>";
      box.innerHTML = '<header class="dept-box-head">' + lock +
        "<div><h2>" + esc(g.name) + "</h2><p>" + esc(status) + " · " + RC.plural(g.offers.length, "offre") + "</p></div></header>" + items;
      if (treat && g.offers.length === 1) {
        box.addEventListener("click", (e) => {
          if (e.target.closest("a")) return;
          location.href = pipelineHref(g.offers[0], true);
        });
      }
      root.appendChild(box);
    });
  }

  function paintDeptOptions() {
    if (!deptSel) return;
    const keep = deptSel.value || "all";
    deptSel.innerHTML = '<option value="all">Tous les départements</option><option value="none">Sans département</option>';
    departments.forEach((d) => {
      const opt = document.createElement("option");
      opt.value = String(d.id);
      opt.textContent = d.name;
      deptSel.appendChild(opt);
    });
    deptSel.value = keep;
    deptFilter = deptSel.value || "all";
  }

  function skeletonRows() {
    $("offers-grid").innerHTML = '<div class="rc-skel-list"><span class="rc-skel" style="height:140px"></span><span class="rc-skel" style="height:140px"></span><span class="rc-skel" style="height:140px"></span></div>';
  }

  function load(force) {
    if (force) RC.data.invalidate();
    if (RC.isHM()) return;
    if (!loaded) skeletonRows();
    RC.data.offers((o) => { offers = o || []; const first = !loaded; loaded = true; paint(); paintPace(); if (first) document.dispatchEvent(new Event("rc:offers-ready")); }, (err) => {
      RC.errorState($("offers-grid"), err.message, () => load(true));
    });
    RC.data.pipeline((a) => { apps = a || []; paint(); }, () => {});
    loadStock();
    HireLinkAPI.api("/organizations/mine/departments").then((rows) => {
      departments = Array.isArray(rows) ? rows : [];
      paintDeptOptions();
      paint();
    }).catch(() => {});
  }

  function restrictIfHM() {
    if (!RC.isHM()) return;
    const c = document.getElementById("rc-content");
    RC.empty(c, { title: "Accès réservé", text: "La gestion des offres est réservée au créateur de l’espace et aux recruteurs de l’organisation.", action: { href: "recruiter-pipeline.html", label: "Ouvrir le pipeline" } });
  }
  document.addEventListener("rc:org", (ev) => {
    const o = (ev && ev.detail) || {};
    restrictIfHM();
    paintStock();
    if (!RC.isHM() && loaded) paint();
  });
  if (RC.isHM()) { restrictIfHM(); return; }
  load();
  HireLinkPlaces.ready().then(() => paint());
  const wanted = new URLSearchParams(location.search).get("offer");
  if (wanted) document.addEventListener("rc:offers-ready", () => { const o = offerById(wanted); if (o) openDetail(o, counts()[o.id] || 0); }, { once: true });
  if (location.hash === "#new") {
    history.replaceState(null, "", location.pathname);
    setTimeout(() => HireLinkOfferWizard.start(() => load(true)), 60);
  }
})();
document.addEventListener("click", (e) => {
  document.querySelectorAll("details.rc-more[open]").forEach((d) => { if (!d.contains(e.target) || e.target.closest("[data-act]")) d.open = false; });
});
