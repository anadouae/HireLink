/** Paramètres recruteur : compte, photo, alertes, apparence, formules. */
(function () {
  const RC = HireLinkApp;
  const session = RC.mount({ active: "settings", title: "Paramètres" });
  if (!session) return;
  const $ = (id) => document.getElementById(id);
  const photoKey = "hirelink.photo." + (session.userId || "me");

  function openTab(id) {
    document.querySelectorAll(".rc-tab").forEach((b) => b.classList.toggle("is-on", b.dataset.t === id));
    document.querySelectorAll(".rc-panel").forEach((p) => (p.hidden = p.id !== "tab-" + id));
  }
  document.querySelector(".rc-tabs").addEventListener("click", (e) => {
    const b = e.target.closest(".rc-tab");
    if (!b) return;
    openTab(b.dataset.t);
    history.replaceState(null, "", "#" + b.dataset.t);
  });
  const hash = () => { const h = location.hash.slice(1); openTab(["compte", "alertes", "apparence", "plans"].includes(h) ? h : "compte"); };
  hash();
  window.addEventListener("hashchange", hash);

  /* Compte */
  HireLinkAPI.api("/me").then((p) => {
    $("set-name").value = (p.fullName || "").replace(/\s*\(alias\)\s*/i, "");
    $("set-email").value = p.email || session.email || "";
    $("set-role").textContent = (RC.getOrg() && RC.ROLE_FR[RC.getOrg().myRole]) || "Recruteur";
    $("n-mail").checked = p.emailNotifications !== false;
    paintPhoto();
  }).catch((err) => RC.toast("Profil", err.message, "danger"));
  document.addEventListener("rc:org", (e) => { $("set-role").textContent = RC.ROLE_FR[e.detail.myRole] || "Recruteur"; refreshBilling(); });

  $("form-account").addEventListener("submit", async (e) => {
    e.preventDefault();
    const name = $("set-name").value.trim();
    if (!name) { RC.toast("Nom requis", "Indiquez votre nom complet.", "warn"); return; }
    const btn = e.submitter;
    RC.busy(btn, true);
    try {
      const p = await HireLinkAPI.api("/me", { method: "PATCH", body: { fullName: name } });
      const s = HireLinkAPI.getSession();
      if (s) { s.fullName = p.fullName || name; localStorage.setItem("hirelink.session", JSON.stringify(s)); }
      RC.toast("Compte", "Profil mis à jour", "ok");
      const card = document.querySelector(".card, .panel, form");
      if (card) {
        card.classList.remove("hl-saved-flash");
        void card.offsetWidth;
        card.classList.add("hl-saved-flash");
      }
      RC.paintProfile();
    } catch (err) { RC.toast("Compte", err.message, "danger"); } finally { RC.busy(btn, false); }
  });

  let photoGen = 0;
  async function paintPhoto() {
    const gen = ++photoGen;
    const img = $("pf-photo"), fb = $("pf-photo-fallback");
    fb.textContent = RC.initials($("set-name").value || session.fullName);
    try {
      const res = await HireLinkAPI.authFetch("/account/avatar?t=" + Date.now());
      if (gen !== photoGen) return;
      if (!res.ok || res.status === 204) throw new Error("none");
      img.src = URL.createObjectURL(await res.blob());
      img.hidden = false;
      fb.hidden = true;
    } catch (_) {
      if (gen !== photoGen) return;
      img.hidden = true;
      fb.hidden = false;
    }
    RC.paintProfile();
  }
  $("btn-photo-pick").addEventListener("click", () => $("pf-photo-file").click());
  $("btn-photo-clear").addEventListener("click", async () => {
    try {
      await HireLinkAPI.api("/account/avatar", { method: "DELETE" });
      paintPhoto();
      RC.toast("Photo", "Image retirée", "ok");
    } catch (err) { RC.toast("Photo", err.message, "danger"); }
  });
  $("pf-photo-file").addEventListener("change", (e) => {
    const f = e.target.files && e.target.files[0];
    if (!f) return;
    const body = new FormData();
    body.append("file", f);
    HireLinkAPI.authFetch("/account/avatar", { method: "POST", body }).then(async (res) => {
      if (!res.ok) {
        let msg = "Image refusée";
        try { msg = (await res.json()).message || msg; } catch (_) {}
        throw new Error(msg);
      }
      paintPhoto();
      RC.toast("Photo", "Image enregistrée", "ok");
    }).catch((err) => RC.toast("Photo", err.message, "danger"));
    e.target.value = "";
  });

  /* Alertes */
  $("btn-save-notif").addEventListener("click", async () => {
    try {
      await HireLinkAPI.api("/me", { method: "PATCH", body: { emailNotifications: $("n-mail").checked } });
      RC.toast("Alertes", "Préférences enregistrées", "ok");
    } catch (err) { RC.toast("Alertes", err.message, "danger"); }
  });

  /* Apparence */
  const dark = $("theme-toggle");
  dark.checked = HireLinkTheme.current() === "dark";
  dark.addEventListener("change", () => {
    HireLinkTheme.apply(dark.checked ? "dark" : "light");
    const t = $("rc-theme");
    if (t) t.innerHTML = RC.svg(dark.checked ? "sun" : "moon");
  });

  /* Formules — réservées au créateur de l'espace, comme côté serveur. */
  function currentTier() {
    const s = HireLinkAPI.getSession() || {};
    const t = s.planTier || "ESSENTIEL";
    if (t === "ACCES") return "ESSENTIEL";
    // Les anciennes formules Professionnel / Entreprise sont désormais HireLink Pro.
    if (t === "PREMIUM" || t === "ENTREPRISE") return "PROFESSIONNEL";
    return t;
  }

  /** Abonnement réel de l'entreprise : lu sur /billing/subscription, jamais déduit de la session. */
  let subscription = null;

  function paintSubscription() {
    const b = subscription;
    const paid = !!(b && b.paidPlan);
    const ends = b && b.renewsAt ? new Date(b.renewsAt).getTime() : NaN;
    const expired = paid && Number.isFinite(ends) && ends < Date.now();
    const set = (id, text) => { const n = $(id); if (n) n.textContent = text; };
    set("org-plan-label", (b && b.planLabel) || "Gratuit");
    set("org-plan-status", (b && b.statusLabel) || "Abonnement momentanément indisponible");
    set("org-plan-ends", !b
      ? "Information indisponible."
      : !paid
        ? "Sans objet — la formule Gratuit reste ouverte tant que vous voulez."
        : !b.renewsAtText
          ? "Aucune date de fin enregistrée."
          : expired
            ? "Expiré le " + b.renewsAtText + "."
            : "Actif jusqu’au " + b.renewsAtText + (b.cancelAtPeriodEnd ? ", puis retour en Gratuit." : "."));
    set("org-plan-count", !b
      ? "—"
      : RC.plural(Number(b.invoiceCount || 0), "facture") + " · " + Number(b.paidTtc || 0).toLocaleString("fr-FR") + " MAD encaissés · " +
        Number(b.dueTtc || 0).toLocaleString("fr-FR") + " MAD à régler");
  }

  function loadSubscription() {
    return HireLinkAPI.api("/billing/subscription", { noDedupe: true })
      .then((b) => { subscription = b || null; })
      .catch(() => { subscription = null; })
      .then(paintSubscription);
  }

  function refreshBilling() {
    const tier = currentTier();
    const governs = RC.isCreator();
    const paid = subscription ? !!subscription.paidPlan : tier === "PROFESSIONNEL";
    [["plan-essentiel", "ESSENTIEL", "mark-essentiel"],
     ["plan-professionnel", "PROFESSIONNEL", "mark-professionnel"]].forEach(([id, code, mark]) => {
      const el = $(id);
      if (el) el.classList.toggle("is-current", tier === code);
      const m = $(mark);
      if (m) m.textContent = tier === code ? "Formule en cours" : (code === "ESSENTIEL" ? "Toujours disponible" : "À activer");
    });
    // Le bouton suit « canCancel » du serveur : l'interface ne propose jamais ce que le serveur refuserait.
    $("btn-billing-cancel").hidden = subscription ? !subscription.canCancel : !(paid && governs);
    $("btn-billing-pro").hidden = !governs || tier === "PROFESSIONNEL";
    const note = document.getElementById("plan-owner-only");
    if (note) note.hidden = governs;
    paintSubscription();
  }
  $("btn-billing-pro").addEventListener("click", () => { HireLinkGrowth.showPremium("recruiter", "PROFESSIONNEL"); });
  $("btn-billing-cancel").addEventListener("click", async () => {
    const until = subscription && subscription.renewsAtText;
    const ok = window.HireLink && HireLink.openModal
      ? await HireLink.openModal({ title: "Résilier mon abonnement ?", description: "L'accès déjà payé reste ouvert" + (until ? " jusqu'au " + until : " jusqu'à la fin de période enregistrée") + ". Aucun remboursement n'est émis. Retour à la formule Gratuit.", confirmLabel: "Résilier" })
      : true;
    if (!ok) return;
    try {
      const r = await HireLinkAPI.api("/billing/subscription", { method: "DELETE" });
      RC.toast("Formule", r.message || "Résiliation enregistrée", "info");
      await loadSubscription();
      refreshBilling();
      if (invoicePanel) invoicePanel.then((api) => api && api.reload && api.reload());
    } catch (err) {
      RC.toast("Formule", err.message, "danger");
    }
  });
  let invoicePanel = null;
  if (window.HireLinkInvoices) invoicePanel = HireLinkInvoices.mount(document.getElementById("org-invoices"), "company");
  loadSubscription();
  window.addEventListener("focus", () => { refreshBilling(); loadSubscription(); });
  refreshBilling();
})();
