(function () {
  const session = HireLinkApp.mount({ search: { placeholder: "Rechercher une candidature…", onQuery: () => renderList() } });
  if (!session) return;

  const STATUS_LABEL = HireLinkApp.STATUS_FR;

  // Parcours HireLink : s’arrête à l’entretien (pas d’offre / embauche sur la plateforme).
  const PIPELINE = ["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW"];

  let apps = [];
  let selectedId = null;
  /* Profil vide : aucun score n'est calculé, même avec l'abonnement Pro. */
  let hasProfileData = true;
  const qst = new URLSearchParams(location.search).get("status");
  let statusFilter = ["all", "active", "INTERVIEW", "REJECTED", "WITHDRAWN"].includes(qst) ? qst : "all";

  // Filtres du dossier (période, dates, contrat, domaine, entreprise, lieu, source du CV) + ordre d'affichage.
  const filters = { period: "all", from: "", to: "", contract: "", sector: "", company: "", location: "", source: "", sort: "recent" };

  function facetsActive() {
    return filters.period !== "all" || filters.from || filters.to || filters.contract
      || filters.sector || filters.company || filters.location || filters.source;
  }

  function appTime(a) {
    const t = new Date(a.submittedAt || a.appliedAt || 0).getTime();
    return Number.isNaN(t) ? 0 : t;
  }

  function passFacets(a) {
    const t = appTime(a);
    if (filters.period === "today") {
      // « Aujourd'hui » = le jour local du poste, jamais une fenêtre de 24 h décalée.
      if (!t || new Date(t).toDateString() !== new Date().toDateString()) return false;
    } else if (filters.period !== "all") {
      const days = Number(filters.period);
      if (Number.isFinite(days) && days > 0 && (!t || t < Date.now() - days * 86400000)) return false;
    }
    const when = new Date(t);
    if (filters.from) {
      const from = new Date(filters.from + "T00:00:00");
      if (!Number.isNaN(from.getTime()) && (!t || when < from)) return false;
    }
    if (filters.to) {
      const to = new Date(filters.to + "T23:59:59.999");
      if (!Number.isNaN(to.getTime()) && (!t || when > to)) return false;
    }
    if (filters.contract && String(a.offerContractType || "") !== filters.contract) return false;
    if (filters.sector && String(a.offerSector || "") !== filters.sector) return false;
    if (filters.company && String(a.organizationName || "") !== filters.company) return false;
    if (filters.location && String(a.offerLocation || "") !== filters.location) return false;
    if (filters.source && String(a.cvSource || "") !== filters.source) return false;
    return true;
  }

  /** Ordre demandé par le candidat ; la date départage, l'identifiant rend le tri stable. */
  const STATUS_ORDER = ["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW", "OFFER", "HIRED", "REJECTED", "WITHDRAWN"];
  function sortRows(list) {
    const recent = (a, b) => appTime(b) - appTime(a) || Number(b.id) - Number(a.id);
    if (filters.sort === "old") list.sort((a, b) => (appTime(a) - appTime(b)) || Number(a.id) - Number(b.id));
    else if (filters.sort === "company") list.sort((a, b) => String(a.organizationName || "").localeCompare(String(b.organizationName || ""), "fr") || recent(a, b));
    else if (filters.sort === "status") list.sort((a, b) => (STATUS_ORDER.indexOf(a.status) - STATUS_ORDER.indexOf(b.status)) || recent(a, b));
    else list.sort(recent);
    return list;
  }

  /** Une option par valeur réellement présente dans les candidatures chargées. */
  function fillOptions(id, values, allLabel, current) {
    const select = el(id);
    if (!select) return current;
    const seen = new Set();
    const list = [];
    values.forEach((v) => {
      const s = String(v || "").trim();
      if (s && !seen.has(s)) { seen.add(s); list.push(s); }
    });
    list.sort((a, b) => a.localeCompare(b, "fr"));
    select.innerHTML = '<option value="">' + esc(allLabel) + "</option>" +
      list.map((v) => '<option value="' + esc(v) + '">' + esc(v) + "</option>").join("");
    const keep = list.indexOf(current) >= 0 ? current : "";
    select.value = keep;
    return keep;
  }

  function refreshFilters() {
    filters.contract = fillOptions("f-contract", apps.map((a) => a.offerContractType), "Tous les contrats", filters.contract);
    filters.sector = fillOptions("f-sector", apps.map((a) => a.offerSector), "Tous les domaines", filters.sector);
    filters.company = fillOptions("f-company", apps.map((a) => a.organizationName), "Toutes les entreprises", filters.company);
    filters.location = fillOptions("f-location", apps.map((a) => a.offerLocation), "Toutes les localisations", filters.location);
  }

  const viewDetail = document.getElementById("view-detail");
  const listRoot = document.getElementById("apps-list");

  function statusBadgeClass(st) {
    if (st === "REJECTED" || st === "WITHDRAWN") return "badge-danger";
    if (st === "INTERVIEW") return "badge-ok";
    if (st === "SHORTLISTED") return "badge-rose";
    if (st === "SCREENING") return "badge-info";
    return "badge-chrome";
  }

  function fmtWhen(iso) {
    if (!iso) return "—";
    return window.HireLinkDates.dateTime(iso);
  }

  function el(id) {
    return document.getElementById(id);
  }

  function setHtml(node, html) {
    if (node) node.innerHTML = html;
  }

  function setText(node, text) {
    if (node) node.textContent = text;
  }

  function showDetail(app, scroll) {
    selectedId = app.id;
    if (viewDetail) viewDetail.hidden = false;
    paintDetail(app);
    history.replaceState(null, "", "?id=" + app.id);
    if (scroll && window.matchMedia("(max-width: 980px)").matches && viewDetail) viewDetail.scrollIntoView({ behavior: "smooth", block: "start" });
    document.querySelectorAll(".cand-app-row").forEach(function (row) {
      row.classList.toggle("is-selected", row.dataset.id === String(app.id));
    });
  }

  function renderList() {
    if (!listRoot) return;
    const filter = el("rc-search");
    const q = ((filter && filter.value) || "").trim();
    const byFacets = apps.filter(passFacets);
    const searched = HireLinkSearch.rank(byFacets, q, [
      { get: (a) => a.jobTitle, weight: 3 },
      { get: (a) => a.organizationName, weight: 2 },
      { get: (a) => STATUS_LABEL[a.status], weight: 2 },
      { get: (a) => a.offerLocation, weight: 1 },
      { get: (a) => a.rejectionReason, weight: 1 },
    ]);
    const filtered = sortRows(searched.filter((a) => {
      if (statusFilter === "active") return !["REJECTED", "WITHDRAWN"].includes(a.status);
      return statusFilter === "all" || a.status === statusFilter;
    }));

    const statusBar = el("app-status-filter");
    if (statusBar) {
      const counts = {
        all: searched.length,
        active: searched.filter((a) => !["REJECTED", "WITHDRAWN"].includes(a.status)).length,
        INTERVIEW: searched.filter((a) => a.status === "INTERVIEW").length,
        REJECTED: searched.filter((a) => a.status === "REJECTED").length,
        WITHDRAWN: searched.filter((a) => a.status === "WITHDRAWN").length,
      };
      statusBar.querySelectorAll("button").forEach((b) => {
        const key = b.getAttribute("data-st") || "all";
        let badge = b.querySelector(".filter-count");
        if (!badge) {
          badge = document.createElement("span");
          badge.className = "filter-count";
          b.appendChild(badge);
        }
        badge.textContent = String(counts[key] || 0);
      });
    }
    const summary = el("apps-summary");
    if (summary) {
      const narrowed = statusFilter !== "all" || q || facetsActive();
      summary.textContent = HireLinkApp.plural(filtered.length, "candidature") + (narrowed ? " affichée" + (filtered.length > 1 ? "s" : "") : "");
    }

    if (viewDetail && !filtered.some((a) => a.id === selectedId)) {
      if (filtered.length) showDetail(filtered[0]);
      else { selectedId = null; viewDetail.hidden = true; }
    }

    if (!filtered.length) {
      if (q) {
        HireLinkSearch.emptyState(listRoot, q, { onClear: () => { filter.value = ""; renderList(); } });
      } else if (facetsActive() || statusFilter !== "all") {
        listRoot.innerHTML = '<div class="empty-state"><h3>Aucune candidature ne correspond</h3>' +
          '<p class="muted">Élargissez la période, retirez un filtre ou revenez à toutes les candidatures.</p>' +
          '<button type="button" class="btn btn-soft btn-sm" id="empty-reset">Réinitialiser les filtres</button></div>';
        const reset = el("empty-reset");
        if (reset) reset.addEventListener("click", resetFilters);
      } else {
        HireLinkApp.empty(listRoot, { title: "Aucune candidature", text: "Postulez à une offre pour suivre ici chaque étape.", action: { href: "candidate.html?scope=mine", label: "Voir les offres" } });
      }
      return;
    }

    listRoot.innerHTML = "";
    filtered.forEach((a) => {
      const row = document.createElement("button");
      row.type = "button";
      row.className = "cand-app-row" + (selectedId === a.id ? " is-selected" : "");
      row.dataset.id = String(a.id);
      row.dataset.focus = "application:" + a.id + " interview:" + a.id;
      const pace = HireLinkOffer.paceOf(a);
      const slaTxt = pace.badge;
      const reasonBit =
        a.status === "REJECTED" && a.rejectionReason ? " · " + a.rejectionReason : "";
      row.innerHTML =
        '<div class="cand-app-row-main">' +
        "<strong></strong>" +
        '<span class="muted row-sub"></span>' +
        "</div>" +
        '<span class="badge status-badge"></span>' +
        '<span class="sla-pill"></span>';
      setText(row.querySelector("strong"), a.jobTitle || "Offre");
      setText(
        row.querySelector(".row-sub"),
        (a.matchLocked ? "" : a.matchingAvailable === false || a.matchScore == null ? "Matching non disponible · " : "Score actuel " + Math.round(a.matchScore) + " % · ") +
          "déposée " +
          fmtWhen(a.submittedAt || a.appliedAt) +
          reasonBit
      );
      const badge = row.querySelector(".badge");
      if (badge) {
        badge.className = "badge status-badge " + statusBadgeClass(a.status);
        badge.innerHTML =
          '<span class="pulse" aria-hidden="true"></span> ' +
          esc(currentStageText(a));
      }
      const pill = row.querySelector(".sla-pill");
      if (pill) {
        // Pastille du dossier en cours : le retard de réponse du recruteur, sinon la réputation de l'entreprise.
        const pending = ["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW"].indexOf(a.status) >= 0;
        const days = a.slaRemainingDays == null ? null : Math.round(a.slaRemainingDays);
        const late = pending && (a.slaBreached || (days != null && days < 0));
        const soon = pending && !late && days != null && days <= 2;
        pill.textContent = late
          ? "Réponse attendue" + (days == null ? "" : " depuis " + Math.abs(days) + " j")
          : soon
            ? "Réponse attendue dans " + days + " j"
            : slaTxt;
        pill.hidden = !pill.textContent;
        pill.classList.toggle("danger", late);
        pill.classList.toggle("warn", soon);
      }
      row.addEventListener("click", () => showDetail(a, true));
      listRoot.appendChild(row);
    });
    HireLinkSearch.mark(listRoot, q);
  }

  function esc(v) {
    return String(v == null ? "" : v).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  /** Étape courante vue par le candidat : intitulé public de l'étape réelle (personnalisée comprise), sinon le statut. */
  function currentStageText(a) {
    if (["REJECTED", "WITHDRAWN"].includes(a.status)) return STATUS_LABEL[a.status] || a.status;
    return a.candidateStageLabel || STATUS_LABEL[a.status] || a.status || "—";
  }

  function stepState(status, step) {
    const closed = ["REJECTED", "WITHDRAWN"].includes(status);
    if (closed) {
      if (step === "SUBMITTED") return "done";
      return "todo";
    }
    const effective =
      status === "OFFER" || status === "HIRED" ? "INTERVIEW" : status;  /* statuts retirés, lecture défensive */
    const idx = PIPELINE.indexOf(effective);
    const sIdx = PIPELINE.indexOf(step);
    if (sIdx < 0 || idx < 0) return "todo";
    if ((status === "OFFER" || status === "HIRED") && step === "INTERVIEW") return "done";
    if (sIdx < idx) return "done";
    if (sIdx === idx) return "now";
    return "todo";
  }

  function paintDetails(app) {
    const box = el("d-details");
    if (!box) return;
    let d = null;
    try { d = app.applicationDetails ? JSON.parse(app.applicationDetails) : null; } catch (_) { d = null; }
    const answers = Array.isArray(app.questionAnswers) ? app.questionAnswers : [];
    if (!d && !answers.length && !(app.coverLetter && String(app.coverLetter).trim())) { box.hidden = true; box.innerHTML = ""; return; }
    let when = "—";
    if (d) {
      if (d.availability === "NOW") when = "Immédiatement";
      else if (d.availability === "DELAY") {
        const t = String(d.delayText || "").trim();
        when = t ? (/^dans\s/i.test(t) ? t : "Dans " + t) : "Délai indiqué";
      } else if (d.availableFrom) {
        when = "À partir du " + window.HireLinkDates.date(d.availableFrom, "");
      }
    }
    const facts = d ? [
      ["Disponibilité", when],
      ["Préavis", d.notice || "—"],
      d.salary ? ["Prétentions", Number(d.salary).toLocaleString("fr-FR") + " " + (d.salaryUnit || "MAD / mois")] : null,
      d.workMode ? ["Mode de travail", d.workMode] : null,
      d.relocation ? ["Mobilité", "Prêt(e) à déménager"] : null,
      d.source ? ["Comment avez-vous connu l’offre ?", d.source] : null,
    ].filter(Boolean) : [];

    box.hidden = false;
    let html = "";
    if (facts.length) {
      html += '<h4 style="margin:0 0 .55rem;font-size: var(--text-sm);text-transform:uppercase;letter-spacing:.08em;color:var(--ink-soft)">Disponibilité transmise</h4>' +
        '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(140px,1fr));gap:.65rem;font-size: var(--text-base)">' +
        facts.map(f => '<div><span class="muted" style="display:block;font-size: var(--text-xs);margin-bottom:.15rem">' + f[0] + '</span><strong style="color:var(--ink)">' + f[1] + '</strong></div>').join('') +
        '</div>';
    }
    if (answers.length) {
      html += '<h4 style="margin:' + (facts.length ? "1rem" : "0") + ' 0 .55rem;font-size: var(--text-sm);text-transform:uppercase;letter-spacing:.08em;color:var(--ink-soft)">Mes réponses aux questions</h4>' +
        '<div style="display:grid;gap:.65rem;font-size: var(--text-base)">' +
        answers.map(a => '<div><span class="muted" style="display:block;font-size: var(--text-xs);margin-bottom:.15rem">' + (a.question || "Question") + '</span><strong style="color:var(--ink)">' + (a.choice || "—") + '</strong></div>').join('') +
        '</div>';
    }
    if (app.coverLetter && String(app.coverLetter).trim()) {
      html += '<h4 style="margin:' + (facts.length || answers.length ? "1rem" : "0") + ' 0 .55rem;font-size: var(--text-sm);text-transform:uppercase;letter-spacing:.08em;color:var(--ink-soft)">Ma lettre de motivation</h4>' +
        '<pre style="white-space:pre-wrap;max-height:280px;overflow:auto;margin:0;font:inherit;background:rgba(26,18,20,.04);padding:.85rem 1rem;border-radius:12px">' +
        String(app.coverLetter).replace(/&/g, "&amp;").replace(/</g, "&lt;") +
        "</pre>";
    }
    box.innerHTML = html;
  }

  /** Bloc « Votre entretien » : à planifier / planifié / annulé — jamais de date inventée. */
  function paintInterview(app) {
    const box = el("d-interview");
    if (!box) return;
    box.replaceChildren();
    if (app.status !== "INTERVIEW" && !app.interviewAt) { box.hidden = true; return; }
    box.hidden = false;
    const title = document.createElement("h3");
    title.className = "timeline-title";
    if (app.status === "INTERVIEW" && (!app.interviewAt || app.interviewPlanningState === "TO_SCHEDULE")) {
      title.textContent = "Entretien à planifier";
      box.append(title);
      const p = document.createElement("p");
      p.className = "muted";
      p.textContent = "Le recruteur vous proposera un créneau. Aucune date n’est affichée tant qu’elle n’est pas enregistrée.";
      box.appendChild(p);
      return;
    }
    title.textContent = app.interviewStatus === "CANCELLED" ? "Entretien annulé" : "Votre entretien";
    box.append(title, HireLinkInterview.card(app, { role: "readonly" }));
  }

  /** « Qui a vu mes candidatures » (abonnement Pro) : recruteurs ayant ouvert le dossier, et quand. */
  async function paintViews(app) {
    const box = el("d-views");
    if (!box) return;
    box.hidden = false;
    box.replaceChildren();
    const h = document.createElement("h3");
    h.className = "timeline-title";
    h.textContent = "Qui a vu ma candidature";
    box.appendChild(h);
    let data;
    try {
      data = await HireLinkAPI.api("/applications/" + encodeURIComponent(app.id) + "/views");
    } catch (_) {
      const p = document.createElement("p");
      p.className = "muted";
      p.textContent = "Information momentanément indisponible.";
      box.appendChild(p);
      return;
    }
    if (currentDetailId != null && String(currentDetailId) !== String(app.id)) return;
    if (!data || data.available === false) {
      const note = document.createElement("div");
      note.className = "hl-upsell-note";
      const t = document.createElement("span");
      t.textContent = (data && data.message) || "Découvrez quels recruteurs ont ouvert votre dossier, et quand.";
      const a = document.createElement("a");
      a.href = "../checkout.html?plan=candidate";
      a.textContent = " Passer à Pro";
      note.append(t, a);
      box.appendChild(note);
      return;
    }
    const viewers = Array.isArray(data.viewers) ? data.viewers : [];
    if (!viewers.length) {
      const p = document.createElement("p");
      p.className = "muted";
      p.textContent = "Votre dossier n’a pas encore été ouvert par le recruteur. Vous serez prévenu(e) dès la première ouverture.";
      box.appendChild(p);
      return;
    }
    const ul = document.createElement("ul");
    ul.className = "hl-views-list";
    viewers.forEach((v) => {
      const li = document.createElement("li");
      const who = document.createElement("span");
      who.textContent = (v.recruiterName || "Recruteur") + (v.company ? " · " + v.company : "");
      const when = document.createElement("small");
      const n = Number(v.views || 1);
      when.textContent = (n > 1 ? n + " ouvertures · dernière " : "Ouvert ") + fmtWhen(v.lastViewedAt);
      li.append(who, when);
      ul.appendChild(li);
    });
    box.appendChild(ul);
  }

  /** Réponse IA sous le bouton qui l'appelle : le prix est déjà écrit sur le bouton, le texte arrive ici.
   *  opts.free : action gratuite (explication de score) — pas de prévol crédits, pas de débit. */
  async function aiAsk(host, endpoint, body, trigger, opts) {
    let out = host.querySelector(".hl-ai-out");
    if (!out) {
      out = document.createElement("div");
      out.className = "coach-log hl-ai-out";
      host.appendChild(out);
    }
    out.hidden = false;
    out.innerHTML = Mascotte.waiting("Génération en cours…");
    trigger.disabled = true;
    try {
      const data = opts && opts.free
        ? await HireLinkAPI.api(endpoint, { method: "POST", body: body || {}, timeoutMs: 60000 })
        : await HireLinkCredits.run(endpoint, body);
      const row = document.createElement("article");
      row.className = "coach-msg";
      const t = document.createElement("strong");
      t.textContent = data.title || "Réponse de l’IA";
      const c = document.createElement("div");
      c.textContent = data.content || "";
      row.append(t, c);
      out.replaceChildren(row);
    } catch (err) {
      out.remove();
      if (!err.handled) HireLink.toast("IA", err.message, "danger");
    } finally {
      trigger.disabled = false;
    }
  }


  let currentDetailId = null;

  async function paintDetail(app) {
    setText(el("d-title"), app.jobTitle || "Candidature");
    const cvSourceLabel = app.cvSource === "UPLOAD"
      ? "Nouveau CV importé en postulant"
      : app.cvSource === "LIBRARY" ? "CV de la bibliothèque" : "CV principal du profil";
    const cvLabel = app.cvFileName && app.cvSource !== "PROFILE"
      ? cvSourceLabel + " — " + app.cvFileName
      : cvSourceLabel + (app.cvFileName ? " — " + app.cvFileName : "");
    setText(
      el("d-sub"),
      cvLabel + (app.submittedAt ? " · déposée " + fmtWhen(app.submittedAt) : "")
    );
    const cvBtn = el("d-cv-view");
    if (cvBtn) {
      cvBtn.hidden = !app.hasCvFile;
      cvBtn.onclick = async () => {
        try {
          const res = await HireLinkAPI.authFetch("/applications/" + app.id + "/cv");
          if (!res.ok) throw new Error("CV introuvable");
          const blob = await res.blob();
          const url = URL.createObjectURL(blob);
          window.open(url, "_blank", "noopener");
          setTimeout(() => URL.revokeObjectURL(url), 60_000);
        } catch (err) {
          HireLink.toast("CV envoyé", err.message, "danger");
        }
      };
    }

    const st = el("d-status");
    if (st) {
      st.className = "badge " + statusBadgeClass(app.status);
      st.innerHTML = '<span class="pulse"></span> ' + esc(currentStageText(app));
    }

    currentDetailId = app.id;
    const matchBox = el("d-match-box");
    const lockBox = el("d-match-locked");
    if (matchBox) matchBox.hidden = !!app.matchLocked;
    if (lockBox) {
      lockBox.hidden = !app.matchLocked;
      if (app.matchLocked) {
        lockBox.replaceChildren();
        if (!hasProfileData) {
          lockBox.append("Votre profil est vide : aucun score n’est calculé, même avec l’abonnement Pro. Complétez votre profil (compétences, langues, expériences ou formations) pour activer la correspondance. ");
          const prof = document.createElement("a");
          prof.href = "candidate-profile.html";
          prof.textContent = "Compléter mon profil";
          lockBox.appendChild(prof);
        } else {
          lockBox.append("Score de compatibilité profil × offre et offres qui vous correspondent : inclus dans l’abonnement Pro. ");
          const up = document.createElement("a");
          up.href = "../checkout.html?plan=candidate";
          up.textContent = "Découvrir Pro";
          lockBox.appendChild(up);
        }
      }
    }
    const pct = app.matchScore != null ? Math.round(app.matchScore) : null;
    const submitted = app.matchScoreAtSubmission != null ? Math.round(app.matchScoreAtSubmission) : null;
    setText(el("d-match-pct"), pct != null ? pct + "%" : "Matching non disponible");
    const bar = el("d-match-bar");
    if (bar) {
      bar.hidden = pct == null;
      bar.style.width = (pct != null ? pct : 0) + "%";
    }
    const why = el("d-match-why");
    if (why) {
      why.replaceChildren();
      if (pct == null) {
        const missing = document.createElement("p");
        missing.textContent = "Matching non disponible : ajoutez une compétence, une expérience, une formation ou une langue confirmée, ou vérifiez que l’offre contient un critère comparable.";
        why.appendChild(missing);
      }
      if (submitted != null) {
        const note = document.createElement("p");
        note.className = "muted";
        note.textContent = submitted != null && pct != null && submitted !== pct
          ? "Score au dépôt : " + submitted + " %, figé à l’envoi. Score actuel : " + pct + " %, recalculé avec le profil d’aujourd’hui."
          : "Score au dépôt : " + submitted + " %. Il reste figé, même si le profil change ensuite.";
        why.appendChild(note);
      }
      const panel = window.HireLinkMatch && app.matchBreakdown ? HireLinkMatch.panel(app.matchBreakdown, { audience: "candidate", compact: true }) : null;
      if (panel) why.appendChild(panel);
      if (panel) {
        const bd = app.matchBreakdown || {};
        const required = (bd.covered || []).concat(bd.missing || []);
        if (required.length) {
          const explain = document.createElement("button");
          explain.type = "button";
          explain.className = "btn btn-ghost btn-sm";
          explain.setAttribute("data-ai-free", "");
          explain.textContent = "Expliquer ce score";
          explain.addEventListener("click", () => {
            aiAsk(why, "/ai/score-explain", { applicationId: app.id }, explain, { free: true });
          });
          why.appendChild(explain);
        }
        HireLinkCredits.paintCosts(why);
      }
      why.hidden = why.childNodes.length === 0;
    }

    let rows = [];
    let journey = null;
    const [tlRes, jRes] = await Promise.allSettled([
      HireLinkAPI.api("/applications/" + app.id + "/timeline"),
      HireLinkAPI.api("/applications/" + app.id + "/journey"),
    ]);
    if (tlRes.status === "fulfilled" && Array.isArray(tlRes.value)) rows = tlRes.value;
    if (jRes.status === "fulfilled" && jRes.value && Array.isArray(jRes.value.steps)) journey = jRes.value;
    if (currentDetailId !== app.id) return;

    paintInterview(app);
    paintDetails(app);
    paintViews(app);

    const tl = el("d-timeline");
    if (tl) {
      tl.innerHTML = "";
      const when = {};
      rows.forEach((h) => { if (h.to) when[h.to] = h.at; });
      if (journey && journey.steps.length) {
        // Parcours réel de l'offre : étapes par défaut et personnalisées, dans l'ordre, intitulés publics.
        journey.steps.forEach((step) => {
          const div = document.createElement("div");
          div.className = "hl-tstep " + step.state + (step.custom ? " is-custom" : "");
          div.innerHTML = '<div class="hl-ttime"></div><strong></strong>';
          setText(div.querySelector(".hl-ttime"), step.at ? fmtWhen(step.at) : step.state === "now" ? "En cours" : "");
          setText(div.querySelector("strong"), step.label);
          tl.appendChild(div);
        });
      }
      if (!(journey && journey.steps.length)) PIPELINE.forEach((key) => {
        const state = stepState(app.status, key);
        const div = document.createElement("div");
        div.className = "hl-tstep " + state;
        div.innerHTML = '<div class="hl-ttime"></div><strong></strong>';
        setText(div.querySelector(".hl-ttime"), when[key] ? fmtWhen(when[key]) : state === "now" ? "En cours" : "");
        const label = (state === "now" && app.candidateStageLabel) ? app.candidateStageLabel : STATUS_LABEL[key];
        setText(div.querySelector("strong"), label);
        tl.appendChild(div);
      });
      if (app.status === "REJECTED" || app.status === "WITHDRAWN") {
        const div = document.createElement("div");
        div.className = "hl-tstep now";
        div.innerHTML = '<div class="hl-ttime"></div><strong></strong><div class="muted" style="font-size: var(--text-sm)"></div>';
        setText(div.querySelector(".hl-ttime"), fmtWhen(when[app.status]));
        setText(div.querySelector("strong"), STATUS_LABEL[app.status]);
        setText(div.querySelector(".muted"), app.status === "REJECTED"
          ? (journey && journey.stoppedAtLabel ? "Après l’étape « " + journey.stoppedAtLabel + " »" + (app.rejectionReason ? " · " + app.rejectionReason : "") : app.rejectionReason || "")
          : "Vous avez retiré cette candidature");
        tl.appendChild(div);
      }
    }

    const actions = el("d-actions");
    if (actions) {
      actions.innerHTML = "";
      if (!["REJECTED", "WITHDRAWN"].includes(app.status)) {
        const wd = document.createElement("button");
        wd.type = "button";
        wd.className = "btn btn-danger btn-sm";
        wd.textContent = "Retirer ma candidature";
        wd.onclick = (e) => {
          e.preventDefault();
          e.stopPropagation();
          withdraw(app);
        };
        actions.appendChild(wd);
      }
    }

    const aiBtn = el("d-ai-prep");
    if (aiBtn) {
      aiBtn.disabled = false;
      aiBtn.onclick = () => interviewPrep(app);
    }
  }

  async function interviewPrep(c) {
    if (!HireLinkCredits.preflight()) return;
    try {
      const me = await HireLinkAPI.api("/me");
      const cvText = [me && me.cvSections, me && me.skills, c.jobTitle ? "Poste visé : " + c.jobTitle : ""]
        .filter(function (part) { return part && String(part).trim(); })
        .join("\n");
      if (!cvText.trim()) {
        HireLink.toast("Synthèse", "Déposez et confirmez le CV dans le profil.", "info");
        return;
      }
      const data = await HireLinkAPI.api("/ai/cv-summary", {
        method: "POST",
        body: {
          cvText: cvText,
        },
      });
      const escaped = (data.content || "Pas de synthèse.")
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/\n/g, "<br>");
      await HireLink.openModal({
        title: "Synthèse du CV",
        description: c.jobTitle || "Lecture du document déposé. Elle ne décide pas.",
        bodyHtml: '<div class="ai-result">' + escaped + "</div>",
        confirmLabel: "Fermer",
        hideCancel: true,
      });
      HireLinkCredits.spend();
    } catch (err) {
      if (!HireLinkCredits.guard(err)) HireLink.toast("Synthèse", err.message, "danger");
    }
  }

  async function withdraw(c) {
    const ok = await Mascotte.confirm({
      title: "Retirer cette candidature ?",
      description: c.jobTitle,
      confirmLabel: "Retirer",
      danger: true,
    });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/applications/" + c.id + "/status", {
        method: "PATCH",
        body: { status: "WITHDRAWN" },
      });
      history.replaceState(null, "", location.pathname);
      statusFilter = "WITHDRAWN";
      HireLink.toast(
        "Statut : Retirée",
        "Le dossier reste dans Mes candidatures, filtre Retirées. Vous pouvez postuler à nouveau sur cette offre.",
        "ok"
      );
      await load();
    } catch (err) {
      HireLink.toast("Retrait impossible", err.message || "Réessayez", "danger");
    }
  }

  async function load() {
    try {
      const [mine, onboard] = await Promise.all([
        HireLinkAPI.api("/applications/mine"),
        HireLinkAPI.api("/onboarding/me", { noDedupe: true }).catch(() => null),
      ]);
      apps = Array.isArray(mine) ? mine : [];
      hasProfileData = !(onboard && onboard.flags && onboard.flags.hasProfileData === false);
      refreshFilters();
      const wanted = apps.find((x) => String(x.id) === new URLSearchParams(location.search).get("id"));
      const statusBar = el("app-status-filter");
      if (statusBar) {
        statusBar.querySelectorAll("button").forEach((b) => {
          b.classList.toggle("is-on", (b.getAttribute("data-st") || "all") === statusFilter);
        });
      }
      renderList();
      if (wanted && wanted.id !== selectedId) showDetail(wanted);
      else {
        const current = apps.find((x) => x.id === selectedId);
        if (current) paintDetail(current);
      }
    } catch (err) {
      HireLink.toast("Candidatures", err.message, "danger");
      setHtml(listRoot, '<p class="muted">Impossible de charger les candidatures.</p>');
    }
  }

  function resetFilters() {
    filters.period = "all";
    filters.sort = "recent";
    ["from", "to", "contract", "sector", "company", "location", "source"].forEach((key) => { filters[key] = ""; });
    [["f-period", "all"], ["f-from", ""], ["f-to", ""], ["f-contract", ""], ["f-sector", ""],
      ["f-company", ""], ["f-location", ""], ["f-source", ""], ["f-sort", "recent"]].forEach(([id, value]) => {
      const node = el(id);
      if (node) node.value = value;
    });
    statusFilter = "all";
    const bar = el("app-status-filter");
    if (bar) bar.querySelectorAll("button").forEach((b) => b.classList.toggle("is-on", (b.getAttribute("data-st") || "all") === "all"));
    renderList();
  }

  const FACET_IDS = {
    "f-period": "period", "f-from": "from", "f-to": "to", "f-contract": "contract",
    "f-sector": "sector", "f-company": "company", "f-location": "location", "f-source": "source",
  };
  Object.keys(FACET_IDS).forEach((id) => {
    const node = el(id);
    if (!node) return;
    node.addEventListener("change", () => {
      filters[FACET_IDS[id]] = node.value || (id === "f-period" ? "all" : "");
      renderList();
    });
  });
  const resetBtn = el("f-reset");
  if (resetBtn) resetBtn.addEventListener("click", resetFilters);

  // Le tri porte sur la liste entière affichée : aucun onglet paginé ne peut le contredire.
  const sortSel = el("f-sort");
  if (sortSel) {
    sortSel.value = filters.sort;
    sortSel.addEventListener("change", () => { filters.sort = sortSel.value || "recent"; renderList(); });
  }

  const statusBar = el("app-status-filter");
  if (statusBar) {
    statusBar.addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-st]");
      if (!btn) return;
      statusFilter = btn.getAttribute("data-st") || "all";
      statusBar.querySelectorAll("button").forEach((b) => b.classList.toggle("is-on", b === btn));
      renderList();
    });
  }

  if (!listRoot) {
    HireLink.toast(
      "Candidatures",
      "Page obsolète en cache — forcez un rechargement (Ctrl+F5).",
      "danger"
    );
    return;
  }
  load();
  HireLinkCredits.paintCosts();
  // Une notification en direct (statut, entretien) met la liste à jour sans recharger la page.
  document.addEventListener("hirelink:push", () => load());
})();
