/** Paramètres candidat : alertes, apparence, formule et factures, données et sécurité. Le profil et le CV ont leur propre page. */
(function () {
  const RC = HireLinkApp;
  const session = RC.mount({ active: "settings", title: "Paramètres" });
  if (!session) return;
  const $ = (id) => document.getElementById(id);
  const TABS = ["alertes", "apparence", "plans", "donnees"];
  // Anciennes ancres (liens d'e-mails, favoris) : on les redirige vers l'onglet qui porte la même chose aujourd'hui.
  const LEGACY = { privacy: "alertes", parameters: "alertes", notifications: "alertes", "set-plans": "plans", compte: "donnees" };
  // Le profil, le parcours et le CV ne sont plus ici : ces anciennes ancres ouvrent la page Profil & CV.
  const MOVED = { account: "candidate-profile.html#profil", search: "candidate-profile.html#profil", parcours: "candidate-profile.html#profil", cv: "candidate-profile.html#cv", "set-cv": "candidate-profile.html#cv" };

  function openTab(id) {
    document.querySelectorAll(".rc-tab").forEach((b) => {
      const on = b.dataset.t === id;
      b.classList.toggle("is-on", on);
      b.setAttribute("aria-selected", on ? "true" : "false");
    });
    document.querySelectorAll(".rc-panel").forEach((p) => (p.hidden = p.id !== "tab-" + id));
  }
  document.querySelector(".rc-tabs").addEventListener("click", (e) => {
    const b = e.target.closest(".rc-tab");
    if (!b) return;
    openTab(b.dataset.t);
    history.replaceState(null, "", "#" + b.dataset.t);
  });
  function applyHash() {
    const h = location.hash.slice(1);
    if (MOVED[h]) { location.replace(MOVED[h]); return; }
    const id = LEGACY[h] || h;
    openTab(TABS.includes(id) ? id : "alertes");
  }
  applyHash();
  window.addEventListener("hashchange", applyHash);

  /* Alertes */
  HireLinkAPI.api("/me")
    .then((p) => { $("set-mail").checked = p.emailNotifications !== false; })
    .catch((err) => RC.toast("Paramètres", err.message, "danger"));

  $("btn-save-mail").addEventListener("click", async (e) => {
    const btn = e.currentTarget;
    RC.busy(btn, true);
    try {
      await HireLinkAPI.api("/me", { method: "PATCH", body: { emailNotifications: $("set-mail").checked } });
      RC.toast("Alertes", "Préférence enregistrée", "ok");
    } catch (err) {
      RC.toast("Alertes", err.message, "danger");
    } finally {
      RC.busy(btn, false);
    }
  });

  async function loadJobAlerts() {
    const list = $("job-alert-list");
    if (!list) return;
    list.textContent = "";
    try {
      const alerts = await HireLinkAPI.api("/job-alerts");
      if (!Array.isArray(alerts) || alerts.length === 0) {
        const empty = document.createElement("p");
        empty.className = "muted";
        empty.textContent = "Aucune alerte offres enregistrée.";
        list.appendChild(empty);
        return;
      }
      alerts.forEach((alert) => {
        const row = document.createElement("div");
        row.className = "rc-setting";
        const text = document.createElement("div");
        const title = document.createElement("strong");
        title.textContent = alert.keywords || "Toutes les offres";
        const detail = document.createElement("small");
        detail.textContent = alert.location || alert.countryCode || "Tous les lieux";
        text.append(title, detail);
        const remove = document.createElement("button");
        remove.type = "button";
        remove.className = "btn btn-ghost btn-sm";
        remove.textContent = "Supprimer";
        remove.addEventListener("click", async () => {
          try {
            await HireLinkAPI.api("/job-alerts/" + alert.id, { method: "DELETE" });
            loadJobAlerts();
          } catch (err) {
            RC.toast("Alertes", err.message, "danger");
          }
        });
        row.append(text, remove);
        list.appendChild(row);
      });
    } catch (err) {
      RC.toast("Alertes", err.message, "danger");
    }
  }
  loadJobAlerts();

  $("btn-create-job-alert").addEventListener("click", async (e) => {
    const btn = e.currentTarget;
    RC.busy(btn, true);
    try {
      await HireLinkAPI.api("/job-alerts", {
        method: "POST",
        body: {
          keywords: $("job-alert-keywords").value,
          location: $("job-alert-location").value,
          countryCode: "MA",
          emailEnabled: false
        }
      });
      $("job-alert-keywords").value = "";
      $("job-alert-location").value = "";
      RC.toast("Alertes", "Alerte offres enregistrée", "ok");
      loadJobAlerts();
    } catch (err) {
      RC.toast("Alertes", err.message, "danger");
    } finally {
      RC.busy(btn, false);
    }
  });

  /* Apparence */
  const dark = $("theme-toggle");
  if (dark && window.HireLinkTheme) {
    dark.checked = HireLinkTheme.current() === "dark";
    dark.addEventListener("change", () => {
      HireLinkTheme.apply(dark.checked ? "dark" : "light");
      const t = $("rc-theme");
      if (t) t.innerHTML = RC.svg(dark.checked ? "sun" : "moon");
    });
  }

  /* Formule, packs et factures : une seule section, tout lu depuis le serveur (aucune date ni statut inventé). */
  let invoicePanel = null;
  let subscription = null;

  function paintBilling() {
    const block = subscription;
    const paid = !!(block && block.paidPlan);
    $("my-plan-label").textContent = (block && block.planLabel) || "Gratuit";
    $("my-plan-status").textContent = (block && block.statusLabel) || "Abonnement momentanément indisponible";
    $("my-plan-renews").textContent = !block
      ? "Information indisponible."
      : !paid
        ? "Sans objet — la formule gratuite reste ouverte tant que vous voulez."
        : !block.renewsAtText
          ? "Aucune date de fin enregistrée."
          : "Actif jusqu’au " + block.renewsAtText + ".";
    $("btn-billing-cancel").hidden = !block || !block.canCancel;
    const free = document.querySelector('[data-plan-mark="gratuit"]');
    const perf = document.querySelector('[data-plan-mark="performance"]');
    if (free) free.textContent = paid ? "Toujours disponible" : "Formule en cours";
    if (perf) perf.textContent = paid ? "Formule en cours" : "À activer";
    $("plan-gratuit").classList.toggle("is-current", !paid);
    $("plan-performance").classList.toggle("is-current", paid);
    $("btn-billing-premium").hidden = paid;
  }

  function loadSubscription() {
    return HireLinkAPI.api("/billing/subscription", { noDedupe: true })
      .then((b) => { subscription = b || null; })
      .catch(() => { subscription = null; })
      .then(paintBilling);
  }

  /** Packs réservés : seuls les achats réglés sont listés ; une demande annulée ou jamais payée n'est pas un pack. */
  function loadPacks() {
    const host = $("my-packs");
    if (!host) return Promise.resolve();
    return HireLinkAPI.api("/prep/reservations", { noDedupe: true }).then((rows) => {
      const list = (Array.isArray(rows) ? rows : [])
        .filter((r) => r.paymentStatus === "PAID" && r.status !== "CANCELLED");
      const count = $("my-plan-count");
      if (count) count.textContent = list.length ? RC.plural(list.length, "pack") : "Aucun pack réservé";
      if (!list.length) {
        host.innerHTML = '<p class="rc-bill-empty">Aucun pack réservé. <a href="candidate-prep.html">Découvrir les packs</a>.</p>';
        return;
      }
      const money = (n) => Number(n || 0).toLocaleString("fr-FR", { minimumFractionDigits: 0, maximumFractionDigits: 2 }) + " MAD";
      host.innerHTML = '<table class="rc-table"><thead><tr><th>Pack</th><th>Statut</th><th>Paiement</th><th>Expert</th><th>Date</th><th>Montant</th></tr></thead><tbody>' +
        list.map((r) => {
          const expert = r.trainerName ? esc(r.trainerName) : "Expert à désigner";
          const date = r.scheduledAt
            ? "Séance le " + RC.fmtDate(r.scheduledAt)
            : "Planification à venir · réservé le " + RC.fmtDate(r.createdAt);
          return "<tr><td><strong>" + esc(r.packLabel || "Pack") + "</strong></td>" +
            "<td>" + esc(r.statusLabel || r.status) + "</td>" +
            "<td>" + esc(r.paymentStatusLabel || r.paymentStatus) + "</td>" +
            "<td>" + esc(expert) + "</td>" +
            "<td>" + esc(date) + "</td>" +
            "<td>" + esc(money(r.amountTtc)) + "</td></tr>";
        }).join("") + "</tbody></table>";
    }).catch(() => {
      const count = $("my-plan-count");
      if (count) count.textContent = "Pack indisponible";
      host.innerHTML = '<p class="rc-bill-empty">Vos packs sont momentanément indisponibles. Rechargez la page.</p>';
    });
  }

  function esc(v) {
    return String(v == null ? "" : v).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  $("btn-billing-premium").addEventListener("click", () => {
    if (window.HireLinkGrowth) HireLinkGrowth.showPremium("candidate");
  });
  $("btn-billing-cancel").addEventListener("click", async () => {
    const until = subscription && subscription.renewsAtText;
    const ok = window.HireLink && HireLink.openModal
      ? await HireLink.openModal({
          title: "Résilier mon abonnement ?",
          description: "Vous gardez Pro jusqu’au " + (until || "jour de fin enregistré") + ", puis vous revenez à Gratuit. Aucun remboursement n’est émis.",
          confirmLabel: "Résilier",
          cancelLabel: "Garder Pro",
          danger: true,
        })
      : window.confirm("Résilier mon abonnement ?");
    if (!ok) return;
    try {
      const r = await HireLinkAPI.api("/billing/subscription", { method: "DELETE" });
      RC.toast("Formule", r.message || "Résiliation enregistrée", "info");
      await Promise.all([loadSubscription(), loadPacks()]);
      if (invoicePanel) invoicePanel.then((api) => api && api.reload && api.reload());
    } catch (err) {
      RC.toast("Formule", err.message, "danger");
    }
  });

  if (window.HireLinkInvoices) invoicePanel = HireLinkInvoices.mount($("my-invoices"), "mine");
  loadSubscription();
  loadPacks();

  if (window.HireLinkCredits) {
    HireLinkCredits.load(true).then((c) => {
      const line = $("credits-line");
      if (!line || !c) return;
      const days = Number(c.daysToReset);
      line.textContent =
        "Il vous reste " + c.remaining + " aide" + (c.remaining > 1 ? "s" : "") + " IA sur " + c.limit +
        (Number.isFinite(days) && days >= 0 ? " · renouvellement dans " + days + " jour" + (days > 1 ? "s" : "") : "") + ".";
    }).catch(() => {
      const line = $("credits-line");
      if (line) line.textContent = "Le détail de vos aides IA est momentanément indisponible.";
    });
  }

  /* Données */
  $("btn-export-data").addEventListener("click", async (e) => {
    const btn = e.currentTarget;
    RC.busy(btn, true);
    try {
      const data = await HireLinkAPI.api("/me/export");
      const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json" });
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = "hirelink-mes-donnees.json";
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 2000);
      RC.toast("Copie prête", "Le fichier de votre compte a été téléchargé.", "ok");
    } catch (err) {
      RC.toast("Export", err.message, "danger");
    } finally {
      RC.busy(btn, false);
    }
  });

  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) { loadSubscription(); loadPacks(); }
  });
})();
