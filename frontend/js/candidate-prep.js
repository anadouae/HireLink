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
  const PAY_FR = { UNPAID: "Non payé", PAID: "Payé", FAILED: "Échec" };

  const ICONS = {
    CV: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M7 3h7l5 5v13a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z"/><path d="M14 3v5h5"/><path d="M8 13h8M8 17h6"/></svg>',
    ENTRETIEN: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5h16v10H9l-5 4z"/><path d="M8 9h8M8 12h5"/></svg>',
    COMPLET: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4l2 4 5 .6-3.6 3.2.9 4.7L12 14.8 7.7 16.5l.9-4.7L5 8.6 10 8z"/></svg>'
  };
  const TZ = "Africa/Casablanca";
  const OPEN = ["CONFIRMED", "SCHEDULED", "IN_PROGRESS"];

  const flow = { step: 1, pack: null, reservation: null, note: "" };
  const detail = { id: null, kind: null, lastMsg: 0, timer: null };
  let experts = [];
  let mine = [];

  function mad(n) {
    return Math.round(Number(n || 0)).toLocaleString("fr-FR") + " MAD";
  }

  function uuid() {
    return "prep-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 10);
  }

  function fmtWhen(iso, opts) {
    if (!iso) return "";
    const d = new Date(iso);
    if (isNaN(d.getTime())) return String(iso);
    return d.toLocaleString("fr-FR", Object.assign({ timeZone: TZ, dateStyle: "medium", timeStyle: "short" }, opts || {}));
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

  function expertCount(packId) {
    return experts.filter((x) => (x.packIds || []).indexOf(packId) >= 0).length;
  }

  function packCard(p) {
    const bullets = bulletsOf(p).map((b) => "<li>" + esc(b) + "</li>").join("");
    const n = expertCount(p.id);
    return (
      '<article class="prep-pack">' +
        '<div class="prep-pack__top">' +
          '<span class="prep-pack__icon" aria-hidden="true">' + (ICONS[p.code] || ICONS.CV) + "</span>" +
          '<strong class="prep-pack__price">' + esc(mad(p.priceTtcMad)) + "</strong>" +
        "</div>" +
        "<h2>" + esc(p.label) + "</h2>" +
        '<div class="prep-pack__meta">' +
          '<span class="prep-badge">' + (n ? n + (n > 1 ? " experts disponibles" : " expert disponible") : "Experts bientôt disponibles") + "</span>" +
          '<span class="prep-pill">Hors abonnement</span>' +
        "</div>" +
        '<p class="prep-pack__desc">' + esc(p.description || "") + "</p>" +
        (bullets ? '<ul class="prep-pack__list">' + bullets + "</ul>" : "") +
        '<button type="button" class="btn btn-primary" data-reserve="' + p.id + '">Réserver</button>' +
      "</article>"
    );
  }

  async function expertPhoto(x) {
    try {
      const res = await HireLinkAPI.authFetch("/prep/experts/" + x.id + "/photo");
      if (!res.ok) return;
      const img = document.querySelector('[data-expert-photo="' + x.id + '"]');
      if (img) img.innerHTML = '<img src="' + URL.createObjectURL(await res.blob()) + '" alt="" />';
    } catch (_) { /* initiales conservées */ }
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
        '<div class="prep-expert__head"><span class="prep-expert__avatar" data-expert-photo="' + x.id + '">' + esc(x.initials || "") + "</span>" +
        "<div><h3>" + esc(x.fullName) + '</h3><p class="rc-muted">' + esc((x.packLabels || []).join(" · ")) + "</p>" +
        (x.ratingCount ? '<p class="prep-expert__rating">★ ' + esc(Number(x.ratingAverage).toLocaleString("fr-FR", { maximumFractionDigits: 1 })) +
          " / 5 · " + esc(String(x.ratingCount)) + " avis</p>" : "") + "</div></div>" +
        (x.bio ? '<p class="prep-expert__bio">' + esc(x.bio) + "</p>" : "") +
        '<div class="prep-expert__tags">' + (x.deliveryMethods || []).map((d) => '<span class="prep-pill">' + esc(d) + "</span>").join("") + "</div>" +
      "</article>").join("");
    experts.filter((x) => x.hasPhoto).forEach(expertPhoto);
  }

  async function loadPacks() {
    const box = $("prep-packs");
    box.innerHTML = '<p class="rc-muted">Chargement des packs…</p>';
    try {
      const [packs, list] = await Promise.all([
        HireLinkAPI.api("/prep/packs"),
        HireLinkAPI.api("/prep/experts").catch(() => []),
      ]);
      experts = Array.isArray(list) ? list : [];
      window.__prepPacks = packs;
      paintExperts();
      if (!packs.length) {
        box.innerHTML = emptyHtml("Aucun pack actif pour le moment. Réessayez plus tard.");
        return;
      }
      box.innerHTML = packs.map(packCard).join("");
    } catch (err) {
      box.innerHTML = emptyHtml(err.message || "Impossible de charger les packs.");
    }
  }

  function expertCell(r) {
    if (!r.trainerName) return r.paymentStatus === "PAID" ? '<span class="rc-muted">Attribution en cours</span>' : "—";
    let html = esc(r.trainerName);
    if (!r.trainerAccepted) return html + '<div class="rc-muted">En attente de confirmation de l’expert</div>';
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
      mine = Array.isArray(rows) ? rows : [];
      if (!mine.length) {
        body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">Aucune demande pour l’instant. Réservez un pack ci-dessus.</td></tr>';
        return;
      }
      body.innerHTML = mine.map((r) => {
        const canPay = r.paymentStatus !== "PAID" && r.status !== "CANCELLED" && r.status !== "COMPLETED";
        const canCancel = r.paymentStatus === "UNPAID" && r.status === "PENDING";
        const live = r.paymentStatus === "PAID" && r.trainerAccepted;
        const actions = [];
        if (canPay) actions.push('<button type="button" class="btn btn-soft btn-sm" data-pay="' + r.id + '">Payer</button>');
        if (live && OPEN.indexOf(r.status) >= 0) actions.push('<button type="button" class="btn btn-primary btn-sm" data-plan="' + r.id + '">' + (r.scheduledAt ? "Planning" : "Planifier") + "</button>");
        if (live && r.status !== "CANCELLED") actions.push('<button type="button" class="btn btn-soft btn-sm" data-msg="' + r.id + '">Messages</button>');
        if (canCancel) actions.push('<button type="button" class="btn btn-ghost btn-sm" data-cancel="' + r.id + '">Annuler</button>');
        if (r.canRate) actions.push('<button type="button" class="btn btn-primary btn-sm" data-rate="' + r.id + '">Donner mon avis</button>');
        else if (r.ratingStars) actions.push('<span class="rc-muted">Votre note : ' + esc(String(r.ratingStars)) + " / 5</span>");
        if (!actions.length) actions.push("—");
        return "<tr>" +
          "<td><strong>" + esc(r.packLabel) + "</strong></td>" +
          '<td><span class="prep-status">' + esc(STATUS_FR[r.status] || r.status) + "</span></td>" +
          "<td>" + esc(PAY_FR[r.paymentStatus] || r.paymentStatus) + "</td>" +
          "<td>" + expertCell(r) + "</td>" +
          "<td>" + esc(mad(r.amountTtc)) + "</td>" +
          '<td class="prep-actions">' + actions.join("") + "</td></tr>";
      }).join("");
      if (detail.id && !mine.some((r) => r.id === detail.id)) closeDetail();
    } catch (err) {
      body.innerHTML = '<tr><td colspan="6" class="adm-empty-cell">' + esc(err.message || "Erreur") + "</td></tr>";
    }
  }

  /* ---------------- planning et messagerie d'une demande ---------------- */
  function stopPoll() {
    if (detail.timer) clearInterval(detail.timer);
    detail.timer = null;
  }

  function closeDetail() {
    stopPoll();
    detail.id = null;
    detail.kind = null;
    $("prep-detail").hidden = true;
  }

  function openDetail(kind, id) {
    stopPoll();
    detail.kind = kind;
    detail.id = Number(id);
    detail.lastMsg = 0;
    const r = mine.find((x) => x.id === detail.id) || {};
    $("prep-detail").hidden = false;
    $("prep-detail-title").textContent = (kind === "plan" ? "Planning · " : kind === "rate" ? "Votre avis · " : "Messages · ") + (r.packLabel || "Pack");
    $("prep-detail-sub").textContent = r.trainerName ? "Avec " + r.trainerName : "";
    $("prep-detail-body").innerHTML = '<p class="rc-muted">Chargement…</p>';
    $("prep-detail").scrollIntoView({ behavior: "smooth", block: "start" });
    if (kind === "plan") loadPlanning();
    else if (kind === "rate") paintRating();
    else openMessages(r);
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

  function slotItem(s, label) {
    return '<li><span>' + esc(range(s.startsAt, s.endsAt)) + '</span><button type="button" class="btn btn-' + (label === "match" ? "primary" : "soft") + ' btn-sm" data-book="' + s.id + '">Réserver ce créneau</button></li>';
  }

  async function loadPlanning() {
    const box = $("prep-detail-body");
    const id = detail.id;
    try {
      const p = await HireLinkAPI.api("/prep/reservations/" + id + "/planning", { noDedupe: true });
      if (detail.id !== id || detail.kind !== "plan") return;
      if (!p.expertReady) {
        box.innerHTML = emptyHtml("Votre expert doit d’abord confirmer la demande. Vous serez prévenu par notification.");
        return;
      }
      const avail = (p.availabilities || []).map((a) =>
        '<li><span>' + esc(range(a.startsAt, a.endsAt)) + '</span><button type="button" class="btn btn-ghost btn-sm" data-unavail="' + a.id + '">Retirer</button></li>').join("");
      const matching = (p.matching || []).map((s) => slotItem(s, "match")).join("");
      const others = (p.otherSlots || []).map((s) => slotItem(s, "other")).join("");
      const locked = p.scheduledAt && !p.canReschedule;
      box.innerHTML =
        (p.scheduledAt
          ? '<div class="prep-booked"><strong>Séance réservée le ' + esc(fmtWhen(p.scheduledAt)) + "</strong>" +
            (p.canReschedule
              ? '<p class="rc-muted">Vous pouvez libérer ce créneau jusqu’à 24 h avant la séance.</p><button type="button" class="btn btn-ghost btn-sm" data-release="1">Libérer ce créneau</button>'
              : '<p class="rc-muted">La séance a lieu dans moins de 24 h : le créneau ne peut plus être modifié.</p>') + "</div>"
          : "") +
        (locked ? "" :
          '<div class="prep-plan">' +
            '<div><h3>1. Vos disponibilités</h3><p class="rc-muted">Heure du Maroc. Indiquez les plages où vous êtes libre.</p>' +
              '<form class="prep-availform" id="prep-avail-form">' +
                '<label>Date <input type="date" name="day" required /></label>' +
                '<label>De <input type="time" name="start" required step="900" /></label>' +
                '<label>À <input type="time" name="end" required step="900" /></label>' +
                '<button type="submit" class="btn btn-soft btn-sm">Ajouter</button></form>' +
              (avail ? '<ul class="prep-slotlist">' + avail + "</ul>" : '<p class="rc-muted">Aucune disponibilité indiquée.</p>') + "</div>" +
            '<div><h3>2. Créneaux communs</h3>' +
              (matching ? '<ul class="prep-slotlist is-match">' + matching + "</ul>"
                : '<p class="rc-muted">' + (avail ? "Aucun créneau de l’expert dans vos disponibilités pour l’instant." : "Ajoutez vos disponibilités pour voir les créneaux communs.") + "</p>") +
              (others ? '<h3>Autres créneaux de l’expert</h3><ul class="prep-slotlist">' + others + "</ul>" : "") +
            "</div>" +
          "</div>");
    } catch (err) {
      box.innerHTML = emptyHtml(err.message || "Planning indisponible.");
    }
  }

  async function planAction(path, method, body, okMsg) {
    try {
      await HireLinkAPI.api("/prep/reservations/" + detail.id + path, { method, body });
      if (okMsg) App.toast("Planning", okMsg, "ok");
      await loadPlanning();
      if (path === "/book" || path === "/release") loadMine();
    } catch (err) {
      App.toast("Planning", err.message || "Action impossible.", "danger");
      if (path === "/book") loadPlanning();
    }
  }

  function openMessages(r) {
    const box = $("prep-detail-body");
    const contact = [];
    if ((r.trainerDelivery || []).length) contact.push("Accompagnement : " + esc(r.trainerDelivery.join(", ")));
    if (r.trainerEmail) contact.push('Contact : <a href="mailto:' + esc(r.trainerEmail) + '">' + esc(r.trainerEmail) + "</a>");
    box.innerHTML = (contact.length ? '<p class="rc-muted">' + contact.join(" · ") + "</p>" : "") +
      '<div class="prep-msgs" id="prep-msgs" aria-live="polite"></div>' +
      '<form class="prep-compose" id="prep-compose"><textarea name="body" rows="2" maxlength="2000" required placeholder="Votre message à l’expert"></textarea>' +
      '<button type="submit" class="btn btn-primary">Envoyer</button></form>';
    pullMessages();
    detail.timer = setInterval(pullMessages, 15000);
  }

  async function pullMessages() {
    if (!detail.id || detail.kind !== "msg" || document.hidden) return;
    const id = detail.id;
    try {
      const data = await HireLinkAPI.api("/prep/reservations/" + id + "/messages?after=" + detail.lastMsg, { noDedupe: true });
      const box = $("prep-msgs");
      if (detail.id !== id || !box) return;
      const items = (data && data.items) || [];
      if (!detail.lastMsg && !items.length) box.innerHTML = emptyHtml("Aucun message pour le moment.");
      if (items.length) {
        if (!detail.lastMsg) box.innerHTML = "";
        box.insertAdjacentHTML("beforeend", items.map((m) =>
          '<div class="prep-bubble' + (m.mine ? " is-mine" : "") + '"><p>' + esc(m.body) + "</p><time>" + esc(fmtWhen(m.createdAt)) + "</time></div>").join(""));
        detail.lastMsg = items[items.length - 1].id;
        box.scrollTop = box.scrollHeight;
      }
    } catch (err) {
      stopPoll();
      const box = $("prep-msgs");
      if (box) box.innerHTML = emptyHtml(err.message || "Messagerie indisponible.");
    }
  }

  function setFlowStep(step) {
    flow.step = step;
    const steps = $("prep-flow-steps");
    if (steps) {
      steps.querySelectorAll("[data-step]").forEach((li) => {
        li.classList.toggle("is-on", Number(li.getAttribute("data-step")) <= step);
      });
    }
  }

  function openFlow() {
    const root = $("prep-flow");
    root.hidden = false;
    document.body.style.overflow = "hidden";
    const close = $("prep-flow-close");
    if (close) close.focus();
  }

  function closeFlow() {
    $("prep-flow").hidden = true;
    document.body.style.overflow = "";
    flow.step = 1;
    flow.pack = null;
    flow.reservation = null;
    flow.note = "";
  }

  function recapHtml() {
    const p = flow.pack || {};
    return '<div class="prep-flow__recap"><strong>' + esc(p.label || "Pack") + "</strong>" +
      "<span>" + esc(mad(p.priceTtcMad)) + " TTC · hors abonnement</span></div>";
  }

  function renderFlow() {
    const title = $("prep-flow-title");
    const body = $("prep-flow-body");
    const actions = $("prep-flow-actions");
    const p = flow.pack || {};
    if (flow.step === 1) {
      title.textContent = "Précisez votre besoin";
      body.innerHTML = recapHtml() +
        '<div class="rc-form"><div class="rc-field is-full"><label for="prep-note">Note pour l’expert (optionnel)</label>' +
        '<textarea id="prep-note" rows="3" maxlength="1000" placeholder="Précisez votre besoin…">' +
        esc(flow.note) + "</textarea></div>" +
        "<p class='rc-muted'>Aucun document CV n’est joint automatiquement.</p></div>";
      actions.innerHTML =
        '<button type="button" class="btn btn-soft" data-flow="cancel">Annuler</button>' +
        '<button type="button" class="btn btn-primary" data-flow="to2">Continuer</button>';
    } else if (flow.step === 2) {
      title.textContent = "Confirmez votre réservation";
      body.innerHTML = recapHtml() +
        (flow.note ? "<p>Note : " + esc(flow.note) + "</p>" : "<p class='rc-muted'>Aucune note particulière.</p>") +
        "<p>En confirmant, votre demande est enregistrée. Vous pourrez régler à l’étape suivante ou plus tard depuis Mes demandes.</p>";
      actions.innerHTML =
        '<button type="button" class="btn btn-soft" data-flow="to1">Retour</button>' +
        '<button type="button" class="btn btn-primary" data-flow="reserve">Confirmer la réservation</button>';
    } else if (flow.step === 3) {
      title.textContent = "Paiement";
      const amount = flow.reservation ? flow.reservation.amountTtc : p.priceTtcMad;
      body.innerHTML = recapHtml() +
        "<p>Montant à régler : <strong>" + esc(mad(amount)) + " TTC</strong>.</p>" +
        "<p class='rc-muted'>Prestation ponctuelle, distincte des abonnements HireLink. Aucune donnée de carte n’est demandée ni conservée ici.</p>";
      actions.innerHTML =
        '<button type="button" class="btn btn-soft" data-flow="later">Payer plus tard</button>' +
        '<button type="button" class="btn btn-primary" data-flow="pay">Payer maintenant</button>';
    } else {
      title.textContent = "Réservation confirmée";
      const ref = (flow.reservation && flow.reservation.paymentRef) || "";
      const paid = flow.reservation && flow.reservation.paymentStatus === "PAID";
      body.innerHTML = '<div class="prep-confirm">' +
        (paid
          ? "<p>Votre paiement a été enregistré.</p><p class='prep-confirm__ref'>" + esc(ref) + "</p>"
          : "<p>Votre demande a été enregistrée. Vous pourrez la régler depuis Mes demandes.</p>") +
        "<ol>" +
          "<li>Un expert partenaire du domaine vous est attribué, puis confirme la demande.</li>" +
          "<li>Dans Mes demandes, indiquez vos disponibilités et réservez un créneau commun.</li>" +
          "<li>Échangez avec l’expert dans la messagerie de la demande ; une notification vous prévient à chaque étape.</li>" +
        "</ol></div>";
      actions.innerHTML = '<button type="button" class="btn btn-primary" data-flow="done">Fermer</button>';
    }
    setFlowStep(flow.step);
  }

  function startReserve(packId) {
    const packs = window.__prepPacks || [];
    const pack = packs.find((x) => String(x.id) === String(packId));
    if (!pack) {
      App.toast("Pack introuvable", "", "danger");
      return;
    }
    flow.pack = pack;
    flow.reservation = null;
    flow.note = "";
    flow.step = 1;
    openFlow();
    renderFlow();
  }

  async function confirmReserve() {
    try {
      const r = await HireLinkAPI.api("/prep/reservations", {
        method: "POST",
        body: { packId: Number(flow.pack.id), note: flow.note }
      });
      flow.reservation = r;
      flow.step = 3;
      renderFlow();
      await loadMine();
    } catch (err) {
      App.toast("Réservation impossible", err.message || "", "danger");
    }
  }

  async function payCurrent() {
    if (!flow.reservation) return;
    try {
      const r = await HireLinkAPI.api("/prep/reservations/" + flow.reservation.id + "/pay", {
        method: "POST",
        body: { scenario: "SUCCESS", idempotencyKey: uuid() }
      });
      flow.reservation = r;
      flow.step = 4;
      renderFlow();
      await loadMine();
    } catch (err) {
      App.toast("Paiement refusé", err.message || "", "danger");
    }
  }

  async function payFromList(id) {
    const rows = await HireLinkAPI.api("/prep/reservations");
    const r = (rows || []).find((x) => String(x.id) === String(id));
    if (!r) return;
    const packs = window.__prepPacks || [];
    flow.pack = packs.find((p) => p.id === r.packId) || { id: r.packId, label: r.packLabel, priceTtcMad: r.amountTtc, code: r.packCode };
    flow.reservation = r;
    flow.note = r.candidateNote || "";
    flow.step = 3;
    openFlow();
    renderFlow();
  }

  async function cancelReservation(id) {
    const ok = await HireLink.openModal({
      title: "Annuler cette demande ?",
      description: "Seule une demande encore en attente et non payée peut être annulée.",
      confirmLabel: "Annuler la demande"
    });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/prep/reservations/" + id + "/cancel", { method: "POST", body: {} });
      App.toast("Demande annulée", "Elle n’apparaît plus comme en attente.", "ok");
      await loadMine();
    } catch (err) {
      App.toast("Annulation impossible", err.message || "", "danger");
    }
  }

  $("prep-packs").addEventListener("click", (e) => {
    const b = e.target.closest("[data-reserve]");
    if (b) startReserve(b.getAttribute("data-reserve"));
  });
  $("prep-mine").addEventListener("click", (e) => {
    const pay = e.target.closest("[data-pay]");
    if (pay) { payFromList(pay.getAttribute("data-pay")); return; }
    const c = e.target.closest("[data-cancel]");
    if (c) { cancelReservation(c.getAttribute("data-cancel")); return; }
    const plan = e.target.closest("[data-plan]");
    if (plan) { openDetail("plan", plan.getAttribute("data-plan")); return; }
    const rate = e.target.closest("[data-rate]");
    if (rate) { openDetail("rate", rate.getAttribute("data-rate")); return; }
    const msg = e.target.closest("[data-msg]");
    if (msg) openDetail("msg", msg.getAttribute("data-msg"));
  });
  $("prep-detail-close").addEventListener("click", closeDetail);
  $("prep-detail-body").addEventListener("click", (e) => {
    const book = e.target.closest("[data-book]");
    if (book) { planAction("/book", "POST", { slotId: Number(book.getAttribute("data-book")) }, "Séance réservée. L’expert est prévenu."); return; }
    const un = e.target.closest("[data-unavail]");
    if (un) { planAction("/availabilities/" + un.getAttribute("data-unavail"), "DELETE"); return; }
    if (e.target.closest("[data-release]")) planAction("/release", "POST", {}, "Créneau libéré. Vous pouvez en choisir un autre.");
  });
  $("prep-detail-body").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target;
    if (f.id === "prep-avail-form") {
      const d = f.elements.day.value, a = f.elements.start.value, b = f.elements.end.value;
      if (!d || !a || !b) return App.toast("Planning", "Indiquez la date, le début et la fin.", "warn");
      if (b <= a) return App.toast("Planning", "La fin doit être après le début.", "warn");
      planAction("/availabilities", "POST", { startsAt: d + "T" + a, endsAt: d + "T" + b }, "Disponibilité ajoutée.");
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
    if (f.id === "prep-compose") {
      const body = f.elements.body.value.trim();
      if (!body) return;
      try {
        await HireLinkAPI.api("/prep/reservations/" + detail.id + "/messages", { method: "POST", body: { body } });
        f.elements.body.value = "";
        pullMessages();
      } catch (err) {
        App.toast("Messagerie", err.message || "Envoi impossible.", "danger");
      }
    }
  });
  document.addEventListener("visibilitychange", () => { if (!document.hidden) pullMessages(); });
  if ($("prep-refresh")) $("prep-refresh").addEventListener("click", () => { loadPacks(); loadMine(); if (detail.kind === "plan") loadPlanning(); });

  $("prep-flow-close").addEventListener("click", closeFlow);
  $("prep-flow").addEventListener("click", (e) => { if (e.target.id === "prep-flow") closeFlow(); });
  $("prep-flow-actions").addEventListener("click", (e) => {
    const b = e.target.closest("[data-flow]");
    if (!b) return;
    const act = b.getAttribute("data-flow");
    if (act === "cancel" || act === "done" || act === "later") {
      if (act === "later") App.toast("Demande enregistrée", "Vous pouvez régler depuis Mes demandes.", "ok");
      closeFlow();
      return;
    }
    if (act === "to1") { flow.note = (($("prep-note") || {}).value || "").trim().slice(0, 1000); flow.step = 1; renderFlow(); return; }
    if (act === "to2") { flow.note = (($("prep-note") || {}).value || "").trim().slice(0, 1000); flow.step = 2; renderFlow(); return; }
    if (act === "reserve") confirmReserve();
    if (act === "pay") payCurrent();
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !$("prep-flow").hidden) closeFlow();
  });

  loadPacks();
  loadMine();
})();
