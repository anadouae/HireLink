/* Espace expert : packs payés, planning, paiements et profil, filtrés par pack. */
(function () {
  const App = HireLinkApp;
  const API = HireLinkAPI;
  const VIEWS = {
    tableau: { nav: "dashboard", title: "Tableau de bord", lead: "Votre activité en un coup d’œil : statut du profil, prochaines séances, statistiques et ce qu’il reste à compléter." },
    clients: { nav: "clients", title: "Clients & packs", lead: "Les packs payés par vos clients : coordonnées, séances à venir, montants, votre part par séance et leurs avis. Un pack n’apparaît ici que si le paiement du candidat est validé." },
    planning: { nav: "planning", title: "Planning", lead: "Vue claire de votre agenda : séances réservées à venir, semaine, créneaux ponctuels par pack, horaires récurrents et journées fermées." },
    paiements: { nav: "payments", title: "Paiements", lead: "Votre part de chaque pack terminé : elle est fixée à la clôture du pack (toutes les séances faites ou le pack expiré), sur le montant réellement conservé après remboursements, puis versée par HireLink." },
    profil: { nav: "profile", title: "Profil", lead: "Ce que les candidats voient de vous, les packs que vous proposez et votre façon d’accompagner." },
    historique: { nav: "history", title: "Historique", lead: "Tous vos packs payés par des candidats, avec leur statut et votre part." },
  };
  const ALIAS_HASH = { demandes: "clients", packs: "clients", avis: "clients" };
  const viewOf = (h) => { const k = ALIAS_HASH[h] || h; return VIEWS[k] ? k : "tableau"; };
  const first = viewOf(location.hash.slice(1));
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
  let view = first;
  let photoUrl = null;
  let ratingsData = null;
  let proofs = null;
  let cal = null;
  let notifs = null;
  let packsData = null;
  let packsMonth = "";
  const RT = window.HireLinkRichText;

  const packId = () => $("tr-pack").value;
  const inPack = (o) => !packId() || String(o.packId) === packId();
  const mad = (n) => (n == null ? "Indisponible" : Number(n).toLocaleString("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + " MAD");
  function when(iso, opts) {
    if (!iso) return "";
    const o = opts || {};
    if (o.timeStyle === undefined && o.dateStyle) return window.HireLinkDates.date(iso, String(iso), TZ);
    if (o.dateStyle === undefined && o.timeStyle) return window.HireLinkDates.time(iso, TZ, String(iso));
    return window.HireLinkDates.dateTime(iso, TZ, String(iso));
  }
  const hour = (iso) => when(iso, { dateStyle: undefined, timeStyle: "short" });
  const stateOf = (r) => (r.status === "IN_PROGRESS" ? "SCHEDULED" : r.status);
  const STATE_FR = { CONFIRMED: "Payée · date à fixer", SCHEDULED: "Planifiée", COMPLETED: "Terminée", CANCELLED: "Annulée" };
  const fail = (title) => (err) => App.toast(title, err.message || "Action impossible.", "danger");

  /* ---------------- navigation ---------------- */
  function show(name) {
    name = viewOf(name);
    view = name;
    Object.keys(VIEWS).forEach((k) => { const el = $("view-" + k); if (el) el.hidden = k !== name; });
    $("tr-title").textContent = VIEWS[name].title;
    $("tr-lead").textContent = VIEWS[name].lead;
    App.setActive(VIEWS[name].nav);
    $("tr-pack").closest(".tr-pack").hidden = ["profil", "tableau", "historique"].indexOf(name) >= 0;
    if (name === "tableau") loadDashboard();
    if (name === "historique") paintHistory();
    if (name === "planning") { loadSlots(); loadCalendar(); }
    if (name === "clients") loadClients();
    if (name === "paiements") loadEarnings();
    if (name === "profil") { paintProfile(); loadProofs(); }
  }
  window.addEventListener("hashchange", () => show(location.hash.slice(1)));

  /* ---------------- missions (source des statistiques et de l'historique) ---------------- */
  async function loadRequests() {
    try {
      const data = await API.api("/prep/trainer/reservations");
      rows = Array.isArray(data) ? data : [];
    } catch (_) {
      rows = [];
    }
    if (view === "historique") paintHistory();
    if (view === "tableau") paintDashboard();
  }

  /* ---------------- planning ---------------- */
  const slotVisible = (s) => (s.booked ? inPack(s) : !packId() || !s.slotPackId || String(s.slotPackId) === packId());

  function paintBookedUpcoming() {
    const box = $("tr-plan-booked");
    if (!box) return;
    const now = Date.now();
    const list = slots.filter((s) => s.booked && s.startsAt && new Date(s.startsAt).getTime() >= now)
      .sort((a, b) => new Date(a.startsAt) - new Date(b.startsAt));
    const cnt = $("tr-plan-booked-count");
    if (cnt) cnt.textContent = list.length + (list.length === 1 ? " séance" : " séances");
    if (!list.length) {
      box.innerHTML = '<p class="tr-muted">Aucune séance réservée à venir. Dès qu’un client choisit un de vos créneaux, elle apparaît ici.</p>';
      return;
    }
    box.innerHTML = '<ul class="tr-agenda">' + list.map((x) =>
      "<li><time>" + esc(when(x.startsAt, { dateStyle: "medium", timeStyle: undefined })) + "<b>" + esc(hour(x.startsAt)) + " – " + esc(hour(x.endsAt)) + "</b></time><div><strong>" +
      esc(x.candidateName || "Candidat") + "</strong><span>" + esc(x.packLabel || "") + "</span></div></li>").join("") + "</ul>";
  }

  function paintPlanningOverview() {
    const box = $("tr-plan-overview");
    if (!box || !cal) return;
    const hLabel = (min) => { const v = Math.max(0, Math.round(Number(min || 0))); return Math.floor(v / 60) + " h" + (v % 60 ? " " + String(v % 60).padStart(2, "0") : ""); };
    const openLabel = hLabel(cal.weeklyOpenMinutes);
    const minLabel = hLabel(cal.minWeeklyMinutes);
    const now = Date.now();
    const booked = slots.filter((s) => s.booked && s.startsAt && new Date(s.startsAt).getTime() >= now).length;
    const free = slots.filter((s) => !s.booked).length;
    const rules = (cal.weekly || []).length;
    const blocked = (cal.blockedDays || []).length;
    box.innerHTML =
      '<section class="tr-card tr-weekstat' + (cal.bookable ? "" : " is-blocked") + '">' +
        '<div class="tr-cardhead"><h2>État de votre planning</h2><span class="tr-badge ' + (cal.bookable ? "is-completed" : "is-pending") + '">' + (cal.bookable ? "Réservable" : "Sous le minimum") + "</span></div>" +
        "<p><b>" + esc(openLabel) + "</b> ouvertes cette semaine · minimum requis : <b>" + esc(minLabel) + "</b></p>" +
        (cal.bookable ? '<p class="tr-hint">Votre profil accepte les nouveaux candidats sur vos créneaux libres.</p>'
          : '<p class="tr-hint tr-weekstat__warn">Votre profil n’accepte plus de nouveaux candidats tant que vous n’atteignez pas ' + esc(minLabel) + " d’heures ouvertes par semaine : ajoutez des horaires récurrents ou des créneaux ponctuels.</p>") +
      "</section>" +
      '<div class="tr-kpis tr-kpis--4">' +
        '<div class="tr-kpi"><span>Heures ouvertes / semaine</span><strong>' + esc(openLabel) + "</strong><em>" + rules + " plage(s) récurrente(s)</em></div>" +
        '<div class="tr-kpi"><span>Séances réservées à venir</span><strong>' + booked + "</strong><em>dans votre agenda</em></div>" +
        '<div class="tr-kpi"><span>Créneaux ponctuels libres</span><strong>' + free + "</strong><em>proposés aux candidats</em></div>" +
        '<div class="tr-kpi"><span>Journées fermées</span><strong>' + blocked + "</strong><em>aucun créneau proposé</em></div>" +
      "</div>";
  }

  function paintSlots() {
    const box = $("tr-slots");
    const list = slots.filter(slotVisible);
    const cnt = $("tr-slots-count");
    if (cnt) cnt.textContent = list.length + (list.length === 1 ? " créneau" : " créneaux");
    if (!list.length) {
      box.innerHTML = '<div class="tr-empty">Aucun créneau à venir. Ajoutez vos premières disponibilités ci-dessus.</div>';
    } else {
      box.innerHTML = list.map((s) =>
        '<article class="tr-card tr-slot' + (s.booked ? " is-booked" : "") + '">' +
          '<div class="tr-cardhead"><h2>' + esc(when(s.startsAt, { dateStyle: "full", timeStyle: undefined })) + "</h2>" +
          '<span class="tr-badge' + (s.booked ? " is-scheduled" : "") + '">' + (s.booked ? "Réservé" : "Libre") + "</span></div>" +
          '<div class="tr-meta"><span>' + esc(hour(s.startsAt)) + " – " + esc(hour(s.endsAt)) + "</span>" +
          (s.booked ? "<span>" + esc(s.candidateName || "Candidat") + "</span><span>" + esc(s.packLabel || "") + "</span>"
            : '<span class="tr-tag">' + esc(packName(s.slotPackId)) + "</span>") + "</div>" +
          (s.booked ? "" : '<div class="tr-actions"><button type="button" class="btn btn-soft btn-sm" data-del="' + s.id + '">Supprimer</button></div>') +
        "</article>").join("");
    }
    paintBookedUpcoming();
    paintPlanningOverview();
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
      await API.api("/prep/trainer/slots", { method: "POST", body: { startsAt: f.day.value + "T" + f.start.value, endsAt: f.day.value + "T" + f.end.value, packId: f.slotPack ? f.slotPack.value || null : null } });
      App.toast("Planning", "Créneau ajouté.", "ok");
      f.start.value = "";
      f.end.value = "";
      loadSlots();
      loadCalendar();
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

  /* ---------------- paiements ---------------- */
  function paintEarnings() {
    if (!earnings) return;
    const items = (earnings.items || []).filter(inPack);
    const sum = (st) => items.filter((i) => i.status === st).reduce((a, i) => a + Number(i.expertAmount || 0), 0);
    // Le taux vient du serveur (part par défaut du barème) : jamais recopié dans le code.
    const sharePct = Number(earnings.expertSharePct != null ? earnings.expertSharePct : (me || {}).expertSharePct);
    const kpis = [
      '<div class="tr-kpi"><span>À verser</span><strong>' + esc(mad(sum("DUE"))) + "</strong></div>",
      '<div class="tr-kpi"><span>Versé</span><strong>' + esc(mad(sum("PAID"))) + "</strong></div>",
    ];
    if (Number.isFinite(sharePct)) {
      kpis.push('<div class="tr-kpi"><span>Votre part</span><strong>' + sharePct + " %</strong><em>taux par défaut ; le taux exact figure sur chaque pack</em></div>");
    }
    $("tr-kpis").innerHTML = kpis.join("");
    if (!items.length) {
      $("tr-earnings").innerHTML = '<div class="tr-empty">Aucun pack terminé pour le moment : votre part d’un pack apparaît ici à la clôture du pack.</div>';
      return;
    }
    $("tr-earnings").innerHTML = '<div class="tr-tablewrap"><table class="tr-table"><thead><tr><th>Clôturé le</th><th>Candidat</th><th>Pack</th><th>Montant conservé</th><th>Votre part</th><th>Statut</th></tr></thead><tbody>' +
      items.map((i) => "<tr><td>" + esc(when(i.finalizedAt || i.createdAt)) + "</td><td>" + esc(i.candidateName || "Candidat") + "</td><td>" + esc(i.packLabel || "Pack") +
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

  /* ---------------- engagement expert ---------------- */
  function renderCommit() {
    const box = $("tr-commit");
    if (!box) return;
    if (!me || me.commitmentAccepted !== false) { box.hidden = true; box.innerHTML = ""; return; }
    box.hidden = false;
    box.innerHTML = '<section class="tr-card tr-commitbar">' +
      '<div class="tr-cardhead"><h2>Engagement expert</h2></div>' +
      '<p>Pour recevoir des candidats sur vos packs, acceptez cet engagement : j’assure les séances réservées ; si j’annule ou si je suis absent, je ne suis pas payé pour cette séance et le candidat choisit une nouvelle date ou un remboursement ; je suis payé à la fin du pack, une fois les séances réalisées. Trois annulations ou absences de ma part entraînent la suspension de mon profil.</p>' +
      '<div class="tr-actions"><button type="button" class="btn btn-primary btn-sm" data-accept-commitment>J’accepte l’engagement</button></div></section>';
  }
  document.addEventListener("click", async (e) => {
    if (!e.target.closest("[data-accept-commitment]")) return;
    const btn = e.target.closest("[data-accept-commitment]");
    btn.disabled = true;
    try {
      me = await API.api("/prep/trainer/commitment", { method: "POST", body: {} });
      renderCommit();
      App.toast("Engagement", "Engagement accepté.", "ok");
    } catch (err) {
      btn.disabled = false;
      fail("Engagement")(err);
    }
  });

  /* ---------------- clients & packs (paiement validé uniquement) ---------------- */
  let packFilter = "all";
  const stars = (n) => "★★★★★".slice(0, n) + "☆☆☆☆☆".slice(0, 5 - n);

  function upcomingOf(p) {
    const now = Date.now();
    return (p.sessions || []).filter((s) => (s.status === "PLANNED" || s.status === "REPORTED") && s.startsAt && new Date(s.startsAt).getTime() >= now)
      .sort((a, b) => new Date(a.startsAt) - new Date(b.startsAt));
  }
  function reviewsFor(reservationId) {
    return ((ratingsData && ratingsData.items) || []).filter((it) => String(it.reservationId) === String(reservationId));
  }
  function reviewsHtml(p) {
    const its = reviewsFor(p.reservationId);
    if (!its.length) {
      return '<section class="tr-reviews"><h3>Avis du client</h3><p class="tr-hint">Aucun avis pour ce client. Le candidat peut noter une séance une fois terminée.</p></section>';
    }
    return '<section class="tr-reviews"><h3>Avis du client <span class="tr-tag">' + its.length + "</span></h3>" +
      its.map((it) =>
        '<div class="tr-rating"><span class="tr-stars" aria-label="' + it.stars + ' sur 5">' + stars(it.stars) + "</span>" +
        (it.comment ? "<p>" + esc(it.comment) + "</p>" : "") +
        "<small>" + esc(when(it.createdAt, { timeStyle: undefined })) + "</small>" +
        (it.expertReply
          ? '<p class="tr-pv__reply"><b>Votre réponse</b>' + (it.repliedAt ? " · " + esc(when(it.repliedAt, { timeStyle: undefined })) : "") + " : " + esc(it.expertReply) + "</p>"
          : '<form class="tr-reply" data-reply="' + it.id + '"><textarea name="reply" rows="2" maxlength="1000" required placeholder="Répondre publiquement (visible sur votre profil)"></textarea><button type="submit" class="btn btn-soft btn-sm">Répondre</button></form>') +
        "</div>").join("") + "</section>";
  }

  function packCard(p) {
    const done = !!p.finalizedAt;
    const now = Date.now();
    const sessions = p.sessions || [];
    const upcoming = upcomingOf(p);
    const nextSession = upcoming[0];
    const name = p.candidateName || p.candidateFirstName || "Candidat";
    const contact = [
      p.candidateEmail ? '<a href="mailto:' + esc(p.candidateEmail) + '">' + esc(p.candidateEmail) + "</a>" : "",
      p.candidatePhone ? '<a href="tel:' + esc(p.candidatePhone) + '">' + esc(p.candidatePhone) + "</a>" : "",
      p.candidateCity ? esc(p.candidateCity) : "",
    ].filter(Boolean).join(" · ");
    const rows = sessions.map((s) => {
      const active = s.status === "PLANNED" || s.status === "REPORTED";
      const started = s.startsAt && new Date(s.startsAt).getTime() <= now;
      const acts = [];
      if (!done && active) {
        if (started) {
          acts.push('<button type="button" class="btn btn-soft btn-sm" data-pk-complete="' + p.reservationId + '" data-pk-no="' + s.no + '">Marquer terminée</button>');
          acts.push('<button type="button" class="btn btn-ghost btn-sm" data-pk-absent="' + p.reservationId + '" data-pk-no="' + s.no + '">Signaler une absence</button>');
        }
        acts.push('<button type="button" class="btn btn-ghost btn-sm" data-pk-cancel="' + p.reservationId + '" data-pk-no="' + s.no + '">Annuler la séance</button>');
      }
      const spct = s.expertSharePct != null ? s.expertSharePct : p.expertSharePct;
      return "<tr><td>" + esc(String(s.no)) + "</td><td>" + esc(s.title || "") + '<small class="tr-sub">' +
        esc(s.date ? when(s.startsAt, { dateStyle: "medium", timeStyle: undefined }) : "Date à choisir") + (s.hour ? " · " + esc(s.hour) : "") + "</small></td>" +
        "<td>" + esc(mad(s.pricePaid)) + "</td><td><b>" + esc(mad(s.expertShare)) + '</b><small class="tr-sub">' + esc(String(spct)) + " %</small></td>" +
        "<td>" + esc(mad(s.platformCommission)) + "</td>" +
        '<td><span class="tr-badge">' + esc(s.statusLabel || s.status || "") + "</span>" +
        (Number(s.refundedAmount) > 0 ? ' <small class="tr-sub">remboursé ' + esc(mad(s.refundedAmount)) + "</small>" : "") +
        "</td><td>" + (acts.length ? '<div class="tr-actions">' + acts.join("") + "</div>" : "") + "</td></tr>";
    }).join("");
    const badgeCls = p.status === "PAYE" ? "is-completed" : (p.status === "EN_COURS" ? "is-scheduled" : "is-pending");
    const payLine = p.paidAt ? "Versé le " + when(p.paidAt, { timeStyle: undefined })
      : (p.expectedPaymentDate ? "Versement prévu le " + when(p.expectedPaymentDate, { timeStyle: undefined }) : "");
    const pct = Number(p.expertSharePct);
    return '<article class="tr-card tr-packcard">' +
      '<div class="tr-cardhead"><div><h2>' + esc(name) + '</h2><p class="tr-clientpack">' + esc(p.packLabel || "Pack") + " · " + esc(String(p.sessionCount || 0)) + " séance(s)</p></div>" +
      '<span class="tr-badge ' + badgeCls + '">' + esc(p.statusLabel || p.status) + "</span></div>" +
      (contact ? '<p class="tr-contact"><b>Contact :</b> ' + contact + "</p>" : "") +
      (p.candidateNote ? '<p class="tr-msg"><b>Message du candidat :</b> ' + esc(p.candidateNote) + "</p>" : "") +
      '<div class="tr-money">' +
        '<div><span>Prix payé par le client</span><b>' + esc(mad(p.totalPaid)) + "</b></div>" +
        '<div><span>Votre part (' + esc(String(p.expertSharePct)) + " %)</span><b>" + esc(mad(p.expertNet)) + "</b></div>" +
        '<div><span>Commission plateforme' + (Number.isFinite(pct) ? " (" + (100 - pct) + " %)" : "") + "</span><b>" + esc(mad(p.platformCommission)) + "</b></div>" +
        (Number(p.refundedTotal) > 0 ? '<div><span>Remboursé au client</span><b>' + esc(mad(p.refundedTotal)) + "</b></div>" : "") +
        (p.packEndsAt ? '<div><span>Fin du pack</span><b>' + esc(when(p.packEndsAt, { timeStyle: undefined })) + "</b></div>" : "") +
        (payLine ? '<div><span>Versement</span><b>' + esc(payLine) + "</b></div>" : "") +
      "</div>" +
      '<p class="tr-hint">' + (nextSession
        ? "Prochaine séance : <b>" + esc(when(nextSession.startsAt)) + "</b> (séance " + esc(String(nextSession.no)) + ")."
        : (done ? "Pack clôturé : toutes les séances sont terminées."
          : "Aucune séance à venir pour l’instant : le candidat choisit ses dates parmi vos créneaux libres.")) + "</p>" +
      '<div class="tr-tablewrap"><table class="tr-table"><thead><tr><th>N°</th><th>Séance</th><th>Prix payé</th><th>Votre part</th><th>Commission</th><th>Statut</th><th>Action</th></tr></thead><tbody>' +
      rows + "</tbody></table></div>" +
      reviewsHtml(p) + "</article>";
  }

  function paintExpertPacks() {
    const box = $("tr-packs");
    if (!box) return;
    if (!packsData) { box.innerHTML = '<div class="tr-empty">Chargement…</div>'; return; }
    const t = packsData.totals || {};
    const q = (($("rc-search") || {}).value || "").trim().toLowerCase();
    const items = (packsData.items || []).filter((p) => inPack(p) &&
      (packFilter === "all" || p.status === packFilter) &&
      (!q || [p.candidateName, p.candidateFirstName, p.candidateEmail, p.packLabel].join(" ").toLowerCase().indexOf(q) >= 0));
    const monthLbl = packsData.month ? " (" + packsData.month + ")" : "";
    document.querySelectorAll("#tr-client-filters button").forEach((b) => b.classList.toggle("is-on", b.getAttribute("data-pst") === packFilter));
    box.innerHTML =
      '<div class="tr-kpis tr-kpis--3">' +
        '<div class="tr-kpi"><span>Montant en cours</span><strong>' + esc(mad(t.enCours)) + "</strong><em>votre part des packs en cours</em></div>" +
        '<div class="tr-kpi"><span>En attente de versement</span><strong>' + esc(mad(t.enAttente)) + "</strong><em>packs terminés, versement à venir</em></div>" +
        '<div class="tr-kpi"><span>Déjà reçu' + esc(monthLbl) + "</span><strong>" + esc(mad(t.dejaRecu)) + "</strong><em>versements payés</em></div>" +
      "</div>" +
      (items.length ? items.map(packCard).join("") : '<div class="tr-empty">' + ((packsData.items || []).length ? "Aucun client ne correspond à ce filtre." : "Aucun pack payé par un client pour le moment.") + "</div>");
  }

  async function loadClients() {
    const box = $("tr-packs");
    if (!box) return;
    box.innerHTML = '<div class="tr-empty">Chargement…</div>';
    try {
      const [pk, rt] = await Promise.all([
        API.api("/prep/trainer/packs" + (packsMonth ? "?month=" + encodeURIComponent(packsMonth) : ""), { noDedupe: true }),
        API.api("/prep/trainer/ratings", { noDedupe: true }).catch(() => null),
      ]);
      packsData = pk;
      if (rt) ratingsData = rt;
      const m = $("tr-packs-month");
      if (m && packsData.month && m.value !== packsData.month) m.value = packsData.month;
      paintExpertPacks();
    } catch (err) {
      box.innerHTML = '<div class="tr-empty">' + esc(err.message || "Impossible de charger vos clients.") + "</div>";
    }
  }
  const monthInput = $("tr-packs-month");
  if (monthInput) monthInput.addEventListener("change", () => { packsMonth = monthInput.value || ""; loadClients(); });
  const monthClear = $("tr-packs-clear");
  if (monthClear) monthClear.addEventListener("click", () => { packsMonth = ""; if (monthInput) monthInput.value = ""; loadClients(); });
  const clientFilters = $("tr-client-filters");
  if (clientFilters) clientFilters.addEventListener("click", (e) => {
    const b = e.target.closest("button[data-pst]");
    if (!b) return;
    packFilter = b.getAttribute("data-pst");
    paintExpertPacks();
  });
  const packsBox = $("tr-packs");
  if (packsBox) packsBox.addEventListener("click", async (e) => {
    const c = e.target.closest("[data-pk-complete]");
    if (c) {
      try {
        await API.api("/prep/trainer/reservations/" + c.getAttribute("data-pk-complete") + "/sessions/" + c.getAttribute("data-pk-no") + "/complete", { method: "POST", body: {} });
        App.toast("Clients & packs", "Séance marquée comme terminée.", "ok");
        loadClients();
      } catch (err) { fail("Clients & packs")(err); }
      return;
    }
    const x = e.target.closest("[data-pk-cancel]");
    if (x) {
      const id = x.getAttribute("data-pk-cancel"), no = x.getAttribute("data-pk-no");
      window.HireLink.openModal({
        title: "Annuler la séance " + no,
        description: "Vous ne serez pas payé pour cette séance. Le candidat n’est jamais pénalisé : il choisira une nouvelle date avec vous ou sera remboursé de cette séance (prix du pack ÷ nombre de séances). Votre annulation est enregistrée dans votre compteur de pénalités ; trois annulations ou absences de votre part entraînent la suspension de votre profil.",
        confirmLabel: "Annuler la séance",
        danger: true,
        onConfirm: async () => {
          await API.api("/prep/trainer/reservations/" + id + "/sessions/" + no + "/cancel", { method: "POST", body: {} });
          App.toast("Clients & packs", "Séance annulée. Le candidat est prévenu.", "ok");
          loadClients();
        },
      });
      return;
    }
    const a = e.target.closest("[data-pk-absent]");
    if (a) {
      const id = a.getAttribute("data-pk-absent"), no = a.getAttribute("data-pk-no");
      window.HireLink.openModal({
        title: "Signaler une absence — séance " + no,
        description: "Si le candidat ne s’est pas présenté, la séance est enregistrée comme perdue par le candidat : aucun remboursement, et la séance vous sera réglée à la clôture du pack.",
        bodyHtml: '<label style="display:grid;gap:.3rem;font-size:.88rem">Note (facultatif)<textarea id="tr-absent-note" rows="3" maxlength="1000" style="width:100%;border:1px solid rgba(26,18,20,.16);border-radius:10px;padding:.5rem;font:inherit"></textarea></label>',
        confirmLabel: "Candidat absent",
        danger: true,
        onConfirm: async () => {
          const note = (($("tr-absent-note") || {}).value || "").trim();
          await API.api("/prep/reservations/" + id + "/sessions/" + no + "/report", { method: "POST", body: { type: "CANDIDATE_ABSENT", note: note } });
          App.toast("Clients & packs", "Absence du candidat enregistrée.", "ok");
          loadClients();
        },
      });
    }
  });
  if (packsBox) packsBox.addEventListener("submit", async (e) => {
    const f = e.target.closest("[data-reply]");
    if (!f) return;
    e.preventDefault();
    const reply = f.elements.reply.value.trim();
    if (!reply) return;
    try {
      await API.api("/prep/trainer/ratings/" + f.getAttribute("data-reply") + "/reply", { method: "POST", body: { reply } });
      App.toast("Clients & packs", "Réponse publiée.", "ok");
      loadClients();
    } catch (err) { fail("Avis")(err); }
  });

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

  const AVAIL = {
    ACTIVE: { label: "Disponible", hint: "Visible et réservable par les candidats sur vos packs." },
    BUSY: { label: "Agenda chargé", hint: "Toujours visible, signalé « Agenda chargé » : les candidats savent que les délais sont plus longs." },
    INACTIVE: { label: "En pause", hint: "Invisible pour les nouveaux candidats. Vos accompagnements en cours continuent." },
  };
  const LEVELS_FR = { A1: "A1", A2: "A2", B1: "B1", B2: "B2", C1: "C1", C2: "C2", NATIF: "Langue maternelle" };
  const packName = (id) => {
    if (!id) return "Tous mes packs";
    const p = ((me && me.packCatalog) || []).concat((me && me.packs) || []).find((x) => String(x.id) === String(id));
    return p ? "Pack " + p.label : "Pack";
  };
  const maxPacks = () => Number((me && me.maxPacks) || 3);

  /**
   * Où déposer l'expert quand il clique « Compléter » : la vue, le bloc à surbriller, le champ à focus.
   * Une ancre générique (#profil) ne suffit pas : la jauge doit mener au champ qu'elle dit manquer.
   */
  const FIELD_TARGETS = {
    photo: { view: "profil", block: "tr-f-photo", control: "#tr-photo" },
    headline: { view: "profil", block: "tr-f-headline", control: "[name=headline]" },
    bio: { view: "profil", block: "tr-f-bio", control: "#tr-bio" },
    sector: { view: "profil", block: "tr-f-sector", control: "[name=mainSector]" },
    years: { view: "profil", block: "tr-f-years", control: "[name=yearsExperience]" },
    languages: { view: "profil", block: "tr-f-languages", control: "[name=langCode]" },
    skills: { view: "profil", block: "tr-f-skills", control: "[name=skillName]" },
    experience: { view: "profil", block: "tr-f-experience", control: "[name=experience]" },
    education: { view: "profil", block: "tr-f-education", control: "[name=education]" },
    packs: { view: "profil", block: "tr-f-packs", control: "[name=packIds]" },
    delivery: { view: "profil", block: "tr-f-delivery", control: "[name=deliveryMethods]" },
    availability: { view: "planning", block: "tr-weekly-form", control: "[data-add-rule]" },
    proofs: { view: "profil", block: "tr-proofs", control: "#tr-proof-file" },
  };
  /** Les trois catégories de documents attendues : liste lue du serveur, jamais recopiée ici. */
  const requirements = () => ((me && me.proofRequirements) || []);
  const proofTarget = (kinds) => ({ view: "profil", block: "tr-proofs", control: "#tr-proof-file", kind: (kinds || [])[0] });

  /** Éléments du profil : sert à la jauge de complétude et à la liste « ce qu'il manque ». */
  function checklist() {
    if (!me) return [];
    const weekly = (cal && cal.weekly) || [];
    const freeSlots = slots.filter((x) => !x.booked).length;
    const docs = requirements().map((r) => ({
      k: "doc-" + r.key,
      label: r.label + " fourni",
      ok: hasProof.apply(null, r.kinds || []),
      target: proofTarget(r.kinds),
    }));
    return [
      { k: "photo", label: "Photo de profil", ok: !!me.hasPhoto, opt: true, target: FIELD_TARGETS.photo },
      { k: "headline", label: "Accroche (spécialité en une phrase)", ok: !!(me.headline || "").trim(), target: FIELD_TARGETS.headline },
      { k: "bio", label: "Présentation de 120 caractères ou plus", ok: (me.bio || "").trim().length >= 120, target: FIELD_TARGETS.bio },
      { k: "sector", label: "Domaine d’expertise principal", ok: !!me.mainSector, target: FIELD_TARGETS.sector },
      { k: "years", label: "Années d’expérience", ok: me.yearsExperience != null, target: FIELD_TARGETS.years },
      { k: "languages", label: "Au moins une langue", ok: (me.languages || []).length > 0, target: FIELD_TARGETS.languages },
      { k: "skills", label: "Au moins 3 compétences", ok: (me.skills || []).length >= 3, target: FIELD_TARGETS.skills },
      { k: "experience", label: "Parcours professionnel", ok: !!(me.experience || "").trim(), target: FIELD_TARGETS.experience },
      { k: "education", label: "Au moins une formation", ok: (me.education || []).length > 0, target: FIELD_TARGETS.education },
      { k: "packs", label: "Au moins un pack proposé", ok: (me.packs || []).length > 0, target: FIELD_TARGETS.packs },
      { k: "delivery", label: "Façon d’accompagner", ok: (me.deliveryCodes || []).length > 0, target: FIELD_TARGETS.delivery },
      { k: "availability", label: "Des disponibilités (horaires ou créneaux)", ok: weekly.length > 0 || freeSlots > 0, target: FIELD_TARGETS.availability },
    ].concat(docs);
  }

  /** Suit la vue vers le bloc manquant, le surbrille et pose le curseur dans le champ exact. */
  function gotoTarget(target) {
    if (!target) return;
    if (target.view && target.view !== view) {
      location.hash = "#" + target.view;
      setTimeout(() => revealTarget(target), 150);
    } else {
      revealTarget(target);
    }
  }
  function revealTarget(target) {
    const block = document.getElementById(target.block);
    if (!block) return;
    block.scrollIntoView({ behavior: "smooth", block: "start" });
    block.classList.remove("is-flash");
    void block.offsetWidth;
    block.classList.add("is-flash");
    setTimeout(() => block.classList.remove("is-flash"), 2200);
    if (target.kind) {
      const sel = $("tr-proof-kind");
      if (sel) { sel.value = target.kind; syncProofFields(); }
    }
    if (!target.control) return;
    const ctl = block.querySelector(target.control);
    if (!ctl || typeof ctl.focus !== "function") return;
    ctl.focus({ preventScroll: true });
    if (ctl.select && ctl.type !== "file") ctl.select();
  }

  function hasProof() {
    const kinds = [].slice.call(arguments);
    return (proofs || []).some((p) => kinds.indexOf(p.kind) >= 0);
  }
  /** Dossier obligatoire : l'équipe ne peut pas valider le profil sans ces trois catégories. */
  function renderDossier() {
    const box = $("tr-dossier");
    if (!box) return;
    const reqs = requirements();
    if (!reqs.length) {
      box.innerHTML = '<p class="tr-hint">Dossier de vérification indisponible pour le moment.</p>';
      return;
    }
    const state = reqs.map((d) => ({ d, done: hasProof.apply(null, d.kinds || []) }));
    const done = state.filter((x) => x.done).length;
    const complete = done === reqs.length;
    box.classList.toggle("is-complete", complete);
    box.innerHTML =
      '<div class="tr-dossier__head"><strong>Dossier de vérification : ' + done + " / " + reqs.length + " documents</strong>" +
        '<span class="tr-badge' + (complete ? " is-completed" : " is-pending") + '">' + (complete ? "Complet" : "Incomplet") + "</span></div>" +
      '<ul class="tr-check">' + state.map((x) => '<li class="' + (x.done ? "is-ok" : "") + '">' +
        '<span aria-hidden="true">' + (x.done ? "✓" : "○") + "</span><b>" + esc(x.d.label) + "</b>" +
        '<span class="tr-check__hint">' + esc(x.d.hint) + "</span>" +
        (x.done ? "" : ' <button type="button" class="btn btn-ghost btn-sm" data-target="doc-' + esc(x.d.key) + '">Ajouter ce document</button>') +
        "</li>").join("") + "</ul>" +
      (complete
        ? '<p class="tr-hint">Votre dossier est complet. L’équipe HireLink le vérifie avant de publier votre profil.</p>'
        : '<p class="tr-hint">L’équipe HireLink ne peut pas valider votre profil tant que ces documents manquent. Ajoutez-les avec le formulaire ci-dessous.</p>');
  }
  function completeness() {
    const list = checklist();
    if (!list.length) return 0;
    return Math.round((list.filter((c) => c.ok).length / list.length) * 100);
  }
  function meterHtml(pct) {
    return '<div class="tr-meter" role="img" aria-label="Profil complété à ' + pct + ' %"><span style="--p:' + pct + '%"></span></div>';
  }

  function skillRow(sk, i) {
    sk = sk || {};
    const lv = Number(sk.level || 3);
    return '<div class="tr-row" data-row="skill">' +
      '<input name="skillName" maxlength="80" placeholder="Ex. Recrutement IT" value="' + esc(sk.name || "") + '" aria-label="Compétence ' + (i + 1) + '" />' +
      '<input name="skillCat" maxlength="40" placeholder="Catégorie (facultatif)" value="' + esc(sk.category && sk.category !== "Général" ? sk.category : "") + '" aria-label="Catégorie" />' +
      '<select name="skillLevel" aria-label="Niveau">' + [1, 2, 3, 4, 5].map((n) => '<option value="' + n + '"' + (n === lv ? " selected" : "") + ">" + "★".repeat(n) + "</option>").join("") + "</select>" +
      '<button type="button" class="btn btn-ghost btn-sm" data-rm aria-label="Retirer">×</button></div>';
  }
  function langRow(l) {
    l = l || {};
    const cat = me.languageCatalog || {};
    return '<div class="tr-row" data-row="lang">' +
      '<select name="langCode" aria-label="Langue"><option value="">Langue…</option>' + Object.keys(cat).map((c) => '<option value="' + esc(c) + '"' + (c === l.code ? " selected" : "") + ">" + esc(cat[c]) + "</option>").join("") + "</select>" +
      '<select name="langLevel" aria-label="Niveau">' + (me.languageLevels || Object.keys(LEVELS_FR)).map((v) => '<option value="' + esc(v) + '"' + (v === l.level ? " selected" : "") + ">" + esc(LEVELS_FR[v] || v) + "</option>").join("") + "</select>" +
      '<button type="button" class="btn btn-ghost btn-sm" data-rm aria-label="Retirer">×</button></div>';
  }

  function paintProfile() {
    const box = $("tr-profile");
    if (!me) {
      box.innerHTML = '<div class="tr-empty">Chargement…</div>';
      return;
    }
    const mine = (me.packs || []).map((p) => String(p.id));
    const approvedCodes = me.approvedPackCodes || [];
    const max = maxPacks();
    const offer = (me.packCatalog || []).map((p) => {
      // Le taux et le montant viennent du serveur : aucune part par défaut inventée dans le code.
      const pct = Number(p.expertSharePct);
      const selected = mine.indexOf(String(p.id)) >= 0;
      const ok = approvedCodes.indexOf(p.code) >= 0;
      const badge = selected
        ? (ok ? ' <span class="tr-tag">spécialité validée</span>' : ' <span class="tr-tag is-warn">spécialité à valider</span>')
        : "";
      const share = Number.isFinite(pct) ? " · votre part " + pct + " % (" + esc(mad(p.expertShareMad)) + ")" : "";
      return '<label class="tr-packpick"><input type="checkbox" name="packIds" value="' + esc(String(p.id)) + '" data-code="' + esc(p.code) + '"' +
        (selected ? " checked" : "") + " /> <span><b>" + esc(p.label) + "</b>" + badge + "<small>Prix candidat " + esc(mad(p.priceTtcMad)) +
        share + "</small></span></label>";
    }).join("");
    const sectors = me.sectorCatalog || {};
    const secondary = me.secondarySectors || [];
    const pct = completeness();
    box.innerHTML =
      '<div class="tr-profile">' +
        '<aside class="tr-card tr-idcard">' +
          '<div class="tr-avatar">' + (photoUrl ? '<img src="' + photoUrl + '" alt="" />' : "<span>" + esc(me.initials || "") + "</span>") + "</div>" +
          "<h2>" + esc(me.fullName || "") + "</h2>" +
          (me.headline ? '<p class="tr-idhead">' + esc(me.headline) + "</p>" : "") +
          '<p class="tr-hint">' + esc(me.email || "") + "</p>" +
          '<span class="tr-badge' + (me.visibleToCandidates ? " is-completed" : "") + '">' + (me.visibleToCandidates ? "Visible par les candidats" : "Pas encore visible") + "</span>" +
          '<div class="tr-actions" id="tr-f-photo"><label class="btn btn-soft btn-sm tr-upload">Changer la photo<input type="file" id="tr-photo" accept="image/png,image/jpeg" /></label>' +
          (me.hasPhoto ? '<button type="button" class="btn btn-ghost btn-sm" id="tr-photo-del">Retirer</button>' : "") + "</div>" +
          '<p class="tr-hint">Photo facultative, JPG ou PNG, 2 Mo maximum.</p>' +
          '<div class="tr-complete"><div class="tr-complete__top"><span>Profil complété</span><b>' + pct + " %</b></div>" + meterHtml(pct) + "</div>" +
          '<button type="button" class="btn btn-primary btn-sm" data-preview>Aperçu de mon profil</button>' +
          '<p class="tr-hint">Les prix sont fixés par HireLink. Votre part est indiquée pour chaque pack.</p>' +
        "</aside>" +
        '<form class="tr-card tr-profileform" id="tr-profile-form" novalidate>' +
          '<h2>Mon profil public</h2>' +
          '<label class="tr-field" id="tr-f-headline">Accroche <small>Votre spécialité en une phrase, affichée sous votre nom.</small><input name="headline" maxlength="160" value="' + esc(me.headline || "") + '" placeholder="Ex. Recruteuse tech, 10 ans en cabinet RH" /></label>' +
          '<div class="tr-field" id="tr-f-bio"><span>Présentation <small>40 à 1 500 caractères. Mise en forme simple, jamais de HTML.</small></span>' +
            '<div class="tr-rtbar" role="toolbar" aria-label="Mise en forme">' +
              '<button type="button" data-fmt="hook" title="Phrase d’accroche mise en avant">❝ Accroche</button>' +
              '<button type="button" data-fmt="bold" title="Gras"><b>G</b></button>' +
              '<button type="button" data-fmt="italic" title="Italique"><i>I</i></button>' +
              '<button type="button" data-fmt="list" title="Liste à puces">• Liste</button>' +
              '<span class="tr-count" id="tr-bio-count"></span></div>' +
            '<textarea name="bio" id="tr-bio" rows="8" maxlength="1500" placeholder="> Une phrase qui donne envie de travailler avec vous&#10;&#10;Votre parcours, ce que vous apportez et comment se passe une séance.">' + esc(me.bio || "") + "</textarea>" +
            '<div class="tr-rtpreview"><span>Aperçu</span><div class="rt" id="tr-bio-preview"></div></div></div>' +
          '<div class="tr-form tr-form--2">' +
            '<label id="tr-f-sector">Domaine principal <select name="mainSector"><option value="">Choisir…</option>' + Object.keys(sectors).map((k) => '<option value="' + esc(k) + '"' + (k === me.mainSector ? " selected" : "") + ">" + esc(sectors[k]) + "</option>").join("") + "</select></label>" +
            '<label id="tr-f-years">Années d’expérience <input name="yearsExperience" type="number" min="0" max="60" value="' + esc(me.yearsExperience == null ? "" : String(me.yearsExperience)) + '" /></label>' +
          "</div>" +
          '<fieldset class="tr-choices"><legend>Domaines secondaires (3 au plus)</legend>' + Object.keys(sectors).map((k) =>
            '<label><input type="checkbox" name="secondarySectors" value="' + esc(k) + '"' + (secondary.indexOf(k) >= 0 ? " checked" : "") + " /> " + esc(sectors[k]) + "</label>").join("") + "</fieldset>" +
          '<div class="tr-field" id="tr-f-skills"><span>Compétences <small>20 au plus, avec votre niveau.</small></span><div id="tr-skills" class="tr-rows">' + ((me.skills || []).length ? me.skills.map(skillRow).join("") : skillRow(null, 0)) + "</div>" +
            '<button type="button" class="btn btn-soft btn-sm" data-add="skill">+ Ajouter une compétence</button></div>' +
          '<div class="tr-field" id="tr-f-languages"><span>Langues</span><div id="tr-langs" class="tr-rows">' + ((me.languages || []).length ? me.languages.map(langRow).join("") : langRow(null)) + "</div>" +
            '<button type="button" class="btn btn-soft btn-sm" data-add="lang">+ Ajouter une langue</button></div>' +
          '<label class="tr-field">Centres d’intérêt <small>Séparés par des virgules, 12 au plus.</small><input name="interests" maxlength="500" value="' + esc(me.interestsText || "") + '" placeholder="Ex. Mentorat, IA et RH, course à pied" /></label>' +
          '<label class="tr-field" id="tr-f-experience">Parcours professionnel <small>Postes marquants, entreprises, réalisations (2 000 caractères au plus).</small><textarea name="experience" rows="5" maxlength="2000">' + esc(me.experience || "") + "</textarea></label>" +
          '<div class="tr-form tr-form--2">' +
            '<label class="tr-field" id="tr-f-education">Formations <small>Une par ligne, 8 au plus.</small><textarea name="education" rows="4" maxlength="1000">' + esc(me.educationText || "") + "</textarea></label>" +
            '<label class="tr-field">Certifications <small>Une par ligne, 10 au plus.</small><textarea name="certifications" rows="4" maxlength="1900">' + esc(me.certificationsText || "") + "</textarea></label>" +
          "</div>" +
          '<fieldset class="tr-choices tr-packchoices" id="tr-f-packs"><legend>Packs que je propose <b class="tr-packcount" id="tr-packcount"></b></legend>' + (offer || '<span class="tr-hint">Aucun pack proposé pour le moment.</span>') +
            '<p class="tr-hint">Un pack coché ne devient visible qu’une fois sa spécialité approuvée dans votre dossier de vérification.</p>' +
            '<p class="tr-hint" id="tr-packhint"></p></fieldset>' +
          '<fieldset class="tr-choices" id="tr-f-delivery"><legend>Façon d’accompagner</legend>' + checks("deliveryMethods", me.deliveryCatalog, me.deliveryCodes || []) + "</fieldset>" +
          '<div class="tr-form tr-form--2">' +
            '<label>Téléphone ou WhatsApp <input name="phone" maxlength="40" value="' + esc(me.phone || "") + '" /></label>' +
            '<label>Lien LinkedIn ou portfolio <input name="profileUrl" type="url" maxlength="300" value="' + esc(me.profileUrl || "") + '" placeholder="https://" /></label>' +
          "</div>" +
          '<p class="tr-hint">Les candidats ne vous voient que sur les packs cochés, une fois votre profil validé par l’équipe HireLink.</p>' +
          '<div class="tr-actions"><button type="submit" class="btn btn-primary">Enregistrer</button><button type="button" class="btn btn-soft" data-preview>Aperçu de mon profil</button></div>' +
        "</form>" +
      "</div>";
    syncBio();
    syncPacks();
  }

  function syncBio() {
    const t = $("tr-bio");
    if (!t) return;
    const n = t.value.trim().length;
    $("tr-bio-count").textContent = n + " / 1 500";
    $("tr-bio-count").classList.toggle("is-low", n > 0 && n < 40);
    $("tr-bio-preview").innerHTML = n ? RT.render(t.value) : '<p class="tr-muted">Votre présentation apparaîtra ici telle que les candidats la verront.</p>';
  }
  function syncPacks() {
    const boxes = [].slice.call(document.querySelectorAll('#tr-profile-form input[name="packIds"]'));
    if (!boxes.length) return;
    const max = maxPacks();
    const n = boxes.filter((b) => b.checked).length;
    boxes.forEach((b) => { b.disabled = !b.checked && n >= max; b.closest("label").classList.toggle("is-locked", b.disabled); });
    $("tr-packcount").textContent = n + " / " + max;
    $("tr-packcount").classList.toggle("is-full", n >= max);
    $("tr-packhint").textContent = n >= max ? "Limite atteinte : décochez un pack pour en choisir un autre." : "Vous pouvez proposer jusqu’à " + max + " packs.";
  }
  function wrapSel(t, before, after, linePrefix) {
    const s0 = t.selectionStart, s1 = t.selectionEnd, v = t.value;
    let sel = v.slice(s0, s1);
    let out;
    if (linePrefix) {
      const ls = v.lastIndexOf("\n", s0 - 1) + 1;
      const block = v.slice(ls, s1) || "";
      const done = block.split("\n").map((l) => (l.indexOf(linePrefix) === 0 ? l : linePrefix + l)).join("\n");
      t.value = v.slice(0, ls) + done + v.slice(s1);
      t.selectionStart = t.selectionEnd = ls + done.length;
    } else {
      if (!sel) sel = "texte";
      out = before + sel + after;
      t.value = v.slice(0, s0) + out + v.slice(s1);
      t.selectionStart = s0 + before.length;
      t.selectionEnd = s0 + before.length + sel.length;
    }
    t.focus();
    syncBio();
  }


  /* ---------------- justificatifs ---------------- */
  /** Types acceptant un lien à la place du fichier : lu du serveur, jamais deviné ici. */
  const linkKinds = () => ((me && me.linkProofKinds) || []);
  /** Le catalogue des types vient du serveur : il ne peut plus diverger de celui du centre de vérification. */
  function fillProofKinds() {
    const sel = $("tr-proof-kind");
    if (!sel) return;
    const catalog = (me && me.proofKinds) || {};
    const keys = Object.keys(catalog);
    if (!keys.length) return;
    const wanted = sel.value || keys[0];
    sel.innerHTML = keys.map((k) => '<option value="' + esc(k) + '">' + esc(catalog[k]) + "</option>").join("");
    sel.value = keys.indexOf(wanted) >= 0 ? wanted : keys[0];
    syncProofFields();
  }
  /** Un document est exigé, sauf pour les types dont la preuve est une page publique. */
  function syncProofFields() {
    const sel = $("tr-proof-kind"), url = $("tr-proof-url"), file = $("tr-proof-file"), row = $("tr-proof-url-row");
    if (!sel || !file) return;
    const byLink = linkKinds().indexOf(sel.value) >= 0;
    if (row) row.hidden = !byLink;
    if (url) { url.required = false; if (!byLink) url.value = ""; }
    file.required = !byLink;
    const note = $("tr-proof-file-note");
    if (note) note.textContent = byLink
      ? "Facultatif pour ce type : le lien suffit."
      : "Obligatoire : un lien seul ne peut pas être vérifié.";
  }
  async function loadProofs() {
    const list = $("tr-proof-list");
    if (!list) return;
    fillProofKinds();
    let items = [];
    try { items = await API.api("/prep/trainer/me/proofs", { noDedupe: true }); proofs = items; } catch (err) {
      list.innerHTML = '<li class="tr-muted">' + esc(err.message || "Justificatifs indisponibles.") + "</li>";
      const box = $("tr-dossier");
      if (box) box.innerHTML = '<p class="tr-hint">Dossier indisponible : ' + esc(err.message || "réessayez plus tard.") + "</p>";
      return;
    }
    list.innerHTML = items.length ? items.map((p) => "<li><strong>" + esc(p.kindLabel) + "</strong> · " + esc(p.label) +
      (p.url ? ' · <a href="' + esc(p.url) + '" target="_blank" rel="noopener noreferrer">lien</a>' : "") +
      (p.hasFile ? ' · <button type="button" class="btn btn-ghost btn-sm" data-proof-open="' + p.id + '">' + esc(p.fileName || "fichier") + "</button>" : "") +
      ' <button type="button" class="btn btn-ghost btn-sm" data-proof-del="' + p.id + '">Retirer</button></li>').join("")
      : '<li class="tr-muted">Aucun document envoyé pour le moment.</li>';
    renderDossier();
  }
  if ($("tr-proof-kind")) $("tr-proof-kind").addEventListener("change", syncProofFields);
  /* T3 : une proposition IA passe par Accepter / Refuser / Régénérer, avec son coût affiché. */
  const proofLabelAi = $("tr-proof-label-ai");
  if (proofLabelAi) {
    proofLabelAi.addEventListener("click", function () {
      if (!window.HireLinkCredits) return;
      const kindSel = $("tr-proof-kind");
      const input = $("tr-proof-label");
      const detail = ((input && input.value) || "").trim();
      proofLabelAi.disabled = true;
      HireLinkCredits.review({
        title: "Description proposée",
        description: "Accepter écrit la description du justificatif · Refuser garde la vôtre.",
        fetch: function () {
          return HireLinkCredits.run("/ai/proof-description", {
            kind: ((kindSel && kindSel.value) || "").trim(),
            scope: "SPECIALTY",
            detail: detail,
          }, { timeoutMs: 60000 }).then(function (data) {
            const s = (data && data.suggestion) || {};
            return [{ label: "Description du justificatif", value: s.text || data.content || "", rows: 1, maxlength: 160 }];
          });
        },
        onAccept: function (values) {
          if (!input) return;
          input.value = String(values[0] || "").slice(0, 160);
          input.focus();
          App.toast("Justificatif", "Description appliquée — vous pouvez encore la modifier.", "ok");
        },
      }).catch(function (err) {
        if (!err || !err.handled) App.toast("Aide IA", (err && err.message) || "Analyse indisponible.", "danger");
      }).finally(function () { proofLabelAi.disabled = false; });
    });
    if (window.HireLinkCredits) HireLinkCredits.paintCosts(document);
  }
  if ($("tr-proof-list")) $("tr-proof-list").addEventListener("click", async (e) => {
    const open = e.target.closest("[data-proof-open]");
    if (open) { API.openFile("/prep/proofs/" + open.getAttribute("data-proof-open") + "/file").catch((err) => App.toast("Justificatif", err.message || "", "danger")); return; }
    const del = e.target.closest("[data-proof-del]");
    if (!del) return;
    try { await API.api("/prep/trainer/me/proofs/" + del.getAttribute("data-proof-del"), { method: "DELETE" }); loadProofs(); }
    catch (err) { App.toast("Justificatif", err.message || "", "danger"); }
  });
  if ($("tr-proof-form")) $("tr-proof-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const f = e.target;
    const kind = f.kind.value;
    const hasFile = !!(f.file.files && f.file.files[0]);
    const link = (f.url.value || "").trim();
    if (!hasFile && linkKinds().indexOf(kind) < 0) {
      App.toast("Justificatif", "Ajoutez le document : seul un profil LinkedIn ou un portfolio peut être donné par lien.", "warn");
      return;
    }
    if (!hasFile && !link) {
      App.toast("Justificatif", "Indiquez le lien du profil LinkedIn ou du portfolio.", "warn");
      return;
    }
    const fd = new FormData();
    fd.append("kind", kind);
    fd.append("label", f.label.value.trim());
    if (link) fd.append("url", link);
    if (hasFile) fd.append("file", f.file.files[0]);
    try {
      await API.api("/prep/trainer/me/proofs", { method: "POST", formData: fd });
      f.reset();
      syncProofFields();
      App.toast("Justificatif ajouté", "L’équipe HireLink le consultera lors de la vérification.", "ok");
      loadProofs();
    } catch (err) { App.toast("Justificatif refusé", err.message || "", "danger"); }
  });

  function fillPacks() {
    const sel = $("tr-pack");
    const keep = sel.value;
    sel.innerHTML = '<option value="">Tous mes packs</option>' + ((me && me.packs) || []).map((p) => '<option value="' + p.id + '">' + esc(p.label) + "</option>").join("");
    if ([].some.call(sel.options, (o) => o.value === keep)) sel.value = keep;
    fillSlotPacks();
  }

  async function loadMe() {
    try {
      me = await API.api("/prep/trainer/me", { noDedupe: true });
      renderCommit();
      await loadPhoto();
      fillPacks();
      if (view === "profil") { paintProfile(); loadProofs(); }
      if (view === "tableau") loadDashboard();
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
    const bio = f.elements.bio.value.trim();
    if (bio.length < 40) return App.toast("Profil", "La présentation doit faire au moins 40 caractères.", "warn");
    if (!chosen.length) return App.toast("Profil", "Cochez au moins un pack.", "warn");
    if (chosen.length > maxPacks()) return App.toast("Profil", maxPacks() + " packs au plus.", "warn");
    const sec = pick("secondarySectors").filter((k) => k !== f.elements.mainSector.value);
    if (sec.length > 3) return App.toast("Profil", "Choisissez au plus 3 domaines secondaires.", "warn");
    const skills = [].map.call(f.querySelectorAll('[data-row="skill"]'), (r) => ({
      name: r.querySelector('[name="skillName"]').value.trim(),
      category: r.querySelector('[name="skillCat"]').value.trim(),
      level: Number(r.querySelector('[name="skillLevel"]').value),
    })).filter((x) => x.name);
    const languages = [].map.call(f.querySelectorAll('[data-row="lang"]'), (r) => ({
      code: r.querySelector('[name="langCode"]').value, level: r.querySelector('[name="langLevel"]').value,
    })).filter((x) => x.code);
    const btn = f.querySelector('button[type="submit"]');
    btn.disabled = true;
    try {
      me = await API.api("/prep/trainer/me", {
        method: "PATCH",
        body: {
          headline: f.elements.headline.value.trim(),
          bio,
          mainSector: f.elements.mainSector.value,
          secondarySectors: sec,
          yearsExperience: f.elements.yearsExperience.value.trim(),
          skills,
          languages,
          interests: f.elements.interests.value.trim(),
          experience: f.elements.experience.value.trim(),
          education: f.elements.education.value.trim(),
          certifications: f.elements.certifications.value.trim(),
          domains: chosen.map((i) => i.dataset.code),
          packIds: chosen.map((i) => i.value),
          deliveryMethods: pick("deliveryMethods"),
          phone: f.elements.phone.value.trim(),
          profileUrl: f.elements.profileUrl.value.trim(),
        },
      });
      fillPacks();
      paintProfile();
      App.toast("Profil", "Profil enregistré.", "ok");
    } catch (err) {
      btn.disabled = false;
      fail("Profil")(err);
    }
  });
  $("tr-profile").addEventListener("input", (e) => { if (e.target.id === "tr-bio") syncBio(); });
  $("tr-profile").addEventListener("change", (e) => { if (e.target.name === "packIds") syncPacks(); });
  $("tr-profile").addEventListener("click", (e) => {
    const fmt = e.target.closest("[data-fmt]");
    if (fmt) {
      const t = $("tr-bio");
      const k = fmt.getAttribute("data-fmt");
      if (k === "bold") wrapSel(t, "**", "**");
      else if (k === "italic") wrapSel(t, "*", "*");
      else if (k === "hook") wrapSel(t, "", "", "> ");
      else wrapSel(t, "", "", "- ");
      return;
    }
    const add = e.target.closest("[data-add]");
    if (add) {
      const kind = add.getAttribute("data-add");
      const host = $(kind === "skill" ? "tr-skills" : "tr-langs");
      if (kind === "skill" && host.children.length >= 20) return App.toast("Profil", "20 compétences maximum.", "warn");
      host.insertAdjacentHTML("beforeend", kind === "skill" ? skillRow(null, host.children.length) : langRow(null));
      host.lastElementChild.querySelector("input,select").focus();
      return;
    }
    const rm = e.target.closest("[data-rm]");
    if (rm) rm.closest(".tr-row").remove();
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

  /* ---------------- tableau de bord ---------------- */
  function stats() {
    const live = rows.filter((r) => r.status !== "CANCELLED");
    const items = (earnings && earnings.items) || [];
    const sum = (st) => items.filter((i) => i.status === st).reduce((a, i) => a + Number(i.expertAmount || 0), 0);
    return {
      total: live.length,
      open: live.filter((r) => OPEN.indexOf(r.status) >= 0).length,
      upcoming: live.filter((r) => r.scheduledAt && new Date(r.scheduledAt).getTime() > Date.now()).length,
      completed: live.filter((r) => r.status === "COMPLETED").length,
      sessions: live.reduce((a, r) => a + Number(r.sessionsDone || 0), 0),
      avg: ratingsData && ratingsData.count ? Number(ratingsData.average) : null,
      count: ratingsData ? Number(ratingsData.count || 0) : 0,
      due: sum("DUE"),
      paid: sum("PAID"),
    };
  }
  function statusCard() {
    const st = me.verificationStatus;
    const caseSt = me.verificationCaseStatus || st;
    const av = me.availability || "ACTIVE";
    const missing = checklist().filter((c) => !c.ok);
    const nProofs = (proofs || []).length;
    const packs = me.packs || [];
    const approved = packs.filter((p) => p.approved);
    const pending = packs.length - approved.length;
    let head, text, cls;
    if (me.suspended) {
      cls = "is-rejected"; head = "Profil suspendu";
      text = "Votre profil est suspendu après trois annulations ou absences signalées : les séances non réalisées ont été remboursées et vous n’êtes plus proposé aux candidats. Écrivez à support@hirelink.ma.";
    } else if (caseSt === "SUSPENDED") {
      cls = "is-rejected"; head = "Profil suspendu";
      text = (me.verificationNote || "L’équipe HireLink a suspendu votre profil.") + " Vous n’êtes plus visible ni réservable. Écrivez à support@hirelink.ma pour en discuter.";
    } else if (caseSt === "REJECTED") {
      cls = "is-rejected"; head = "Profil non validé";
      text = (me.verificationNote || "L’équipe HireLink n’a pas pu valider votre profil.") + " Corrigez votre profil puis écrivez à support@hirelink.ma.";
    } else if (caseSt === "CHANGES_REQUESTED") {
      cls = "is-pending"; head = "Corrections demandées";
      text = (me.verificationNote || "L’équipe HireLink attend des corrections.") + " Mettez à jour votre dossier de vérification puis soumettez-le à nouveau.";
    } else if (caseSt === "DRAFT" || caseSt === "NOT_STARTED") {
      cls = "is-pending"; head = "Dossier à compléter";
      text = "Votre profil est invisible pour les candidats. Complétez votre dossier de vérification (identité, diplôme, spécialités) et soumettez-le à l’équipe HireLink.";
    } else if (caseSt === "PENDING") {
      cls = "is-pending"; head = "En attente de validation";
      text = "Votre profil est invisible pour les candidats tant que l’équipe HireLink ne l’a pas validé. Complétez les éléments ci-dessous et ajoutez vos justificatifs pour accélérer la vérification.";
    } else if (!me.published) {
      cls = "is-pending"; head = "Validé, en attente de publication";
      text = approved.length
        ? "Votre profil est validé. L’équipe HireLink le publie sur vos packs : il sera alors visible par les candidats."
        : "Votre profil est validé, mais aucun de vos packs n’a encore de spécialité approuvée : demandez la validation de la spécialité correspondante dans votre dossier de vérification.";
    } else if (av === "INACTIVE") {
      cls = "is-paused"; head = "Profil en pause";
      text = "Vous êtes masqué des nouveaux candidats. Repassez « Disponible » pour être proposé aux candidats.";
    } else {
      cls = "is-live"; head = av === "BUSY" ? "Visible · agenda chargé" : "Visible par les candidats";
      text = "Les candidats vous trouvent sur " + approved.length + " pack(s) validé(s) : " + (approved.map((p) => p.label).join(", ") || "aucun") +
        (pending ? " · " + pending + " pack(s) coché(s) attendent l’approbation de leur spécialité." : "") +
        (me.reducedVisibility ? " · Visibilité réduite : vous apparaissez après les autres experts." : "") +
        (me.penaltyStrikes ? " · Pénalité(s) : " + me.penaltyStrikes + "/3." : "") + ".";
    }
    return '<section class="tr-card tr-status ' + cls + '"><div class="tr-status__head"><span class="tr-dot"></span><div><h2>' + esc(head) + "</h2><p>" + esc(text) + "</p></div></div>" +
      '<div class="tr-status__grid">' +
        "<div><h3>Disponibilité</h3>" +
          '<div class="tr-seg" role="radiogroup" aria-label="Disponibilité">' + Object.keys(AVAIL).map((k) =>
            '<button type="button" role="radio" aria-checked="' + (k === av) + '" class="' + (k === av ? "is-on" : "") + '" data-avail="' + k + '">' + esc(AVAIL[k].label) + "</button>").join("") + "</div>" +
          '<p class="tr-hint">' + esc(AVAIL[av].hint) + "</p>" +
          '<div class="tr-lead"><label for="tr-lead">Préavis avant une séance (heures)</label>' +
            '<div class="tr-lead__row"><input id="tr-lead" type="number" min="12" max="168" step="12" value="' + esc(me.leadTimeHours == null ? "" : String(me.leadTimeHours)) + '" placeholder="12 (défaut)" />' +
            '<button type="button" class="btn btn-soft btn-sm" data-lead-save>Enregistrer</button></div>' +
            '<p class="tr-hint">Au moins 12 h, au plus 168 h. Un pack peut imposer un préavis plus long : le plus long s’applique.</p></div>' +
          '<div class="tr-lead"><label for="tr-cap">Plafond de charge (candidats simultanés)</label>' +
            '<p class="tr-hint"><b>' + esc(String(me.activePacks || 0)) + " / " + esc(String(me.maxActivePacks || 10)) + "</b> engagé(s) aujourd’hui" +
              (me.full ? " · plafond atteint : les nouvelles réservations sont refusées." : " · reste " + esc(String(me.remainingSlots == null ? 10 : me.remainingSlots)) + " place(s).") + "</p>" +
            '<div class="tr-lead__row"><input id="tr-cap" type="number" min="1" max="10" step="1" value="' + esc(me.maxActivePacks == null ? "" : String(me.maxActivePacks)) + '" placeholder="10 (défaut)" />' +
            '<button type="button" class="btn btn-soft btn-sm" data-cap-save>Enregistrer</button></div>' +
            '<p class="tr-hint">Entre 1 et 10. Un expert complet n’est plus proposé aux nouveaux candidats ; vos accompagnements en cours continuent.</p></div></div>' +
        "<div><h3>Justificatifs</h3><p>" + (nProofs ? "<b>" + nProofs + "</b> justificatif(s) envoyé(s) · " + (caseSt === "APPROVED" ? "vérifiés lors de la validation" : "en cours d’examen par l’équipe") : "Aucun justificatif envoyé.") + "</p>" +
          '<button type="button" class="btn btn-soft btn-sm" data-target="proofs">Gérer mes justificatifs</button></div>' +
        "<div><h3>Packs</h3><p><b>" + approved.length + " / " + packs.length + "</b> pack(s) validé(s) sur " + maxPacks() + "</p>" +
          (pending ? '<p class="tr-hint">' + pending + " en attente d’approbation de spécialité.</p>" : "") +
          '<a class="btn btn-soft btn-sm" href="#profil">Choisir mes packs</a></div>' +
      "</div>" +
      (missing.length && caseSt !== "APPROVED" ? '<p class="tr-hint">Il manque : ' + missing.map((c) => esc(c.label.toLowerCase())).join(", ") + ".</p>" : "") +
      "</section>";
  }
  function paintDashboard() {
    const box = $("tr-dash");
    if (!box || !me) return;
    const k = stats();
    const pct = completeness();
    const list = checklist();
    const upcoming = slots.filter((x) => x.booked && new Date(x.endsAt) > new Date()).slice(0, 5);
    const n = (notifs || []).slice(0, 5);
    box.innerHTML =
      statusCard() +
      '<div class="tr-kpis tr-kpis--6">' +
        '<div class="tr-kpi"><span>Packs payés</span><strong>' + k.total + "</strong><em>" + k.open + " en cours</em></div>" +
        '<div class="tr-kpi"><span>Séances réalisées</span><strong>' + k.sessions + "</strong><em>" + k.completed + " accompagnement(s) terminé(s)</em></div>" +
        '<div class="tr-kpi"><span>Note moyenne</span><strong>' + (k.avg == null ? "Pas encore d’avis" : esc(k.avg.toLocaleString("fr-FR", { maximumFractionDigits: 1 })) + " / 5") + "</strong><em>" + k.count + " avis</em></div>" +
        '<div class="tr-kpi"><span>Séances à venir</span><strong>' + k.upcoming + "</strong><em>dans votre planning</em></div>" +
        '<div class="tr-kpi"><span>À verser</span><strong>' + esc(mad(k.due)) + '</strong><em>packs terminés, versement à venir</em></div>' +
        '<div class="tr-kpi"><span>Déjà versé</span><strong>' + esc(mad(k.paid)) + "</strong><em>" + '<a href="#paiements">Détail des paiements</a></em></div>' +
      "</div>" +
      '<div class="tr-dashgrid">' +
        '<section class="tr-card"><div class="tr-cardhead"><h2>Prochaines séances</h2><a class="btn btn-ghost btn-sm" href="#planning">Planning</a></div>' +
          (upcoming.length ? '<ul class="tr-agenda">' + upcoming.map((x) =>
            "<li><time>" + esc(when(x.startsAt, { dateStyle: "medium", timeStyle: undefined })) + "<b>" + esc(hour(x.startsAt)) + " – " + esc(hour(x.endsAt)) + "</b></time><div><strong>" + esc(x.candidateName || "Candidat") + "</strong><span>" + esc(x.packLabel || "") + "</span></div></li>").join("") + "</ul>"
            : '<p class="tr-muted">Aucune séance réservée pour le moment. Les candidats réservent parmi vos créneaux libres.</p>') + "</section>" +
        '<section class="tr-card"><div class="tr-cardhead"><h2>Complétude du profil</h2><b class="tr-pct">' + pct + " %</b></div>" + meterHtml(pct) +
          '<ul class="tr-check">' + list.map((c) => '<li class="' + (c.ok ? "is-ok" : "") + '"><span aria-hidden="true">' + (c.ok ? "✓" : "○") + "</span>" + esc(c.label) + (c.opt ? " <small>(recommandé)</small>" : "") +
            (c.ok || !c.target ? "" : ' <button type="button" class="btn btn-ghost btn-sm" data-target="' + esc(c.k) + '">Compléter</button>') + "</li>").join("") + "</ul>" +
          '<div class="tr-actions"><button type="button" class="btn btn-primary btn-sm" data-preview>Aperçu de mon profil</button></div></section>' +
        '<section class="tr-card"><div class="tr-cardhead"><h2>Notifications</h2><a class="btn btn-ghost btn-sm" href="notifications.html">Tout voir</a></div>' +
          (n.length ? '<ul class="tr-notifs">' + n.map((x) => '<li class="' + (x.read ? "" : "is-unread") + '"><strong>' + esc(x.title || "") + "</strong>" + (x.body ? "<span>" + esc(x.body) + "</span>" : "") + "<time>" + esc(when(x.at)) + "</time></li>").join("") + "</ul>"
            : '<p class="tr-muted">Aucune notification récente.</p>') + "</section>" +
        '<section class="tr-card"><div class="tr-cardhead"><h2>Derniers packs</h2><a class="btn btn-ghost btn-sm" href="#historique">Historique</a></div>' +
          (rows.length ? '<ul class="tr-mini">' + rows.slice(0, 5).map((r) => { const st = stateOf(r); return "<li><div><strong>" + esc(r.candidateName || "Candidat") + "</strong><span>" + esc(r.packLabel || "") + " · " + esc(r.progressLabel || "") + '</span></div><span class="tr-badge is-' + st.toLowerCase() + '">' + esc(STATE_FR[st] || st) + "</span></li>"; }).join("") + "</ul>"
            : '<p class="tr-muted">Aucun pack pour le moment.</p>') + "</section>" +
      "</div>";
  }
  async function loadDashboard() {
    if (!$("tr-dash")) return;
    if (!me) { $("tr-dash").innerHTML = '<div class="tr-empty">Chargement…</div>'; return; }
    paintDashboard();
    const jobs = [
      API.api("/prep/trainer/ratings", { noDedupe: true }).then((r) => { ratingsData = r; }).catch(() => {}),
      API.api("/prep/trainer/earnings").then((r) => { earnings = r; }).catch(() => {}),
      API.api("/prep/trainer/slots").then((r) => { slots = Array.isArray(r) ? r : []; }).catch(() => {}),
      API.api("/prep/trainer/calendar").then((r) => { cal = r; }).catch(() => {}),
      API.api("/prep/trainer/me/proofs", { noDedupe: true }).then((r) => { proofs = Array.isArray(r) ? r : []; }).catch(() => {}),
      API.api("/notifications").then((r) => { notifs = Array.isArray(r) ? r : []; }).catch(() => {}),
    ];
    await Promise.all(jobs);
    if (view === "tableau") paintDashboard();
  }
  $("tr-dash") && $("tr-dash").addEventListener("click", async (e) => {
    if (e.target.closest("[data-lead-save]")) {
      const inp = $("tr-lead");
      const v = inp ? inp.value.trim() : "";
      try {
        me = await API.api("/prep/trainer/me", { method: "PATCH", body: { leadTimeHours: v } });
        App.toast("Préavis", "Enregistré : " + (me.effectiveLeadTimeHours || 12) + " h avant une séance.", "ok");
        paintDashboard();
      } catch (err) { fail("Préavis")(err); }
      return;
    }
    if (e.target.closest("[data-cap-save]")) {
      const inp = $("tr-cap");
      const v = inp ? inp.value.trim() : "";
      try {
        me = await API.api("/prep/trainer/me", { method: "PATCH", body: { maxActivePacks: v } });
        App.toast("Plafond de charge", "Enregistré : " + (me.maxActivePacks || 10) + " candidat(s) simultané(s) au plus.", "ok");
        paintDashboard();
      } catch (err) { fail("Plafond de charge")(err); }
      return;
    }
    const b = e.target.closest("[data-avail]");
    if (!b || b.classList.contains("is-on")) return;
    const v = b.getAttribute("data-avail");
    try {
      me = await API.api("/prep/trainer/me", { method: "PATCH", body: { availability: v } });
      App.toast("Disponibilité", AVAIL[v].label + " : " + AVAIL[v].hint, "ok");
      paintDashboard();
    } catch (err) { fail("Disponibilité")(err); }
  });

  /* ---------------- historique des packs ---------------- */
  function paintHistory() {
    const box = $("tr-history");
    if (!box) return;
    if (!rows.length) { box.innerHTML = '<div class="tr-empty">Aucun pack pour le moment.</div>'; return; }
    const counts = {};
    rows.forEach((r) => { const st = stateOf(r); counts[st] = (counts[st] || 0) + 1; });
    box.innerHTML = '<div class="tr-legend">' + Object.keys(STATE_FR).filter((k) => counts[k]).map((k) =>
        '<span class="tr-badge is-' + k.toLowerCase() + '">' + esc(STATE_FR[k]) + " · " + counts[k] + "</span>").join("") + "</div>" +
      '<div class="tr-tablewrap"><table class="tr-table"><thead><tr><th>Acheté le</th><th>Candidat</th><th>Pack</th><th>Avancement</th><th>Votre part</th><th>Statut</th></tr></thead><tbody>' +
      rows.map((r) => { const st = stateOf(r); return "<tr><td>" + esc(when(r.createdAt, { timeStyle: undefined })) + "</td><td>" + esc(r.candidateName || "Candidat") + "</td><td>" + esc(r.packLabel || "Pack") +
        "</td><td>" + esc(String(r.sessionsDone || 0)) + " / " + esc(String(r.sessionCount || 1)) + " séance(s)" + (r.scheduledAt ? '<small class="tr-sub">prochaine : ' + esc(when(r.scheduledAt)) + "</small>" : "") +
        "</td><td><b>" + esc(mad(r.expertAmount)) + '</b></td><td><span class="tr-badge is-' + st.toLowerCase() + '">' + esc(STATE_FR[st] || st) + "</span>" +
        (r.ratingStars ? '<small class="tr-sub">' + "★".repeat(r.ratingStars) + "</small>" : "") + "</td></tr>"; }).join("") + "</tbody></table></div>";
  }

  /* ---------------- planning : horaires, journées fermées, semaine ---------------- */
  const DAYS = ["", "Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche"];
  let weekFrom = null;
  async function loadCalendar() {
    const box = $("tr-cal");
    if (!box) return;
    try {
      cal = await API.api("/prep/trainer/calendar" + (weekFrom ? "?from=" + weekFrom : ""), { noDedupe: true });
      paintCalendar();
    } catch (err) {
      box.innerHTML = '<div class="tr-empty">' + esc(err.message || "Agenda indisponible.") + "</div>";
    }
  }
  function ruleRow(r) {
    r = r || { dayOfWeek: 1, start: "09:00", end: "12:00", slotMinutes: 60 };
    const lens = (cal && cal.slotLengths) || [30, 45, 60, 90, 120];
    return '<div class="tr-row" data-row="rule"><select name="dow" aria-label="Jour">' + [1, 2, 3, 4, 5, 6, 7].map((d) => '<option value="' + d + '"' + (d === r.dayOfWeek ? " selected" : "") + ">" + DAYS[d] + "</option>").join("") + "</select>" +
      '<input type="time" name="rs" step="900" value="' + esc(r.start) + '" aria-label="Début" /><input type="time" name="re" step="900" value="' + esc(r.end) + '" aria-label="Fin" />' +
      '<select name="len" aria-label="Durée d’un créneau">' + lens.map((m) => '<option value="' + m + '"' + (m === r.slotMinutes ? " selected" : "") + ">" + m + " min</option>").join("") + "</select>" +
      '<button type="button" class="btn btn-ghost btn-sm" data-rm aria-label="Retirer">×</button></div>';
  }
  function paintCalendar() {
    const box = $("tr-cal");
    if (!box || !cal) return;
    const days = cal.days || [];
    const weekly = cal.weekly || [];
    const blockedDays = cal.blockedDays || [];
    box.innerHTML =
      '<section class="tr-card tr-plan-block">' +
        '<div class="tr-cardhead"><h2>Ma semaine</h2><div class="tr-actions">' +
          '<button type="button" class="btn btn-ghost btn-sm" data-week="-7" aria-label="Semaine précédente">‹</button>' +
          '<span class="tr-hint">Semaine du ' + esc(window.HireLinkDates.date(cal.weekStart, "", TZ)) + "</span>" +
          '<button type="button" class="btn btn-ghost btn-sm" data-week="7" aria-label="Semaine suivante">›</button></div></div>' +
        '<div class="tr-week">' + days.map((d) => '<div class="tr-day' + (d.blocked ? " is-closed" : "") + (d.past ? " is-past" : "") + '"><h3>' + esc(d.label) + " <small>" + esc(d.date.slice(8, 10) + "/" + d.date.slice(5, 7)) + "</small></h3>" +
          (d.blocked ? '<p class="tr-hint">Fermé' + (d.blockedNote ? " · " + esc(d.blockedNote) : "") + "</p>" : "") +
          ((d.slots || []).length ? (d.slots || []).slice(0, 8).map((x) => '<span class="tr-chip is-' + String(x.state).toLowerCase() + '" title="' + esc(x.state === "BOOKED" ? (x.candidateName || "") + " · " + (x.packLabel || "") : "Libre") + '">' + esc(hour(x.startsAt)) +
            (x.state === "BOOKED" ? " · " + esc((x.candidateName || "").split(" ")[0]) : "") + "</span>").join("") + ((d.slots || []).length > 8 ? '<small class="tr-hint">+' + ((d.slots || []).length - 8) + "</small>" : "")
            : d.blocked ? "" : '<p class="tr-hint">Aucun créneau</p>') + "</div>").join("") + "</div>" +
        '<div class="tr-legend"><span class="tr-chip">Libre · proposé aux candidats</span><span class="tr-chip is-booked">Réservé · séance planifiée</span><span class="tr-hint">Case hachurée = journée fermée</span></div>' +
        '<p class="tr-hint">Les créneaux sont réservables au moins ' + esc(String(cal.leadTimeHours || 12)) + " h à l’avance, sur " + esc(String(cal.horizonDays || 28)) + " jours.</p></section>" +
      '<form class="tr-card tr-plan-block" id="tr-weekly-form">' +
        '<div class="tr-cardhead"><h2>Horaires de la semaine</h2><span class="tr-tag">tous mes packs</span></div>' +
        '<p class="tr-hint">Disponibilités récurrentes, découpées en créneaux automatiques. Elles valent pour tous vos packs ; pour un pack précis, ajoutez un créneau ponctuel.</p>' +
        '<div class="tr-rows" id="tr-rules">' + (weekly.length ? weekly.map(ruleRow).join("") : '<p class="tr-muted">Aucune plage récurrente : ajoutez-en une pour ouvrir des créneaux chaque semaine.</p>') + "</div>" +
        '<div class="tr-actions"><button type="button" class="btn btn-soft btn-sm" data-add-rule>+ Ajouter une plage</button><button type="submit" class="btn btn-primary btn-sm">Enregistrer les horaires</button></div></form>' +
      '<section class="tr-card tr-plan-block">' +
        '<div class="tr-cardhead"><h2>Journées fermées</h2><span class="tr-tag">' + blockedDays.length + (blockedDays.length === 1 ? " jour" : " jours") + "</span></div>" +
        '<p class="tr-hint">Congés, déplacement : aucun créneau n’est proposé ces jours-là, même si un horaire récurrent existe.</p>' +
        '<ul class="tr-mini">' + (blockedDays.length ? blockedDays.map((b) => "<li><div><strong>" + esc(window.HireLinkDates.dateWithWeekday(b.day, TZ)) + "</strong>" + (b.note ? "<span>" + esc(b.note) + "</span>" : "") + '</div><button type="button" class="btn btn-ghost btn-sm" data-unblock="' + b.id + '">Rouvrir</button></li>').join("") : '<li class="tr-muted">Aucune journée fermée.</li>') + "</ul>" +
        '<form class="tr-form tr-form--3" id="tr-block-form"><label>Date <input type="date" name="day" required /></label><label>Motif (facultatif) <input name="note" maxlength="120" /></label><button type="submit" class="btn btn-soft">Fermer ce jour</button></form></section>';
    paintPlanningOverview();
  }
  $("tr-cal") && $("tr-cal").addEventListener("click", async (e) => {
    const w = e.target.closest("[data-week]");
    if (w) {
      const d = new Date((cal ? cal.weekStart : new Date().toISOString().slice(0, 10)) + "T12:00:00Z");
      d.setUTCDate(d.getUTCDate() + Number(w.getAttribute("data-week")));
      weekFrom = d.toISOString().slice(0, 10);
      return loadCalendar();
    }
    if (e.target.closest("[data-add-rule]")) { $("tr-rules").insertAdjacentHTML("beforeend", ruleRow(null)); return; }
    const rm = e.target.closest("[data-rm]");
    if (rm) { rm.closest(".tr-row").remove(); return; }
    const ub = e.target.closest("[data-unblock]");
    if (ub) {
      try { await API.api("/prep/trainer/blocked-days/" + ub.getAttribute("data-unblock"), { method: "DELETE" }); loadCalendar(); }
      catch (err) { fail("Planning")(err); }
    }
  });
  $("tr-cal") && $("tr-cal").addEventListener("submit", async (e) => {
    e.preventDefault();
    if (e.target.id === "tr-weekly-form") {
      const body = [].map.call(e.target.querySelectorAll('[data-row="rule"]'), (r) => ({
        dayOfWeek: Number(r.querySelector('[name="dow"]').value), start: r.querySelector('[name="rs"]').value,
        end: r.querySelector('[name="re"]').value, slotMinutes: Number(r.querySelector('[name="len"]').value),
      }));
      if (body.some((r) => !r.start || !r.end || r.end <= r.start)) return App.toast("Planning", "Chaque plage doit finir après son début.", "warn");
      try { await API.api("/prep/trainer/weekly-hours", { method: "PUT", body }); App.toast("Planning", "Horaires enregistrés.", "ok"); loadCalendar(); }
      catch (err) { fail("Planning")(err); }
    }
    if (e.target.id === "tr-block-form") {
      const f = e.target.elements;
      try { await API.api("/prep/trainer/blocked-days", { method: "POST", body: { day: f.day.value, note: f.note.value.trim() } }); App.toast("Planning", "Journée fermée.", "ok"); loadCalendar(); }
      catch (err) { fail("Planning")(err); }
    }
  });
  function fillSlotPacks() {
    const sel = $("tr-slot-pack");
    if (!sel) return;
    sel.innerHTML = '<option value="">Tous mes packs</option>' + ((me && me.packs) || []).map((p) => '<option value="' + p.id + '">' + esc(p.label) + "</option>").join("");
  }

  /* ---------------- aperçu du profil (vue candidat) ---------------- */
  function previewHtml(p, rv) {
    const stars = (n) => { const r = Math.round(n); return "★★★★★".slice(0, r) + "☆☆☆☆☆".slice(0, 5 - r); };
    const count = Number((rv && rv.count) || 0);
    const avg = count ? Number(rv.average) : null;
    const block = (title, html) => (html ? '<section class="tr-pv__block"><h3>' + esc(title) + "</h3>" + html + "</section>" : "");
    const chips = (arr) => (arr && arr.length ? '<div class="tr-pv__chips">' + arr.map((x) => "<span>" + esc(x) + "</span>").join("") + "</div>" : "");
    const av = p.availability || "ACTIVE";
    return '<div class="tr-pv__head"><div class="tr-avatar">' + (photoUrl ? '<img src="' + photoUrl + '" alt="" />' : "<span>" + esc(p.initials || "") + "</span>") + "</div><div>" +
        "<h2>" + esc(p.fullName || "") + "</h2>" + (p.headline ? '<p class="tr-pv__headline">' + esc(p.headline) + "</p>" : "") +
        '<p class="tr-pv__meta">' + (count
          ? '<span class="tr-stars">' + stars(avg) + "</span> " + esc(avg.toLocaleString("fr-FR", { maximumFractionDigits: 1 })) + " · " + count + " avis"
          : "Nouveau · aucun avis pour le moment") +
        (p.yearsExperience != null ? " · " + p.yearsExperience + " ans d’expérience" : "") + (p.mainSectorLabel ? " · " + esc(p.mainSectorLabel) : "") + "</p>" +
        (av === "BUSY" ? '<span class="tr-badge">Agenda chargé</span>' : "") + "</div></div>" +
      block("Présentation", p.bio ? '<div class="rt">' + RT.render(p.bio) + "</div>" : "") +
      block("Compétences", (p.skills || []).length ? '<ul class="tr-pv__skills">' + p.skills.map((k) => "<li><span>" + esc(k.name) + '</span><span class="tr-stars" aria-label="niveau ' + k.level + ' sur 5">' + stars(k.level) + "</span></li>").join("") + "</ul>" : "") +
      block("Parcours professionnel", p.experience ? '<div class="rt">' + RT.render(p.experience) + "</div>" : "") +
      block("Formations", (p.education || []).length ? "<ul>" + p.education.map((x) => "<li>" + esc(x) + "</li>").join("") + "</ul>" : "") +
      block("Certifications", (p.certifications || []).length ? "<ul>" + p.certifications.map((x) => "<li>" + esc(x) + "</li>").join("") + "</ul>" : "") +
      block("Langues", chips((p.languages || []).map((l) => l.label + (l.level ? " · " + (LEVELS_FR[l.level] || l.level) : "")))) +
      block("Centres d’intérêt", chips(p.interests || [])) +
      block("Accompagnement", chips(p.deliveryMethods || [])) +
      block("Packs proposés", chips((p.packs || []).map((x) => x.label))) +
      block("Avis des candidats", rv && (rv.items || []).length ? '<ul class="tr-pv__reviews">' + rv.items.slice(0, 5).map((r) =>
        '<li><span class="tr-stars">' + stars(r.stars) + "</span> <small>" + esc(when(r.createdAt, { timeStyle: undefined })) + (r.packLabel ? " · " + esc(r.packLabel) : "") + "</small>" + (r.comment ? "<p>" + esc(r.comment) + "</p>" : "") +
        (r.reply || r.expertReply ? '<p class="tr-pv__reply"><b>Votre réponse :</b> ' + esc(r.reply || r.expertReply) + "</p>" : "") + "</li>").join("") + "</ul>" : "");
  }
  async function openPreview() {
    if (!me) return;
    if (!ratingsData) { try { ratingsData = await API.api("/prep/trainer/ratings", { noDedupe: true }); } catch (_) { ratingsData = null; } }
    let dlg = $("tr-preview");
    if (!dlg) {
      document.body.insertAdjacentHTML("beforeend", '<div class="tr-pv" id="tr-preview" role="dialog" aria-modal="true" aria-labelledby="tr-pv-t" hidden><div class="tr-pv__card">' +
        '<header class="tr-pv__bar"><p id="tr-pv-t"><b>Aperçu</b> · votre profil tel que les candidats le voient</p><button type="button" class="btn btn-ghost btn-sm" data-close aria-label="Fermer">✕</button></header>' +
        '<div class="tr-pv__body" id="tr-pv-body"></div></div></div>');
      dlg = $("tr-preview");
      dlg.addEventListener("click", (e) => { if (e.target === dlg || e.target.closest("[data-close]")) closePreview(); });
      document.addEventListener("keydown", (e) => { if (e.key === "Escape" && !dlg.hidden) closePreview(); });
    }
    $("tr-pv-body").innerHTML = (me.visibleToCandidates ? "" : '<p class="tr-pv__note">Votre profil n’est pas encore visible : voici ce que les candidats verront une fois validé et publié.</p>') + previewHtml(me, ratingsData);
    dlg.hidden = false;
    document.body.classList.add("tr-noscroll");
    dlg.querySelector("[data-close]").focus();
  }
  function closePreview() {
    const dlg = $("tr-preview");
    if (dlg) dlg.hidden = true;
    document.body.classList.remove("tr-noscroll");
  }
  document.addEventListener("click", (e) => {
    if (e.target.closest("[data-preview]")) { e.preventDefault(); openPreview(); return; }
    const g = e.target.closest("[data-target]");
    if (!g) return;
    e.preventDefault();
    const key = g.getAttribute("data-target");
    const hit = checklist().filter((c) => c.k === key)[0];
    gotoTarget((hit && hit.target) || FIELD_TARGETS[key]);
  });

  /* ---------------- commun ---------------- */
  $("tr-pack").addEventListener("change", () => {
    if (view === "clients") paintExpertPacks();
    if (view === "planning") { paintSlots(); paintPlanningOverview(); }
    if (view === "paiements") paintEarnings();
  });
  $("tr-refresh").addEventListener("click", () => {
    loadMe().then(() => loadRequests()).then(() => show(view));
  });
  const search = $("rc-search");
  if (search) search.addEventListener("input", () => { if (view === "clients") paintExpertPacks(); });

  loadMe().then(() => loadRequests()).then(() => show(view));
})();
