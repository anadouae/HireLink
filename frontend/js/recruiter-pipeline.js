(function () {
  const RC = HireLinkApp;
  const session = RC.mount({
    active: "pipeline",
    title: "Pipeline",
    search: { placeholder: "Candidat, offre, statut…", onQuery: () => paint() },
  });
  if (!session) return;

  // Parcours positif : Reçues → Présélection → Shortlist → Entretien (fin sur HireLink).
  const COLUMNS = [
    { key: "SUBMITTED", label: "Reçues", tone: "neutral" },
    { key: "SCREENING", label: "Présélection", tone: "warn" },
    { key: "SHORTLISTED", label: "Shortlist", tone: "info" },
    { key: "INTERVIEW", label: "Entretien", tone: "ok", end: true },
  ];
  const NEXT = {
    SUBMITTED: "SCREENING",
    SCREENING: "SHORTLISTED",
    SHORTLISTED: "INTERVIEW",
  };
  const STEP_HINT = {
    SCREENING: "Présélection : CV et compétences vs fiche de poste.",
    SHORTLISTED: "Shortlist : candidat retenu pour un échange humain.",
    INTERVIEW: "Entretien à planifier tant qu’aucun créneau n’est enregistré. Utilisez « Planifier un entretien ».",
  };

  const STATUS_TL = Object.assign({}, RC.STATUS_FR || {}, {
    INTERVIEW_PLANNED: "Entretien planifié",
    INTERVIEW_RESCHEDULED: "Entretien reporté",
    INTERVIEW_SCHEDULED: "Créneau précédent",
    INTERVIEW_CANCELLED: "Entretien annulé",
    SUBMITTED: "Reçue",
    SCREENING: "Présélection",
    SHORTLISTED: "Shortlist",
    INTERVIEW: "Entretien",
    REJECTED: "Refusée",
    WITHDRAWN: "Retirée",
  });

  /** Historique chronologique via GET /applications/{id}/timeline. */
  async function showTimeline(appOrId) {
    const id = typeof appOrId === "object" && appOrId ? appOrId.id : appOrId;
    const titleName = typeof appOrId === "object" && appOrId ? (appOrId.candidateName || "") : "";
    if (id == null) return;
    let rows = [];
    try {
      rows = await HireLinkAPI.api("/applications/" + id + "/timeline");
    } catch (err) {
      HireLink.toast("Historique", (err && err.message) || "Impossible de charger l'historique", "danger");
      return;
    }
    const list = Array.isArray(rows) ? rows.slice() : [];
    list.sort((a, b) => String(a.at || "").localeCompare(String(b.at || "")));
    const body = list.length
      ? '<ol class="hl-timeline">' +
        list
          .map((h) => {
            const from = STATUS_TL[h.from] || h.from || "—";
            const to = STATUS_TL[h.to] || h.to || "—";
            const d = h.at ? new Date(h.at) : null;
            const when = d && !Number.isNaN(d.getTime()) ? d.toLocaleString("fr-FR") : (h.at ? "Date non renseignée" : "");
            return (
              "<li><strong>" +
              from +
              " → " +
              to +
              "</strong>" +
              (when ? '<span class="muted"> · ' + when + "</span>" : "") +
              "</li>"
            );
          })
          .join("") +
        "</ol>"
      : '<p class="muted">Aucun événement enregistré pour ce dossier.</p>';
    HireLink.openModal({
      title: "Historique" + (titleName ? " · " + titleName : ""),
      description: "Étapes enregistrées sur cette candidature.",
      bodyHtml: body,
      confirmLabel: "Fermer",
      hideCancel: true,
    });
  }

  let allApps = [];
  let refusalCatalog = [];
  let ownedOffers = [];
  let ownedOffersReady = false;
  let offerStages = []; // étapes de l'offre sélectionnée (T04)
  const ACTIVE = new Set(["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW"]);
  const RENDERED = new Set(["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW"]);
  // Filtres liste = statuts du parcours actif.
  const LIST_GROUPS = {
    active: (a) => ACTIVE.has(a.status),
    SUBMITTED: (a) => a.status === "SUBMITTED",
    SCREENING: (a) => a.status === "SCREENING",
    SHORTLISTED: (a) => a.status === "SHORTLISTED",
    INTERVIEW: (a) => a.status === "INTERVIEW",
    REJECTED: (a) => a.status === "REJECTED",
    WITHDRAWN: (a) => a.status === "WITHDRAWN",
    all: () => true,
  };
  const LIST_TONE = { SUBMITTED: "", SCREENING: "warn", SHORTLISTED: "info", INTERVIEW: "ok", REJECTED: "danger", WITHDRAWN: "" };
  const urlBoot = new URLSearchParams(location.search);
  let uiView = urlBoot.get("view") === "list" || urlBoot.get("layout") === "list" ? "list" : "kanban";
  let listStatus = Object.prototype.hasOwnProperty.call(LIST_GROUPS, urlBoot.get("status") || "")
    ? urlBoot.get("status")
    : (urlBoot.get("view") && LIST_GROUPS[urlBoot.get("view")] ? urlBoot.get("view") : "active");
  if (LIST_GROUPS[urlBoot.get("view")]) uiView = "list";

  function selectedOfferId() {
    const v = (document.getElementById("pipe-offer") || {}).value || "all";
    return v === "all" || !v ? null : Number(v);
  }

  function appsForScope() {
    const oid = selectedOfferId();
    if (oid == null || Number.isNaN(oid)) return allApps.slice();
    return allApps.filter((a) => Number(a.jobOfferId) === oid);
  }

  function activeColumns() {
    if (selectedOfferId() != null && offerStages.length) {
      return offerStages.map((s) => ({
        key: "stage:" + s.id,
        stageId: s.id,
        systemCode: s.systemCode,
        label: s.label,
        tone: s.systemCode === "INTERVIEW" ? "ok" : s.systemCode === "SHORTLISTED" ? "info" : s.systemCode === "SCREENING" ? "warn" : "neutral",
        end: s.systemCode === "INTERVIEW",
      }));
    }
    return COLUMNS;
  }

  function nextStageFor(c) {
    const cols = activeColumns();
    if (selectedOfferId() != null && offerStages.length) {
      const idx = cols.findIndex((col) => Number(c.pipelineStageId) === Number(col.stageId)
        || (!c.pipelineStageId && col.systemCode === c.status));
      if (idx < 0 || idx >= cols.length - 1) return null;
      return cols[idx + 1];
    }
    const code = NEXT[c.status];
    return code ? { key: code, systemCode: code, label: RC.STATUS_FR[code] || code } : null;
  }

  async function refreshOfferStages() {
    const oid = selectedOfferId();
    const btn = document.getElementById("btn-stages");
    if (btn) btn.hidden = oid == null;
    if (oid == null) { offerStages = []; return; }
    try {
      offerStages = await HireLinkAPI.api("/offers/" + oid + "/pipeline-stages");
      if (!Array.isArray(offerStages)) offerStages = [];
    } catch (_) { offerStages = []; }
  }

  async function manageStages() {
    const oid = selectedOfferId();
    if (oid == null) return;
    await refreshOfferStages();
    const rows = offerStages.map((s) =>
      '<li data-id="' + s.id + '" style="display:flex;gap:.45rem;align-items:center;margin:.35rem 0">' +
      '<span style="flex:1"><strong>' + esc(s.label) + "</strong>" +
      (s.custom ? ' <span class="muted">personnalisée</span>' : "") +
      (s.applicationCount ? ' · ' + s.applicationCount + " dossier(s)" : "") +
      "</span>" +
      '<button type="button" class="btn btn-ghost btn-sm js-up" title="Monter">↑</button>' +
      '<button type="button" class="btn btn-ghost btn-sm js-down" title="Descendre">↓</button>' +
      '<button type="button" class="btn btn-ghost btn-sm js-ren">Renommer</button>' +
      (s.custom ? '<button type="button" class="btn btn-ghost btn-sm js-del">Supprimer</button>' : "") +
      "</li>"
    ).join("");
    const ok = await HireLink.openModal({
      title: "Étapes du pipeline",
      description: "Personnalisez les étapes de cette offre. La suppression d’une étape avec dossiers demande une réaffectation.",
      bodyHtml: '<ol id="stage-editor" style="padding-left:0;list-style:none;margin:0">' + rows + "</ol>" +
        '<div class="rc-row" style="margin-top:.75rem;gap:.45rem"><input id="stage-new" maxlength="80" placeholder="Nouvelle étape" style="flex:1"/><button type="button" class="btn btn-soft btn-sm" id="stage-add">Ajouter</button></div>',
      confirmLabel: "Fermer",
      hideCancel: true,
      onReady: (api) => {
        const root = api.root.querySelector("#stage-editor");
        async function reload() {
          await refreshOfferStages();
          paint();
          api.close(true);
          manageStages();
        }
        api.root.querySelector("#stage-add").onclick = async () => {
          const label = (api.root.querySelector("#stage-new").value || "").trim();
          if (!label) return;
          try {
            await HireLinkAPI.api("/offers/" + oid + "/pipeline-stages", { method: "POST", body: { label } });
            HireLink.toast("Pipeline", "Étape ajoutée", "ok");
            reload();
          } catch (err) { HireLink.toast("Pipeline", err.message, "danger"); }
        };
        root.querySelectorAll("li").forEach((li) => {
          const id = Number(li.dataset.id);
          const ren = li.querySelector(".js-ren");
          const del = li.querySelector(".js-del");
          const up = li.querySelector(".js-up");
          const down = li.querySelector(".js-down");
          if (ren) ren.onclick = async () => {
            const current = li.querySelector("strong").textContent;
            const renamed = await HireLink.openModal({
              title: "Renommer l’étape",
              confirmLabel: "Enregistrer",
              bodyHtml: "<div class='rc-form'><div class='rc-field is-full'><label for='stage-ren'>Nom</label>" +
                "<input id='stage-ren' maxlength='80' value='" + esc(current) + "' /></div></div>"
            });
            if (!renamed) return;
            const label = (document.getElementById("stage-ren").value || "").trim();
            if (!label) return;
            try {
              await HireLinkAPI.api("/offers/" + oid + "/pipeline-stages/" + id, { method: "PUT", body: { label } });
              reload();
            } catch (err) { HireLink.toast("Pipeline", err.message, "danger"); }
          };
          if (del) del.onclick = async () => {
            const stage = offerStages.find((s) => Number(s.id) === id);
            let url = "/offers/" + oid + "/pipeline-stages/" + id;
            if (stage && stage.applicationCount > 0) {
              const others = offerStages.filter((s) => Number(s.id) !== id);
              const opts = others.map((s) => "<option value='" + s.id + "'>" + esc(s.label) + " (" + s.applicationCount + ")</option>").join("");
              const reassigned = await HireLink.openModal({
                title: "Réaffecter puis supprimer",
                description: "Cette étape contient " + stage.applicationCount + " candidature(s).",
                confirmLabel: "Supprimer",
                bodyHtml: "<div class='rc-form'><div class='rc-field is-full'><label for='stage-reassign'>Étape de destination</label>" +
                  "<select id='stage-reassign'>" + opts + "</select></div></div>"
              });
              if (!reassigned) return;
              const pick = (document.getElementById("stage-reassign") || {}).value;
              if (!pick) return;
              url += "?reassignTo=" + encodeURIComponent(pick);
            } else {
              const sure = window.Mascotte && Mascotte.confirm
                ? await Mascotte.confirm({ title: "Supprimer cette étape ?", description: "Action irréversible pour l’étape vide.", confirmLabel: "Supprimer", danger: true })
                : await HireLink.openModal({ title: "Supprimer cette étape ?", confirmLabel: "Supprimer" });
              if (!sure) return;
            }
            try {
              await HireLinkAPI.api(url, { method: "DELETE" });
              HireLink.toast("Pipeline", "Étape retirée", "ok");
              reload();
            } catch (err) { HireLink.toast("Pipeline", err.message, "danger"); }
          };
          async function reorder(delta) {
            const ids = offerStages.map((s) => s.id);
            const i = ids.indexOf(id);
            const j = i + delta;
            if (i < 0 || j < 0 || j >= ids.length) return;
            const tmp = ids[i]; ids[i] = ids[j]; ids[j] = tmp;
            try {
              await HireLinkAPI.api("/offers/" + oid + "/pipeline-stages/reorder", { method: "PUT", body: { orderedIds: ids } });
              reload();
            } catch (err) { HireLink.toast("Pipeline", err.message, "danger"); }
          }
          if (up) up.onclick = () => reorder(-1);
          if (down) down.onclick = () => reorder(1);
        });
      },
    });
    if (ok) paint();
  }

  function offerCatalog() {
    const map = new Map();
    allApps.forEach((a) => {
      if (a.jobOfferId == null) return;
      const id = Number(a.jobOfferId);
      const cur = map.get(id) || { id, title: a.jobTitle || "Offre #" + id, count: 0, active: 0 };
      cur.count += 1;
      if (ACTIVE.has(a.status)) cur.active += 1;
      if (a.jobTitle) cur.title = a.jobTitle;
      map.set(id, cur);
    });
    // Une offre sans dossier doit quand même être filtrable : les pages Offres et Équipe lient
    // chacune de leurs lignes au pipeline, y compris une offre qui vient d'être publiée.
    ownedOffers.forEach((o) => {
      const id = Number(o.id);
      if (!id || o.archivedAt || map.has(id)) return;
      map.set(id, { id, title: o.title || "Offre #" + id, count: 0, active: 0 });
    });
    return Array.from(map.values()).sort((a, b) => {
      if (b.active !== a.active) return b.active - a.active;
      return String(a.title).localeCompare(String(b.title), "fr");
    });
  }

  function rebuildOfferSelect() {
    const sel = document.getElementById("pipe-offer");
    if (!sel) return;
    const pending = sel.dataset.pending;
    const prev = pending || sel.value || "all";
    const offers = offerCatalog();
    const totalActive = allApps.filter((a) => ACTIVE.has(a.status)).length;
    sel.innerHTML =
      '<option value="all">Toutes les offres (' +
      totalActive +
      " actifs)</option>" +
      offers
        .map(
          (o) =>
            '<option value="' +
            o.id +
            '">' +
            esc(o.title) +
            " (" +
            o.active +
            ")</option>"
        )
        .join("");
    const still =
      prev === "all" || offers.some((o) => String(o.id) === String(prev));
    // Un lien profond vers une offre sans dossier ne peut être jugé que si /offers/mine a répondu :
    // sinon la demande reste en attente du catalogue, au lieu de retomber en silence sur « toutes ».
    if (pending && (still || ownedOffersReady)) delete sel.dataset.pending;
    sel.value = still ? prev : "all";
    sel.classList.toggle("is-filtered", sel.value !== "all");
    if (pending && !still && ownedOffersReady)
      RC.toast("Offre hors pipeline", "Aucun dossier ne correspond à cette offre dans votre périmètre.", "warn");
  }

  function renderFunnelFromApps(scopeApps, scopeLabel) {
    const el = document.getElementById("funnel-strip");
    if (!el) return;
    const by = {};
    ["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW", "REJECTED", "WITHDRAWN"].forEach(
      (k) => (by[k] = 0)
    );
    let active = 0;
    let slaBreached = 0;
    let hotMatches = 0;
    scopeApps.forEach((a) => {
      by[a.status] = (by[a.status] || 0) + 1;
      if (ACTIVE.has(a.status)) {
        active += 1;
        if (a.slaBreached || (a.slaRemainingDays != null && a.slaRemainingDays < 0)) slaBreached += 1;
        if (isStrongMatch(a)) hotMatches += 1;
      }
    });
    const interviews = by.INTERVIEW || 0;
    const refused = by.REJECTED || 0;
    const entered = active + refused + (by.WITHDRAWN || 0);
    const conv =
      entered > 0 ? Math.round((interviews / entered) * 1000) / 10 : 0;
    const stat = (label, val, cls) =>
      '<div class="' + (cls || "") + '"><small>' + esc(label) + "</small><strong>" + esc(String(val)) + "</strong></div>";
    el.innerHTML =
      '<div class="rc-funnel">' +
      '<div style="flex:1 1 100%;flex-direction:row;gap:.5rem;align-items:center"><span class="rc-pill rc-pill--info">' +
      (scopeLabel ? "Vue filtrée · " + esc(scopeLabel) : "Toutes les offres") + "</span></div>" +
      stat("Dossiers actifs", active) +
      stat("Retards de réponse", slaBreached, slaBreached ? "is-danger" : "") +
      stat("Correspondance forte", hotMatches) +
      stat("En entretien", interviews) +
      stat("Conversion → entretien", conv + " %") +
      stat("Refus", refused) +
      "</div>";
  }

  function refreshFunnel() {
    const oid = selectedOfferId();
    const scope = appsForScope();
    let label = "";
    if (oid != null) {
      const offer = offerCatalog().find((o) => o.id === oid);
      label = offer ? offer.title : "Offre #" + oid;
    }
    renderFunnelFromApps(scope, label);
  }

  function slaClass(days, breached) {
    if (breached || (days != null && days < 0)) return "danger";
    if (days != null && days <= 2) return "warn";
    return "";
  }

  /** Moins de la moitié des compétences obligatoires couvertes : catégorie au plus « Partielle ». */
  function belowHalf(a) {
    return !!(a && a.matchBreakdown && a.matchBreakdown.requiredCoverageBelowHalf);
  }

  /** Forte ≥ 80 · Bonne ≥ 60 · Partielle ≥ 40 · Faible. */
  function matchLevel(score, limited) {
    if (score == null) return null;
    const s = Math.round(score);
    if (s >= 80 && !limited) return "Forte";
    if (s >= 60 && !limited) return "Bonne";
    if (s >= 40) return "Partielle";
    return "Faible";
  }

  function isStrongMatch(a) {
    return matchLevel(a.matchScore, belowHalf(a)) === "Forte";
  }

  function matchBadgeClass(score, limited) {
    const level = matchLevel(score, limited);
    if (level == null) return "badge-chrome";
    if (level === "Forte") return "badge-ok match-hot";
    if (level === "Bonne") return "badge-info";
    if (level === "Partielle") return "badge-warn";
    return "badge-rose";
  }

  function esc(s) {
    return String(s == null ? "" : s)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/\'/g, "&#39;");
  }

  function initials(name) {
    const parts = String(name || "?")
      .trim()
      .split(/\s+/)
      .filter(Boolean);
    if (!parts.length) return "?";
    if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
    return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
  }


  function fact(k, v, tone) {
    return (
      '<div class="hl-fact"><span class="k">' +
      esc(k) +
      '</span><span class="v' +
      (tone ? " " + tone : "") +
      '">' +
      esc(v) +
      "</span></div>"
    );
  }

  async function fetchAppCv(appId) {
    const res = await HireLinkAPI.authFetch("/applications/" + appId + "/cv");
    if (!res.ok) {
      let msg = "CV introuvable";
      try {
        msg = (await res.json()).message || msg;
      } catch (_) {}
      throw new Error(msg);
    }
    return res.blob();
  }

  let currentDossierCandidate = null;

  function showBlobPreview(title, blob, fileName) {
    const type = (blob.type || "").toLowerCase();
    const name = fileName || "fichier";
    const url = URL.createObjectURL(blob);
    const done = () => setTimeout(() => URL.revokeObjectURL(url), 1000);
    const cand = currentDossierCandidate;
    const opts = {
      title,
      url,
      downloadName: name,
      onClose: () => {
        if (cand) {
          const overlay = document.getElementById("hl-overlay");
          if (!overlay || !overlay.classList.contains("is-open")) {
            openDossier(cand);
          }
        }
      }
    };
    if (type.indexOf("pdf") >= 0 || /\.pdf$/i.test(name)) {
      opts.bodyHtml = '<iframe src="' + url + '" title="Aperçu du document" class="hl-preview-frame"></iframe>';
      return HireLink.openPreview(opts).then(done);
    }
    if (type.indexOf("text") >= 0 || /\.(txt|md)$/i.test(name)) {
      return blob.text().then((text) => {
        opts.bodyHtml = '<pre class="hl-preview-text">' + esc(String(text || "").slice(0, 12000)) + "</pre>";
        return HireLink.openPreview(opts).then(done);
      });
    }
    opts.bodyHtml = "<p><strong>" + esc(name) + "</strong> (" + Math.round(blob.size / 1024) + " Ko)</p><p class='muted'>L’aperçu intégré est disponible pour les PDF et les textes. Utilisez Télécharger pour ouvrir ce fichier.</p>";
    return HireLink.openPreview(opts).then(done);
  }

  function downloadBlob(blob, fileName) {
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = fileName || "fichier";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 4000);
  }

  document.addEventListener("click", (e) => {
    const preview = e.target.closest("[data-preview-cv]");
    if (preview) {
      const id = preview.getAttribute("data-preview-cv");
      const name = preview.getAttribute("data-cv-name") || "cv.pdf";
      fetchAppCv(id)
        .then((blob) => showBlobPreview("Aperçu — " + name, blob, name))
        .catch((err) => HireLink.toast("CV", err.message, "danger"));
      return;
    }
    const dl = e.target.closest("[data-download-cv]");
    if (dl) {
      const id = dl.getAttribute("data-download-cv");
      const name = dl.getAttribute("data-cv-name") || "cv.pdf";
      fetchAppCv(id)
        .then((blob) => downloadBlob(blob, name))
        .catch((err) => HireLink.toast("CV", err.message, "danger"));
      return;
    }
    const letterPrev = e.target.closest("[data-preview-letter]");
    if (letterPrev) {
      const src = document.getElementById(letterPrev.getAttribute("data-preview-letter") || "");
      const text = (src && src.textContent) || "";
      HireLink.openPreview({ title: "Aperçu — Lettre de motivation", bodyHtml: '<pre class="hl-preview-text">' + esc(text) + "</pre>" });
      return;
    }
    const letterDl = e.target.closest("[data-download-letter]");
    if (letterDl) {
      const src = document.getElementById(letterDl.getAttribute("data-download-letter") || "");
      const text = (src && src.textContent) || "";
      const name = letterDl.getAttribute("data-letter-name") || "lettre-motivation.txt";
      downloadBlob(new Blob([text], { type: "text/plain;charset=utf-8" }), name);
    }
  });

  /** Disponibilité, préavis, prétentions… saisis par le candidat dans le parcours de candidature. */
  function detailsHtml(c) {
    let d = null;
    try { d = c.applicationDetails ? JSON.parse(c.applicationDetails) : null; } catch (_) { d = null; }
    if (!d) return "";
    let when = "—";
    if (d.availability === "NOW") when = "Immédiatement";
    else if (d.availableFrom) { const p = String(d.availableFrom).split("-"); when = "À partir du " + new Date(+p[0], +p[1] - 1, +p[2]).toLocaleDateString("fr-FR", { day: "numeric", month: "long", year: "numeric" }); }
    return '<div class="hl-dossier-section"><h5>Disponibilité et attentes</h5><div class="hl-fact-grid">' +
      fact("Disponible", when) +
      fact("Préavis", d.notice || "—") +
      fact("Prétentions", d.salary ? Number(d.salary).toLocaleString("fr-FR") + " MAD / mois" : "Non communiquées") +
      fact("Mode de travail", d.workMode || "—") +
      fact("Mobilité", d.relocation ? "Prêt(e) à déménager" : "Non précisée") +
      fact("Source", d.source || "—") +
      "</div></div>";
  }

  function dossierHtml(c, opts) {
    opts = opts || {};
    const matchPct = c.matchScore != null ? Math.round(c.matchScore) : null;
    const slaBreached = !!(c.slaBreached || (c.slaRemainingDays != null && c.slaRemainingDays < 0));
    const slaTxt = slaBreached
      ? "Délai dépassé"
      : c.slaRemainingDays == null
        ? "Sans objet"
        : c.slaRemainingDays === 0
          ? "Dernier jour"
          : c.slaRemainingDays + " j restants";
    const cvTxt = c.cvFileName
      ? c.cvFileName
      : c.cvSource
        ? String(c.cvSource)
        : "Non fourni";
    const letterFile = c.coverLetter && /\.(pdf|docx?|txt)$/i.test(String(c.coverLetter).trim());
    const letterTxt = !c.coverLetter ? "Non jointe" : letterFile ? c.coverLetter : "Texte joint";
    const statusLabel = RC.STATUS_FR[c.status] || c.status;

    let html =
      '<div class="hl-dossier' +
      (opts.refuse ? " hl-refuse-only" : "") +
      '">' +
      '<div class="hl-dossier-hero">' +
      '<div class="hl-dossier-avatar" aria-hidden="true">' +
      esc(initials(c.candidateName)) +
      "</div>" +
      '<div class="hl-dossier-hero-main">' +
      "<h4>" +
      esc(c.candidateName || "Candidat") +
      "</h4>" +
      '<div class="hl-dossier-mail">' +
      esc(c.candidateEmail || "Email non renseigné") +
      "</div>" +
      '<div style="margin-top:0.35rem"><span class="badge badge-chrome">' +
      esc(statusLabel) +
      "</span></div>" +
      "</div>" +
      '<div class="hl-dossier-hero-side">' +
      (matchPct != null
        ? '<div class="hl-match-ring" style="--m:' +
          matchPct +
          '" title="Compatibilité (détail dans le dossier)">' +
          matchPct +
          "%</div>"
        : "") +
      "</div></div>";

    if (!opts.compact) {
      const sent = c.submittedAt ? new Date(c.submittedAt).toLocaleString("fr-FR") : "—";
      const cvOrigin = c.cvSource === "UPLOAD" ? "Fichier envoyé avec la candidature" : "Profil HireLink";
      html +=
        '<div class="hl-dossier-section"><h5>1. Candidature</h5><div class="hl-fact-grid">' +
        fact("Poste", c.jobTitle || "—") +
        fact("Envoyée le", sent) +
        fact("Statut", statusLabel) +
        fact("Score actuel", matchPct != null ? matchPct + " %" : "Correspondance non disponible") +
        fact("Score au dépôt", c.matchScoreAtSubmission != null ? Math.round(c.matchScoreAtSubmission) + " %" : "Non enregistré") +
        "</div>" +
        (c.matchBreakdown ? '<div style="margin-top:.75rem" data-match-slot></div>' : "") +
        "</div>" +
        '<div class="hl-dossier-section"><h5>2. Profil</h5><div class="hl-fact-grid">' +
        fact("Nom", c.candidateName || "—") +
        fact("E-mail", c.candidateEmail || "—") +
        "</div>" +
        (c.candidateSkills
          ? "<div style='margin-top:.65rem' data-sk-slot></div>"
          : "<p class='muted'>Aucune compétence renseignée.</p>") +
        "</div>" +
        detailsHtml(c) +
        '<div class="hl-dossier-section"><h5>3. CV</h5><article class="doc-card"><strong>' +
        esc(cvTxt) +
        "</strong><p class='muted'>" +
        esc(cvOrigin) +
        "</p>" +
        (c.hasCvFile
          ? '<div class="rc-row" style="margin-top:.55rem;gap:.4rem;flex-wrap:wrap">' +
            '<button type="button" class="btn btn-soft btn-sm" data-preview-cv="' +
            c.id +
            '" data-cv-name="' +
            esc(c.cvFileName || "cv.pdf") +
            '">Aperçu</button>' +
            '<button type="button" class="btn btn-ghost btn-sm" data-download-cv="' +
            c.id +
            '" data-cv-name="' +
            esc(c.cvFileName || "cv.pdf") +
            '">Télécharger</button></div>'
          : "") +
        "</article></div>";
      if (!opts.hideLetter) {
        const letterId = "hl-letter-" + c.id;
        const letterName =
          "lettre-" + String(c.candidateName || "candidat").replace(/\s+/g, "-").toLowerCase() + ".txt";
        html +=
          '<div class="hl-dossier-section"><h5>4. Lettre de motivation</h5>' +
          (c.coverLetter
            ? letterFile
              ? '<article class="doc-card"><strong>' +
                esc(c.coverLetter) +
                "</strong><p class='muted'>Fichier joint (nom enregistré)</p></article>"
              : '<p class="hl-letter-box" id="' +
                letterId +
                '">' +
                esc(c.coverLetter) +
                "</p>" +
                '<div class="rc-row" style="margin-top:.55rem;gap:.4rem;flex-wrap:wrap">' +
                '<button type="button" class="btn btn-soft btn-sm" data-preview-letter="' +
                letterId +
                '">Aperçu</button>' +
                '<button type="button" class="btn btn-ghost btn-sm" data-download-letter="' +
                letterId +
                '" data-letter-name="' +
                esc(letterName) +
                '">Télécharger</button></div>'
            : "<p class='muted'>Aucune lettre jointe.</p>") +
          "</div>";
      }
      if (opts.interviewSlot && c.interviewAt) {
        html += '<div class="hl-dossier-section"><h5>5. Entretien</h5><div data-iv-slot></div></div>';
      }
      if ((c.advanceNote && opts.showNote !== false) || c.rejectionReason) {
        html += '<div class="hl-dossier-section"><h5>6. Suivi</h5>';
        if (c.rejectionReason) {
          html += "<p><strong>Motif de refus.</strong> " + esc(c.rejectionReason) + "</p>";
        }
        if (c.advanceNote && opts.showNote !== false) {
          html += '<p class="hl-letter-box">' + esc(c.advanceNote) + "</p>";
        }
        html += "</div>";
      }
    }

    html += "</div>";
    return html;
  }

  /** Indicateurs automatiques (informatifs) vs confirmation manuelle « Dossier relu ». */
  function checksState(c) {
    const slaOk = !c.slaBreached && !(c.slaRemainingDays != null && c.slaRemainingDays < 0);
    return {
      id: !!(c.candidateName && c.candidateEmail),
      hasCv: !!(c.hasCvFile || (c.cvFileName && c.cvSource === "UPLOAD")),
      sla: slaOk,
    };
  }

  const CHECK_IDS = ["chk-id", "chk-cv"];
  function checkedCount() {
    return CHECK_IDS.filter((id) => { const b = document.getElementById(id); return b && b.checked; }).length;
  }
  function checkOn(id) {
    const b = document.getElementById(id);
    return !!(b && b.checked);
  }
  /** Seule la case manuelle « Dossier relu » peut bloquer ; les indicateurs auto ne suffisent pas. */
  function syncChecks(api) {
    const n = checkedCount();
    const badge = document.getElementById("chk-count");
    if (badge) badge.textContent = n + " / " + CHECK_IDS.length;
    const ok = checkOn("chk-cv") && checkOn("chk-id");
    if (api && api.setConfirmEnabled) api.setConfirmEnabled(ok);
    return ok;
  }

  function checksHtml(c, mode) {
    const pre = checksState(c || {});
    const sub =
      mode === "reject"
        ? "La relecture du dossier est une action manuelle. Les indicateurs auto ne suffisent pas."
        : "Indicateurs automatiques (identité, délai) ≠ relecture. Cochez « Dossier relu » seulement après avoir lu le dossier.";
    function infoRow(ok, title, small) {
      return (
        '<div class="hl-check is-info' + (ok ? " is-ok" : " is-ko") + '" role="status">' +
        "<span><strong>" + title +
        '<span class="pre-tag">' + (ok ? "Auto" : "Manque") + "</span></strong><small>" +
        small + "</small></span></div>"
      );
    }
    function row(id, checked, title, small, locked) {
      return (
        '<label class="hl-check' + (locked ? " is-pre" : "") + '"><input type="checkbox" id="' +
        id + '"' + (checked ? " checked" : "") + (locked ? " disabled" : "") + " />" +
        "<span><strong>" + title +
        (locked ? '<span class="pre-tag">Auto</span>' : "") +
        "</strong><small>" + small + "</small></span></label>"
      );
    }
    return (
      '<div class="hl-dossier-section hl-checklist-v2" role="group" aria-label="Checklist">' +
      '<div class="hl-checklist-head"><strong>Checklist</strong>' +
      '<span class="badge badge-chrome" id="chk-count">0 / 3</span></div>' +
      '<p class="muted hl-checklist-sub">' + sub + "</p>" +
      infoRow(pre.id, "Identité renseignée",
        pre.id
          ? "Nom et e-mail présents (vérification automatique — pas une preuve d'identité)."
          : "Nom ou e-mail manquant — cochez seulement si vous assumez l’avancer ainsi.") +
      (pre.id
        ? '<input type="checkbox" id="chk-id" checked hidden aria-hidden="true" />'
        : row("chk-id", false, "Assumer l’identité incomplète", "Confirmation manuelle obligatoire.", false)) +
      row("chk-cv", false, "Dossier relu",
        pre.hasCv
          ? "Un CV est joint — confirmez que vous l’avez lu (jamais pré-coché)."
          : "Aucun fichier CV joint : confirmez seulement si vous avez lu le profil / lettre.",
        false) +
      '<input type="checkbox" id="chk-sla" checked hidden aria-hidden="true" />' +
      '<p class="muted" style="margin:.5rem 0 0;font-size:.85rem">Aucun pourcentage de validation du candidat. Ce n’est pas une note.</p>' +
      "</div>"
    );
  }

  async function advance(c) {
    const nextCol = nextStageFor(c);
    if (!nextCol) {
      HireLink.toast("Dossier clôturé", "Cette candidature n’a plus d’étape suivante.", "info");
      return;
    }
    const next = nextCol.systemCode || nextCol.key;
    const nextLabel = nextCol.label || RC.STATUS_FR[next] || next;
    const fromLabel = c.stageLabel || RC.STATUS_FR[c.status] || c.status;
    const leavingInterview = c.status === "INTERVIEW";
    const body =
      '<div class="hl-step-banner"><div><strong>' +
      esc(fromLabel) + " → " + esc(nextLabel) +
      "</strong>" + esc(STEP_HINT[next] || "") + "</div></div>" +
      dossierHtml(c, { hideLetter: true, showNote: false, compact: true }) +
      checksHtml(c, "advance") +
      (next === "INTERVIEW"
        ? '<p class="hl-step-where">' +
          (c.interviewAt
            ? "Créneau déjà posé : " + esc(HireLinkInterview.summary(c)) + ". Le candidat le voit dans HireLink."
            : "Aucun créneau pour l’instant. « Planifier l’entretien » enregistre la convocation dans HireLink. L’e-mail part seulement si la messagerie est active.") +
          "</p>"
        : "") +
      (leavingInterview
        ? '<details class="hl-opt-block" open><summary>Retour d’entretien <small>facultatif</small></summary>' +
          '<div class="hl-feedback-pick" role="radiogroup" aria-label="Impression générale">' +
          [["++", "Très favorable"], ["+", "Favorable"], ["=", "Mitigé"], ["-", "Réservé"]]
            .map((x) => '<label><input type="radio" name="adv-feel" value="' + esc(x[1]) + '"/><span>' + x[1] + "</span></label>").join("") +
          "</div>" +
          '<textarea id="adv-note" rows="3" aria-label="Retour d’entretien écrit" placeholder="Ce qui a convaincu, points à vérifier, suite proposée…"></textarea></details>'
        : '<details class="hl-opt-block"><summary>Ajouter une note interne <small>facultatif</small></summary>' +
          '<textarea id="adv-note" rows="2" aria-label="Note interne" placeholder="Visible uniquement par votre équipe"></textarea></details>');

    const ok = await HireLink.openDrawer({
      title: "Avancer · " + c.candidateName,
      description: "Confirmez le passage à l’étape suivante",
      bodyHtml: body,
      confirmLabel: "Confirmer l’étape",
      confirmDisabled: true,
      wide: true,
      onReady: (api) => {
        syncChecks(api);
        api.root.addEventListener("change", () => syncChecks(api));
      },
    });
    if (!ok) return;

    const payload = {
      status: nextCol.systemCode || next || c.status,
      stageId: nextCol.stageId || null,
      advanceNote: null,
      confirmIdentity: checkOn("chk-id"),
      confirmCvReviewed: checkOn("chk-cv"),
      confirmSlaAware: checkOn("chk-sla"),
    };
    if (!payload.status || payload.status.indexOf("stage:") === 0) payload.status = "SCREENING";
    const parts = [];
    const feel = document.querySelector('input[name="adv-feel"]:checked');
    if (feel) parts.push("Retour d’entretien : " + feel.value);
    const rawNote = ((document.getElementById("adv-note") || {}).value || "").trim();
    if (rawNote) parts.push(rawNote);
    if (parts.length) payload.advanceNote = parts.join("\n");

    try {
      await HireLinkAPI.api("/applications/" + c.id + "/status", { method: "PATCH", body: payload });
      HireLink.toast(
        "Étape validée",
        next === "INTERVIEW" && !c.interviewAt
          ? c.candidateName + " → Entretien. Planifiez le créneau dans l’Agenda."
          : c.candidateName + " → " + nextLabel,
        "ok"
      );
      load(true);
    } catch (err) {
      HireLink.toast("Erreur", err.message, "danger");
    }
  }

  function reasonLabel(code) {
    const row = refusalCatalog.find((r) => r && r.code === code);
    return (row && row.label) || code;
  }

  function refusalSelectHtml() {
    const options = refusalCatalog
      .filter((r) => r && r.code && r.active !== false)
      .map((r) => '<option value="' + esc(r.code) + '">' + esc(r.label || r.code) + "</option>")
      .join("");
    return (
      '<div class="hl-dossier-section">' +
      '<label for="reject-reason"><strong>Motif de refus</strong></label>' +
      '<select id="reject-reason" class="input">' +
      '<option value="">Choisir un motif</option>' +
      options +
      "</select>" +
      '<div id="reject-other-wrap" hidden style="margin-top:.55rem">' +
      '<label for="reject-other">Précisez le motif</label>' +
      '<input id="reject-other" class="input" maxlength="240" placeholder="Quelques mots, visibles par le candidat" />' +
      "</div>" +
      '<label for="reject-message" style="display:block;margin-top:.7rem">Message au candidat <small>facultatif</small></label>' +
      '<textarea id="reject-message" rows="4" maxlength="2000" placeholder="Vous pouvez rédiger vous-même, ou demander un brouillon puis le modifier."></textarea>' +
      '<p id="reject-ai-hint" class="muted" style="margin:.4rem 0"></p>' +
      '<div class="rc-row" style="gap:.4rem;flex-wrap:wrap">' +
      '<button type="button" class="btn btn-ghost btn-sm" id="reject-ai">Aide IA</button>' +
      '<button type="button" class="btn btn-ghost btn-sm" id="reject-clear">Effacer le message</button>' +
      "</div></div>"
    );
  }

  async function rejectFlow(c) {
    if (!refusalCatalog.length) {
      try {
        refusalCatalog = (await HireLinkAPI.api("/refusal-reasons")) || [];
      } catch (err) {
        HireLink.toast("Motifs indisponibles", err.message, "danger");
        return;
      }
    }
    if (!refusalCatalog.length) {
      HireLink.toast("Motifs indisponibles", "Aucun motif de refus n’est disponible.", "danger");
      return;
    }
    const body =
      dossierHtml(c, { refuse: true, hideLetter: true, showNote: false }) +
      refusalSelectHtml() +
      checksHtml(c, "reject");

    const ok = await HireLink.openDrawer({
      title: "Refuser · " + c.candidateName,
      description: "Motif catalogue + message e-mail (modifiable).",
      bodyHtml: body,
      confirmLabel: "Confirmer le refus",
      danger: true,
      confirmDisabled: true,
      wide: true,
      onReady: (api) => {
        const reasonEl = () => document.getElementById("reject-reason");
        const msgEl = () => document.getElementById("reject-message");
        const hint = document.getElementById("reject-ai-hint");
        const refresh = () => {
          const reason = ((reasonEl() || {}).value || "").trim();
          const otherWrap = document.getElementById("reject-other-wrap");
          if (otherWrap) otherWrap.hidden = reason !== "REF06";
          const other = ((document.getElementById("reject-other") || {}).value || "").trim();
          const motifOk = reason === "REF06" ? other.length > 0 : !!reason;
          api.setConfirmEnabled(motifOk && syncChecks());
          if (hint) {
            hint.textContent = reason
              ? "Vous pouvez rédiger le message ou cliquer « Aide IA », puis modifier le texte."
              : "Choisissez d’abord un motif pour activer l’aide IA.";
          }
        };
        api.root.addEventListener("change", refresh);
        api.root.addEventListener("input", refresh);
        const clearBtn = document.getElementById("reject-clear");
        if (clearBtn) {
          clearBtn.onclick = () => {
            const ta = msgEl();
            if (ta) ta.value = "";
            refresh();
          };
        }
        const aiBtn = document.getElementById("reject-ai");
        if (aiBtn) {
          aiBtn.onclick = async () => {
            const code = ((reasonEl() || {}).value || "").trim();
            if (!code) {
              HireLink.toast("Motif requis", "Choisissez un motif avant l’aide IA.", "warn");
              return;
            }
            const label =
              code === "REF06"
                ? ((document.getElementById("reject-other") || {}).value || "").trim() || reasonLabel(code)
                : reasonLabel(code);
            if (!HireLinkCredits.preflight()) return;
            RC.busy(aiBtn, true);
            try {
              const data = await HireLinkAPI.api("/ai/refusal-draft", {
                method: "POST",
                body: {
                  reasonCode: code,
                  reasonLabel: label,
                  jobTitle: c.jobTitle || "",
                },
                timeoutMs: 60000,
              });
              const ta = msgEl();
              if (ta) {
                ta.value = String(data.content || "").trim();
                ta.focus();
              }
              HireLink.toast("Brouillon prêt", "Modifiez le texte avant de confirmer.", "ok");
              HireLinkCredits.spend();
            } catch (err) {
              if (!HireLinkCredits.guard(err)) HireLink.toast("Aide IA", err.message, "danger");
            } finally {
              RC.busy(aiBtn, false);
              refresh();
            }
          };
        }
        refresh();
      },
    });
    if (!ok) return;
    let reason = (document.getElementById("reject-reason") || {}).value || "";
    if (!reason.trim()) {
      HireLink.toast("Motif requis", "Choisissez un motif", "warn");
      return;
    }
    if (reason === "REF06") {
      const other = ((document.getElementById("reject-other") || {}).value || "").trim();
      if (other) reason = "REF06:" + other;
    }
    const message = ((document.getElementById("reject-message") || {}).value || "").trim();
    try {
      await HireLinkAPI.api("/applications/" + c.id + "/status", {
        method: "PATCH",
        body: {
          status: "REJECTED",
          rejectionReason: reason,
          advanceNote: message || null,
          confirmIdentity: checkOn("chk-id"),
          confirmCvReviewed: checkOn("chk-cv"),
          confirmSlaAware: checkOn("chk-sla"),
        },
      });
      HireLink.toast(
        "Candidature refusée",
        "Motif enregistré. Le candidat le voit dans HireLink.",
        "ok"
      );
      load(true);
    } catch (err) {
      HireLink.toast("Erreur", err.message, "danger");
    }
  }


  async function openDossier(c) {
    currentDossierCandidate = c;
    const canAdvance = !!NEXT[c.status];
    await HireLink.openDrawer({
      title: "Dossier · " + c.candidateName,
      description: (c.jobTitle || "") + " · " + (RC.STATUS_FR[c.status] || c.status),
      bodyHtml:
        dossierHtml(c, { interviewSlot: true }) +
        '<div class="hl-drawer-actions-inline">' +
        '<button type="button" class="btn btn-soft btn-sm" id="btn-tl">Historique</button>' +
        (canAdvance
          ? '<button type="button" class="btn btn-primary btn-sm" id="btn-adv-from">Avancer</button>'
          : "") +
        (c.status === "INTERVIEW" && (!c.interviewAt || c.interviewStatus === "CANCELLED" || c.interviewPlanningState === "TO_SCHEDULE" || c.interviewPlanningState === "CANCELLED")
          ? '<button type="button" class="btn btn-secondary btn-sm" id="btn-plan-from">' +
            (c.interviewStatus === "CANCELLED" ? "Planifier un nouvel entretien" : "Planifier un entretien") +
            "</button>"
          : "") +
        '<button type="button" class="btn btn-ghost btn-sm" id="btn-rej-from">Refuser</button>' +
        "</div>" +
        "",
      confirmLabel: "Fermer",
      hideCancel: true,
      wide: true,
      onReady: () => {
        /* L'ancienne affectation n'est plus proposée. Les valeurs déjà enregistrées restent en base. */
        const skSlot = document.querySelector("[data-sk-slot]");
        if (skSlot) HireLinkSkills.renderBoxes(skSlot, c.candidateSkills);
        const mSlot = document.querySelector("[data-match-slot]");
        if (mSlot && window.HireLinkMatch) {
          const p = HireLinkMatch.panel(c.matchBreakdown, { audience: "recruiter", compact: true });
          if (p) mSlot.appendChild(p);
        }
        const ivSlot = document.querySelector("[data-iv-slot]");
        if (ivSlot) {
          if (!c.interviewAt && c.status === "INTERVIEW") {
            ivSlot.innerHTML = '<p class="muted"><strong>Entretien à planifier</strong> — aucun créneau enregistré.</p>';
          } else if (c.interviewAt) {
            ivSlot.appendChild(HireLinkInterview.card(c, {
              role: "recruiter",
              onChange: () => load(true),
            }));
          }
          ivSlot.insertAdjacentHTML("beforeend", '<a class="btn btn-secondary btn-sm" href="recruiter-agenda.html">Ouvrir dans l’Agenda</a>');
        }
        const tl = document.getElementById("btn-tl");
        if (tl)
          tl.onclick = (e) => {
            e.preventDefault();
            e.stopPropagation();
            // Ne pas fermer le dossier : la timeline s’ouvre en modal au-dessus (évite course close/open).
            showTimeline(c);
          };
        const planBtn = document.getElementById("btn-plan-from");
        if (planBtn)
          planBtn.onclick = () => {
            HireLink.closeModal(false);
            setTimeout(() => HireLinkInterview.plan(c, { onDone: () => load(true) }), 120);
          };
        const adv = document.getElementById("btn-adv-from");
        if (adv)
          adv.onclick = () => {
            HireLink.closeModal(false);
            setTimeout(() => advance(c), 120);
          };
        const rej = document.getElementById("btn-rej-from");
        if (rej)
          rej.onclick = () => {
            HireLink.closeModal(false);
            setTimeout(() => rejectFlow(c), 120);
          };
      },
    });
  }

  function applyViewChrome() {
    const kanban = document.getElementById("kanban");
    const listPanel = document.getElementById("pipe-list-panel");
    const funnel = document.getElementById("funnel-strip");
    const pipeChips = document.getElementById("pipe-chips");
    const listChips = document.getElementById("list-chips");
    const listSort = document.getElementById("list-sort");
    const isList = uiView === "list";
    if (kanban) kanban.classList.toggle("is-hidden", isList);
    if (listPanel) listPanel.classList.toggle("is-hidden", !isList);
    if (funnel) funnel.classList.toggle("is-hidden", isList);
    if (pipeChips) pipeChips.classList.toggle("is-hidden", isList);
    if (listChips) listChips.classList.toggle("is-hidden", !isList);
    if (listSort) listSort.classList.toggle("is-hidden", !isList);
    document.querySelectorAll("#pipe-view-seg [data-view]").forEach((b) => {
      const on = b.getAttribute("data-view") === uiView;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
  }

  function paintList(q) {
    const scoped = appsForScope();
    const chips = document.getElementById("list-chips");
    if (chips) {
      chips.querySelectorAll("button[data-v]").forEach((b) => {
        const k = b.dataset.v;
        b.classList.toggle("is-on", k === listStatus);
        let em = b.querySelector("em");
        if (!em) { em = document.createElement("em"); b.appendChild(em); }
        em.textContent = String(scoped.filter(LIST_GROUPS[k] || LIST_GROUPS.all).length);
      });
    }
    let list = scoped.filter(LIST_GROUPS[listStatus] || LIST_GROUPS.all);
    list = HireLinkSearch.rank(list, q, [
      { get: (a) => a.candidateName, weight: 3 }, { get: (a) => a.jobTitle, weight: 2 },
      { get: (a) => a.candidateSkills, weight: 2 }, { get: (a) => a.candidateEmail, weight: 1 },
    ]);
    const sort = (document.getElementById("list-sort") || {}).value || "recent";
    if (!q) {
      list.sort((a, b) => {
        if (sort === "match") {
          if (a.matchScore == null && b.matchScore == null) return 0;
          if (a.matchScore == null) return 1;
          if (b.matchScore == null) return -1;
          return b.matchScore - a.matchScore;
        }
        if (sort === "sla") return (a.slaRemainingDays == null ? 999 : a.slaRemainingDays) - (b.slaRemainingDays == null ? 999 : b.slaRemainingDays);
        if (sort === "name") return String(a.candidateName || "").localeCompare(String(b.candidateName || ""), "fr");
        return new Date(b.submittedAt || 0) - new Date(a.submittedAt || 0);
      });
    }
    const body = document.getElementById("pipe-list-body");
    const totalEl = document.getElementById("kanban-total");
    if (totalEl) totalEl.textContent = RC.plural(list.length, "candidature");
    if (!body) return;
    if (!list.length) {
      body.innerHTML = '<tr><td colspan="7"></td></tr>';
      const cell = body.firstChild.firstChild;
      if (q) HireLinkSearch.emptyState(cell, q, { onClear: () => { const s = document.getElementById("rc-search"); if (s) s.value = ""; paint(); } });
      else RC.empty(cell, allApps.length
        ? { title: "Aucun dossier ne correspond", text: "Changez de filtre ou d’offre." }
        : { title: "Aucune candidature reçue", text: "Les dossiers apparaîtront ici dès qu’un candidat postule." });
      return;
    }
    body.innerHTML = list.map((a) => {
      const sla = a.slaRemainingDays;
      const late = a.slaBreached || (sla != null && sla < 0);
      const open = ACTIVE.has(a.status);
      const slaCell = !open ? "—" : late ? '<span class="rc-pill rc-pill--danger">En retard</span>' : sla == null ? "—" : '<span class="rc-pill' + (sla <= 2 ? " rc-pill--warn" : "") + '">' + (sla === 0 ? "Dernier jour" : sla + " j") + "</span>";
      const m = a.matchScore != null ? Math.round(a.matchScore) : null;
      return '<tr class="rc-fade"><td><div class="rc-person"><div class="rc-avatar">' + esc(RC.initials(a.candidateName)) + '</div><div><span class="rc-cell-main">' + esc(a.candidateName) +
        '</span><span class="rc-cell-sub">' + esc(a.candidateEmail || "") + "</span></div></div></td><td>" + esc(a.jobTitle || "—") +
        '</td><td><span class="rc-pill' + (LIST_TONE[a.status] ? " rc-pill--" + LIST_TONE[a.status] : "") + '">' + esc(RC.STATUS_FR[a.status] || a.status) + "</span></td><td>" +
        (m != null ? '<span class="badge ' + matchBadgeClass(m, belowHalf(a)).replace(" match-hot", "") + '" title="Correspondance ' + matchLevel(m, belowHalf(a)) + '">' + m + " %</span>" : "Non disponible") +
        "</td><td>" + RC.fmtDate(a.submittedAt) +
        '</td><td><div class="rc-row-actions"><button type="button" class="btn btn-soft btn-sm" data-open-app="' + a.id + '">Voir le dossier</button></div></td></tr>';
    }).join("");
    body.querySelectorAll("[data-open-app]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const app = allApps.find((x) => String(x.id) === String(btn.getAttribute("data-open-app")));
        if (app) openDossier(app);
      });
    });
    HireLinkSearch.mark(body, q);
  }

  function paint() {
    // « loaded » et non « allApps.length » : un recruteur sans aucun dossier doit quand même
    // voir l'offre qu'il a filtrée dans l'URL et dans la puce de contexte.
    if (loaded || allApps.length) { syncPipeUrl(); paintCtxChip(); }
    applyViewChrome();
    const root = document.getElementById("kanban");
    const filter = (document.getElementById("pipe-filter") || {}).value || "all";
    const scope = appsForScope().filter((a) => RENDERED.has(a.status));
    const chipCounts = {
      all: scope.length,
      urgent: scope.filter((a) => a.slaRemainingDays != null && a.slaRemainingDays <= 2 && !a.slaBreached).length,
      breached: scope.filter((a) => a.slaBreached).length,
      hot: scope.filter(isStrongMatch).length,
      interview: scope.filter((a) => a.status === "INTERVIEW").length,
    };
    const chips = document.getElementById("pipe-chips");
    if (chips) {
      chips.querySelectorAll("button").forEach((b) => {
        const key = b.getAttribute("data-pipe") || "all";
        b.classList.toggle("is-on", key === filter);
        let badge = b.querySelector(".filter-count");
        if (!badge) {
          badge = document.createElement("span");
          badge.className = "filter-count";
          b.appendChild(badge);
        }
        badge.textContent = String(chipCounts[key] || 0);
      });
    }
    const q = ((document.getElementById("rc-search") || {}).value || "").trim();
    let filtered = appsForScope();
    if (filter === "urgent") {
      filtered = filtered.filter((a) => a.slaRemainingDays != null && a.slaRemainingDays <= 2 && !a.slaBreached);
    } else if (filter === "breached") {
      filtered = filtered.filter((a) => a.slaBreached);
    } else if (filter === "hot") {
      filtered = filtered.filter(isStrongMatch);
    } else if (filter === "interview") {
      filtered = filtered.filter((a) => a.status === "INTERVIEW");
    }
    filtered = HireLinkSearch.rank(filtered, q, [
      { get: (a) => a.candidateName, weight: 3 }, { get: (a) => a.jobTitle, weight: 2 },
      { get: (a) => RC.STATUS_FR[a.status], weight: 1 }, { get: (a) => a.candidateEmail, weight: 1 },
    ]);
    const offerSel = document.getElementById("pipe-offer");
    if (offerSel) offerSel.classList.toggle("is-filtered", offerSel.value !== "all");
    refreshFunnel();
    if (uiView === "list") {
      paintList(q);
      return;
    }
    root.innerHTML = "";
    const columns = activeColumns();
    columns.forEach((col) => {
      const cards = filtered
        .filter((a) => {
          if (col.stageId != null) {
            if (a.pipelineStageId != null) return Number(a.pipelineStageId) === Number(col.stageId);
            return col.systemCode && a.status === col.systemCode;
          }
          return col.key === "INTERVIEW"
            ? a.status === "INTERVIEW"
            : a.status === col.key;
        })
        .sort((a, b) => {
          if (a.slaBreached !== b.slaBreached) return a.slaBreached ? -1 : 1;
          const sa = a.slaRemainingDays == null ? 99 : a.slaRemainingDays;
          const sb = b.slaRemainingDays == null ? 99 : b.slaRemainingDays;
          if (sa !== sb) return sa - sb;
          if (a.matchScore == null && b.matchScore == null) return 0;
          if (a.matchScore == null) return 1;
          if (b.matchScore == null) return -1;
          return b.matchScore - a.matchScore;
        });
      const el = document.createElement("div");
      el.className = "rc-col rc-col--" + (col.tone || "neutral");
      el.dataset.focus = "stage:" + col.key;
      el.innerHTML = '<div class="rc-col-head"><span></span><em></em></div><div class="rc-col-body"></div>';
      el.querySelector(".rc-col-head span").textContent = col.label;
      el.querySelector(".rc-col-head em").textContent = String(cards.length);
      const body = el.querySelector(".rc-col-body");
      if (!cards.length) {
        body.innerHTML = '<p class="rc-empty-col">Aucun dossier</p>';
      }
      cards.forEach((c, idx) => {
        const card = document.createElement("article");
        const breached = !!(c.slaBreached || (c.slaRemainingDays != null && c.slaRemainingDays < 0));
        const urgent = !breached && c.slaRemainingDays != null && c.slaRemainingDays <= 2;
        card.dataset.focus = "application:" + c.id;
        card.className = "rc-card-k" + (breached ? " is-late" : urgent ? " is-urgent" : "");
        card.style.animationDelay = Math.min(idx, 8) * 30 + "ms";
        card.tabIndex = 0;
        card.setAttribute("role", "button");
        const sla = c.slaRemainingDays;
        const slaTxt = breached ? "Retard" : sla == null ? "—" : sla === 0 ? "Dernier jour" : "sous " + sla + " j";
        const canAdvance = !!nextStageFor(c);
        const matchPct = c.matchScore != null ? Math.round(c.matchScore) : null;
        card.innerHTML =
          "<h3></h3><p></p><div class='rc-bar'><i></i></div>" +
          "<div class='rc-card-meta'><span class='badge'></span><span class='rc-pill js-sla'></span></div>" +
          "<div class='rc-card-act'>" +
          "<button type='button' class='btn btn-sm btn-soft js-view'>Dossier</button>" +
          (canAdvance ? "<button type='button' class='btn btn-sm btn-primary js-adv'>Avancer →</button>" : "") +
          "<button type='button' class='btn btn-sm btn-ghost rc-ico-only js-rej' title='Refuser' aria-label='Refuser'>✕</button></div>";
        card.querySelector("h3").textContent = c.candidateName || "Candidat";
        const scoped = selectedOfferId() != null;
        let sub = scoped ? "" : c.jobTitle || "";
        if (c.status === "INTERVIEW") {
          if (!c.interviewAt || c.interviewPlanningState === "TO_SCHEDULE") {
            sub += (sub ? " · " : "") + "Entretien à planifier";
          } else if (c.interviewStatus === "CANCELLED") {
            sub += (sub ? " · " : "") + "Entretien annulé — à replanifier";
          } else if (c.interviewAt) {
            const w = HireLinkInterview.whenText(c);
            sub += (sub ? " · " : "") + (HireLinkInterview.TYPE_FR[c.interviewType] || "Entretien") +
              (w && w.day ? " · " + w.day + " " + w.time : "");
          }
        }
        card.querySelector("p").textContent = sub || (scoped ? "Dossier sur ce poste" : "");
        const bar = card.querySelector(".rc-bar");
        if (matchPct == null) bar.hidden = true;
        else card.querySelector(".rc-bar > i").style.width = Math.min(100, c.matchScore) + "%";
        const mb = card.querySelector(".badge");
        mb.className = "badge " + matchBadgeClass(matchPct, belowHalf(c));
        mb.textContent = matchPct != null ? matchPct + " % · " + matchLevel(matchPct, belowHalf(c)) : "Non disponible";
        const pill = card.querySelector(".js-sla");
        if (sla == null && !breached) pill.remove();
        else {
          pill.textContent = "Réponse " + slaTxt;
          const sc = slaClass(sla, c.slaBreached);
          if (sc) pill.classList.add("rc-pill--" + sc);
        }
        card.onclick = () => openDossier(c);
        card.onkeydown = (e) => { if (e.key === "Enter") openDossier(c); };
        card.querySelector(".js-view").onclick = (e) => { e.stopPropagation(); openDossier(c); };
        const advBtn = card.querySelector(".js-adv");
        if (advBtn) advBtn.onclick = (e) => { e.stopPropagation(); advance(c); };
        card.querySelector(".js-rej").onclick = (e) => { e.stopPropagation(); rejectFlow(c); };
        body.appendChild(card);
      });
      root.appendChild(el);
    });
    HireLinkSearch.mark(root, q);
    const totalEl = document.getElementById("kanban-total");
    if (totalEl) {
      totalEl.textContent = filtered.filter((a) =>
        columns.some((c) => c.stageId != null
          ? Number(a.pipelineStageId) === Number(c.stageId) || (!a.pipelineStageId && c.systemCode === a.status)
          : c.key === a.status)
      ).length + " dossiers";
    }
  }

  // Nouvelle candidature, entretien planifié ou reporté… : le tableau se met à jour dès la notification.
  document.addEventListener("hirelink:push", () => load(true));

  let pendingApp = new URLSearchParams(location.search).get("app");
  let loaded = false;

  const hadFocus = /(^|[?&])focus=/.test(location.search);
  function syncPipeUrl() {
    const u = new URL(location.href);
    const oid = selectedOfferId();
    if (oid != null && !Number.isNaN(oid)) u.searchParams.set("offer", oid); else u.searchParams.delete("offer");
    u.searchParams.delete("offerId");
    if (uiView === "list") {
      u.searchParams.set("view", "list");
      if (listStatus && listStatus !== "active") u.searchParams.set("status", listStatus);
      else u.searchParams.delete("status");
    } else {
      if (u.searchParams.get("view") === "list") u.searchParams.delete("view");
      u.searchParams.delete("status");
    }
    const f = (document.getElementById("pipe-filter") || {}).value || "all";
    if (f !== "all") u.searchParams.set("view", f); else u.searchParams.delete("view");
    history.replaceState(history.state, "", u.pathname + u.search + u.hash);
  }
  function paintCtxChip() {
    let box = document.getElementById("pipe-ctx");
    const sel = document.getElementById("pipe-offer");
    if (!box && sel) {
      box = document.createElement("div");
      box.id = "pipe-ctx"; box.className = "hl-ctx-row";
      const anchor = document.querySelector(".rc-head") || sel.parentNode;
      anchor.insertAdjacentElement("afterend", box);
    }
    if (!box) return;
    box.replaceChildren();
    const oid = selectedOfferId();
    if (oid == null || Number.isNaN(oid)) return;
    const o = offerCatalog().find((x) => x.id === oid);
    const chip = document.createElement("button");
    chip.type = "button"; chip.className = "hl-ctx-chip";
    chip.setAttribute("aria-label", "Retirer le filtre offre");
    chip.innerHTML = '<span>Offre : <b></b></span><i aria-hidden="true">×</i>';
    chip.querySelector("b").textContent = o ? o.title : "#" + oid;
    chip.addEventListener("click", () => { sel.value = "all"; paint(); });
    box.appendChild(chip);
  }
  document.addEventListener("hirelink:focus-request", (e) => {
    const k = String((e.detail && e.detail.key) || "");
    if (!/^application:/.test(k)) return;
    const appId = k.split(":")[1];
    const a = allApps.find((x) => String(x.id) === appId);
    const sel = document.getElementById("pipe-offer");
    let needRepaint = false;
    if (sel && sel.value !== "all") { sel.value = "all"; needRepaint = true; }
    const qInput = document.getElementById("rc-search");
    if (qInput && qInput.value) { qInput.value = ""; needRepaint = true; }
    const fInput = document.getElementById("pipe-filter");
    if (fInput && fInput.value !== "all") { fInput.value = "all"; needRepaint = true; }
    if (needRepaint) paint();
    if (a) {
      setTimeout(() => {
        const card = document.querySelector('[data-focus~="application:' + a.id + '"]');
        if (card && card.getClientRects().length) {
          card.scrollIntoView({ behavior: "smooth", block: "center" });
          RC.spotlight(card, 5500);
        } else {
          openDossier(a);
          document.dispatchEvent(new CustomEvent("hirelink:focus-handled", { detail: { key: k } }));
        }
      }, 150);
    }
  });

  async function onData(apps) {
    allApps = apps || [];
    loaded = true;
    rebuildOfferSelect();
    await refreshOfferStages();
    paint();
    if (pendingApp) {
      const found = allApps.find((a) => String(a.id) === String(pendingApp));
      pendingApp = null;
      const u = new URL(location.href); u.searchParams.delete("app");
      history.replaceState(history.state, "", u.pathname + u.search + u.hash);
      if (found) {
        const card = document.querySelector('[data-focus="application:' + found.id + '"]');
        if (card) {
          card.scrollIntoView({ behavior: "smooth", block: "center" });
          RC.spotlight(card, 5500);
        }
        setTimeout(() => openDossier(found), hadFocus ? 800 : 0);
      }
      else RC.toast("Dossier introuvable", "Ce dossier n’existe plus ou n’est pas dans votre périmètre.", "warn");
    }
  }

  function load(force) {
    const root = document.getElementById("kanban");
    if (force) RC.data.invalidate();
    if (!loaded) {
      root.innerHTML = '<span class="rc-skel" style="height:240px;grid-column:1/-1"></span>';
    }
    if (!refusalCatalog.length) {
      HireLinkAPI.api("/refusal-reasons").then((r) => { refusalCatalog = r || []; }).catch(() => {});
    }
    if (force || !ownedOffersReady) {
      RC.data.offers(
        (rows) => {
          ownedOffers = rows || [];
          ownedOffersReady = true;
          if (!loaded) return;
          const sel = document.getElementById("pipe-offer");
          const before = sel ? sel.value : "all";
          rebuildOfferSelect();
          if (sel && sel.value !== before) paint();
        },
        () => { ownedOffersReady = true; }
      );
    }
    return RC.data.pipeline(onData, (err) => {
      document.getElementById("funnel-strip").innerHTML = "";
      RC.errorState(root, err.message, () => load(true));
      root.style.display = "block";
    });
  }

  const params = new URLSearchParams(location.search);
  const offerParam = params.get("offer") || params.get("offerId");
  if (offerParam) {
    const offerSel = document.getElementById("pipe-offer");
    if (offerSel) offerSel.dataset.pending = String(offerParam);
  }

  const refreshBtn = document.getElementById("btn-refresh");
  if (refreshBtn) refreshBtn.addEventListener("click", async () => { RC.busy(refreshBtn, true); await load(true); RC.busy(refreshBtn, false); });
  const filt = document.getElementById("pipe-filter");
  const pipeChips = document.getElementById("pipe-chips");
  if (pipeChips && filt) {
    pipeChips.addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-pipe]");
      if (!btn) return;
      filt.value = btn.getAttribute("data-pipe") || "all";
      paint();
    });
  }
  const offerFilt = document.getElementById("pipe-offer");
  if (offerFilt) offerFilt.addEventListener("change", async () => { await refreshOfferStages(); paint(); });
  const stagesBtn = document.getElementById("btn-stages");
  if (stagesBtn) stagesBtn.addEventListener("click", () => manageStages());
  document.getElementById("btn-stages") && refreshOfferStages();
  const viewParam = params.get("view");
  if (viewParam && filt && Array.from(filt.options).some((o) => o.value === viewParam)) filt.value = viewParam;
  const viewSeg = document.getElementById("pipe-view-seg");
  if (viewSeg) {
    viewSeg.addEventListener("click", (e) => {
      const btn = e.target.closest("[data-view]");
      if (!btn) return;
      uiView = btn.getAttribute("data-view") === "list" ? "list" : "kanban";
      paint();
    });
  }
  const listChips = document.getElementById("list-chips");
  if (listChips) {
    listChips.addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-v]");
      if (!btn) return;
      listStatus = btn.dataset.v;
      paint();
    });
  }
  const listSort = document.getElementById("list-sort");
  if (listSort) listSort.addEventListener("change", paint);
  if (params.get("q")) {
    const search = document.getElementById("rc-search");
    if (search) search.value = params.get("q");
  }
  applyViewChrome();
  load();
})();
