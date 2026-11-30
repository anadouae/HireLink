/* Espace expert : demandes, planning, messagerie, paiements et profil, filtrés par pack. */
(function () {
  const App = HireLinkApp;
  const API = HireLinkAPI;
  const VIEWS = {
    demandes: { nav: "requests", title: "Demandes", lead: "Les candidats qui vous sont confiés. Acceptez une demande pour ouvrir la messagerie et le planning." },
    planning: { nav: "planning", title: "Planning", lead: "Vos créneaux libres et les séances réservées par les candidats." },
    messages: { nav: "messages", title: "Messagerie", lead: "Un fil par candidat accepté. Votre retour écrit après la séance se partage ici." },
    paiements: { nav: "payments", title: "Paiements", lead: "Votre part de chaque séance terminée, calculée sur le prix payé par le candidat." },
    avis: { nav: "ratings", title: "Avis", lead: "Les notes laissées par les candidats après une séance terminée. Les avis sont anonymes." },
    profil: { nav: "profile", title: "Profil", lead: "Ce que les candidats voient de vous, les packs que vous proposez et votre façon d’accompagner." },
  };
  const first = VIEWS[location.hash.slice(1)] ? location.hash.slice(1) : "demandes";
  const session = App.mount({ active: VIEWS[first].nav, title: "Espace expert" });
  if (!session) return;

  const esc = App.esc;
  const $ = (id) => document.getElementById(id);
  const TZ = "Africa/Casablanca";
  const OPEN = ["CONFIRMED", "SCHEDULED", "IN_PROGRESS"];
  let me = null;
  let rows = [];
  let slots = [];
  let earnings = null;
  let filter = "all";
  let view = first;
  let threadId = null;
  let lastMsgId = 0;
  let pollTimer = null;
  let photoUrl = null;

  const packId = () => $("tr-pack").value;
  const inPack = (o) => !packId() || String(o.packId) === packId();
  const mad = (n) => (n == null ? "—" : Number(n).toLocaleString("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + " MAD");
  function when(iso, opts) {
    if (!iso) return "";
    const d = new Date(iso);
    if (isNaN(d.getTime())) return String(iso);
    return d.toLocaleString("fr-FR", Object.assign({ timeZone: TZ, dateStyle: "medium", timeStyle: "short" }, opts || {}));
  }
  const hour = (iso) => when(iso, { dateStyle: undefined, timeStyle: "short" });
  const stateOf = (r) => (!r.trainerAccepted && OPEN.indexOf(r.status) >= 0 ? "NEW" : r.status === "IN_PROGRESS" ? "SCHEDULED" : r.status);
  const STATE_FR = { NEW: "À accepter", CONFIRMED: "À planifier", SCHEDULED: "Réservée", COMPLETED: "Terminée", CANCELLED: "Annulée" };
  const fail = (title) => (err) => App.toast(title, err.message || "Action impossible.", "danger");

  /* ---------------- navigation ---------------- */
  function show(name) {
    if (!VIEWS[name]) name = "demandes";
    view = name;
    Object.keys(VIEWS).forEach((k) => { $("view-" + k).hidden = k !== name; });
    $("tr-title").textContent = VIEWS[name].title;
    $("tr-lead").textContent = VIEWS[name].lead;
    App.setActive(VIEWS[name].nav);
    $("tr-pack").closest(".tr-pack").hidden = name === "profil" || name === "avis";
    stopPoll();
    if (name === "planning") loadSlots();
    if (name === "messages") paintThreads();
    if (name === "paiements") loadEarnings();
    if (name === "avis") loadRatings();
    if (name === "profil") paintProfile();
  }
  window.addEventListener("hashchange", () => show(location.hash.slice(1)));

  /* ---------------- demandes ---------------- */
  function paintRequests() {
    const box = $("tr-list");
    const q = (($("rc-search") || {}).value || "").trim().toLowerCase();
    document.querySelectorAll(".tr-filters button").forEach((b) => b.classList.toggle("is-on", b.getAttribute("data-st") === filter));
    const list = rows.filter((r) => inPack(r) && (filter === "all" || stateOf(r) === filter) &&
      (!q || [r.candidateName, r.candidateEmail, r.packLabel].join(" ").toLowerCase().indexOf(q) >= 0));
    if (!list.length) {
      box.innerHTML = '<div class="tr-empty">Aucune demande dans ce filtre pour le moment.</div>';
      return;
    }
    const now = Date.now();
    box.innerHTML = list.map((r) => {
      const st = stateOf(r);
      const canComplete = r.trainerAccepted && st === "SCHEDULED" && r.scheduledAt && new Date(r.scheduledAt).getTime() <= now;
      let actions = "";
      if (st === "NEW") {
        actions = '<button type="button" class="btn btn-primary" data-act="accept" data-id="' + r.id + '">Accepter</button>' +
          '<button type="button" class="btn btn-soft" data-act="decline" data-id="' + r.id + '">Refuser</button>';
      } else if (r.trainerAccepted && st !== "CANCELLED") {
        actions = '<a class="btn btn-soft" href="#messages" data-thread="' + r.id + '">Messages</a>' +
          (canComplete ? '<button type="button" class="btn btn-primary" data-act="complete" data-id="' + r.id + '">Marquer comme terminée</button>' : "");
      }
      return '<article class="tr-card">' +
        '<div class="tr-cardhead"><h2>' + esc(r.candidateName || "Candidat") + "</h2>" +
        '<span class="tr-badge is-' + st.toLowerCase() + '">' + esc(STATE_FR[st] || r.statusLabel || st) + "</span></div>" +
        '<div class="tr-meta"><span>' + esc(r.packLabel || "Pack") + "</span>" +
        "<span>Votre part : <b>" + esc(mad(r.expertAmount)) + "</b></span>" +
        (r.scheduledAt ? "<span>Séance : " + esc(when(r.scheduledAt)) + "</span>" : "") +
        (r.candidateEmail ? '<span>Contact : <a href="mailto:' + esc(r.candidateEmail) + '">' + esc(r.candidateEmail) + "</a></span>" : "") +
        "</div>" +
        (r.candidateNote ? '<p class="tr-msg">' + esc(r.candidateNote) + "</p>" : "") +
        (st === "CONFIRMED" ? '<p class="tr-hint">Le candidat choisit un de vos créneaux libres. Ajoutez-en dans Planning si besoin.</p>' : "") +
        (actions ? '<div class="tr-actions">' + actions + "</div>" : "") +
        "</article>";
    }).join("");
  }

  async function loadRequests() {
    $("tr-list").innerHTML = '<div class="tr-empty">Chargement…</div>';
    try {
      const data = await API.api("/prep/trainer/reservations");
      rows = Array.isArray(data) ? data : [];
      paintRequests();
      if (view === "messages") paintThreads();
    } catch (err) {
      $("tr-list").innerHTML = '<div class="tr-empty">' + esc(err.message || "Impossible de charger les demandes.") + "</div>";
    }
  }

  async function act(kind, id) {
    if (kind === "decline") {
      const ok = await HireLink.openModal({
        title: "Refuser cette demande ?",
        description: "Le candidat sera confié à un autre expert. Cette action ne peut pas être annulée.",
        confirmLabel: "Refuser",
      });
      if (!ok) return;
    }
    const done = { accept: "Demande acceptée. La messagerie est ouverte.", decline: "Demande refusée.", complete: "Séance terminée. Votre part est ajoutée aux paiements." };
    try {
      await API.api("/prep/trainer/reservations/" + id + "/" + kind, { method: "POST" });
      App.toast("Espace expert", done[kind], "ok");
      loadRequests();
    } catch (err) {
      fail("Espace expert")(err);
    }
  }

  $("tr-list").addEventListener("click", (e) => {
    const b = e.target.closest("[data-act]");
    if (b) return act(b.getAttribute("data-act"), b.getAttribute("data-id"));
    const t = e.target.closest("[data-thread]");
    if (t) threadId = Number(t.getAttribute("data-thread"));
  });
  document.querySelector(".tr-filters").addEventListener("click", (e) => {
    const b = e.target.closest("button[data-st]");
    if (!b) return;
    filter = b.getAttribute("data-st");
    paintRequests();
  });

  /* ---------------- planning ---------------- */
  function paintSlots() {
    const box = $("tr-slots");
    const list = slots.filter((s) => !s.booked || inPack(s));
    if (!list.length) {
      box.innerHTML = '<div class="tr-empty">Aucun créneau à venir. Ajoutez vos premières disponibilités ci-dessus.</div>';
      return;
    }
    box.innerHTML = list.map((s) =>
      '<article class="tr-card tr-slot' + (s.booked ? " is-booked" : "") + '">' +
        '<div class="tr-cardhead"><h2>' + esc(when(s.startsAt, { dateStyle: "full", timeStyle: undefined })) + "</h2>" +
        '<span class="tr-badge' + (s.booked ? " is-scheduled" : "") + '">' + (s.booked ? "Réservé" : "Libre") + "</span></div>" +
        '<div class="tr-meta"><span>' + esc(hour(s.startsAt)) + " – " + esc(hour(s.endsAt)) + "</span>" +
        (s.booked ? "<span>" + esc(s.candidateName || "Candidat") + "</span><span>" + esc(s.packLabel || "") + "</span>" : "") + "</div>" +
        (s.booked ? "" : '<div class="tr-actions"><button type="button" class="btn btn-soft btn-sm" data-del="' + s.id + '">Supprimer</button></div>') +
      "</article>").join("");
  }

  async function loadSlots() {
    $("tr-slots").innerHTML = '<div class="tr-empty">Chargement…</div>';
    try {
      const data = await API.api("/prep/trainer/slots");
      slots = Array.isArray(data) ? data : [];
      paintSlots();
    } catch (err) {
      $("tr-slots").innerHTML = '<div class="tr-empty">' + esc(err.message || "Impossible de charger le planning.") + "</div>";
    }
  }

  $("tr-slot-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target.elements;
    if (!f.day.value || !f.start.value || !f.end.value) return App.toast("Planning", "Indiquez la date, le début et la fin.", "warn");
    if (f.end.value <= f.start.value) return App.toast("Planning", "La fin doit être après le début.", "warn");
    try {
      await API.api("/prep/trainer/slots", { method: "POST", body: { startsAt: f.day.value + "T" + f.start.value, endsAt: f.day.value + "T" + f.end.value } });
      App.toast("Planning", "Créneau ajouté.", "ok");
      f.start.value = "";
      f.end.value = "";
      loadSlots();
    } catch (err) {
      fail("Planning")(err);
    }
  });
  $("tr-slots").addEventListener("click", async (e) => {
    const b = e.target.closest("[data-del]");
    if (!b) return;
    try {
      await API.api("/prep/trainer/slots/" + b.getAttribute("data-del"), { method: "DELETE" });
      loadSlots();
    } catch (err) {
      fail("Planning")(err);
    }
  });

  /* ---------------- messagerie ---------------- */
  function chatRows() {
    return rows.filter((r) => r.trainerAccepted && inPack(r) && r.status !== "CANCELLED");
  }

  function paintThreads() {
    const list = chatRows();
    const nav = $("tr-threads");
    if (!list.length) {
      nav.innerHTML = '<div class="tr-empty">Aucune conversation. Acceptez une demande pour l’ouvrir.</div>';
      $("tr-thread").innerHTML = '<div class="tr-empty">Choisissez une conversation.</div>';
      return;
    }
    if (!list.some((r) => r.id === threadId)) threadId = list[0].id;
    nav.innerHTML = list.map((r) =>
      '<button type="button" class="tr-threadbtn' + (r.id === threadId ? " is-on" : "") + '" data-open="' + r.id + '">' +
        "<strong>" + esc(r.candidateName || "Candidat") + "</strong><span>" + esc(r.packLabel || "") + "</span></button>").join("");
    openThread(threadId);
  }

  async function openThread(id) {
    stopPoll();
    threadId = id;
    lastMsgId = 0;
    const r = rows.find((x) => x.id === id) || {};
    const delivery = (me && me.deliveryMethods) || [];
    $("tr-thread").innerHTML =
      '<header class="tr-threadhead"><div><h2>' + esc(r.candidateName || "Candidat") + "</h2>" +
        '<p class="tr-hint">' + esc(r.packLabel || "") + (r.scheduledAt ? " · séance le " + esc(when(r.scheduledAt)) : "") + "</p></div>" +
        '<p class="tr-hint">' + (delivery.length ? "Votre façon d’accompagner : " + esc(delivery.join(", ")) : "") +
        (r.candidateEmail ? '<br />Contact : <a href="mailto:' + esc(r.candidateEmail) + '">' + esc(r.candidateEmail) + "</a>" : "") + "</p></header>" +
      '<div class="tr-msgs" id="tr-msgs" aria-live="polite"></div>' +
      '<form class="tr-compose" id="tr-compose"><textarea name="body" rows="2" maxlength="2000" required placeholder="Votre message au candidat"></textarea>' +
      '<button type="submit" class="btn btn-primary">Envoyer</button></form>';
    document.querySelectorAll(".tr-threadbtn").forEach((b) => b.classList.toggle("is-on", Number(b.getAttribute("data-open")) === id));
    await pull();
    pollTimer = setInterval(pull, 15000);
  }

  async function pull() {
    if (!threadId || document.hidden) return;
    const id = threadId;
    try {
      const data = await API.api("/prep/reservations/" + id + "/messages?after=" + lastMsgId, { noDedupe: true });
      if (id !== threadId) return;
      const box = $("tr-msgs");
      if (!box) return;
      const items = (data && data.items) || [];
      if (!lastMsgId && !items.length) box.innerHTML = '<div class="tr-empty">Aucun message pour le moment.</div>';
      if (items.length) {
        if (!lastMsgId) box.innerHTML = "";
        box.insertAdjacentHTML("beforeend", items.map((m) =>
          '<div class="tr-bubble' + (m.mine ? " is-mine" : "") + '"><p>' + esc(m.body) + "</p><time>" + esc(when(m.createdAt)) + "</time></div>").join(""));
        lastMsgId = items[items.length - 1].id;
        box.scrollTop = box.scrollHeight;
      }
    } catch (err) {
      stopPoll();
      const box = $("tr-msgs");
      if (box) box.innerHTML = '<div class="tr-empty">' + esc(err.message || "Messagerie indisponible.") + "</div>";
    }
  }

  function stopPoll() {
    if (pollTimer) clearInterval(pollTimer);
    pollTimer = null;
  }

  $("tr-threads").addEventListener("click", (e) => {
    const b = e.target.closest("[data-open]");
    if (b) openThread(Number(b.getAttribute("data-open")));
  });
  $("tr-thread").addEventListener("submit", async (e) => {
    if (e.target.id !== "tr-compose") return;
    e.preventDefault();
    const field = e.target.elements.body;
    const body = field.value.trim();
    if (!body) return;
    try {
      await API.api("/prep/reservations/" + threadId + "/messages", { method: "POST", body: { body } });
      field.value = "";
      pull();
    } catch (err) {
      fail("Messagerie")(err);
    }
  });

  /* ---------------- paiements ---------------- */
  function paintEarnings() {
    if (!earnings) return;
    const items = (earnings.items || []).filter(inPack);
    const sum = (st) => items.filter((i) => i.status === st).reduce((a, i) => a + Number(i.expertAmount || 0), 0);
    $("tr-kpis").innerHTML =
      '<div class="tr-kpi"><span>À verser</span><strong>' + esc(mad(sum("DUE"))) + "</strong></div>" +
      '<div class="tr-kpi"><span>Versé</span><strong>' + esc(mad(sum("PAID"))) + "</strong></div>" +
      '<div class="tr-kpi"><span>Votre part</span><strong>' + esc(String(earnings.expertSharePct || 85)) + " %</strong><em>par défaut ; le taux exact figure sur chaque pack</em></div>";
    if (!items.length) {
      $("tr-earnings").innerHTML = '<div class="tr-empty">Aucune séance terminée pour le moment.</div>';
      return;
    }
    $("tr-earnings").innerHTML = '<div class="tr-tablewrap"><table class="tr-table"><thead><tr><th>Séance</th><th>Candidat</th><th>Pack</th><th>Prix payé</th><th>Votre part</th><th>Statut</th></tr></thead><tbody>' +
      items.map((i) => "<tr><td>" + esc(when(i.sessionAt || i.createdAt)) + "</td><td>" + esc(i.candidateName || "—") + "</td><td>" + esc(i.packLabel || "—") +
        "</td><td>" + esc(mad(i.grossAmount)) + "</td><td><b>" + esc(mad(i.expertAmount)) + "</b></td><td>" +
        '<span class="tr-badge' + (i.status === "PAID" ? " is-completed" : "") + '">' + (i.status === "PAID" ? "Versé" : "À verser") + "</span>" +
        (i.status === "PAID" && i.paidAt ? '<small class="tr-sub">le ' + esc(when(i.paidAt, { timeStyle: undefined })) + (i.payoutRef ? " · " + esc(i.payoutRef) : "") + "</small>" : "") +
        "</td></tr>").join("") + "</tbody></table></div>";
  }

  async function loadEarnings() {
    $("tr-earnings").innerHTML = '<div class="tr-empty">Chargement…</div>';
    try {
      earnings = await API.api("/prep/trainer/earnings");
      paintEarnings();
    } catch (err) {
      $("tr-earnings").innerHTML = '<div class="tr-empty">' + esc(err.message || "Impossible de charger les paiements.") + "</div>";
    }
  }

  /* ---------------- profil ---------------- */
  function checks(name, catalog, chosen) {
    return Object.keys(catalog || {}).map((code) =>
      '<label><input type="checkbox" name="' + name + '" value="' + esc(code) + '"' + (chosen.indexOf(code) >= 0 ? " checked" : "") + " /> " + esc(catalog[code]) + "</label>").join("");
  }

  async function loadPhoto() {
    if (photoUrl) URL.revokeObjectURL(photoUrl);
    photoUrl = null;
    if (!me || !me.hasPhoto) return;
    try {
      const res = await API.authFetch("/prep/experts/" + me.id + "/photo?v=" + Date.now());
      if (res.ok) photoUrl = URL.createObjectURL(await res.blob());
    } catch (_) { /* initiales affichées */ }
  }

  function paintProfile() {
    const box = $("tr-profile");
    if (!me) {
      box.innerHTML = '<div class="tr-empty">Chargement…</div>';
      return;
    }
    const packs = (me.packs || []).map((p) =>
      "<li><strong>" + esc(p.label) + "</strong><span>Prix candidat " + esc(mad(p.priceTtcMad)) + " · votre part " + esc(mad(p.expertShareMad)) + "</span></li>").join("");
    const mine = (me.packs || []).map((p) => String(p.id));
    const offer = (me.packCatalog || []).map((p) => {
      const pct = Number(p.expertSharePct == null ? 85 : p.expertSharePct);
      return '<label><input type="checkbox" name="packIds" value="' + esc(String(p.id)) + '" data-code="' + esc(p.code) + '"' +
        (mine.indexOf(String(p.id)) >= 0 ? " checked" : "") + " /> " + esc(p.label) + " · " + esc(mad(p.priceTtcMad)) +
        " · vous " + pct + " % (" + esc(mad(p.expertShareMad)) + "), HireLink " + (100 - pct) + " %</label>";
    }).join("");
    box.innerHTML =
      '<div class="tr-profile">' +
        '<aside class="tr-card tr-idcard">' +
          '<div class="tr-avatar">' + (photoUrl ? '<img src="' + photoUrl + '" alt="" />' : "<span>" + esc(me.initials || "") + "</span>") + "</div>" +
          "<h2>" + esc(me.fullName || "") + "</h2>" +
          '<p class="tr-hint">' + esc(me.email || "") + "</p>" +
          '<span class="tr-badge' + (me.published ? " is-completed" : "") + '">' + (me.published ? "Profil visible par les candidats" : "Profil non visible") + "</span>" +
          '<div class="tr-actions"><label class="btn btn-soft btn-sm tr-upload">Changer la photo<input type="file" id="tr-photo" accept="image/png,image/jpeg" /></label>' +
          (me.hasPhoto ? '<button type="button" class="btn btn-ghost btn-sm" id="tr-photo-del">Retirer</button>' : "") + "</div>" +
          '<p class="tr-hint">Photo facultative, JPG ou PNG, 2 Mo maximum.</p>' +
          '<h3>Mes packs</h3>' + (packs ? '<ul class="tr-packs">' + packs + "</ul>" : '<p class="tr-hint">Aucun pack choisi pour le moment.</p>') +
          '<p class="tr-hint">Les prix sont fixés par HireLink. Votre part est indiquée pour chaque pack.</p>' +
        "</aside>" +
        '<form class="tr-card tr-profileform" id="tr-profile-form">' +
          '<label class="tr-field">Présentation<textarea name="bio" rows="6" minlength="40" maxlength="1500" required>' + esc(me.bio || "") + "</textarea></label>" +
          '<fieldset class="tr-choices"><legend>Packs que je propose</legend>' + (offer || '<span class="tr-hint">Aucun pack proposé pour le moment.</span>') + "</fieldset>" +
          '<fieldset class="tr-choices"><legend>Façon d’accompagner</legend>' + checks("deliveryMethods", me.deliveryCatalog, me.deliveryCodes || []) + "</fieldset>" +
          '<div class="tr-form tr-form--2">' +
            '<label>Téléphone ou WhatsApp <input name="phone" maxlength="40" value="' + esc(me.phone || "") + '" /></label>' +
            '<label>Lien de profil ou portfolio <input name="profileUrl" type="url" maxlength="300" value="' + esc(me.profileUrl || "") + '" placeholder="https://" /></label>' +
          "</div>" +
          '<p class="tr-hint">Les candidats ne vous voient que sur les packs cochés.</p>' +
          '<div class="tr-actions"><button type="submit" class="btn btn-primary">Enregistrer</button></div>' +
        "</form>" +
      "</div>";
  }

  /** Bandeau tant que l'équipe n'a pas validé le profil (ou s'il a été refusé). */
  function paintVerify() {
    const box = $("tr-verify");
    const st = me && me.verificationStatus;
    if (st !== "PENDING" && st !== "REJECTED") {
      box.hidden = true;
      return;
    }
    box.hidden = false;
    box.classList.toggle("is-rejected", st === "REJECTED");
    box.innerHTML = st === "PENDING"
      ? "<strong>Profil en cours de vérification.</strong> L’équipe HireLink vérifie votre profil ; vous serez prévenu dans vos notifications. En attendant, complétez votre présentation et vos packs."
      : "<strong>Profil non validé.</strong> " + esc(me.verificationNote || "") +
        " Pour en parler : <a href=\"mailto:support@hirelink.ma\">support@hirelink.ma</a>.";
  }

  /* ---------------- avis ---------------- */
  const stars = (n) => "★★★★★".slice(0, n) + "☆☆☆☆☆".slice(0, 5 - n);
  async function loadRatings() {
    const box = $("tr-ratings");
    box.innerHTML = '<div class="tr-empty">Chargement…</div>';
    try {
      const r = await API.api("/prep/trainer/ratings", { noDedupe: true });
      const items = r.items || [];
      if (!items.length) {
        box.innerHTML = '<div class="tr-empty">Aucun avis pour le moment. Les candidats peuvent noter une séance une fois terminée.</div>';
        return;
      }
      box.innerHTML =
        '<div class="tr-kpis"><div class="tr-kpi"><span>Note moyenne</span><strong>' +
          esc(Number(r.average).toLocaleString("fr-FR", { maximumFractionDigits: 1 })) + " / 5</strong></div>" +
          '<div class="tr-kpi"><span>Avis</span><strong>' + esc(String(r.count)) + "</strong><em>anonymes</em></div></div>" +
        '<div class="tr-list">' + items.map((it) =>
          '<article class="tr-card tr-rating"><span class="tr-stars" aria-label="' + it.stars + ' sur 5">' + stars(it.stars) + "</span>" +
          (it.comment ? "<p>" + esc(it.comment) + "</p>" : "") +
          "<small>" + esc(it.packLabel || "") + " · " + esc(when(it.createdAt, { timeStyle: undefined })) + "</small></article>").join("") +
        "</div>";
    } catch (err) {
      box.innerHTML = '<div class="tr-empty">' + esc(err.message || "Avis indisponibles.") + "</div>";
    }
  }

  function fillPacks() {
    const sel = $("tr-pack");
    const keep = sel.value;
    sel.innerHTML = '<option value="">Tous mes packs</option>' + ((me && me.packs) || []).map((p) => '<option value="' + p.id + '">' + esc(p.label) + "</option>").join("");
    if ([].some.call(sel.options, (o) => o.value === keep)) sel.value = keep;
  }

  async function loadMe() {
    try {
      me = await API.api("/prep/trainer/me", { noDedupe: true });
      paintVerify();
      await loadPhoto();
      fillPacks();
      if (view === "profil") paintProfile();
    } catch (err) {
      $("tr-profile").innerHTML = '<div class="tr-empty">' + esc(err.message || "Profil indisponible.") + "</div>";
    }
  }

  $("tr-profile").addEventListener("submit", async (e) => {
    if (e.target.id !== "tr-profile-form") return;
    e.preventDefault();
    const f = e.target;
    const pick = (n) => [].map.call(f.querySelectorAll('input[name="' + n + '"]:checked'), (i) => i.value);
    const chosen = [].slice.call(f.querySelectorAll('input[name="packIds"]:checked'));
    if (!chosen.length) {
      App.toast("Profil", "Cochez au moins un pack.", "warn");
      return;
    }
    try {
      me = await API.api("/prep/trainer/me", {
        method: "PATCH",
        body: {
          bio: f.elements.bio.value.trim(),
          domains: chosen.map((i) => i.dataset.code),
          packIds: chosen.map((i) => i.value),
          deliveryMethods: pick("deliveryMethods"),
          phone: f.elements.phone.value.trim(),
          profileUrl: f.elements.profileUrl.value.trim(),
        },
      });
      paintVerify();
      fillPacks();
      paintProfile();
      App.toast("Profil", "Profil enregistré.", "ok");
    } catch (err) {
      fail("Profil")(err);
    }
  });
  $("tr-profile").addEventListener("change", async (e) => {
    if (e.target.id !== "tr-photo" || !e.target.files[0]) return;
    const fd = new FormData();
    fd.append("file", e.target.files[0]);
    try {
      me = await API.api("/prep/trainer/me/photo", { method: "POST", formData: fd });
      await loadPhoto();
      paintProfile();
    } catch (err) {
      fail("Photo")(err);
    }
  });
  $("tr-profile").addEventListener("click", async (e) => {
    if (e.target.id !== "tr-photo-del") return;
    try {
      me = await API.api("/prep/trainer/me/photo", { method: "DELETE" });
      await loadPhoto();
      paintProfile();
    } catch (err) {
      fail("Photo")(err);
    }
  });

  /* ---------------- commun ---------------- */
  $("tr-pack").addEventListener("change", () => {
    paintRequests();
    if (view === "planning") paintSlots();
    if (view === "messages") paintThreads();
    if (view === "paiements") paintEarnings();
  });
  $("tr-refresh").addEventListener("click", () => {
    loadMe();
    loadRequests();
    show(view);
  });
  const search = $("rc-search");
  if (search) search.addEventListener("input", paintRequests);
  document.addEventListener("visibilitychange", () => { if (!document.hidden && view === "messages") pull(); });

  loadMe().then(() => loadRequests()).then(() => show(view));
})();
