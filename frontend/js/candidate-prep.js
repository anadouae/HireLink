/* T11 — Préparation professionnelle (packs ponctuels) */
(function () {
  const App = HireLinkApp;
  const session = App.mount({});
  if (!session) return;

  const esc = App.esc;
  const $ = (id) => document.getElementById(id);
  const STATUS_FR = {
    PENDING: "En attente", CONFIRMED: "À planifier", SCHEDULED: "Séance réservée", IN_PROGRESS: "Séance réservée",
    COMPLETED: "Terminée", CANCELLED: "Annulée"
  };
  const PAY_FR = {
    UNPAID: "Non payé", AUTHORIZED: "Débit en cours", PAID: "Payé", RELEASED: "Libéré", FAILED: "Échec"
  };

  const ICONS = {
    CV: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M7 3h7l5 5v13a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z"/><path d="M14 3v5h5"/><path d="M8 13h8M8 17h6"/></svg>',
    ENTRETIEN: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5h16v10H9l-5 4z"/><path d="M8 9h8M8 12h5"/></svg>',
    COMPLET: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4l2 4 5 .6-3.6 3.2.9 4.7L12 14.8 7.7 16.5l.9-4.7L5 8.6 10 8z"/></svg>'
  };
  const TZ = "Africa/Casablanca";
  const OPEN = ["CONFIRMED", "SCHEDULED", "IN_PROGRESS"];

  const flow = { step: 1, expertPicked: false, packExperts: null, pack: null, reservation: null, note: "", trainerId: null, invoice: null, payKey: null, error: "", failed: false, busy: false, cardLast4: "", cardBrand: "", cardHolder: "", cardDraft: null, proposed: null, proposedKey: "", proposedError: "", dates: {}, charter: false, editDates: false, holdTimer: null };
  const detail = { id: null, kind: null, panel: null, error: "" };
  let experts = [];
  let allExperts = [];
  let mine = [];
  let waitlist = [];

  function mad(n) {
    return Math.round(Number(n || 0)).toLocaleString("fr-FR") + " MAD";
  }

  function uuid() {
    return "prep-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 10);
  }

  function fmtWhen(iso, opts) {
    if (!iso) return "";
    const o = opts || {};
    if (o.dateStyle && o.timeStyle === undefined) return window.HireLinkDates.date(iso, String(iso), TZ);
    if (o.timeStyle && o.dateStyle === undefined) return window.HireLinkDates.time(iso, TZ, String(iso));
    return window.HireLinkDates.dateTime(iso, TZ, String(iso));
  }

  function range(a, b) {
    return fmtWhen(a) + " – " + fmtWhen(b, { dateStyle: undefined, timeStyle: "short" });
  }

  function emptyHtml(msg) {
    return '<p class="rc-muted prep-empty">' + esc(msg) + "</p>";
  }

  function bulletsOf(pack) {
    return String((pack && pack.contentSummary) || "").split("·").map((s) => s.trim()).filter(Boolean);
  }

  function expertsOfPack(packId) {
    return experts.filter((x) => (x.packIds || []).map(String).indexOf(String(packId)) >= 0);
  }

  /** Seuls les experts qui peuvent encore prendre ce candidat sont comptés « disponibles ». */
  function expertCount(packId) {
    return expertsOfPack(packId).filter((x) => !x.full).length;
  }

  /** Packs déjà réglés et encore en cours : on ne les rachète pas une seconde fois. */
  function activePackIds() {
    const active = (mine || [])
      .filter((r) => (r.paymentStatus === "PAID" || r.paymentStatus === "AUTHORIZED")
        && ["PENDING", "CONFIRMED", "SCHEDULED", "IN_PROGRESS"].indexOf(r.status) >= 0)
      .map((r) => String(r.packId));
    return active;
  }

  function scrollToMine() {
    const el = $("prep-mine");
    if (el) el.scrollIntoView({ behavior: "smooth", block: "center" });
  }

  /** Les cartes dépendent de « mine » : elles sont redessinées dès que la liste réelle arrive. */
  function refreshPackCards() {
    const box = $("prep-packs");
    const packs = window.__prepPacks || [];
    if (!box || !packs.length) return;
    box.innerHTML = packs.map(packCard).join("");
    paintPhotos(box);
  }

  /** Experts proposés pour un pack : seuls ceux qui ont encore une place, cliquables pour réserver avec eux. */
  function packExpertsStrip(p) {
    const xs = expertsOfPack(p.id).filter((x) => !x.full);
    if (!xs.length) return "";
    const shown = xs.slice(0, 3);
    return '<div class="pk-strip" aria-label="Experts proposés pour ce pack">' +
      '<p class="pk-strip__title">Experts proposés</p><ul>' +
      shown.map((x, k) => '<li class="pk-c" style="--i:' + k + '"><button type="button" class="pk-strip__item" data-reserve="' + p.id + '" data-expert="' + x.id + '" title="Réserver avec ' + esc(x.fullName) + '">' +
        avatarHtml(x, "pk-avatar pk-avatar--sm") + '<span><strong>' + esc(x.fullName) + "</strong><small>" + esc(specialtyOf(x)) + "</small></span></button></li>").join("") +
      (xs.length > shown.length ? '<li class="pk-c pk-strip__more" style="--i:3">+ ' + (xs.length - shown.length) + (xs.length - shown.length > 1 ? " autres experts" : " autre expert") + "</li>" : "") +
      "</ul></div>";
  }

  function packCard(p) {
    const bullets = bulletsOf(p).map((b) => "<li>" + esc(b) + "</li>").join("");
    const n = expertCount(p.id);
    const all = expertsOfPack(p.id).length;
    const owned = activePackIds().indexOf(String(p.id)) >= 0;
    return (
      '<article class="prep-pack">' +
        '<div class="prep-pack__top">' +
          '<span class="prep-pack__icon" aria-hidden="true">' + (ICONS[p.code] || ICONS.CV) + "</span>" +
          '<strong class="prep-pack__price">' + esc(mad(p.priceTtcMad)) + "</strong>" +
        "</div>" +
        "<h2>" + esc(p.label) + "</h2>" +
        '<div class="prep-pack__meta">' +
          (owned
            ? '<span class="prep-badge">Pack en cours</span>'
            : '<span class="prep-badge">' + (n ? n + (n > 1 ? " experts disponibles" : " expert disponible") : (all ? "Experts complets · liste d’attente" : "Experts bientôt disponibles")) + "</span>") +
          '<span class="prep-pill">Hors abonnement</span>' +
        "</div>" +
        (owned ? "" : packExpertsStrip(p)) +
        '<p class="prep-pack__desc">' + esc(p.description || "") + "</p>" +
        (bullets ? '<ul class="prep-pack__list">' + bullets + "</ul>" : "") +
        (owned
          ? '<button type="button" class="btn btn-soft" data-see-mine="1">Pack en cours · voir ma demande</button>'
          : '<button type="button" class="btn btn-primary" data-reserve="' + p.id + '">Réserver</button>') +
      "</article>"
    );
  }

  /* Photos d'experts : chargées une seule fois (route authentifiée), réutilisées partout ; initiales sinon. */
  const photoUrls = {};
  function photoOf(id) {
    if (!photoUrls[id]) {
      photoUrls[id] = HireLinkAPI.authFetch("/prep/experts/" + id + "/photo")
        .then((res) => (res.ok && res.status !== 204 ? res.blob() : null))
        .then((blob) => (blob && blob.size ? URL.createObjectURL(blob) : null))
        .catch(() => null);
    }
    return photoUrls[id];
  }
  function paintPhotos(root) {
    (root || document).querySelectorAll("[data-photo-id]").forEach((el) => {
      photoOf(el.getAttribute("data-photo-id")).then((url) => {
        if (url && !el.querySelector("img")) { el.innerHTML = '<img src="' + url + '" alt="" />'; el.classList.add("has-photo"); }
      });
    });
  }
  function avatarHtml(x, cls) {
    return '<span class="' + (cls || "pk-avatar") + '"' + (x.hasPhoto ? ' data-photo-id="' + x.id + '"' : "") + ' aria-hidden="true">' + esc(x.initials || "") + "</span>";
  }
  function specialtyOf(x) {
    return x.headline || x.mainSectorLabel || (x.domains || []).join(", ") || "Expert partenaire HireLink";
  }

  /** Note réelle uniquement : moyenne et nombre d'avis fournis par le serveur ; « Nouveau » tant qu'il n'y a aucun avis. */
  function starsHtml(x) {
    const n = Number(x.ratingCount || 0);
    const raw = x.stars != null ? x.stars : x.ratingAverage;
    if (!n || raw == null) return '<span class="prep-pill prep-pill--new">Nouveau</span> Aucun avis pour le moment';
    const v = Number(raw);
    const full = Math.round(v);
    const txt = "★★★★★".slice(0, full) + "☆☆☆☆☆".slice(0, 5 - full);
    return '<span aria-label="' + esc(v.toLocaleString("fr-FR", { maximumFractionDigits: 1 })) + ' sur 5">' + txt + "</span> " +
      esc(v.toLocaleString("fr-FR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })) + " / 5 · " + n + (n > 1 ? " avis" : " avis");
  }

  async function loadExperts() {
    const pack = ($("prep-ex-pack") || {}).value || "";
    const sort = ($("prep-ex-sort") || {}).value || "";
    const q = [pack ? "pack=" + encodeURIComponent(pack) : "", sort ? "sort=" + encodeURIComponent(sort) : ""].filter(Boolean).join("&");
    try {
      const list = await HireLinkAPI.api("/prep/experts" + (q ? "?" + q : ""), { noDedupe: true });
      experts = Array.isArray(list) ? list : [];
    } catch (_) { experts = []; }
    paintExperts();
  }

  async function openExpertProfile(id) {
    let x;
    try { x = await HireLinkAPI.api("/prep/experts/" + id, { noDedupe: true }); } catch (err) { App.toast("Profil indisponible", err.message || "", "danger"); return; }
    const reviews = ((x.reviews || {}).items || []).map((r) => "<li><strong>" + "★★★★★".slice(0, r.stars) + "☆☆☆☆☆".slice(0, 5 - r.stars) + "</strong> " + esc(r.comment || "") +
      ' <span class="rc-muted">— ' + esc(r.author || "Candidat") + (r.packLabel ? " · " + esc(r.packLabel) : "") + "</span></li>").join("");
    const slots = (x.nextSlots || []).slice(0, 5).map((s) => "<li>" + esc(window.HireLinkDates.dateWithWeekday(s.start, TZ) + " " + window.HireLinkDates.time(s.start, TZ)) + "</li>").join("");
    const ok = await HireLink.openModal({
      title: x.fullName, description: x.headline || "", large: true, confirmLabel: "Réserver avec cet expert",
      bodyHtml: '<div class="prep-profile">' +
        '<p class="prep-expert__rating">' + starsHtml(x) + "</p>" +
        (x.bio ? '<div class="rt">' + (window.HireLinkRichText ? window.HireLinkRichText.render(x.bio) : esc(x.bio)) + "</div>" : "") +
        "<p class='rc-muted'>" + [x.yearsExperience ? x.yearsExperience + " ans d’expérience" : "", x.mainSectorLabel || "", (x.secondarySectorLabels || []).join(", ")].filter(Boolean).map(esc).join(" · ") + "</p>" +
        ((x.skills || []).length ? "<h3>Compétences et spécialités</h3><div class='prep-expert__tags'>" + x.skills.map((k) => '<span class="prep-pill">' + esc(k.name) + "</span>").join("") + "</div>" : "") +
        ((x.certifications || []).length ? "<h3>Diplômes et certifications</h3><ul>" + x.certifications.map((c) => "<li>" + esc(c) + "</li>").join("") + "</ul>" : "") +
        ((x.languages || []).length ? "<h3>Langues</h3><p>" + x.languages.map((l) => esc(l.label) + (l.level ? " (" + esc(l.level === "NATIF" ? "natif" : l.level) + ")" : "")).join(", ") + "</p>" : "") +
        "<h3>Tarifs</h3><ul>" + (x.packs || []).map((pk) => "<li>" + esc(pk.label) + " : <strong>" + esc(mad(pk.priceTtcMad)) + " TTC</strong></li>").join("") + "</ul>" +
        (slots ? "<h3>Prochaines disponibilités</h3><ul>" + slots + "</ul>" : "<p class='rc-muted'>Disponibilités communiquées après l’achat du pack.</p>") +
        "<h3>Avis</h3>" + (reviews ? "<ul class='prep-reviews'>" + reviews + "</ul>" : "<p class='rc-muted'>Nouveau sur HireLink : pas encore d’avis.</p>") +
        "</div>",
    });
    if (!ok) return;
    const first = (x.packs || [])[0];
    if (first) startReserve(first.id, x.id);
  }

  function paintExperts() {
    const box = $("prep-experts");
    if (!box) return;
    if (!experts.length) {
      box.innerHTML = emptyHtml("Nos experts partenaires seront bientôt présentés ici.");
      return;
    }
    box.innerHTML = experts.map((x) =>
      '<article class="prep-expert">' +
        '<div class="prep-expert__head"><span class="prep-expert__avatar"' + (x.hasPhoto ? ' data-photo-id="' + x.id + '"' : "") + '>' + esc(x.initials || "") + "</span>" +
        "<div><h3>" + esc(x.fullName) + '</h3><p class="rc-muted">' + esc((x.packLabels || []).join(" · ")) + "</p>" +
        '<p class="prep-expert__rating">' + starsHtml(x) + "</p></div></div>" +
        (x.headline ? '<p class="prep-expert__headline"><strong>' + esc(x.headline) + "</strong></p>" : "") +
        (x.bio ? '<p class="prep-expert__bio">' + esc(window.HireLinkRichText ? window.HireLinkRichText.plain(x.bio) : x.bio) + "</p>" : "") +
        '<p class="rc-muted prep-expert__facts">' + [
          x.yearsExperience ? x.yearsExperience + " ans d’expérience" : "",
          x.mainSectorLabel || "",
          (x.languages || []).map((l) => l.label).join(", "),
        ].filter(Boolean).map(esc).join(" · ") + "</p>" +
        '<div class="prep-expert__tags">' + (x.deliveryMethods || []).map((d) => '<span class="prep-pill">' + esc(d) + "</span>").join("") + "</div>" +
        '<div class="prep-expert__book">' + (x.packs || []).map((pk) =>
          '<button type="button" class="btn btn-soft btn-sm" data-reserve="' + pk.id + '" data-expert="' + x.id + '">' +
          esc(pk.label) + " · " + esc(mad(pk.priceTtcMad)) + "</button>").join("") +
          '<button type="button" class="btn btn-ghost btn-sm" data-expert-profile="' + x.id + '">Voir le profil</button></div>' +
      "</article>").join("");
    paintPhotos(box);
  }

  /** Comparatif alimenté par le catalogue serveur : aucune valeur de tarif ou de contenu en dur. */
  function renderCompare(packs) {
    const head = $("prep-compare-head");
    const body = $("prep-compare-body");
    if (!head || !body) return;
    const list = Array.isArray(packs) ? packs : [];
    if (!list.length) {
      head.innerHTML = '<th>Inclus</th><th>Packs</th>';
      body.innerHTML = '<tr><td colspan="2" class="rc-muted">Aucun pack actif pour le moment.</td></tr>';
      return;
    }
    head.innerHTML = '<th>Inclus</th>' + list.map((p) => "<th>" + esc(p.label) + "</th>").join("");
    const row = (label, cell) => '<tr><th scope="row">' + esc(label) + "</th>" + list.map((p) => "<td>" + cell(p) + "</td>").join("") + "</tr>";
    body.innerHTML =
      row("Séances", (p) => esc(String(p.sessionCount)) + (p.sessionCount > 1 ? " séances" : " séance")) +
      row("Durée d’une séance", (p) => esc(String(p.sessionMinutes)) + " min") +
      row("Étalement", (p) => esc(String(p.durationWeeks)) + (p.durationWeeks > 1 ? " semaines" : " semaine")) +
      row("Documents inclus", (p) => (p.includedDocuments ? esc(p.includedDocuments) : "—")) +
      row("Tarif TTC", (p) => "<strong>" + esc(mad(p.priceTtcMad)) + "</strong>");
  }

  async function loadPacks() {
    const box = $("prep-packs");
    box.innerHTML = '<p class="rc-muted">Chargement des packs…</p>';
    try {
      const [packs, list] = await Promise.all([
        HireLinkAPI.api("/prep/packs"),
        HireLinkAPI.api("/prep/experts").catch(() => []),
      ]);
      allExperts = Array.isArray(list) ? list : [];
      experts = allExperts;
      window.__prepPacks = packs;
      renderCompare(packs);
      const sel = $("prep-ex-pack");
      if (sel && sel.options.length <= 1) {
        sel.insertAdjacentHTML("beforeend", (packs || []).map((p) => '<option value="' + esc(p.code) + '">' + esc(p.label) + "</option>").join(""));
      }
      if (sel && sel.value) await loadExperts(); else paintExperts();
      if (!packs.length) {
        box.innerHTML = emptyHtml("Aucun pack actif pour le moment. Réessayez plus tard.");
        return;
      }
      box.innerHTML = packs.map(packCard).join("");
      paintPhotos(box);
    } catch (err) {
      box.innerHTML = emptyHtml(err.message || "Impossible de charger les packs.");
      renderCompare([]);
    }
  }

  function expertCell(r) {
    if (!r.trainerName) return r.paymentStatus === "PAID" ? '<span class="rc-muted">Affectation par l’équipe en cours</span>' : "—";
    let html = esc(r.trainerName);
    if ((r.trainerDelivery || []).length) html += '<div class="rc-muted">' + esc(r.trainerDelivery.join(", ")) + "</div>";
    if (r.trainerEmail) html += '<div class="rc-muted"><a href="mailto:' + esc(r.trainerEmail) + '">' + esc(r.trainerEmail) + "</a></div>";
    if (r.scheduledAt) html += '<div class="rc-muted">Séance : ' + esc(fmtWhen(r.scheduledAt)) + "</div>";
    return html;
  }

  async function loadMine() {
    const body = $("prep-mine");
    body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">Chargement…</td></tr>';
    try {
      const rows = await HireLinkAPI.api("/prep/reservations", { noDedupe: true });
      mine = (Array.isArray(rows) ? rows : []).filter((r) => r.status !== "CANCELLED");
      refreshPackCards();
      if (!mine.length) {
        body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">Aucune demande pour l’instant. Réservez un pack ci-dessus.</td></tr>';
        return;
      }
      body.innerHTML = mine.map((r) => {
        const closed = r.status === "CANCELLED" || r.status === "COMPLETED";
        const canPay = !closed && (r.paymentStatus === "UNPAID" || r.paymentStatus === "FAILED");
        // Avant paiement, l'annulation est libre ; une fois le montant débité, elle passe par le support.
        const canCancel = !closed && ["UNPAID", "FAILED"].indexOf(r.paymentStatus) >= 0;
        const live = r.paymentStatus === "PAID";
        const actions = [];
        if (canPay) actions.push('<button type="button" class="btn btn-soft btn-sm" data-pay="' + r.id + '">Payer</button>');
        if (r.paymentStatus === "PAID" && r.status !== "CANCELLED") actions.push('<button type="button" class="btn btn-ghost btn-sm" data-track="' + r.id + '">Facture et suivi</button>');
        if (live && r.status !== "CANCELLED") actions.push('<button type="button" class="btn btn-primary btn-sm" data-plan="' + r.id + '">Mes séances</button>');
        if (canCancel) actions.push('<button type="button" class="btn btn-ghost btn-sm" data-cancel="' + r.id + '">Annuler</button>');
        if (r.canRate) actions.push('<button type="button" class="btn btn-primary btn-sm" data-rate="' + r.id + '">Donner mon avis</button>');
        else if (r.ratingStars) actions.push('<span class="rc-muted">Votre note : ' + esc(String(r.ratingStars)) + " / 5</span>");
        if (!actions.length) actions.push("—");
        const payHint = r.paymentStatus === "PAID" && r.capturedAt
          ? '<div class="rc-cell-sub">Débité le ' + esc(fmtWhen(r.capturedAt, { timeStyle: undefined })) + "</div>"
          : "";
        return "<tr>" +
          "<td><strong>" + esc(r.packLabel) + "</strong></td>" +
          '<td><span class="prep-status">' + esc(STATUS_FR[r.status] || r.status) + "</span></td>" +
          "<td>" + esc(PAY_FR[r.paymentStatus] || r.paymentStatus) + payHint + "</td>" +
          "<td>" + expertCell(r) + "</td>" +
          "<td>" + esc(mad(r.amountTtc)) + "</td>" +
          '<td class="prep-actions">' + actions.join("") + "</td></tr>";
      }).join("");
      if (detail.id && !mine.some((r) => r.id === detail.id)) closeDetail();
    } catch (err) {
      body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">' + esc(err.message || "Erreur") + "</td></tr>";
    }
  }

  /* ---------------- liste d'attente « me prévenir » ---------------- */

  /** Une carte par alerte ; la carte entière disparaît quand il n'y a aucune alerte. */
  async function loadWaitlist() {
    const card = $("prep-waitlist-card");
    const body = $("prep-waitlist");
    if (!card || !body) return;
    try {
      const rows = await HireLinkAPI.api("/prep/waitlist", { noDedupe: true });
      waitlist = Array.isArray(rows) ? rows : [];
    } catch (err) {
      waitlist = [];
      card.hidden = true;
      return;
    }
    card.hidden = !waitlist.length;
    if (!waitlist.length) return;
    body.innerHTML = waitlist.map((w) => {
      const notified = w.status === "NOTIFIED";
      const rank = Number(w.position || 0);
      return '<div class="pk-waitrow' + (notified ? " is-notified" : "") + '">' +
        "<div><strong>" + esc(w.packLabel) + "</strong>" +
          '<span class="rc-muted">' + esc(w.trainerName || "Le premier expert disponible") + " · " + esc(w.statusLabel) +
            (!notified && rank > 1 ? " · " + rank + "<sup>e</sup> en liste" : "") + "</span>" +
          (notified && w.notifiedAt ? '<span class="rc-muted">Alerte envoyée le ' + esc(fmtWhen(w.notifiedAt)) + "</span>" : "") +
        "</div>" +
        '<div class="pk-waitrow__actions">' +
          (notified ? '<button type="button" class="btn btn-primary btn-sm" data-wait-reserve="' + w.id + '">Réserver maintenant</button>' : "") +
          '<button type="button" class="btn btn-ghost btn-sm" data-wait-off="' + w.id + '">Se désinscrire</button>' +
        "</div></div>";
    }).join("");
  }

  async function subscribeWaitlist(packId, trainerId, btn) {
    if (!packId || flow.busy) return;
    setBusy(btn, "Inscription…");
    showError("");
    try {
      const w = await HireLinkAPI.api("/prep/packs/" + packId + "/waitlist", {
        method: "POST", body: { trainerId: trainerId ? Number(trainerId) : null }
      });
      setBusy(btn, "");
      if (btn) {
        btn.disabled = true;
        btn.textContent = "Alerte activée";
      }
      App.toast("Alerte activée", "Vous serez prévenu par notification et par e-mail dès qu’une place se libère pour « " +
        (w.packLabel || "ce pack") + " ». L’alerte ne retient pas la place.", "ok");
      loadWaitlist();
    } catch (err) {
      setBusy(btn, "");
      showError(err.message || "Inscription à l’alerte impossible.");
    }
  }

  async function leaveWaitlist(id) {
    try {
      await HireLinkAPI.api("/prep/waitlist/" + id, { method: "DELETE" });
      App.toast("Alerte retirée", "Vous ne serez plus prévenu pour ce pack.", "ok");
      loadWaitlist();
    } catch (err) {
      App.toast("Retrait impossible", err.message || "", "danger");
    }
  }

  /* ---------------- planning et avis d'une demande ---------------- */
  function closeDetail() {
    detail.id = null;
    detail.kind = null;
    $("prep-detail").hidden = true;
  }

  function openDetail(kind, id) {
    detail.kind = kind;
    detail.id = Number(id);
    detail.panel = null;
    const r = mine.find((x) => x.id === detail.id) || {};
    $("prep-detail").hidden = false;
    $("prep-detail-title").textContent = (kind === "plan" ? "Mes séances · " : "Votre avis · ") + (r.packLabel || "Pack");
    $("prep-detail-sub").textContent = r.trainerName ? "Avec " + r.trainerName : "";
    $("prep-detail-body").innerHTML = '<p class="rc-muted">Chargement…</p>';
    $("prep-detail").scrollIntoView({ behavior: "smooth", block: "start" });
    if (kind === "plan") loadPlanning();
    else paintRating();
  }

  function paintRating() {
    const stars = [1, 2, 3, 4, 5].map((n) =>
      '<label><input type="radio" name="stars" value="' + n + '"' + (n === 5 ? " checked" : "") + ' /><span aria-hidden="true">★</span><em>' + n + "</em></label>").join("");
    $("prep-detail-body").innerHTML =
      '<form class="prep-rate" id="prep-rate-form">' +
        '<fieldset class="prep-rate__stars"><legend>Votre note</legend>' + stars + "</fieldset>" +
        '<label class="prep-rate__comment">Commentaire (facultatif)<textarea name="comment" rows="3" maxlength="1000" placeholder="Ce qui vous a aidé, ce qui pourrait être amélioré."></textarea></label>' +
        '<p class="rc-muted">Votre avis est transmis à l’expert sans votre nom. Il ne peut être donné qu’une fois.</p>' +
        '<button type="submit" class="btn btn-primary">Envoyer mon avis</button>' +
      "</form>";
  }

  function detailSlotOptions(slots) {
    return (slots || []).map((f) => {
      const val = f.slotId != null ? "id:" + f.slotId : "at:" + f.startsAt;
      return '<option value="' + esc(val) + '">' + esc(fmtWhen(f.startsAt, { dateStyle: "medium", timeStyle: "short" })) + "</option>";
    }).join("");
  }

  function sessionRowHtml(r, s) {
    const canResched = s.canReschedule || (!s.startsAt && !s.rescheduleUsed && ["PLANNED", "REPORTED"].indexOf(s.status) >= 0 && !r.finalizedAt);
    let acts = "";
    if (s.meetingOpen && s.meetingUrl) acts += '<a class="btn btn-primary btn-sm" href="' + esc(s.meetingUrl) + '" target="_blank" rel="noopener">Rejoindre la séance</a>';
    if (canResched) acts += '<button type="button" class="btn btn-soft btn-sm" data-resched="' + s.no + '">' + (s.startsAt ? "Reporter cette séance" : "Choisir une date") + "</button>";
    if (s.canChooseAfterExpertCancel) {
      acts += '<button type="button" class="btn btn-primary btn-sm" data-rebook="' + s.no + '">Nouvelle date avec le même expert</button>';
      acts += '<button type="button" class="btn btn-ghost btn-sm" data-refund="' + s.no + '">Rembourser cette séance</button>';
    }
    if (s.canReportProblem && ["PLANNED", "REPORTED"].indexOf(s.status) >= 0) acts += '<button type="button" class="btn btn-ghost btn-sm" data-report="' + s.no + '">Signaler un problème</button>';
    let note = "";
    if (s.status === "CANCELLED_EXPERT") note += '<p class="rc-muted">L’expert a annulé cette séance. Vous n’êtes pas pénalisé : choisissez une nouvelle date avec le même expert (la fin du pack est reportée d’autant) ou demandez le remboursement de cette séance (prix du pack ÷ ' + esc(String(r.sessionCount || 1)) + ").</p>";
    if (s.refundedAmount && Number(s.refundedAmount) > 0) note += '<p class="rc-muted">Remboursée : ' + esc(mad(s.refundedAmount)) + (s.refundedAt ? " le " + esc(fmtWhen(s.refundedAt)) : "") + ".</p>";
    if (s.rescheduleUsed && s.status === "REPORTED") note += '<p class="rc-muted">Reportée une fois : cette séance ne peut plus être déplacée.</p>';
    if (s.incidentType && s.status !== "REFUNDED" && s.incidentType !== "EXPERT_CANCEL") note += '<p class="rc-muted">Signalement : ' + esc(s.incidentType) + "</p>";
    return '<article class="prep-sessionrow"><div class="prep-sessionrow__head"><strong>Séance ' + esc(String(s.no)) + " · " + esc(s.title || "") + "</strong>" +
      '<span class="prep-status">' + esc(s.statusLabel || s.status) + "</span></div>" +
      '<p class="prep-sessionrow__when">' + esc(s.startsAt ? fmtWhen(s.startsAt) : "Date à définir") + (s.minutes ? " · " + esc(String(s.minutes)) + " min" : "") + "</p>" + note +
      (acts ? '<div class="prep-sessionrow__acts">' + acts + "</div>" : "") + "</article>";
  }

  function detailPanelHtml() {
    const p = detail.panel;
    if (!p) return "";
    let inner = "";
    if (p.loading) inner = '<p class="rc-muted">Chargement des créneaux libres…</p>';
    else if (p.error) inner = '<p class="pk-error" role="alert">' + esc(p.error) + "</p>";
    else if (p.type === "resched" || p.type === "rebook") {
      const data = p.data || {};
      const slots = data.slots || [];
      const rebook = p.type === "rebook" || data.mode === "REBOOK";
      inner = "<h4>" + (rebook ? "Nouvelle date après annulation de l’expert" : "Reporter la séance " + esc(String(p.sessionNo))) + "</h4>";
      if (!slots.length) {
        inner += '<p class="rc-muted">' + (rebook
          ? "Aucun créneau libre de cet expert pour le moment. Vous pouvez demander le remboursement de cette séance."
          : "Aucun créneau libre de l’expert ne convient avant la fin de votre pack. La séance garde sa date actuelle.") + "</p>";
      } else {
        inner += '<p class="rc-muted">' + (rebook
          ? "Choisissez une nouvelle date avec le même expert. Confirmation immédiate ; la fin du pack est reportée d’autant."
          : "Choisissez une nouvelle date dans les créneaux libres de l’expert, dans la durée du pack. Confirmation immédiate, sans validation de l’expert. Ce report est unique pour cette séance.") + "</p>" +
          '<div class="rc-form"><label class="rc-field is-full"><span>Nouvelle date (heure du Maroc)</span>' +
          '<select id="prep-resched-slot">' + detailSlotOptions(slots) + "</select></label></div>" +
          '<button type="button" class="btn btn-primary btn-sm" data-confirm-move="' + esc(String(p.sessionNo)) + '" data-move-mode="' + (rebook ? "REBOOK" : "RESCHEDULE") + '">Confirmer la nouvelle date</button>';
      }
      inner += ' <button type="button" class="btn btn-ghost btn-sm" data-close-panel="1">Fermer</button>';
    } else if (p.type === "report") {
      inner = "<h4>Signaler un problème — séance " + esc(String(p.sessionNo)) + "</h4>" +
        '<p class="rc-muted">L’expert ne s’est pas présenté ou a annulé ? Il n’est pas payé pour cette séance et vous choisissez une nouvelle date ou un remboursement. Une absence ne peut être signalée qu’après l’heure prévue de la séance.</p>' +
        '<form id="prep-report-form" data-session="' + esc(String(p.sessionNo)) + '">' +
        '<div class="rc-form"><label class="rc-field is-full"><span>Motif</span><select name="type">' +
        '<option value="EXPERT_ABSENT">L’expert ne s’est pas présenté</option>' +
        '<option value="EXPERT_CANCEL">L’expert a annulé la séance</option>' +
        "</select></label>" +
        '<label class="rc-field is-full"><span>Explication (facultative)</span>' +
        '<textarea name="note" rows="3" maxlength="4000" placeholder="Décrivez ce qui s’est passé…"></textarea></label></div>' +
        '<button type="submit" class="btn btn-primary btn-sm">Envoyer le signalement</button> ' +
        '<button type="button" class="btn btn-ghost btn-sm" data-close-panel="1">Annuler</button></form>';
    }
    return '<div class="prep-detailpanel" id="prep-detail-panel">' + inner + "</div>";
  }

  async function loadPlanning(keepPanel) {
    const box = $("prep-detail-body");
    const id = detail.id;
    if (!keepPanel) detail.panel = null;
    try {
      const r = await HireLinkAPI.api("/prep/reservations/" + id, { noDedupe: true });
      if (detail.id !== id || detail.kind !== "plan") return;
      const idx = mine.findIndex((x) => x.id === id);
      if (idx >= 0) mine[idx] = r;
      const head = '<div class="prep-detailhead">' +
        "<p><strong>" + esc(r.packLabel || "") + "</strong>" + (r.trainerName ? " · avec " + esc(r.trainerName) : "") + "</p>" +
        '<p class="rc-muted">Statut : ' + esc(r.statusLabel || r.status) + " · Paiement : " + esc(PAY_FR[r.paymentStatus] || r.paymentStatus) +
        (r.packEndsAt ? " · Fin du pack : " + esc(fmtWhen(r.packEndsAt)) : "") +
        (Number(r.refundedTotal) > 0 ? " · Remboursé : " + esc(mad(r.refundedTotal)) : "") +
        (r.finalizedAt ? " · Clôturé le " + esc(fmtWhen(r.finalizedAt)) : "") + "</p>" +
        (r.trainerEmail ? '<p class="rc-muted">Contact expert : <a href="mailto:' + esc(r.trainerEmail) + '">' + esc(r.trainerEmail) + "</a></p>" : "") +
        "</div>";
      const list = Array.isArray(r.sessions) ? r.sessions : [];
      box.innerHTML = head + (list.length ? list.map((s) => sessionRowHtml(r, s)).join("") : emptyHtml("Aucune séance planifiée pour l’instant.")) + detailPanelHtml();
    } catch (err) {
      if (detail.id !== id || detail.kind !== "plan") return;
      box.innerHTML = emptyHtml(err.message || "Séances indisponibles.");
    }
  }

  async function openMove(sessionNo, mode) {
    detail.panel = { type: mode === "REBOOK" ? "rebook" : "resched", sessionNo: Number(sessionNo), loading: true, data: null, error: "" };
    loadPlanning(true);
    try {
      const data = await HireLinkAPI.api("/prep/reservations/" + detail.id + "/sessions/" + sessionNo + "/reschedule-slots", { noDedupe: true });
      if (!detail.panel || Number(detail.panel.sessionNo) !== Number(sessionNo)) return;
      detail.panel = { type: (data.mode === "REBOOK" || mode === "REBOOK") ? "rebook" : "resched", sessionNo: Number(sessionNo), loading: false, data, error: "" };
    } catch (err) {
      if (!detail.panel || Number(detail.panel.sessionNo) !== Number(sessionNo)) return;
      detail.panel = { type: mode === "REBOOK" ? "rebook" : "resched", sessionNo: Number(sessionNo), loading: false, data: { slots: [] }, error: err.message || "Créneaux indisponibles." };
    }
    loadPlanning(true);
  }

  async function confirmMove(btn, sessionNo, mode) {
    const sel = $("prep-resched-slot");
    if (!sel || !sel.value) return;
    const v = sel.value;
    const body = v.indexOf("id:") === 0 ? { slotId: Number(v.slice(3)) } : { startsAt: v.slice(3) };
    if (btn) btn.disabled = true;
    try {
      const base = "/prep/reservations/" + detail.id + "/sessions/" + sessionNo;
      if (mode === "REBOOK") await HireLinkAPI.api(base + "/resolve-cancel", { method: "POST", body: Object.assign({ choice: "REBOOK" }, body) });
      else await HireLinkAPI.api(base + "/reschedule", { method: "POST", body });
      App.toast("Séance planifiée", mode === "REBOOK" ? "Nouvelle date confirmée avec le même expert." : "Séance reportée. Confirmation immédiate, sans validation de l’expert.", "ok");
      detail.panel = null;
      await loadMine();
      await loadPlanning();
    } catch (err) {
      if (btn) btn.disabled = false;
      App.toast("Report", err.message || "Action impossible.", "danger");
      detail.panel = { type: mode === "REBOOK" ? "rebook" : "resched", sessionNo: Number(sessionNo), loading: false, data: detail.panel && detail.panel.data ? detail.panel.data : { slots: [] }, error: err.message || "Action impossible.", hideList: true };
      loadPlanning(true);
    }
  }

  async function refundSession(sessionNo) {
    const r = mine.find((x) => x.id === detail.id) || {};
    const price = Number(r.pricePerSession || 0);
    const count = Number(r.sessionCount || ((r.sessions || []).length) || 1);
    const ok = await HireLink.openModal({
      title: "Rembourser la séance " + sessionNo + " ?",
      description: "L’expert a annulé cette séance : le remboursement est égal au prix du pack ÷ " + count + " séance(s), soit " + mad(price) + " (commission incluse). L’expert n’est pas payé pour cette séance. Vous ne pourrez pas revenir sur ce choix.",
      confirmLabel: "Rembourser " + mad(price)
    });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/prep/reservations/" + detail.id + "/sessions/" + sessionNo + "/resolve-cancel", { method: "POST", body: { choice: "REFUND" } });
      App.toast("Séance remboursée", mad(price) + " remboursés (prix du pack ÷ " + count + ").", "ok");
      detail.panel = null;
      await loadMine();
      await loadPlanning();
    } catch (err) { App.toast("Remboursement", err.message || "Action impossible.", "danger"); }
  }

  function openDetailPanel(type, sessionNo) {
    detail.panel = { type, sessionNo: Number(sessionNo), loading: false, data: null, error: "" };
    loadPlanning(true);
  }

  /* ---------------- parcours d’achat du pack : Pack → Paiement → Facture → Activation ---------------- */
  const FLOW_KEY = "hirelink.prepFlow";
  const STEP_LABEL = { 1: "Pack", 2: "Paiement", 3: "Facture", 4: "Activation" };
  const LOGOS =
    '<svg class="pk-logo pk-logo--visa" viewBox="0 0 46 30" role="img" aria-label="Visa"><rect x=".5" y=".5" width="45" height="29" rx="5" fill="#fff" stroke="#e3dcd6"/><text x="23" y="19.6" text-anchor="middle" font-family="Arial, Helvetica, sans-serif" font-size="12.5" font-style="italic" font-weight="800" letter-spacing=".4" fill="#1a1f71">VISA</text></svg>' +
    '<svg class="pk-logo pk-logo--mc" viewBox="0 0 46 30" role="img" aria-label="Mastercard"><rect x=".5" y=".5" width="45" height="29" rx="5" fill="#fff" stroke="#e3dcd6"/><circle cx="19" cy="15" r="8" fill="#eb001b"/><circle cx="27" cy="15" r="8" fill="#f79e1b"/><path d="M23 8.07A8 8 0 0 1 23 21.93A8 8 0 0 1 23 8.07Z" fill="#ff5f00"/></svg>';
  const LOCK = '<svg viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M7 11V8a5 5 0 0 1 10 0v3" stroke="currentColor" stroke-width="2"/><rect x="5" y="11" width="14" height="10" rx="2" stroke="currentColor" stroke-width="2"/></svg>';
  const CARD_ICON = '<svg width="26" height="26" viewBox="0 0 24 24" fill="none" aria-hidden="true"><rect x="2" y="5" width="20" height="14" rx="2" stroke="currentColor" stroke-width="1.8"/><path d="M2 10h20" stroke="currentColor" stroke-width="1.8"/></svg>';
  const CHECK = '<svg width="40" height="40" viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M5 13l4 4L19 7" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/></svg>';
  const reduceMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  function c(i) { return ' class="pk-c" style="--i:' + i + '"'; }
  function cc(cls, i) { return ' class="pk-c ' + cls + '" style="--i:' + i + '"'; }
  function wait(ms) { return new Promise((res) => setTimeout(res, reduceMotion ? 0 : ms)); }

  function saveFlow() {
    try {
      if (flow.reservation && flow.reservation.id) {
        sessionStorage.setItem(FLOW_KEY, JSON.stringify({ v: 5, rid: flow.reservation.id, step: flow.step }));
      }
    } catch (_) { /* stockage indisponible */ }
  }
  function clearFlow() { try { sessionStorage.removeItem(FLOW_KEY); } catch (_) { /* ignore */ } }

  function setFlowStep(step) {
    flow.step = step;
    const steps = $("prep-flow-steps");
    if (!steps) return;
    steps.querySelectorAll("[data-step]").forEach((li) => {
      const n = Number(li.getAttribute("data-step"));
      li.classList.toggle("is-done", n < step);
      li.classList.toggle("is-current", n === step);
      if (n === step) li.setAttribute("aria-current", "step"); else li.removeAttribute("aria-current");
    });
    steps.style.setProperty("--pk-progress", String((Math.max(1, Math.min(5, step)) - 1) / 4));
  }

  function openFlow() {
    const root = $("prep-flow");
    root.hidden = false;
    document.body.style.overflow = "hidden";
    const close = $("prep-flow-close");
    if (close) close.focus();
  }

  function closeFlow() {
    if (flow.busy) return;
    $("prep-flow").hidden = true;
    document.body.style.overflow = "";
    clearFlow();
    flow.step = 1;
    flow.pack = null;
    flow.reservation = null;
    flow.note = "";
    flow.invoice = null;
    flow.error = "";
    flow.failed = false;
    flow.payKey = null;
    flow.expertPicked = false;
    flow.packExperts = null;
    flow.proposed = null;
    flow.proposedKey = "";
    flow.proposedError = "";
    flow.dates = {};
    flow.charter = false;
    flow.editDates = false;
    flow.cardDraft = null;
    if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
    closeXp();
  }

  function expertsForPack(packId) {
    return allExperts.filter((x) => (x.packIds || []).map(String).indexOf(String(packId)) >= 0);
  }

  function chosenExpert() {
    if (!flow.trainerId) return null;
    const pool = (flow.packExperts || []).concat(allExperts);
    return pool.find((x) => String(x.id) === String(flow.trainerId)) || null;
  }

  function expertLabel() {
    const x = chosenExpert();
    const assigned = flow.reservation && flow.reservation.trainerName;
    return assigned || (x ? x.fullName : "Expert à choisir");
  }

  function amountDue() {
    if (flow.reservation) return Number(flow.reservation.amountTtc || 0);
    return Number((flow.pack || {}).priceTtcMad || 0);
  }

  function packHeader(i) {
    const p = flow.pack || {};
    return '<div' + cc("pk-pack", i) + '>' +
      '<span class="pk-pack__icon" aria-hidden="true">' + (ICONS[p.code] || ICONS.CV) + "</span>" +
      "<div><h3>" + esc(p.label || (flow.reservation && flow.reservation.packLabel) || "Pack") + "</h3>" +
      "<p>" + esc([p.sessionCount ? p.sessionCount + (p.sessionCount > 1 ? " séances" : " séance") : "", p.durationWeeks ? p.durationWeeks + " sem." : "", "Prestation ponctuelle"].filter(Boolean).join(" · ")) + "</p></div>" +
      '<div class="pk-pack__price"><strong>' + esc(mad(amountDue())) + "</strong><span>TTC · paiement unique</span></div></div>";
  }

  function chosenDate(no) {
    const d = flow.dates && flow.dates[no];
    if (d && d.startsAt) return d.startsAt;
    const held = ((flow.reservation && flow.reservation.heldSessions) || []).find((h) => Number(h.no) === Number(no) && !h.expired);
    return held ? held.startsAt : null;
  }

  function chosenDatesList() {
    const count = Number((flow.proposed || {}).sessionCount || (flow.pack || {}).sessionCount || (flow.reservation && flow.reservation.sessionCount) || 0);
    const rows = [];
    for (let no = 1; no <= count; no++) {
      const at = chosenDate(no);
      rows.push("<div><dt>Séance " + no + "</dt><dd>" + (at ? esc(fmtWhen(at)) : '<span class="rc-muted">Date non choisie</span>') + "</dd></div>");
    }
    return rows.join("");
  }

  function pricePerSession() {
    const v = (flow.proposed && flow.proposed.pricePerSession != null) ? flow.proposed.pricePerSession
      : (flow.reservation && flow.reservation.pricePerSession != null) ? flow.reservation.pricePerSession : null;
    if (v != null) return Number(v);
    const count = Number((flow.proposed || {}).sessionCount || (flow.pack || {}).sessionCount || 1);
    return count > 0 ? Math.round((amountDue() / count) * 100) / 100 : amountDue();
  }

  function recapHtml(i) {
    const p = flow.pack || {};
    const count = Number((flow.proposed || {}).sessionCount || p.sessionCount || (flow.reservation && flow.reservation.sessionCount) || 1);
    const showDates = flow.step === 3 || flow.step === 5;
    return '<div' + cc("pk-recap", i) + '><h3>Récapitulatif</h3><dl>' +
      "<div><dt>Pack</dt><dd>" + esc(p.label || (flow.reservation && flow.reservation.packLabel) || "") + "</dd></div>" +
      "<div><dt>Expert</dt><dd class=\"pk-recap__xp\">" + (chosenExpert() ? avatarHtml(chosenExpert(), "pk-avatar pk-avatar--xs") : "") + "<span>" + esc(expertLabel()) +
        (chosenExpert() ? "<small>" + esc(specialtyOf(chosenExpert())) + "</small>" : "") + "</span></dd></div>" +
      (showDates ? chosenDatesList() : "") +
      (count > 1 ? "<div><dt>Prix par séance</dt><dd>" + esc(mad(pricePerSession())) + " (" + esc(mad(amountDue())) + " ÷ " + count + ")</dd></div>" : "") +
      '<div class="is-total"><dt>Total à payer</dt><dd>' + esc(mad(amountDue())) + " TTC</dd></div>" +
      (showDates ? '<div><dt>Règles</dt><dd>Dates fixes · un seul report par séance au plus tard 48 h avant, dans les créneaux libres de l’expert et dans la durée du pack · aucun remboursement, sauf si l’expert annule ou est absent (remboursement d’une séance = prix du pack ÷ ' + count + ", ou nouvelle date avec le même expert) · aucun changement d’expert après paiement.</dd></div>" : "") +
    "</dl></div>";
  }

  function charterHtml(i) {
    const txt = (flow.proposed && flow.proposed.charterText)
      || (flow.reservation && flow.reservation.charterText)
      || "J'ai compris que ces dates sont fixes, que je ne peux pas changer d'expert et qu'il n'y a pas de remboursement, sauf si l'expert annule.";
    return '<label class="pk-charter pk-c' + (flow.charter ? " is-checked" : "") + '" id="pk-charter-label" style="--i:' + i + '">' +
      '<input type="checkbox" id="pk-charter"' + (flow.charter ? " checked" : "") + " />" +
      "<span>" + esc(txt) + "</span></label>" +
      '<p class="pk-pay-lock" id="pk-pay-lock" role="status"></p>';
  }

  function errorHtml() {
    return '<p class="pk-error" id="pk-error" role="alert"' + (flow.error ? "" : " hidden") + ">" + esc(flow.error || "") + "</p>";
  }

  /* ---------------- choix de toutes les dates avant paiement ---------------- */

  function proposedKey() {
    return flow.reservation ? String(flow.reservation.id) + ":" + String(flow.trainerId || "") : "";
  }

  function dayKey(iso) {
    try {
      return new Intl.DateTimeFormat("en-CA", { timeZone: TZ, year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date(iso));
    } catch (_) { return String(iso || "").slice(0, 10); }
  }

  /** Charge les dates proposées par le serveur (récurrence hebdomadaire + créneaux par séance). */
  async function loadProposedDates() {
    if (!flow.reservation || !flow.reservation.id) return;
    const key = proposedKey();
    flow.proposedKey = key;
    flow.proposedError = "";
    if (!flow.proposed) flow.proposed = { loading: true };
    try {
      const p = await HireLinkAPI.api("/prep/reservations/" + flow.reservation.id + "/proposed-dates", { noDedupe: true });
      if (flow.proposedKey !== key) return;
      flow.proposed = p;
      flow.dates = {};
      const held = flow.reservation.heldSessions || [];
      held.forEach((h) => {
        if (h.startsAt && !h.expired) flow.dates[h.no] = { slotId: null, startsAt: h.startsAt };
      });
    } catch (err) {
      if (flow.proposedKey !== key) return;
      flow.proposed = null;
      flow.proposedError = err.message || "Dates indisponibles.";
    }
    if (flow.step === 3) renderFlow();
  }

  function startHoldTimer() {
    if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
    if (flow.step !== 3) return;
    flow.holdTimer = setInterval(() => {
      if (flow.step !== 3) { clearInterval(flow.holdTimer); flow.holdTimer = null; return; }
      const exp = flow.reservation && flow.reservation.holdExpiresAt;
      if (!exp) return;
      const left = new Date(exp).getTime() - Date.now();
      const el = $("pk-hold-countdown");
      if (el) el.textContent = left > 0
        ? Math.floor(left / 60000) + ":" + String(Math.floor((left % 60000) / 1000)).padStart(2, "0")
        : "expiré";
      if (left <= 0) {
        clearInterval(flow.holdTimer);
        flow.holdTimer = null;
        refreshReservation().then(() => renderFlow());
      }
    }, 1000);
  }

  async function refreshReservation() {
    const id = flow.reservation && flow.reservation.id;
    if (!id) return null;
    try {
      const r = await HireLinkAPI.api("/prep/reservations/" + id, { noDedupe: true });
      if (r && flow.reservation && flow.reservation.id === r.id) flow.reservation = r;
      return r;
    } catch (_) { return null; }
  }

  function holdState() {
    const r = flow.reservation || {};
    const issue = r.holdIssue || null;
    const allHeld = !!r.allSessionsHeld && !issue;
    const expires = r.holdExpiresAt || null;
    return { allHeld, issue, expires };
  }

  function sessionCountOf() {
    return Number((flow.proposed || {}).sessionCount || (flow.pack || {}).sessionCount
      || (flow.reservation && flow.reservation.sessionCount) || 1);
  }

  function allDatesChosen() {
    const count = sessionCountOf();
    for (let no = 1; no <= count; no++) {
      if (!flow.dates[no] || !flow.dates[no].startsAt) return false;
    }
    return true;
  }

  function cardFieldsReady() {
    if (amountDue() <= 0) return true;
    const pan = String(($("pp-pan") || {}).value || "").replace(/\D/g, "");
    const exp = String(($("pp-exp") || {}).value || "").replace(/\D/g, "");
    const cvc = String(($("pp-cvc") || {}).value || "").replace(/\D/g, "");
    const holder = String(($("pp-holder") || {}).value || "").trim();
    return pan.length >= 4 && exp.length === 4 && cvc.length >= 3 && !!holder;
  }

  function updatePayButton() {
    const holdBtn = $("pk-hold-btn");
    const btn = $("pp-go");
    const hs = holdState();
    const amount = amountDue();
    const lbl = $("pk-charter-label");
    if (lbl) lbl.classList.toggle("is-checked", flow.charter);
    const note = $("pk-pay-lock");
    if (holdBtn) {
      const readyHold = allDatesChosen();
      holdBtn.disabled = flow.busy || !readyHold;
      holdBtn.classList.toggle("is-ready", readyHold);
      holdBtn.setAttribute("title", readyHold ? "" : "Choisissez une date pour chaque séance");
      if (note) note.textContent = readyHold
        ? "Toutes les dates sont choisies : retenez-les pour débloquer le paiement."
        : "Choisissez une date pour chaque séance pour pouvoir les retenir.";
      return;
    }
    if (!btn) return;
    const cardOk = cardFieldsReady();
    const ready = hs.allHeld && flow.charter && cardOk;
    btn.disabled = flow.busy || !ready;
    btn.classList.toggle("is-ready", ready);
    btn.setAttribute("title", ready ? "" : "Complétez les étapes ci-dessus pour payer");
    const reasons = [];
    if (!hs.allHeld) reasons.push("Choisissez et retenez les dates de toutes les séances.");
    else {
      if (!flow.charter) reasons.push("Cochez la case d’engagement.");
      if (!cardOk) reasons.push("Renseignez les informations de carte (numéro, expiration, code de sécurité, titulaire).");
    }
    if (note) note.textContent = ready ? "" : reasons.join(" ");
    if (amount < 0) return;
  }

  function datesPickerHtml(i) {
    const p = flow.proposed || {};
    const pack = flow.pack || {};
    const count = Number(p.sessionCount || pack.sessionCount || 1);
    const options = Array.isArray(p.sessionOptions) ? p.sessionOptions : [];
    const byNo = {};
    options.forEach((o) => { byNo[o.no] = o; });
    const proposals = Array.isArray(p.proposals) ? p.proposals : [];
    const anySlot = options.some((o) => (o.slots || []).length);
    const allHaveSlots = options.length >= count && options.every((o) => (o.slots || []).length);
    if (!p.bookable || !anySlot || !allHaveSlots) {
      return '<div' + cc("pk-firstslot", i) + "><h3>Dates des " + count + " séances</h3>" +
        '<p class="pk-firstslot__empty">' + esc(p.unavailableReason ||
          "Aucun créneau libre de cet expert ne convient pour toutes les séances du pack. Vous ne pouvez pas payer : choisissez un autre expert ou activez une alerte.") + "</p>" +
        '<div class="pk-slotwait"><p>Si aucune date ne vous convient, ne payez pas : choisissez un autre expert ou laissez votre alerte.</p>' +
          '<button type="button" class="btn btn-soft btn-sm" data-wait="' + esc(String(pack.id || "")) + '"' +
          (flow.trainerId ? ' data-wait-trainer="' + esc(String(flow.trainerId)) + '"' : "") + ">Me prévenir dès qu’un créneau se libère</button></div>" +
        "</div>";
    }
    const proposalsHtml = proposals.length
      ? '<div class="pk-props"><h4>Propositions : une date par séance (même jour de la semaine)</h4>' +
        proposals.slice(0, 6).map((pr, k) => {
          const lines = (pr.sessions || []).map((s) => "S" + s.no + " : " + fmtWhen(s.startsAt, { dateStyle: "medium", timeStyle: "short" })).join(" · ");
          return '<button type="button" class="btn btn-soft btn-sm" data-proposal="' + k + '">Proposition ' + (k + 1) + " — " + esc(lines) + "</button>";
        }).join("") + "</div>"
      : '<p class="rc-muted">Aucune proposition hebdomadaire complète : choisissez chaque date ci-dessous.</p>';
    const selects = [];
    for (let no = 1; no <= count; no++) {
      const def = (byNo[no] || {});
      const slots = def.slots || [];
      const cur = flow.dates[no];
      const opts = [];
      let curListed = false;
      slots.forEach((s) => {
        const val = s.slotId != null ? "id:" + s.slotId : "at:" + s.startsAt;
        const on = !!cur && cur.startsAt && new Date(cur.startsAt).getTime() === new Date(s.startsAt).getTime();
        if (on) curListed = true;
        opts.push('<option value="' + esc(val) + '"' + (on ? " selected" : "") + ">" +
          esc(fmtWhen(s.startsAt, { dateStyle: "medium", timeStyle: "short" })) + "</option>");
      });
      if (cur && cur.startsAt && !curListed) {
        const val = cur.slotId != null ? "id:" + cur.slotId : "at:" + cur.startsAt;
        opts.unshift('<option value="' + esc(val) + '" selected>' +
          esc(fmtWhen(cur.startsAt, { dateStyle: "medium", timeStyle: "short" })) + " (retenue)</option>");
      }
      selects.push('<label class="pk-datepick"><span>Séance ' + no + (def.title ? " — " + esc(def.title) : "") + " (" + esc(String(def.minutes || pack.sessionMinutes || 60)) + " min)</span>" +
        '<select data-session-date="' + no + '"' + (slots.length ? "" : " disabled") + "><option value=\"\">" +
        (slots.length ? "Choisir une date…" : "Aucun créneau libre") + "</option>" + opts.join("") + "</select></label>");
    }
    const hs = holdState();
    if (hs.allHeld && !flow.editDates) {
      const heldRows = Array.isArray((flow.reservation || {}).heldSessions) ? flow.reservation.heldSessions : [];
      const rows = [];
      for (let no = 1; no <= count; no++) {
        const h = heldRows.find((x) => Number(x.no) === Number(no));
        const at = (h && h.startsAt) || chosenDate(no);
        rows.push("<div><dt>Séance " + no + " (" + esc(String((byNo[no] || {}).minutes || pack.sessionMinutes || 60)) + " min)</dt><dd>" +
          (at ? esc(fmtWhen(at)) : "—") + "</dd></div>");
      }
      return '<div' + cc("pk-firstslot", i) + "><h3>Vos dates sont retenues</h3>" +
        '<p class="pk-firstslot__held" aria-live="polite">✓ Dates retenues pour toutes les séances.' +
        (hs.expires ? ' Vous avez jusqu’à <b id="pk-hold-countdown"></b> pour payer (10 minutes).' : "") + "</p>" +
        '<dl class="pk-heldlist">' + rows.join("") + "</dl>" +
        '<button type="button" class="btn btn-soft btn-sm" data-flow="edit-dates">Modifier les dates</button>' +
        "</div>";
    }
    const editingHeld = hs.allHeld && flow.editDates;
    const heldHtml = !editingHeld && hs.issue
      ? '<p class="pk-firstslot__held is-expired" role="alert">' + esc(hs.issue) + "</p>" : "";
    return '<div' + cc("pk-firstslot", i) + "><h3>Choisissez les dates des " + count + " séances</h3>" +
      '<p class="pk-firstslot__hint">Toutes les dates doivent tenir dans la durée du pack (' + esc(String(p.durationWeeks || pack.durationWeeks || "")) + " semaines). " +
      "Elles seront retenues <b>" + esc(String(p.holdMinutes || 10)) + " minutes</b> le temps de régler.</p>" +
      (editingHeld ? '<p class="pk-firstslot__hint">Les dates actuellement retenues seront remplacées après validation.</p>' : "") +
      proposalsHtml +
      '<div class="pk-dategrid">' + selects.join("") + "</div>" +
      heldHtml +
      "</div>";
  }

  async function holdDates(btn) {
    if (flow.busy || !flow.reservation) return;
    const count = Number((flow.proposed || {}).sessionCount || (flow.pack || {}).sessionCount || 1);
    const sessions = [];
    for (let no = 1; no <= count; no++) {
      const d = flow.dates[no];
      if (!d) { showError("Choisissez une date pour la séance " + no + "."); return; }
      sessions.push({ sessionNo: no, slotId: d.slotId == null ? null : Number(d.slotId), startsAt: d.slotId == null ? d.startsAt : null });
    }
    setBusy(btn, "Retenue…");
    showError("");
    try {
      const r = await HireLinkAPI.api("/prep/reservations/" + flow.reservation.id + "/schedule", {
        method: "POST",
        body: { sessions: sessions, trainerId: flow.trainerId ? Number(flow.trainerId) : null }
      });
      flow.reservation = r;
      flow.charter = false;
      flow.editDates = false;
      flow.dates = {};
      if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
      setBusy(btn, "");
      renderFlow();
    } catch (err) {
      setBusy(btn, "");
      showError(err.message || "Ces dates n’ont pas pu être retenues. Choisissez-en d’autres.");
      await refreshReservation();
      updatePayButton();
    }
  }

  /** Fiche du service : ce que le candidat achète, avant toute saisie de carte. */
  function serviceSheetHtml(i) {
    const p = flow.pack || {};
    const sessions = Array.isArray(p.sessions) ? p.sessions : [];
    const docs = String(p.includedDocuments || "").split("·").map((s) => s.trim()).filter(Boolean);
    const plan = sessions.length
      ? '<ol class="pk-sheet__plan">' + sessions.map((s) =>
          "<li><span>" + esc(s.title || "Séance " + s.no) + "</span><small>" + esc((s.minutes || p.sessionMinutes || 60) + " min") + "</small></li>").join("") + "</ol>"
      : bulletsOf(p).length
        ? '<ul class="pk-sheet__bullets">' + bulletsOf(p).map((b) => "<li>" + esc(b) + "</li>").join("") + "</ul>"
        : '<p class="rc-muted">Le programme détaillé vous est communiqué par l’expert après sa réponse.</p>';
    return '<div' + cc("pk-sheet", i) + '>' +
      "<h3>Ce que vous réservez</h3>" +
      '<p class="pk-sheet__meta">' + esc([p.label || "", p.sessionCount + (p.sessionCount > 1 ? " séances" : " séance"), "fenêtre de " + p.durationWeeks + " sem."].filter(Boolean).join(" · ")) + "</p>" +
      plan +
      (docs.length ? '<h4>Documents remis</h4><ul class="pk-sheet__docs">' + docs.map((d) => "<li>" + esc(d) + "</li>").join("") + "</ul>" : "") +
      '<ul class="pk-sheet__facts">' +
        "<li>Le paiement débite le montant immédiatement : vos séances sont confirmées dès le règlement et votre facture est émise automatiquement.</li>" +
        "<li>Vous choisissez et retenez <b>toutes les dates des séances</b> avant de payer : " + esc(String(p.sessionCount || 1)) + " dates, retenues " + esc(String((flow.proposed || {}).holdMinutes || 10)) + " minutes le temps de régler.</li>" +
        "<li>Toutes les dates tiennent dans la durée du pack (" + esc(String(p.durationWeeks || "")) + " semaines).</li>" +
        "<li>Dates fixes : chaque séance peut être reportée <b>une seule fois</b>, au plus tard 48 h avant, dans les créneaux libres de l’expert et dans la durée du pack. Moins de 48 h avant ou absence = séance perdue, sans remboursement.</li>" +
        "<li><b>Aucun remboursement</b>, sauf si l’expert annule ou est absent : vous choisissez une nouvelle date avec le même expert ou le remboursement de cette séance (prix du pack ÷ " + esc(String(p.sessionCount || 1)) + ", commission incluse).</li>" +
        "<li>Aucun changement d’expert après paiement.</li>" +
      "</ul></div>";
  }

  function invoiceHtml(inv, i) {
    const r = flow.reservation || {};
    const brand = r.cardBrand || flow.cardBrand || "";
    const last4 = r.cardLast4 || flow.cardLast4 || "";
    const vat = inv.vatConfigured;
    return '<article' + cc("pk-invoice", i) + ' aria-label="Facture ' + esc(inv.number) + '">' +
      '<header class="pk-invoice__head"><span class="pk-invoice__brand"><img src="../assets/logo-hirelink-icon.png" alt="" />HireLink</span>' +
      '<span class="pk-invoice__num">Facture<strong>' + esc(inv.number) + "</strong>" + esc(fmtWhen(inv.paidAt || inv.issuedAt, { timeStyle: undefined, dateStyle: "long" })) + "</span></header>" +
      '<div class="pk-invoice__body"><dl>' +
        "<div><dt>Désignation</dt><dd>" + esc(inv.planLabel || r.packLabel || "") + "</dd></div>" +
        "<div><dt>Facturé à</dt><dd>" + esc(inv.debtorName || "") + "</dd></div>" +
        (r.trainerName ? "<div><dt>Expert</dt><dd>" + esc(r.trainerName) + "</dd></div>" : "") +
        (vat ? "<div><dt>Montant HT</dt><dd>" + esc(money2(inv.amountHt)) + "</dd></div><div><dt>TVA</dt><dd>" + esc(money2(inv.tva)) + "</dd></div>" : "") +
        "<div><dt>Moyen de paiement</dt><dd>" + (last4 ? esc((brand || "Carte") + " •••• " + last4) : "Carte bancaire") + "</dd></div>" +
        "<div><dt>Référence</dt><dd>" + esc(inv.transactionRef || r.paymentRef || "") + "</dd></div>" +
        '<div class="is-total"><dt>Total TTC</dt><dd><span class="pk-stamp">Payée</span>' + esc(money2(inv.amountTtc)) + "</dd></div>" +
      "</dl></div></article>";
  }

  function money2(n) {
    return Number(n || 0).toLocaleString("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + " MAD";
  }

  function timelineHtml(start) {
    const r = flow.reservation || {};
    const inv = flow.invoice;
    const paid = r.paymentStatus === "PAID";
    const sessions = Array.isArray(r.sessions) ? r.sessions : [];
    const heldList = (r.heldSessions || []).filter((h) => !h.expired);
    const scheduled = sessions.some((s) => !!s.startsAt) || !!r.scheduledAt || ["SCHEDULED", "IN_PROGRESS", "COMPLETED"].indexOf(r.status) >= 0;
    const held = !scheduled && heldList.length > 0;
    const items = [
      { s: "done", t: "Pack réservé", d: (r.packLabel || "") + " · demande n° " + (r.id || "") },
      {
        s: paid ? "done" : "next",
        t: paid ? "Paiement débité" : "À payer",
        d: paid
          ? mad(r.amountTtc) + " TTC" + (r.cardLast4 ? " · " + (r.cardBrand || "Carte") + " •••• " + r.cardLast4 : "")
          : "Aucun montant n’a encore été engagé."
      },
      {
        s: paid ? "done" : "next",
        t: paid ? "Facture émise" : "Facture",
        d: inv ? "N° " + inv.number + " · disponible dans Mes factures de packs"
          : "Émise automatiquement au paiement."
      },
      {
        s: paid && r.trainerName ? "done" : (paid ? "now" : "next"),
        t: r.trainerName ? "Expert attribué" : "Attribution de votre expert",
        d: r.trainerName ? r.trainerName + " vous accompagne."
          : "HireLink attribue l’expert le plus adapté au paiement."
      },
      {
        s: scheduled ? "done" : (held ? "now" : "next"),
        t: scheduled ? "Séances planifiées" : (held ? "Dates retenues" : "Choix des dates"),
        d: scheduled
          ? (sessions.length ? sessions.map((x) => "S" + x.no + " · " + (x.startsAt ? fmtWhen(x.startsAt) : "à définir")).join(" · ") : fmtWhen(r.scheduledAt))
          : held
            ? "Dates retenues le temps du paiement : " + heldList.map((h) => "S" + h.no + " · " + fmtWhen(h.startsAt)).join(" · ")
            : "Choisissez les dates des séances dans Mes demandes."
      }
    ];
    return '<ol class="pk-timeline">' + items.map((x, k) =>
      "<li" + cc("is-" + x.s, start + k) + '><span class="pk-tl-dot" aria-hidden="true">' + (x.s === "done" ? "✓" : String(k + 1)) + "</span>" +
      "<div><strong>" + esc(x.t) + "</strong><span>" + esc(x.d) + "</span></div></li>").join("") + "</ol>";
  }

  /** Étoiles d'une carte : moyenne réelle, ou 3/5 « Nouveau · 0 avis » tant qu'aucun avis n'est publié. */
  function cardStars(x) {
    const n = Number(x.ratingCount || 0);
    const v = n ? Number(x.ratingAverage != null ? x.ratingAverage : x.stars) : 3;
    const full = Math.round(v);
    return '<span class="pk-xstars" aria-label="' + esc(v.toLocaleString("fr-FR", { maximumFractionDigits: 1 })) + ' sur 5"><span aria-hidden="true">' +
      "★★★★★".slice(0, full) + '<i>' + "☆☆☆☆☆".slice(0, 5 - full) + "</i></span> " +
      (n ? "<b>" + esc(v.toLocaleString("fr-FR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })) + "</b> · " + n + " avis" : "<b>3/5</b> · Nouveau · 0 avis") + "</span>";
  }

  /** Étape 2 : grille des experts du pack ; un choix explicite est obligatoire. Un pack payant exige un expert
   *  nommé, car le paiement s'ouvre sur une première séance datée. */
  function expertGridHtml(list, start) {
    const sel = flow.expertPicked ? String(flow.trainerId || "") : null;
    const cards = list.map((x, k) => {
      const on = sel === String(x.id);
      const full = x.full === true;
      const next = (x.nextSlots || [])[0];
      const nextAt = next && (next.start || next.startsAt);
      return '<div role="radio" tabindex="0" aria-checked="' + on + '"' + cc("pk-xcard" + (on ? " is-on" : "") + (full ? " is-full" : ""), start + 1 + k) +
        (full ? ' aria-disabled="true" aria-label="' + esc(x.fullName) + " — complet\"" : ' data-pick="' + x.id + '" aria-label="' + esc(x.fullName) + '"') + ">" +
        '<span class="pk-xcard__check" aria-hidden="true">✓</span>' +
        (x.topPick && !full ? '<em class="pk-xcard__tag">Recommandé</em>' : "") +
        (full ? '<em class="pk-xcard__tag pk-xcard__tag--busy">Complet</em>' : x.availability === "BUSY" ? '<em class="pk-xcard__tag pk-xcard__tag--busy">Agenda chargé</em>' : "") +
        avatarHtml(x, "pk-avatar pk-avatar--lg") +
        "<strong>" + esc(x.fullName) + "</strong>" +
        '<span class="pk-xcard__spec">' + esc(specialtyOf(x)) + "</span>" +
        cardStars(x) +
        (full ? '<span class="pk-xcard__slot">Plafond atteint : ' + esc(String(x.activePacks || 0)) + " / " + esc(String(x.maxActivePacks || 10)) + " candidats simultanés</span>" : "") +
        (full ? '<button type="button" class="pk-xcard__wait" data-wait="' + esc(String((flow.pack || {}).id || "")) + '" data-wait-trainer="' + x.id + '">Me prévenir quand une place se libère</button>' : "") +
        (nextAt ? '<span class="pk-xcard__slot">Prochaine dispo : ' + esc(fmtWhen(nextAt, { dateStyle: "medium", timeStyle: "short" })) + "</span>" : "") +
        '<span class="pk-xcard__meta">' + esc([x.yearsExperience ? x.yearsExperience + " ans d’expérience" : "", (x.languages || []).map((l) => l.label).slice(0, 3).join(", "), x.effectiveLeadTimeHours && Number(x.effectiveLeadTimeHours) > Number((flow.pack || {}).leadTimeHours || 0) ? "préavis " + x.effectiveLeadTimeHours + " h" : ""].filter(Boolean).join(" · ")) + "</span>" +
        '<button type="button" class="pk-xcard__profile" data-profile="' + x.id + '">Voir le profil</button>' +
        '<span class="pk-xcard__hover" aria-hidden="true"><span data-profile="' + x.id + '">Voir le profil</span></span>' +
      "</div>";
    }).join("");
    const allFull = list.length > 0 && list.every((x) => x.full === true);
    return '<div' + cc("pk-xgrid", start) + ' role="radiogroup" aria-label="Choisir votre expert">' + cards + "</div>" +
      (list.length
        ? (allFull ? '<p' + cc("pk-experts__none", start + 1) + ">Tous les experts de ce pack sont complets : l’achat reste fermé tant qu’une place n’est pas libre. Laissez votre alerte pour être prévenu.</p>" : "")
        : '<p' + cc("pk-experts__none", start + 1) + ">Aucun expert n’est encore inscrit sur ce pack : il ne peut pas être acheté pour l’instant. Laissez votre alerte pour être prévenu dès qu’un expert l’ouvre.</p>");
  }

  function pickExpert(id) {
    if (!id) return;
    flow.trainerId = String(id);
    flow.expertPicked = true;
    document.querySelectorAll("#prep-flow-body [data-pick]").forEach((b) => {
      const on = String(b.getAttribute("data-pick")) === String(id);
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-checked", String(on));
    });
    const go = $("pk-to-pay");
    if (go) { go.disabled = false; go.classList.add("is-ready"); }
    const hint = $("pk-pick-hint");
    if (hint) hint.innerHTML = "Expert choisi : <b>" + esc((chosenExpert() || {}).fullName || "") + "</b>";
  }

  /* ---------------- fiche expert (fenêtre au-dessus de la page, précédent / suivant) ---------------- */
  const xpCache = {};
  const xp = { ids: [], idx: 0, mode: "flow" };
  function xpData(id) {
    if (!xpCache[id]) xpCache[id] = HireLinkAPI.api("/prep/experts/" + id, { noDedupe: true }).catch((err) => { delete xpCache[id]; throw err; });
    return xpCache[id];
  }
  function xpBody(x) {
    const RT = window.HireLinkRichText;
    const rv = x.reviews || {};
    const n = Number(rv.count || x.ratingCount || 0);
    const block = (t, html) => (html ? '<section class="pk-xp__block"><h3>' + esc(t) + "</h3>" + html + "</section>" : "");
    const chips = (arr) => (arr && arr.length ? '<div class="pk-xp__chips">' + arr.map((v) => "<span>" + esc(v) + "</span>").join("") + "</div>" : "");
    const st = (k) => "★★★★★".slice(0, k) + "☆☆☆☆☆".slice(0, 5 - k);
    const slots = (x.nextSlots || []).slice(0, 4);
    return '<div class="pk-xp__head">' + avatarHtml(x, "pk-avatar pk-avatar--xl") + "<div>" +
        '<h2 id="pk-xp-name">' + esc(x.fullName) + "</h2>" +
        (x.headline ? '<p class="pk-xp__headline">' + esc(x.headline) + "</p>" : "") +
        "<p>" + cardStars({ ratingCount: n, ratingAverage: rv.average != null ? rv.average : x.ratingAverage }) + "</p>" +
        '<p class="pk-xp__facts">' + [x.yearsExperience ? x.yearsExperience + " ans d’expérience" : "", x.mainSectorLabel || "", (x.secondarySectorLabels || []).join(", ")].filter(Boolean).map(esc).join(" · ") + "</p>" +
        (x.availability === "BUSY" ? '<span class="pk-xcard__tag pk-xcard__tag--busy">Agenda chargé · délais plus longs</span>' : "") +
      "</div></div>" +
      block("Présentation", x.bio ? '<div class="rt">' + RT.render(x.bio) + "</div>" : "") +
      block("Compétences", (x.skills || []).length ? '<ul class="pk-xp__skills">' + x.skills.map((k) => "<li><span>" + esc(k.name) + '</span><span class="pk-xp__lvl" aria-label="niveau ' + k.level + ' sur 5">' + st(Number(k.level || 0)) + "</span></li>").join("") + "</ul>" : "") +
      block("Parcours professionnel", x.experience ? '<div class="rt">' + RT.render(x.experience) + "</div>" : "") +
      block("Formations", (x.education || []).length ? "<ul>" + x.education.map((v) => "<li>" + esc(v) + "</li>").join("") + "</ul>" : "") +
      block("Diplômes et certifications", (x.certifications || []).length ? "<ul>" + x.certifications.map((v) => "<li>" + esc(v) + "</li>").join("") + "</ul>" : "") +
      block("Langues", chips((x.languages || []).map((l) => l.label + (l.level ? " · " + (l.level === "NATIF" ? "langue maternelle" : l.level) : "")))) +
      block("Centres d’intérêt", chips(x.interests || [])) +
      block("Accompagnement", chips(x.deliveryMethods || [])) +
      block("Packs et tarifs", (x.packs || []).length ? '<ul class="pk-xp__packs">' + x.packs.map((pk) => "<li><span>" + esc(pk.label) + "</span><b>" + esc(mad(pk.priceTtcMad)) + " TTC</b></li>").join("") + "</ul>" : "") +
      block("Prochaines disponibilités", slots.length ? chips(slots.map((v) => fmtWhen(v.start || v.startsAt, { dateStyle: "medium", timeStyle: "short" }))) : "") +
      block("Avis des candidats" + (n ? " (" + n + ")" : ""), (rv.items || []).length ? '<ul class="pk-xp__reviews">' + rv.items.map((r) =>
          '<li><div class="pk-xp__rvhead"><span class="pk-xstars">' + st(Number(r.stars || 0)) + "</span><time>" + esc(fmtWhen(r.createdAt, { dateStyle: "long", timeStyle: undefined })) + "</time></div>" +
          (r.comment ? "<p>" + esc(r.comment) + "</p>" : "") + "<small>" + esc(r.author || "Candidat") + (r.packLabel ? " · " + esc(r.packLabel) : "") + "</small>" +
          (r.expertReply ? '<p class="pk-xp__reply"><b>Réponse de l’expert :</b> ' + esc(r.expertReply) + "</p>" : "") + "</li>").join("") + "</ul>"
        : '<p class="pk-xp__muted">Nouveau sur HireLink : pas encore d’avis. Note de départ 3/5 en attendant les premiers retours.</p>');
  }
  function ensureXp() {
    let el = $("pk-xp");
    if (el) return el;
    document.body.insertAdjacentHTML("beforeend",
      '<div class="pk-xp" id="pk-xp" role="dialog" aria-modal="true" aria-labelledby="pk-xp-name" hidden><div class="pk-xp__card">' +
        '<header class="pk-xp__bar"><button type="button" class="pk-xp__nav" data-xp="prev" aria-label="Expert précédent">‹</button>' +
        '<span class="pk-xp__count" id="pk-xp-count"></span><button type="button" class="pk-xp__nav" data-xp="next" aria-label="Expert suivant">›</button>' +
        '<button type="button" class="pk-xp__close" data-xp="close" aria-label="Fermer">✕</button></header>' +
        '<div class="pk-xp__body" id="pk-xp-body"></div>' +
        '<footer class="pk-xp__foot"><button type="button" class="pk-btn pk-btn-ghost" data-xp="close">Fermer</button><button type="button" class="pk-btn pk-btn-primary" data-xp="choose" id="pk-xp-choose">Choisir cet expert</button></footer>' +
      "</div></div>");
    el = $("pk-xp");
    el.addEventListener("click", (e) => {
      if (e.target === el) return closeXp();
      const b = e.target.closest("[data-xp]");
      if (!b) return;
      const a = b.getAttribute("data-xp");
      if (a === "close") closeXp();
      if (a === "prev") showXp(xp.idx - 1, "prev");
      if (a === "next") showXp(xp.idx + 1, "next");
      if (a === "choose") chooseFromXp();
    });
    el.addEventListener("keydown", (e) => {
      if (e.key === "ArrowLeft") { e.preventDefault(); showXp(xp.idx - 1, "prev"); }
      if (e.key === "ArrowRight") { e.preventDefault(); showXp(xp.idx + 1, "next"); }
      if (e.key === "Escape") { e.stopPropagation(); closeXp(); }
    });
    return el;
  }
  async function showXp(i, dir) {
    if (!xp.ids.length) return;
    xp.idx = (i + xp.ids.length) % xp.ids.length;
    const id = xp.ids[xp.idx];
    const body = $("pk-xp-body");
    $("pk-xp-count").textContent = (xp.idx + 1) + " / " + xp.ids.length;
    document.querySelectorAll("#pk-xp .pk-xp__nav").forEach((b) => { b.disabled = xp.ids.length < 2; });
    const chosen = xp.mode === "flow" && flow.expertPicked && String(flow.trainerId || "") === String(id);
    const btn = $("pk-xp-choose");
    btn.textContent = xp.mode === "flow" ? (chosen ? "✓ Expert choisi" : "Choisir cet expert") : "Réserver avec cet expert";
    btn.classList.toggle("is-chosen", chosen);
    body.classList.remove("is-next", "is-prev");
    body.setAttribute("aria-busy", "true");
    try {
      const x = await xpData(id);
      if (xp.ids[xp.idx] !== id) return;
      body.innerHTML = xpBody(x);
      void body.offsetWidth;
      if (dir) body.classList.add(dir === "next" ? "is-next" : "is-prev");
      body.scrollTop = 0;
      paintPhotos(body);
    } catch (err) {
      body.innerHTML = '<p class="pk-xp__muted">' + esc(err.message || "Profil indisponible.") + "</p>";
    }
    body.removeAttribute("aria-busy");
  }
  function openXp(ids, id, mode) {
    xp.ids = ids.map(String);
    xp.mode = mode || "flow";
    const el = ensureXp();
    el.hidden = false;
    showXp(Math.max(0, xp.ids.indexOf(String(id))));
    setTimeout(() => { const c = el.querySelector(".pk-xp__close"); if (c) c.focus(); }, 30);
  }
  function closeXp() {
    const el = $("pk-xp");
    if (el && !el.hidden) el.hidden = true;
  }
  async function chooseFromXp() {
    const id = xp.ids[xp.idx];
    if (xp.mode === "flow") {
      pickExpert(id);
      closeXp();
      const card = document.querySelector('#prep-flow-body [data-pick="' + id + '"]');
      if (card) { card.scrollIntoView({ block: "nearest", behavior: "smooth" }); card.classList.add("is-flash"); setTimeout(() => card.classList.remove("is-flash"), 900); }
      return;
    }
    closeXp();
    const x = await xpData(id).catch(() => null);
    const want = ($("prep-ex-pack") || {}).value;
    const pk = x && ((x.packs || []).find((p) => p.code === want) || (x.packs || [])[0]);
    if (pk) startReserve(pk.id, id);
  }

  async function loadPackExperts(pack) {
    if (!pack || !pack.code) return null;
    try {
      const list = await HireLinkAPI.api("/prep/experts?pack=" + encodeURIComponent(pack.code), { noDedupe: true });
      return Array.isArray(list) ? list : null;
    } catch (_) { return null; }
  }

  function renderFlow(dir) {
    const title = $("prep-flow-title");
    const body = $("prep-flow-body");
    const actions = $("prep-flow-actions");
    const p = flow.pack || {};
    body.classList.toggle("pk-back", dir === "back");
    if (flow.step === 1) {
      title.innerHTML = "Votre pack";
      const feats = bulletsOf(p).slice(0, 6);
      body.innerHTML =
        '<p' + cc("pk-lead", 0) + ">Vérifiez le pack choisi et ajoutez une note pour l’expert. Vous choisirez ensuite votre expert.</p>" +
        packHeader(1) +
        (feats.length ? '<ul class="pk-feats">' + feats.map((b, k) => "<li" + c(2 + k) + ">" + esc(b) + "</li>").join("") + "</ul>" : "") +
        '<div class="rc-form">' +
          "<div" + cc("rc-field is-full", 4) + "><label for='prep-note'>Note pour l’expert (optionnel)</label>" +
          "<textarea id='prep-note' rows='3' maxlength='1000' placeholder='Poste visé, points à travailler, contraintes…'>" + esc(flow.note) + "</textarea></div>" +
        "</div>" + errorHtml();
      actions.innerHTML =
        '<button type="button" class="pk-btn pk-btn-ghost pk-c" style="--i:5" data-flow="cancel">Annuler</button>' +
        '<span class="pk-grow"><button type="button" class="pk-btn pk-btn-primary pk-c" style="--i:6" data-flow="toExpert">Choisir mon expert <span aria-hidden="true">→</span></button></span>';
    } else if (flow.step === 2) {
      title.innerHTML = "Choisissez votre expert";
      const list = flow.packExperts || expertsForPack(p.id);
      const canProceed = !!flow.trainerId;
      body.innerHTML =
        '<p' + cc("pk-lead", 0) + ">" + (list.length ? list.length + (list.length > 1 ? " experts validés proposent" : " expert validé propose") + " le pack « " + esc(p.label || "") + " ». Ouvrez un profil pour en savoir plus, puis choisissez votre expert." : "Aucun expert n’est disponible pour ce pack pour l’instant.") +
          (p.leadTimeHours ? " Les disponibilités de chaque expert tiennent compte de son préavis, au moins " + esc(String(p.leadTimeHours)) + " h." : "") + "</p>" +
        expertGridHtml(list, 1) +
        '<p class="pk-pick-hint pk-c" style="--i:' + (2 + list.length) + '" id="pk-pick-hint" aria-live="polite">' + (flow.trainerId ? "Expert choisi : <b>" + esc((chosenExpert() || {}).fullName || "") + "</b>" : list.length ? "Sélectionnez un expert pour voir ses créneaux disponibles à l’étape suivante." : "Laissez votre alerte pour être prévenu dès qu’un expert ouvre ce pack.") + "</p>" +
        errorHtml();
      actions.innerHTML =
        '<button type="button" class="pk-btn pk-btn-ghost pk-c" style="--i:6" data-flow="to1">← Pack</button>' +
        '<span class="pk-grow"><button type="button" class="pk-btn pk-btn-primary pk-c' + (canProceed ? " is-ready" : "") + '" style="--i:7" data-flow="toPay" id="pk-to-pay"' + (canProceed ? "" : " disabled") + ">" +
        "Choisir les dates" + ' <span aria-hidden="true">→</span></button></span>';
    } else if (flow.step === 3 && flow.failed) {
      title.innerHTML = "Paiement refusé";
      body.innerHTML = '<div class="pk-success"><div class="pk-fail-mark" aria-hidden="true">!</div>' +
        "<h3" + c(1) + ">Le paiement n’a pas abouti</h3><p" + c(2) + ">Aucun montant n’a été débité. Les dates retenues ont été libérées : choisissez à nouveau vos dates pour réessayer.</p></div>" +
        recapHtml(3);
      actions.innerHTML =
        '<button type="button" class="pk-btn pk-btn-ghost pk-c" style="--i:4" data-flow="done">Fermer</button>' +
        '<span class="pk-grow"><button type="button" class="pk-btn pk-btn-primary pk-c" style="--i:5" data-flow="retry">Choisir à nouveau mes dates</button></span>';
    } else if (flow.step === 3) {
      const amount = amountDue();
      const key = proposedKey();
      if (!flow.proposed && !flow.proposedError && flow.proposedKey !== key) loadProposedDates();
      const hs = holdState();
      const editingDates = !hs.allHeld || flow.editDates;
      const draft = flow.cardDraft || {};
      ["pp-pan", "pp-exp", "pp-cvc", "pp-holder"].forEach((id) => { const el = $(id); if (el) draft[id] = el.value; });
      flow.cardDraft = draft;
      let datesBlock;
      if (!flow.proposed) {
        datesBlock = flow.proposedError
          ? '<div' + cc("pk-firstslot", 1) + '><p class="pk-error" role="alert">' + esc(flow.proposedError) + '</p><button type="button" class="btn btn-soft btn-sm" data-flow="reload-proposed">Réessayer</button></div>'
          : '<div' + cc("pk-firstslot", 1) + '><p class="rc-muted">Chargement des disponibilités de l’expert…</p></div>';
      } else {
        datesBlock = datesPickerHtml(1);
      }
      if (editingDates) {
        title.innerHTML = "Choisissez vos dates";
        body.innerHTML =
          '<p' + cc("pk-lead", 0) + ">Choisissez une date pour chacune des " + esc(String(sessionCountOf())) +
          " séances, puis retenez-les. Le paiement s’affiche une fois les dates retenues.</p>" +
          datesBlock + recapHtml(2) +
          '<p class="pk-pay-lock" id="pk-pay-lock" role="status"></p>' +
          errorHtml();
        const updating = hs.allHeld && flow.editDates;
        actions.innerHTML =
          '<button type="button" class="pk-btn pk-btn-ghost pk-c" style="--i:6" data-flow="to2">← Expert</button>' +
          '<span class="pk-grow"><button type="button" class="pk-btn pk-btn-primary pk-c' + (allDatesChosen() ? " is-ready" : "") +
          '" style="--i:8" data-flow="hold" id="pk-hold-btn">' +
          (updating ? "Mettre à jour ces dates (10 min)" : "Retenir ces dates (10 min)") + "</button></span>";
      } else {
        title.innerHTML = '<span class="pk-title-icon">' + CARD_ICON + "</span>Paiement et confirmation";
        body.innerHTML =
          '<p' + cc("pk-lead", 0) + ">Vos dates sont retenues. Cochez l’engagement, renseignez votre carte, puis payez : le montant est <strong>débité immédiatement</strong>, les séances sont confirmées et votre facture émise.</p>" +
          datesBlock + recapHtml(2) +
          charterHtml(3) +
          '<div class="pk-card" aria-label="Paiement par carte">' +
            '<label' + cc("pk-field", 4) + "><span>Numéro de carte</span><div class='pk-input-wrap'>" +
              "<input type='text' id='pp-pan' class='has-brands' name='cc-number' inputmode='numeric' autocomplete='cc-number' maxlength='23' placeholder='XXXX XXXX XXXX XXXX' />" +
              "<span class='pk-brands' id='pp-brands' aria-hidden='true'>" + LOGOS + "</span></div></label>" +
            '<div' + cc("pk-row", 5) + ">" +
              "<label class='pk-field'><span>Date d’expiration</span><input type='text' id='pp-exp' name='cc-exp' inputmode='numeric' autocomplete='cc-exp' maxlength='7' placeholder='MM / AA' /></label>" +
              "<label class='pk-field'><span>Code de sécurité</span><input type='password' id='pp-cvc' name='cc-csc' inputmode='numeric' autocomplete='cc-csc' maxlength='4' placeholder='CVC' /></label>" +
            "</div>" +
            '<label' + cc("pk-field", 6) + "><span>Titulaire</span><input type='text' id='pp-holder' name='cc-name' autocomplete='cc-name' maxlength='80' placeholder='Nom sur la carte' value='" + esc(flow.cardHolder || "") + "' /></label>" +
          "</div>" +
          '<p' + cc("pk-accepted", 7) + ">" + LOCK + "Paiement sécurisé · les données de carte ne sont jamais conservées par HireLink.</p>" +
          errorHtml();
        Object.keys(draft).forEach((id) => { const el = $(id); if (el) el.value = draft[id]; if (id === "pp-holder" && el && !el.value) el.value = flow.cardHolder || ""; });
        const payLabel = LOCK + "Payer " + esc(mad(amount));
        actions.innerHTML =
          '<button type="button" class="pk-btn pk-btn-ghost pk-c" style="--i:6" data-flow="to2">← Expert</button>' +
          '<span class="pk-grow"><button type="button" class="pk-btn pk-btn-primary pk-c" style="--i:8" data-flow="pay" id="pp-go" disabled>' +
          payLabel + "</button></span>";
      }
      setFlowStep(flow.step);
      startHoldTimer();
      updatePayButton();
      paintPhotos(body);
      saveFlow();
      const panel = document.querySelector(".prep-flow__panel");
      if (panel) panel.scrollTop = 0;
      return;
    } else if (flow.step === 4) {
      const r = flow.reservation || {};
      title.innerHTML = "Votre facture";
      body.innerHTML =
        '<div class="pk-success"><div class="pk-success-mark">' + CHECK + "</div>" +
        "<h3" + c(1) + ">Séance confirmée</h3>" +
        "<p" + c(2) + ">Le montant a été débité et votre facture a été générée automatiquement.</p>" +
        "<p" + c(3) + ">" + ((r.sessions || []).length
          ? "Vos " + r.sessions.length + " séances sont fixées : " + r.sessions.map((x) => "<strong>S" + x.no + " · " + esc(x.startsAt ? fmtWhen(x.startsAt) : "à définir") + "</strong>").join(" · ") +
            (r.packEndsAt ? " · Fin du pack : " + esc(fmtWhen(r.packEndsAt)) : "") + "."
          : (r.scheduledAt ? "Votre 1<sup>re</sup> séance est fixée au <strong>" + esc(fmtWhen(r.scheduledAt)) + "</strong>." : "Choisissez maintenant les dates de vos séances dans Mes demandes.")) +
          " Chaque séance peut être reportée une seule fois, au plus tard 48 h avant, depuis « Mes demandes → Mes séances »." + "</p></div>" +
        (flow.invoice ? invoiceHtml(flow.invoice, 4) : '<p class="pk-pending" id="pk-inv-pending">Préparation de la facture…</p>');
      actions.innerHTML =
        '<button type="button" class="pk-btn pk-btn-outline pk-c" style="--i:5" data-flow="pdf"' + (flow.invoice ? "" : " disabled") + ">Télécharger la facture (PDF)</button>" +
        '<span class="pk-grow"><button type="button" class="pk-btn pk-btn-primary pk-c" style="--i:6" data-flow="to5">Continuer <span aria-hidden="true">→</span></button></span>';
    } else {
      title.innerHTML = "Votre pack est actif";
      body.innerHTML =
        '<p' + cc("pk-lead", 0) + ">Suivez chaque étape jusqu’à votre séance. Une notification vous prévient à chaque avancée.</p>" +
        (chosenExpert() || (flow.reservation && flow.reservation.trainerName) ? '<div' + cc("pk-xpline", 1) + ">" + (chosenExpert() ? avatarHtml(chosenExpert(), "pk-avatar") : "") +
          "<div><span>Votre expert</span><strong>" + esc(expertLabel()) + "</strong>" + (chosenExpert() ? "<small>" + esc(specialtyOf(chosenExpert())) + "</small>" : "") + "</div></div>" : "") +
        timelineHtml(2) +
        '<p' + cc("pk-active-box", 6) + ">Le pack « " + esc((flow.reservation && flow.reservation.packLabel) || "") + " » apparaît désormais en haut de votre espace.</p>";
      const r = flow.reservation || {};
      const canPlan = r.paymentStatus === "PAID" && OPEN.indexOf(r.status) >= 0;
      actions.innerHTML =
        '<button type="button" class="pk-btn pk-btn-ghost pk-c" style="--i:7" data-flow="to4">← Facture</button>' +
        '<span class="pk-grow">' +
        (canPlan ? '<button type="button" class="pk-btn pk-btn-outline pk-c" style="--i:8" data-flow="plan">Mes séances</button>' : "") +
        '<button type="button" class="pk-btn pk-btn-primary pk-c" style="--i:9" data-flow="done">Terminer</button></span>';
    }
    setFlowStep(flow.step);
    paintPhotos(body);
    saveFlow();
    const panel = document.querySelector(".prep-flow__panel");
    if (panel) panel.scrollTop = 0;
  }

  function showError(msg) {
    flow.error = msg || "";
    const el = $("pk-error");
    if (!el) return;
    el.hidden = !flow.error;
    el.textContent = flow.error;
    if (flow.error) { el.style.animation = "none"; void el.offsetWidth; el.style.animation = ""; }
  }

  function setBusy(btn, label) {
    flow.busy = !!label;
    document.querySelectorAll("#prep-flow-actions button").forEach((b) => { b.disabled = !!label; });
    if (btn && label) {
      if (!btn.dataset.label) btn.dataset.label = btn.innerHTML;
      btn.innerHTML = '<span class="pk-spin" aria-hidden="true"></span>' + esc(label);
    }
    if (btn && !label && btn.dataset.label) {
      btn.innerHTML = btn.dataset.label;
      delete btn.dataset.label;
    }
  }

  async function startReserve(packId, trainerId) {
    const packs = window.__prepPacks || [];
    const pack = packs.find((x) => String(x.id) === String(packId));
    if (!pack) {
      App.toast("Pack introuvable", "", "danger");
      return;
    }
    if (activePackIds().indexOf(String(packId)) >= 0) {
      App.toast("Pack déjà en cours", "Terminez vos séances avant de racheter « " + pack.label + " ».", "info");
      scrollToMine();
      return;
    }
    flow.pack = pack;
    flow.reservation = null;
    flow.invoice = null;
    flow.note = "";
    flow.error = "";
    flow.failed = false;
    flow.payKey = null;
    flow.trainerId = trainerId || null;
    flow.expertPicked = !!trainerId;
    flow.step = 1;
    flow.packExperts = null;
    flow.proposed = null;
    flow.proposedKey = "";
    flow.proposedError = "";
    flow.dates = {};
    flow.charter = false;
    flow.editDates = false;
    flow.cardDraft = null;
    if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
    const xs = await loadPackExperts(pack);
    flow.packExperts = xs;
    const pre = xs.find((x) => String(x.id) === String(trainerId));
    if (pre && pre.full) { flow.trainerId = null; flow.expertPicked = false; }
    openFlow();
    renderFlow();
  }

  /** Étape 2 → 3 : crée la demande (non payée) ou réutilise celle en cours si le pack et l'expert sont inchangés. */
  async function toPayment(btn) {
    if ($("prep-note")) flow.note = ($("prep-note").value || "").trim().slice(0, 1000);
    if (!flow.trainerId) {
      showError("Choisissez un expert : ses disponibilités s’affichent ensuite pour choisir toutes les dates.");
      return;
    }
    const r = flow.reservation;
    const same = r && (r.paymentStatus === "UNPAID" || r.paymentStatus === "FAILED") && r.status === "PENDING" &&
      String(r.packId) === String(flow.pack.id) && String(r.trainerId || "") === String(flow.trainerId || "");
    if (same) {
      flow.step = 3;
      flow.error = "";
      flow.failed = false;
      flow.proposed = null;
      flow.proposedKey = "";
      flow.proposedError = "";
      flow.editDates = false;
      renderFlow();
      return;
    }
    setBusy(btn, "Préparation…");
    try {
      if (r && r.paymentStatus === "UNPAID" && r.status === "PENDING") {
        // Expert changé après un retour : l'ancienne demande non payée est annulée, sans laisser de doublon.
        await HireLinkAPI.api("/prep/reservations/" + r.id + "/cancel", { method: "POST", body: {} }).catch(() => null);
      }
      const created = await HireLinkAPI.api("/prep/reservations", {
        method: "POST",
        body: { packId: Number(flow.pack.id), note: flow.note, trainerId: Number(flow.trainerId) }
      });
      flow.reservation = created;
      flow.payKey = null;
      flow.error = "";
      flow.failed = false;
      flow.proposed = null;
      flow.proposedKey = "";
      flow.proposedError = "";
      flow.dates = {};
      flow.charter = false;
      flow.editDates = false;
      flow.cardDraft = null;
      setBusy(btn, "");
      flow.step = 3;
      renderFlow();
      loadMine();
    } catch (err) {
      setBusy(btn, "");
      showError(err.message || "Le pack n’a pas pu être enregistré. Réessayez.");
    }
  }

  document.addEventListener("input", (e) => {
    const t = e.target;
    if (!t || !t.id) return;
    if (t.id === "pp-pan") {
      // Toute saisie est acceptée : simple mise en forme par groupes de 4, sans contrôle du numéro.
      t.value = t.value.replace(/\D/g, "").slice(0, 19).replace(/(\d{4})(?=\d)/g, "$1 ").trim();
      const b = $("pp-brands");
      if (b) {
        const d = t.value.charAt(0);
        b.classList.toggle("is-visa", d === "4");
        b.classList.toggle("is-mc", d === "5" || d === "2");
      }
    }
    if (t.id === "pp-exp") { const d = t.value.replace(/\D/g, "").slice(0, 4); t.value = d.length <= 2 ? d : d.slice(0, 2) + " / " + d.slice(2); }
    if (t.id === "pp-cvc") t.value = t.value.replace(/\D/g, "").slice(0, 4);
    if (t.id.indexOf("pp-") === 0) {
      if (flow.error) showError("");
      if (flow.step === 3) updatePayButton();
    }
  });

  document.addEventListener("change", (e) => {
    const t = e.target;
    if (!t) return;
    if (t.id === "prep-note") { flow.note = (t.value || "").trim().slice(0, 1000); return; }
    if (t.id === "pk-charter") { flow.charter = !!t.checked; updatePayButton(); return; }
    const selNo = t.getAttribute && t.getAttribute("data-session-date");
    if (selNo) {
      const no = Number(selNo);
      const v = t.value || "";
      if (!v) { delete flow.dates[no]; }
      else if (v.indexOf("id:") === 0) {
        const slotId = Number(v.slice(3));
        const p = flow.proposed || {};
        const def = (p.sessionOptions || []).find((o) => Number(o.no) === no) || { slots: [] };
        const opt = (def.slots || []).find((s) => String(s.slotId) === String(slotId));
        flow.dates[no] = { slotId: slotId, startsAt: opt ? opt.startsAt : null };
      } else if (v.indexOf("at:") === 0) {
        flow.dates[no] = { slotId: null, startsAt: v.slice(3) };
      }
      renderFlow();
    }
  });

  function brandOf(digits) {
    const d = (digits || "").charAt(0);
    if (!digits) return "";
    if (d === "4") return "Visa";
    if (d === "5" || d === "2") return "Mastercard";
    if (d === "3") return "American Express";
    return "Carte";
  }

  async function findInvoice(ref, tries) {
    for (let k = 0; k < (tries || 1); k++) {
      try {
        const page = await HireLinkAPI.api("/billing/invoices?scope=mine&type=PACK&size=200", { noDedupe: true });
        const inv = ((page && page.rows) || []).find((x) => ref && x.transactionRef === ref);
        if (inv) return inv;
      } catch (_) { /* nouvel essai */ }
      if (k + 1 < (tries || 1)) await wait(700);
    }
    return null;
  }

  async function payCurrent(btn) {
    if (!flow.reservation || flow.busy) return;
    const amount = amountDue();
    // Le débit n'a lieu qu'avec les dates de toutes les séances retenues et la case d'engagement cochée.
    const hs = holdState();
    if (!hs.allHeld) {
      showError(hs.issue || "Choisissez et retenez les dates de toutes les séances avant de payer.");
      await refreshReservation();
      renderFlow();
      return;
    }
    if (!flow.charter) {
      const txt = (flow.proposed && flow.proposed.charterText) || (flow.reservation && flow.reservation.charterText) ||
        "J'ai compris que ces dates sont fixes, que je ne peux pas changer d'expert et qu'il n'y a pas de remboursement, sauf si l'expert annule.";
      showError("Cochez la case : « " + txt + " »");
      return;
    }
    if (!cardFieldsReady()) {
      showError("Renseignez le numéro de carte, la date d’expiration, le code de sécurité et le titulaire pour payer.");
      updatePayButton();
      return;
    }
    const digits = String(($("pp-pan") || {}).value || "").replace(/\D/g, "");
    // Seuls les 4 derniers chiffres et la marque partent vers le serveur ; le numéro complet et le CVC ne quittent jamais la page.
    flow.cardLast4 = amount > 0 ? digits.slice(-4) : "";
    flow.cardBrand = amount > 0 ? brandOf(digits) : "";
    flow.cardHolder = String(($("pp-holder") || {}).value || "").trim();
    if (!flow.payKey) flow.payKey = uuid();
    showError("");
    setBusy(btn, amount > 0 ? "Paiement en cours…" : "Activation…");
    const started = Date.now();
    try {
      const r = await HireLinkAPI.api("/prep/reservations/" + flow.reservation.id + "/pay", {
        method: "POST",
        body: { scenario: "SUCCESS", idempotencyKey: flow.payKey, charterAccepted: true, cardLast4: flow.cardLast4 || "", cardBrand: flow.cardBrand || "" }
      });
      await wait(Math.max(0, 1100 - (Date.now() - started)));
      flow.reservation = r;
      setBusy(btn, "");
      if (r.paymentStatus !== "PAID") {
        flow.failed = true;
        flow.payKey = null;
        if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
        renderFlow();
        loadMine();
        return;
      }
      flow.failed = false;
      flow.payKey = null;
      flow.editDates = false;
      flow.cardDraft = null;
      if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
      flow.invoice = await findInvoice(r.paymentRef, 3);
      flow.step = 4;
      renderFlow();
      loadMine();
      loadInvoices(r.paymentRef);
      refreshPackBadge();
    } catch (err) {
      setBusy(btn, "");
      // La clé est conservée : un nouvel essai après une coupure ne peut pas débiter deux fois.
      const m = String((err && err.message) || "").trim();
      showError((m ? m + (/[.!?…]$/.test(m) ? " " : ". ") : "") + "Vérifiez votre connexion puis réessayez.");
      await refreshReservation();
      updatePayButton();
    }
  }

  async function openAt(r, step) {
    const packs = window.__prepPacks || [];
    flow.pack = packs.find((p) => String(p.id) === String(r.packId)) || { id: r.packId, label: r.packLabel, priceTtcMad: r.amountTtc, code: r.packCode };
    flow.reservation = r;
    flow.note = r.candidateNote || "";
    flow.trainerId = r.trainerId || null;
    flow.expertPicked = !!r.trainerId;
    flow.error = "";
    flow.failed = r.paymentStatus === "FAILED";
    flow.payKey = null;
    flow.invoice = null;
    flow.proposed = null;
    flow.proposedKey = "";
    flow.proposedError = "";
    flow.dates = {};
    flow.charter = false;
    flow.editDates = false;
    flow.cardDraft = null;
    if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
    flow.step = step;
    flow.packExperts = await loadPackExperts(flow.pack);
    if (step >= 4 && r.paymentStatus === "PAID") flow.invoice = await findInvoice(r.paymentRef, 1);
    openFlow();
    renderFlow();
  }

  async function payFromList(id) {
    const rows = await HireLinkAPI.api("/prep/reservations", { noDedupe: true });
    const r = (rows || []).find((x) => String(x.id) === String(id));
    if (!r) return;
    const settled = r.paymentStatus === "PAID";
    await openAt(r, settled ? 4 : 3);
  }

  /** Après un paiement refusé : le serveur a libéré les créneaux retenus, on revient à l'étape 3 avec l'état réel. */
  async function retryPayment() {
    flow.failed = false;
    flow.error = "";
    flow.step = 3;
    flow.proposed = null;
    flow.proposedKey = "";
    flow.proposedError = "";
    flow.dates = {};
    flow.charter = false;
    flow.editDates = false;
    flow.cardDraft = null;
    if (flow.holdTimer) { clearInterval(flow.holdTimer); flow.holdTimer = null; }
    const id = flow.reservation && flow.reservation.id;
    if (id) {
      try {
        const rows = await HireLinkAPI.api("/prep/reservations", { noDedupe: true });
        const r = (rows || []).find((x) => String(x.id) === String(id));
        if (r) flow.reservation = r;
      } catch (_) { /* le formulaire reste utilisable avec l'état connu */ }
    }
    renderFlow();
  }

  /** Reprise après actualisation : la demande en cours est rouverte à la bonne étape. */
  async function resumeFlow() {
    let saved = null;
    try { saved = JSON.parse(sessionStorage.getItem(FLOW_KEY) || "null"); } catch (_) { saved = null; }
    if (!saved || !saved.rid) return;
    const r = mine.find((x) => String(x.id) === String(saved.rid));
    if (!r || r.status === "CANCELLED") { clearFlow(); return; }
    // Ancien parcours en 4 étapes (sans « Expert ») : les numéros sont décalés d'un cran.
    const step = (Number(saved.step) || 3) + (saved.v === 5 ? 0 : 1);
    if (r.paymentStatus === "PAID") await openAt(r, Math.min(5, Math.max(4, step)));
    else await openAt(r, 3);
    App.toast("Pack repris", "Vous reprenez là où vous vous étiez arrêté.", "ok");
  }

  /* ---------------- factures des packs : même composant filtrable que les paramètres ---------------- */
  let invoicePanel = null;

  function loadInvoices(highlightRef) {
    const host = $("prep-invoices");
    if (!host || !window.HireLinkInvoices) return;
    if (invoicePanel) {
      invoicePanel.then((api) => api && api.setHighlight(highlightRef));
      return;
    }
    invoicePanel = HireLinkInvoices.mount(host, "mine", {
      type: "PACK",
      highlightRef: highlightRef || "",
      emptyText: "Aucune facture de pack pour l’instant. Elle apparaît ici dès le paiement.",
      searchHint: "N° de facture, nom du pack…",
    });
  }

  function invoicePdf(id, number, mode) {
    return HireLinkInvoices.pdf(id, mode, number).catch((err) => {
      App.toast("Facture", err.message || "PDF indisponible.", "danger");
    });
  }

  function refreshPackBadge() {
    if (App.refreshPackBadge) App.refreshPackBadge();
  }

  async function cancelReservation(id) {
    const ok = await HireLink.openModal({
      title: "Annuler cette demande ?",
      description: "La demande n’a pas encore été payée : l’annulation la clôture et libère le créneau éventuellement retenu, aucun débit n’a lieu. Une fois le montant débité, l’annulation passe par le support.",
      confirmLabel: "Annuler la demande"
    });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/prep/reservations/" + id + "/cancel", { method: "POST", body: {} });
      App.toast("Demande annulée", "Aucun montant n’a été débité.", "ok");
      await loadMine();
    } catch (err) {
      App.toast("Annulation impossible", err.message || "", "danger");
    }
  }

  $("prep-packs").addEventListener("click", (e) => {
    const owned = e.target.closest("[data-see-mine]");
    if (owned) { scrollToMine(); return; }
    const b = e.target.closest("[data-reserve]");
    if (b) startReserve(b.getAttribute("data-reserve"), b.getAttribute("data-expert"));
  });
  if ($("prep-ex-pack")) $("prep-ex-pack").addEventListener("change", loadExperts);
  if ($("prep-ex-sort")) $("prep-ex-sort").addEventListener("change", loadExperts);
  if ($("prep-experts")) $("prep-experts").addEventListener("click", (e) => {
    const prof = e.target.closest("[data-expert-profile]");
    if (prof) { openXp(experts.map((x) => x.id), prof.getAttribute("data-expert-profile"), "browse"); return; }
    const b = e.target.closest("[data-reserve]");
    if (b) startReserve(b.getAttribute("data-reserve"), b.getAttribute("data-expert"));
  });
  $("prep-mine").addEventListener("click", (e) => {
    const pay = e.target.closest("[data-pay]");
    if (pay) { payFromList(pay.getAttribute("data-pay")); return; }
    const track = e.target.closest("[data-track]");
    if (track) { payFromList(track.getAttribute("data-track")); return; }
    const c = e.target.closest("[data-cancel]");
    if (c) { cancelReservation(c.getAttribute("data-cancel")); return; }
    const plan = e.target.closest("[data-plan]");
    if (plan) { openDetail("plan", plan.getAttribute("data-plan")); return; }
    const rate = e.target.closest("[data-rate]");
    if (rate) { openDetail("rate", rate.getAttribute("data-rate")); return; }
  });
  $("prep-detail-close").addEventListener("click", closeDetail);
  $("prep-detail-body").addEventListener("click", (e) => {
    if (e.target.closest("[data-close-panel]")) { detail.panel = null; loadPlanning(); return; }
    const resched = e.target.closest("[data-resched]");
    if (resched) { openMove(resched.getAttribute("data-resched"), "RESCHEDULE"); return; }
    const rebook = e.target.closest("[data-rebook]");
    if (rebook) { openMove(rebook.getAttribute("data-rebook"), "REBOOK"); return; }
    const refund = e.target.closest("[data-refund]");
    if (refund) { refundSession(Number(refund.getAttribute("data-refund"))); return; }
    const report = e.target.closest("[data-report]");
    if (report) { openDetailPanel("report", report.getAttribute("data-report")); return; }
    const move = e.target.closest("[data-confirm-move]");
    if (move) { confirmMove(move, Number(move.getAttribute("data-confirm-move")), move.getAttribute("data-move-mode")); return; }
  });
  $("prep-detail-body").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target;
    if (f.id === "prep-report-form") {
      const no = f.getAttribute("data-session");
      const type = f.elements.type.value;
      const note = (f.elements.note.value || "").trim();
      try {
        await HireLinkAPI.api("/prep/reservations/" + detail.id + "/sessions/" + no + "/report", { method: "POST", body: { type: type, note: note } });
        App.toast("Signalement envoyé", "L’expert n’est pas payé pour cette séance : choisissez une nouvelle date ou un remboursement.", "ok");
        detail.panel = null;
        await loadMine();
        await loadPlanning();
      } catch (err) { App.toast("Signalement", err.message || "Envoi impossible.", "danger"); }
      return;
    }
    if (f.id === "prep-rate-form") {
      const picked = f.querySelector('input[name="stars"]:checked');
      try {
        await HireLinkAPI.api("/prep/reservations/" + detail.id + "/rating", {
          method: "POST",
          body: { stars: Number(picked ? picked.value : 0), comment: f.elements.comment.value.trim() },
        });
        App.toast("Merci", "Votre avis a été envoyé.", "ok");
        closeDetail();
        loadMine();
        loadPacks();
      } catch (err) {
        App.toast("Avis", err.message || "Envoi impossible.", "danger");
      }
      return;
    }
  });
  if ($("prep-waitlist")) $("prep-waitlist").addEventListener("click", (e) => {
    const off = e.target.closest("[data-wait-off]");
    if (off) { leaveWaitlist(off.getAttribute("data-wait-off")); return; }
    const res = e.target.closest("[data-wait-reserve]");
    if (res) {
      const w = waitlist.find((x) => String(x.id) === String(res.getAttribute("data-wait-reserve")));
      if (w) startReserve(w.packId, w.trainerId);
    }
  });
  if ($("prep-refresh")) $("prep-refresh").addEventListener("click", () => { loadPacks(); loadMine(); loadInvoices(); loadWaitlist(); App.refreshPackBadge && App.refreshPackBadge(); if (detail.kind === "plan") loadPlanning(); });

  $("prep-flow-body").addEventListener("click", (e) => {
    const waitBtn = e.target.closest("[data-wait]");
    if (waitBtn) {
      e.stopPropagation();
      subscribeWaitlist(waitBtn.getAttribute("data-wait"), waitBtn.getAttribute("data-wait-trainer"), waitBtn);
      return;
    }
    const prof = e.target.closest("[data-profile]");
    if (prof) {
      e.stopPropagation();
      const list = flow.packExperts || expertsForPack((flow.pack || {}).id);
      openXp(list.map((x) => x.id), prof.getAttribute("data-profile"), "flow");
      return;
    }
    const holdBtn = e.target.closest('[data-flow="hold"]');
    if (holdBtn) { holdDates(holdBtn); return; }
    const editDatesBtn = e.target.closest('[data-flow="edit-dates"]');
    if (editDatesBtn) {
      const held = ((flow.reservation && flow.reservation.heldSessions) || []);
      flow.dates = {};
      for (let no = 1; no <= sessionCountOf(); no++) {
        const h = held.find((x) => Number(x.no) === Number(no));
        const at = (h && h.startsAt) || chosenDate(no);
        if (at) {
          const opt = ((flow.proposed || {}).sessionOptions || [])
            .flatMap((o) => (o.slots || [])).find((s) => new Date(s.startsAt).getTime() === new Date(at).getTime());
          flow.dates[no] = { slotId: opt && opt.slotId != null ? opt.slotId : (h && h.slotId != null ? h.slotId : null), startsAt: at };
        }
      }
      flow.editDates = true;
      flow.charter = false;
      renderFlow();
      return;
    }
    const propBtn = e.target.closest("[data-proposal]");
    if (propBtn) {
      const p = flow.proposed || {};
      const prop = (p.proposals || [])[Number(propBtn.getAttribute("data-proposal"))];
      if (prop) {
        flow.dates = {};
        (prop.sessions || []).forEach((s) => { flow.dates[s.no] = { slotId: s.slotId == null ? null : s.slotId, startsAt: s.startsAt }; });
        flow.charter = false;
        renderFlow();
      }
      return;
    }
    const b = e.target.closest("[data-pick]");
    if (b) pickExpert(b.getAttribute("data-pick"));
  });
  $("prep-flow-body").addEventListener("keydown", (e) => {
    const b = e.target.closest && e.target.closest("[data-pick]");
    if (b && e.target === b && (e.key === "Enter" || e.key === " ")) { e.preventDefault(); pickExpert(b.getAttribute("data-pick")); }
  });
  $("prep-flow-close").addEventListener("click", closeFlow);
  $("prep-flow").addEventListener("click", (e) => { if (e.target.id === "prep-flow") closeFlow(); });
  $("prep-flow-actions").addEventListener("click", (e) => {
    const b = e.target.closest("[data-flow]");
    if (!b || b.disabled || flow.busy) return;
    const act = b.getAttribute("data-flow");
    if (act === "cancel" || act === "done") {
      closeFlow();
      return;
    }
    if (act === "hold") { holdDates(b); return; }
    if (act === "edit-dates") {
      const held = ((flow.reservation && flow.reservation.heldSessions) || []);
      flow.dates = {};
      for (let no = 1; no <= sessionCountOf(); no++) {
        const h = held.find((x) => Number(x.no) === Number(no));
        const at = (h && h.startsAt) || chosenDate(no);
        if (at) {
          const opt = ((flow.proposed || {}).sessionOptions || [])
            .flatMap((o) => (o.slots || [])).find((s) => new Date(s.startsAt).getTime() === new Date(at).getTime());
          flow.dates[no] = { slotId: opt && opt.slotId != null ? opt.slotId : (h && h.slotId != null ? h.slotId : null), startsAt: at };
        }
      }
      flow.editDates = true;
      flow.charter = false;
      renderFlow();
      return;
    }
    if (act === "to1") { flow.error = ""; flow.failed = false; flow.step = 1; renderFlow("back"); return; }
    if (act === "toExpert") { if ($("prep-note")) flow.note = ($("prep-note").value || "").trim().slice(0, 1000); flow.error = ""; flow.step = 2; renderFlow(); return; }
    if (act === "to2") { flow.error = ""; flow.failed = false; flow.step = 2; renderFlow("back"); return; }
    if (act === "toPay") { toPayment(b); return; }
    if (act === "reload-proposed") { flow.proposed = null; flow.proposedError = ""; flow.proposedKey = ""; renderFlow(); return; }
    if (act === "retry") { retryPayment(); return; }
    if (act === "pay") { payCurrent(b); return; }
    if (act === "pdf" && flow.invoice) { invoicePdf(flow.invoice.id, flow.invoice.number, "download"); return; }
    if (act === "to4") { flow.step = 4; renderFlow("back"); return; }
    if (act === "to5") { flow.step = 5; renderFlow(); return; }
    if (act === "plan") { const id = flow.reservation && flow.reservation.id; closeFlow(); if (id) openDetail("plan", id); }
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && $("pk-xp") && !$("pk-xp").hidden) { closeXp(); return; }
    if (e.key === "Escape" && !$("prep-flow").hidden) closeFlow();
  });

  loadInvoices();
  Promise.all([loadPacks(), loadMine(), loadWaitlist()]).then(resumeFlow).catch(() => {});
})();
