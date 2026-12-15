/* Factures : même document et mêmes filtres dans l'espace candidat, l'espace entreprise et l'administration. */
(function (global) {
  function esc(s) {
    return String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }
  function money(n) {
    return Number(n || 0).toLocaleString("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + " MAD";
  }
  const LABEL = { NON_PAYEE: "Non payée", PAYEE: "Payée", EMISE: "Non payée", REGLEE: "Payée", OFFERTE: "Payée" };
  const STATUS_FR = { ALL: "Tous statuts", PAYEE: "Payées", NON_PAYEE: "Non payées" };
  const TYPE_FR = { ALL: "Tous types", SUBSCRIPTION: "Abonnements", PACK: "Packs" };
  const SORT_FR = {
    "date:desc": "Plus récentes", "date:asc": "Plus anciennes",
    "amount:desc": "Montant décroissant", "amount:asc": "Montant croissant", "number:asc": "Numéro (A-Z)"
  };
  const QUICK = [{ d: 0, label: "Aujourd’hui" }, { d: 7, label: "7 derniers jours" }, { d: 30, label: "30 derniers jours" }, { d: 90, label: "90 derniers jours" }];
  let seq = 0;

  function isoDate(offsetDays) {
    const d = new Date(Date.now() - offsetDays * 86400000);
    const pad = (n) => (n < 10 ? "0" + n : String(n));
    return d.getFullYear() + "-" + pad(d.getMonth() + 1) + "-" + pad(d.getDate());
  }

  function day(iso) {
    if (!iso) return "";
    const d = new Date(String(iso));
    if (isNaN(d.getTime())) return String(iso).slice(0, 10);
    const pad = (n) => (n < 10 ? "0" + n : String(n));
    return pad(d.getDate()) + "/" + pad(d.getMonth() + 1) + "/" + d.getFullYear();
  }

  function preview(id, number, url) {
    if (!global.HireLink || !HireLink.openModal) {
      window.open(url);
      return;
    }
    const save = () => {
      const a = document.createElement("a");
      a.href = url;
      a.download = "facture-" + (number || id) + ".pdf";
      a.click();
    };
    HireLink.openModal({
      title: "Aperçu de facture",
      description: "Consultez le PDF, puis téléchargez-le ou fermez cette fenêtre.",
      confirmLabel: "Fermer",
      cancelLabel: "Télécharger",
      large: true,
      bodyHtml: '<div class="inv-preview"><iframe src="' + esc(url) + '" title="Aperçu du PDF"></iframe></div>',
      onCancel: save,
    });
  }

  async function pdf(id, mode, number) {
    const res = await HireLinkAPI.authFetch("/billing/invoices/" + id + "/pdf");
    if (!res.ok) throw new Error("PDF indisponible");
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    if (mode === "download") {
      const a = document.createElement("a");
      a.href = url;
      a.download = "facture-" + (number || id) + ".pdf";
      a.click();
    } else if (mode === "print") {
      const w = window.open(url);
      if (w) w.addEventListener("load", () => { try { w.print(); } catch (_) { /* fenêtre bloquée par le navigateur */ } });
    } else if (mode === "tab") {
      /* Depuis une fiche déjà ouverte en modale : un second volet écraserait la première, on ouvre un onglet. */
      window.open(url, "_blank", "noopener");
    } else {
      preview(id, number, url);
    }
    setTimeout(() => URL.revokeObjectURL(url), 60000);
  }

  function payModal(row, onDone) {
    let key = (global.crypto && crypto.randomUUID ? crypto.randomUUID() : "idem-" + Date.now()).replace(/[^A-Za-z0-9_-]/g, "").slice(0, 80);
    const overlay = document.createElement("div");
    overlay.className = "hl-pay";
    overlay.innerHTML =
      '<div class="hl-pay-card" role="dialog" aria-modal="true" aria-labelledby="hl-pay-title">' +
      '<section class="hl-pay-sum"><p>HireLink</p><h2>' + esc(row.planLabel || "Abonnement") + "</h2><p>" + esc(row.number) + "</p><strong>" + money(row.amountTtc) + "</strong></section>" +
      '<section class="hl-pay-form"><h2 id="hl-pay-title">Régler la facture</h2><p class="hl-pay-banner">Montant TTC, facture disponible dès la confirmation.</p>' +
      '<p id="hl-pay-msg" class="hl-pay-msg" hidden></p><div class="hl-pay-actions"><button type="button" class="btn btn-ghost" id="hl-pay-cancel">Fermer</button><button type="button" class="btn btn-primary" id="hl-pay-go">Confirmer</button></div></section></div>';
    document.body.appendChild(overlay);
    const close = () => overlay.remove();
    overlay.querySelector("#hl-pay-cancel").onclick = close;
    overlay.querySelector("#hl-pay-go").onclick = async () => {
      const btn = overlay.querySelector("#hl-pay-go");
      const msg = overlay.querySelector("#hl-pay-msg");
      btn.disabled = true;
      msg.hidden = false;
      msg.textContent = "Traitement…";
      try {
        sessionStorage.setItem("hirelink.pay." + row.id, key);
        const r = await HireLinkAPI.api("/billing/payments", {
          method: "POST",
          body: { invoiceId: row.id, scenario: "SUCCESS", idempotencyKey: key },
        });
        if (r.status === "SUCCEEDED") {
          if (r.planTier) HireLinkAPI.setPlanTier(r.planTier);
          msg.textContent = "Paiement confirmé. Référence " + (r.reference || "");
          if (onDone) onDone();
        } else {
          msg.textContent = r.failureReason || "Paiement refusé. La facture reste non payée. Vous pouvez réessayer.";
          key = (global.crypto && crypto.randomUUID ? crypto.randomUUID() : "idem-" + Date.now()).replace(/[^A-Za-z0-9_-]/g, "").slice(0, 80);
          btn.disabled = false;
        }
      } catch (err) {
        msg.textContent = err.message;
        btn.disabled = false;
      }
    };
  }

  function queryOf(f) {
    const p = [];
    if (f.extra) p.push(f.extra);
    if (f.scope) p.push("scope=" + encodeURIComponent(f.scope));
    if (f.from) p.push("from=" + encodeURIComponent(f.from));
    if (f.to) p.push("to=" + encodeURIComponent(f.to));
    if (f.status !== "ALL") p.push("status=" + encodeURIComponent(f.status));
    if (f.type !== "ALL") p.push("type=" + encodeURIComponent(f.type));
    if (f.plan) p.push("plan=" + encodeURIComponent(f.plan));
    if (f.q) p.push("q=" + encodeURIComponent(f.q));
    if (f.sort !== "date:desc") p.push("sort=" + encodeURIComponent(f.sort));
    if (f.page > 0) p.push("page=" + f.page);
    if (f.size !== 50) p.push("size=" + f.size);
    return p.join("&");
  }

  function monthBar(state, uid) {
    const list = [];
    const now = new Date();
    for (let i = 0; i < 12; i++) {
      const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
      const pad = (n) => (n < 10 ? "0" + n : String(n));
      list.push({ v: d.getFullYear() + "-" + pad(d.getMonth() + 1), label: d.toLocaleDateString("fr-FR", { month: "long", year: "numeric" }) });
    }
    const current = state.from ? String(state.from).slice(0, 7) : "";
    return '<div class="inv-filters"><span class="inv-field"><label for="' + uid + '-month">Mois</label>' +
      '<select class="inv-input" id="' + uid + '-month" data-inv="month" data-no-custom>' +
      '<option value="">Tous les mois</option>' +
      list.map((m) => '<option value="' + m.v + '"' + (current === m.v ? " selected" : "") + ">" + esc(m.label) + "</option>").join("") +
      "</select></span></div>";
  }

  function barHtml(state, uid, plans, lockedType, hint) {
    // Liste fermée : seules les formules présentes sur les factures du périmètre sont proposées.
    // Aucune saisie libre : le filtre ne doit pas créer une valeur que la base ne connaît pas.
    const planOptions = ['<option value="">Toutes les formules et packs</option>'].concat(
      plans.length
        ? plans.map((p) => '<option value="' + esc(p.code) + '"' + (state.plan === p.code ? " selected" : "") + ">" +
          esc(p.label) + " · " + esc(p.type === "PACK" ? "pack" : "abonnement") + " (" + p.count + ")</option>")
        : ['<option value="" disabled>Aucune formule facturée sur ce périmètre</option>']).join("");
    return '<div class="inv-filters">' +
      '<span class="inv-field"><label for="' + uid + '-from">Du</label>' +
      '<input class="inv-input" type="date" id="' + uid + '-from" data-inv="from" value="' + esc(state.from) + '" aria-label="Factures émises à partir de cette date" /></span>' +
      '<span class="inv-field"><label for="' + uid + '-to">Au</label>' +
      '<input class="inv-input" type="date" id="' + uid + '-to" data-inv="to" value="' + esc(state.to) + '" aria-label="Factures émises jusqu’à cette date comprise" /></span>' +
      '<span class="rc-chips inv-quick" role="group" aria-label="Raccourcis de période">' +
      QUICK.map((x) => '<button type="button" class="rc-chip' +
        (state.from === isoDate(x.d) && state.to === isoDate(0) ? " is-on" : "") + '" data-quick="' + x.d + '">' + esc(x.label) + "</button>").join("") +
      "</span>" +
      '<span class="inv-field"><label for="' + uid + '-status">Statut</label><select class="inv-input" id="' + uid + '-status" data-inv="status" data-no-custom>' +
      Object.keys(STATUS_FR).map((k) => '<option value="' + k + '"' + (state.status === k ? " selected" : "") + ">" + esc(STATUS_FR[k]) + "</option>").join("") +
      "</select></span>" +
      (lockedType ? "" : '<span class="inv-field"><label for="' + uid + '-type">Type</label><select class="inv-input" id="' + uid + '-type" data-inv="type" data-no-custom>' +
        Object.keys(TYPE_FR).map((k) => '<option value="' + k + '"' + (state.type === k ? " selected" : "") + ">" + esc(TYPE_FR[k]) + "</option>").join("") +
        "</select></span>") +
      '<span class="inv-field"><label for="' + uid + '-plan">Formule ou pack</label><select class="inv-input" id="' + uid + '-plan" data-inv="plan" data-no-custom>' + planOptions + "</select></span>" +
      '<span class="inv-field"><label for="' + uid + '-sort">Trier par</label><select class="inv-input" id="' + uid + '-sort" data-inv="sort" data-no-custom>' +
      Object.keys(SORT_FR).map((k) => '<option value="' + k + '"' + (state.sort === k ? " selected" : "") + ">" + esc(SORT_FR[k]) + "</option>").join("") +
      "</select></span>" +
      '<span class="inv-field inv-field--grow"><label for="' + uid + '-q">Recherche</label>' +
      '<input class="inv-input" type="search" id="' + uid + '-q" data-inv="q" value="' + esc(state.q) + '" placeholder="' + esc(hint || "N° de facture, libellé…") + '" /></span>' +
      '<button type="button" class="btn btn-ghost btn-sm" data-inv="reset">Réinitialiser</button>' +
      "</div>";
  }

  const HEAD = "<th>N°</th><th>Date</th><th>Formule ou pack</th><th>Montant TTC</th><th>Statut</th><th></th>";
  const HEAD_PARTY = "<th>N°</th><th>Date</th><th>Entreprise</th><th>Débiteur</th><th>Formule ou pack</th><th>Montant TTC</th><th>Statut</th><th></th>";

  function rowHtml(r, options) {
    const highlight = options.highlightRef && r.transactionRef === options.highlightRef;
    const party = options.columns === "party"
      ? "<td>" + esc(r.organization || "Compte candidat") + "</td>" +
        "<td>" + esc(r.debtorName || "—") + (r.debtorEmail ? '<div class="rc-cell-sub">' + esc(r.debtorEmail) + "</div>" : "") + "</td>"
      : "";
    const actions = options.print
      ? '<button type="button" class="btn btn-soft btn-sm" data-pdf="' + r.id + '" data-num="' + esc(r.number) + '" data-mode="view">Voir</button> ' +
        '<button type="button" class="btn btn-ghost btn-sm" data-pdf="' + r.id + '" data-num="' + esc(r.number) + '" data-mode="download">Télécharger</button> ' +
        '<button type="button" class="btn btn-ghost btn-sm" data-pdf="' + r.id + '" data-num="' + esc(r.number) + '" data-mode="print">Imprimer</button>'
      : '<button type="button" class="btn btn-ghost btn-sm" data-view="' + r.id + '" data-num="' + esc(r.number) + '">Voir</button> ' +
        '<button type="button" class="btn btn-soft btn-sm" data-dl="' + r.id + '" data-num="' + esc(r.number) + '">Télécharger</button>' +
        (r.canPay ? ' <button type="button" class="btn btn-primary btn-sm" data-pay="' + r.id + '">Payer</button>' : "");
    return "<tr" + (highlight ? ' class="pk-row-new"' : "") + ">" +
      "<td><strong>" + esc(r.number) + "</strong></td>" +
      "<td>" + esc(day(r.paidAt || r.issuedAt)) + "</td>" + party +
      "<td>" + esc(r.planLabel || r.plan || "Abonnement") + "</td>" +
      "<td>" + money(r.amountTtc) + "</td>" +
      '<td><span class="inv-status ' + (r.status === "PAYEE" ? "is-paid" : "is-due") + '">' + esc(LABEL[r.status] || r.status) + "</span></td>" +
      '<td class="inv-actions">' + actions + "</td></tr>";
  }

  async function mount(el, scope, opts) {
    if (!el) return null;
    const options = opts || {};
    const uid = "inv" + (++seq);
    const base = options.base || "/billing/invoices";
    const state = {
      scope: scope || "",
      /** Périmètre fixe imposé par l'appelant (ex. « debtorId=12 ») : jamais modifiable par les filtres. */
      extra: options.extra || "",
      from: options.from || "",
      to: options.to || "",
      status: options.status || "ALL",
      type: options.type || "ALL",
      plan: "",
      q: "",
      sort: "date:desc",
      page: 0,
      size: options.size || 50,
    };
    let plans = [];
    let rows = [];
    let pageCount = 1;
    let token = 0;
    let timer = null;

    const filtered = () => Boolean(state.from || state.to || state.q || state.plan ||
      state.status !== "ALL" || state.type !== (options.type || "ALL"));

    function render(bodyHtml) {
      const active = el.ownerDocument.activeElement;
      const keep = active && el.contains(active) ? { id: active.id, start: active.selectionStart, end: active.selectionEnd } : null;
      const bar = options.plain ? "" : options.monthly ? monthBar(state, uid) : barHtml(state, uid, plans, Boolean(options.type), options.searchHint);
      el.innerHTML = '<div class="inv">' + bar + bodyHtml + "</div>";
      if (keep && keep.id) {
        const next = el.querySelector("#" + keep.id);
        if (next) {
          next.focus();
          if (typeof keep.start === "number" && next.setSelectionRange) {
            try { next.setSelectionRange(keep.start, keep.end); } catch (_) { /* type="date" refuse la sélection */ }
          }
        }
      }
    }

    function panel(data) {
      rows = data.rows || [];
      state.page = Number(data.page || 0);
      pageCount = Math.max(1, Number(data.pageCount || 1));
      const count = Number(data.count || 0);
      let summary = count === 0
        ? "Aucune facture dans ce périmètre"
        : count + (count > 1 ? " factures" : " facture") + " · total " + money(data.totalTtc) +
          " · page " + (Number(data.page || 0) + 1) + " sur " + pageCount;
      if (options.totals) {
        summary += " · " + money(data.paidTtc) + " encaissés · reste à recevoir " + money(data.dueTtc);
      }
      const empty = '<p class="inv-empty">' + (filtered()
        ? "Aucune facture ne correspond à ces filtres. Modifiez la période, le statut ou la recherche."
        : (options.emptyText || "Aucune facture pour le moment. Elle apparaît ici dès l’émission.")) + "</p>";
      const table = count === 0 ? empty
        : '<div class="rc-tablewrap"><table class="rc-table"><thead><tr>' +
          (options.columns === "party" ? HEAD_PARTY : HEAD) + "</tr></thead>" +
          "<tbody>" + rows.map((r) => rowHtml(r, options)).join("") + "</tbody></table></div>";
      const pager = pageCount > 1
        ? '<div class="inv-pager"><button type="button" class="btn btn-ghost btn-sm" data-page="prev"' +
          (Number(data.page) <= 0 ? " disabled" : "") + ">← Précédent</button>" +
          "<span>Page " + (Number(data.page) + 1) + " sur " + pageCount + "</span>" +
          '<button type="button" class="btn btn-ghost btn-sm" data-page="next"' +
          (Number(data.page) + 1 >= pageCount ? " disabled" : "") + ">Suivant →</button></div>"
        : "";
      return '<p class="inv-summary" aria-live="polite">' + esc(summary) + "</p>" + table + pager;
    }

    function bind() {
      const root = el.querySelector(".inv");
      if (!root) return;
      root.addEventListener("change", (e) => {
        const pick = e.target.closest("[data-inv]");
        if (!pick) return;
        const kind = pick.getAttribute("data-inv");
        if (kind === "q") return;
        if (kind === "from") state.from = pick.value || "";
        else if (kind === "to") state.to = pick.value || "";
        else if (kind === "month") {
          const v = pick.value || "";
          if (!v) { state.from = ""; state.to = ""; }
          else {
            const [y, m] = v.split("-").map(Number);
            const pad = (n) => (n < 10 ? "0" + n : String(n));
            state.from = v + "-01";
            state.to = y + "-" + pad(m) + "-" + pad(new Date(y, m, 0).getDate());
          }
        }
        else if (kind === "status") state.status = pick.value;
        else if (kind === "type") { state.type = pick.value; state.plan = ""; }
        else if (kind === "plan") state.plan = pick.value;
        else if (kind === "sort") state.sort = pick.value;
        else return;
        state.page = 0;
        load();
      });
      root.addEventListener("click", async (e) => {
        const reset = e.target.closest('[data-inv="reset"]');
        const quick = e.target.closest("[data-quick]");
        const nav = e.target.closest("[data-page]");
        const view = e.target.closest("[data-view]");
        const dl = e.target.closest("[data-dl]");
        const pdfBtn = e.target.closest("[data-pdf]");
        const pay = e.target.closest("[data-pay]");
        if (reset) {
          state.from = ""; state.to = ""; state.status = "ALL"; state.type = options.type || "ALL";
          state.plan = ""; state.q = ""; state.sort = "date:desc"; state.page = 0;
          load();
          return;
        }
        if (quick) {
          const days = Number(quick.getAttribute("data-quick"));
          state.from = isoDate(days);
          state.to = isoDate(0);
          state.page = 0;
          load();
          return;
        }
        if (nav) {
          const next = state.page + (nav.dataset.page === "next" ? 1 : -1);
          if (next < 0 || next >= pageCount) return;
          state.page = next;
          load();
          return;
        }
        try {
          if (view) { await pdf(view.dataset.view, options.tabPreview ? "tab" : "view", view.dataset.num); return; }
          if (dl) { await pdf(dl.dataset.dl, "download", dl.dataset.num); return; }
          if (pdfBtn) { await pdf(pdfBtn.dataset.pdf, pdfBtn.dataset.mode, pdfBtn.dataset.num); return; }
          if (pay) {
            const row = rows.find((x) => String(x.id) === pay.dataset.pay);
            if (row) payModal(row, () => load());
          }
        } catch (err) {
          if (global.HireLink) HireLink.toast("Facture", err.message, "danger");
        }
      });
      const search = root.querySelector('[data-inv="q"]');
      if (search) {
        search.addEventListener("input", () => {
          clearTimeout(timer);
          timer = setTimeout(() => {
            state.q = search.value.trim();
            state.page = 0;
            load();
          }, 350);
        });
      }
    }

    async function load() {
      const mine = ++token;
      render('<p class="inv-loading">Chargement des factures…</p>');
      try {
        const data = await HireLinkAPI.api(base + "?" + queryOf(state), { noDedupe: true });
        if (mine !== token) return;
        plans = data.plans || [];
        render(panel(data));
      } catch (err) {
        if (mine !== token) return;
        render('<p class="inv-error">' + esc(err.message || "Factures indisponibles.") + "</p>");
      }
      bind();
    }

    await load();
    return {
      state: state,
      reload: load,
      setHighlight: (ref) => {
        options.highlightRef = ref || "";
        return load();
      },
      setStatus: (status) => {
        const wanted = status || "ALL";
        if (state.status === wanted) return Promise.resolve();
        state.status = wanted;
        state.page = 0;
        return load();
      },
    };
  }

  global.HireLinkInvoices = { mount, payModal, pdf };
})(window);
