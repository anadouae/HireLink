(function () {
  const session = HireLinkApp.mount({});
  if (!session) return;


  function mapExperienceLevel(raw) {
    const v = String(raw || "").trim();
    if (!v) return "";
    const table = {
      NONE: "NONE", JUNIOR: "JUNIOR", INTERMEDIATE: "INTERMEDIATE", SENIOR: "SENIOR", EXPERT: "EXPERT",
      Stagiaire: "NONE", Junior: "JUNIOR", "Confirmé": "INTERMEDIATE", Senior: "SENIOR", Lead: "EXPERT", Manager: "EXPERT",
      "Aucune expérience requise": "NONE",
      "Débutant (moins de 2 ans)": "JUNIOR",
      "Confirmé (2 à 5 ans)": "INTERMEDIATE",
      "Senior (5 à 10 ans)": "SENIOR",
      "Expert (plus de 10 ans)": "EXPERT",
    };
    if (table[v]) return table[v];
    const up = v.toUpperCase();
    if (table[up]) return table[up];
    return "";
  }

  let dirty = false;
  const saveBar = document.getElementById("profile-save-bar");
  let experiences = [];
  let educations = [];
  let extractProposals = [];
  let appliedExtractProposals = [];
  let synthesizeBusy = false;
  let confirmedLanguages = false;
  let savedDraftPayload = null;
  let savedDraftHasFile = false;
  let draftUpdatedAt = null;
  let progressTimer = null;
  let progressRevision = 0;
  let latestProgress = null;
  let profileLoaded = false;
  let activeProfileStep = "cv";
  /** true après une extraction réussie (/cv/read) ou CV déjà enregistré avec sections. */
  let cvExtracted = false;
  /** true après acceptation / application des propositions ou confirmation des sections. */
  let cvValidated = false;
  /** true uniquement après un enregistrement réussi dans cette session. */
  let saveCompletedThisSession = false;
  /** Fichier CV réellement présent sur le compte (réponse /me). */
  let committedCv = false;
  /** Profil déjà considéré complet côté serveur. */
  let profileSavedOnServer = false;
  /** Candidat a choisi la saisie manuelle (sans import). */
  let manualEntry = false;
  /** Upload d’un nouveau fichier alors qu’un CV est déjà en compte (remplacement en cours). */
  let replacePending = false;

  function setDirty(v) {
    dirty = !!v;
    if (saveBar) saveBar.classList.toggle("is-clean", !dirty);
    const hint = document.getElementById("profile-dirty-hint");
    if (hint) hint.textContent = dirty ? "Modifications non enregistrées" : "Tout est enregistré";
    updateProfileStepper();
    if (dirty) scheduleProgress();
  }

  function importInProgress() {
    // Premier import OU remplacement (nouveau fichier / brouillon pas encore commité).
    if (pendingFile || savedDraftHasFile) {
      return !committedCv || replacePending;
    }
    return false;
  }

  function durableCvPresent() {
    return !!(committedCv || savedDraftHasFile);
  }

  function paintCvUploadLabel() {
    const target = document.getElementById("cv-upload-btn");
    const input = document.getElementById("cv-file");
    if (!target || !input) return;
    const text = (committedCv || replacePending) ? "Remplacer le CV" : "Déposer un CV";
    Array.from(target.childNodes).forEach((node) => {
      if (node.nodeType === Node.TEXT_NODE) node.remove();
    });
    target.insertBefore(document.createTextNode(text + " "), input);
  }

  function profileFilledEnough() {
    const first = ((document.getElementById("pf-first") || {}).value || "").trim();
    const last = ((document.getElementById("pf-last") || {}).value || "").trim();
    const skills = ((document.getElementById("pf-skills") || {}).value || "").trim();
    const roles = ((document.getElementById("pf-roles") || {}).value || "").trim();
    return !!(first && last) || !!(skills || roles);
  }

  function updateProfileStepper() {
    const importing = importInProgress();
    const complete = {
      // ✓ CV en compte et pas de remplacement en cours ; ou brouillon durable extrait
      cv: (committedCv && !replacePending) || (savedDraftHasFile && cvExtracted && !committedCv),
      // Import / remplacement : propositions validées. Sinon : profil suffisamment rempli.
      profile: importing ? !!(cvExtracted && cvValidated) : profileFilledEnough(),
      // ✓ seulement si réellement persisté côté serveur ou sauvegarde réussie cette session
      save: !!(profileSavedOnServer || saveCompletedThisSession) && !replacePending,
    };
    const labels = {
      cv: replacePending ? "Remplacer le CV" : (committedCv ? "CV enregistré" : (savedDraftHasFile ? "CV (brouillon)" : "CV (optionnel)")),
      profile: importing ? "Valider l’extraction" : "Compléter le profil",
      save: "Enregistrer",
    };
    paintCvUploadLabel();
    document.querySelectorAll("[data-profile-step]").forEach((button) => {
      const step = button.dataset.profileStep;
      const mark = button.querySelector(".profile-step-mark");
      const label = button.querySelector(".profile-step-label");
      const isActive = step === activeProfileStep;
      button.classList.toggle("is-active", isActive);
      button.classList.toggle("is-complete", !!complete[step]);
      button.classList.remove("is-locked");
      button.disabled = false;
      if (label && labels[step]) label.textContent = labels[step];
      if (isActive) button.setAttribute("aria-current", "step");
      else button.removeAttribute("aria-current");
      if (mark) mark.textContent = complete[step] ? "✓" : (step === "cv" ? "1" : step === "profile" ? "2" : "3");
    });
  }

  function animateSavedSteps() {
    const stepper = document.querySelector(".profile-stepper");
    if (!stepper || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    stepper.classList.remove("is-saving");
    void stepper.offsetWidth;
    stepper.classList.add("is-saving");
    window.setTimeout(() => stepper.classList.remove("is-saving"), 1100);
  }

  function scheduleProgress() {
    clearTimeout(progressTimer);
    progressTimer = setTimeout(paintProgress, 180);
  }

  /** Met à jour le rappel candidat dans la barre du haut. */
  function guide(detail) {
    document.dispatchEvent(new CustomEvent("hirelink:guide", { detail: detail }));
  }

  function bindDirty() {
    ["pf-level", "pf-first", "pf-last", "pf-phone", "pf-city", "pf-country", "pf-job-title", "pf-presentation", "pf-availability", "pf-mode", "pf-email-edit",
      "pf-nat", "pf-birth", "pf-gender", "pf-school", "pf-domain", "pf-grad-year"].forEach((id) => {
      const node = document.getElementById(id);
      if (!node) return;
      node.addEventListener("input", () => setDirty(true));
      node.addEventListener("change", () => setDirty(true));
    });
    const emailEdit = document.getElementById("pf-email-edit");
    const emailBox = document.getElementById("pf-email-change");
    if (emailEdit && emailBox) {
      emailEdit.addEventListener("input", () => {
        const current = (document.getElementById("pf-email") || {}).textContent || "";
        emailBox.hidden = emailEdit.value.trim().toLowerCase() === current.trim().toLowerCase();
      });
    }
  }

  async function showAi(endpoint, body) {
    const box = document.getElementById("ai-result");
    if (!box) return;
    box.hidden = false;
    box.innerHTML = Mascotte.waiting("Génération en cours…");
    try {
      const data = await HireLinkCredits.run(endpoint, body, { timeoutMs: 60000 });
      const row = document.createElement("article");
      row.className = "coach-msg";
      const title = document.createElement("strong");
      title.textContent = data.title || "Suggestions";
      const content = document.createElement("div");
      content.textContent = data.content || "";
      row.append(title, content);
      if (data.tips && data.tips.length) {
        const tips = document.createElement("p");
        tips.className = "muted";
        tips.textContent = data.tips.join(" · ");
        row.appendChild(tips);
      }
      const applyHint = document.createElement("p");
      applyHint.className = "muted";
      applyHint.textContent = "Copiez ce qui vous convient dans le formulaire, puis enregistrez.";
      row.appendChild(applyHint);
      box.replaceChildren(row);
    } catch (err) {
      box.hidden = true;
      if (!err.handled) HireLink.toast("IA", err.message, "danger");
    }
  }

  /**
   * T3 : l'IA propose, le candidat dispose. La fenêtre donne Accepter / Refuser / Régénérer avec le coût
   * inscrit sur les boutons ; « Refuser » ne change rien et rien n'est écrit sans ce clic.
   */
  function proposeField(field, rows, draft, onAccept) {
    const defaults = { HEADLINE: 120, PRESENTATION: 800, EXPERIENCE: 2000 };
    const labels = { HEADLINE: "Accroche proposée", PRESENTATION: "Présentation proposée", EXPERIENCE: "Missions reformulées" };
    return HireLinkCredits.review({
      title: labels[field],
      description: "Accepter écrit le texte dans le champ · Refuser garde votre rédaction.",
      fetch: function () {
        return HireLinkCredits.run("/ai/profile-rewrite", {
          field: field,
          skills: (document.getElementById("pf-skills") || {}).value || "",
          roles: (document.getElementById("pf-roles") || {}).value || "",
          level: (document.getElementById("pf-level") || {}).value || "",
          experienceDraft: draft || "",
        }, { timeoutMs: 60000 }).then(function (data) {
          const s = (data && data.suggestion) || {};
          return [{
            label: labels[field],
            value: s.text || data.content || "",
            rows: rows,
            maxlength: s.maxLength || defaults[field],
          }];
        });
      },
      onAccept: function (values) { onAccept(values[0] || ""); },
    }).catch(function (err) {
      if (!err || !err.handled) HireLink.toast("IA", (err && err.message) || "Analyse indisponible.", "danger");
      return false;
    });
  }

  /** Une proposition acceptée entre dans le formulaire comme une saisie du candidat. */
  function writeProfileField(id, text) {
    const node = document.getElementById(id);
    if (!node) return;
    node.value = String(text || "");
    setDirty(true);
    paintProgress();
  }

  function paintSkillBoxes() {
    HireLinkSkills.renderBoxes(document.getElementById("pf-skill-boxes"), document.getElementById("pf-skills").value,
      { empty: "Ajoutez vos compétences : elles seront classées automatiquement par catégorie." });
  }

  function mountSkills(csv) {
    document.getElementById("pf-skills").value = csv;
    HireLinkSkills.mount(document.getElementById("pf-skills-picker"), {
      value: csv,
      onChange: (v) => {
        document.getElementById("pf-skills").value = v;
        paintSkillBoxes();
        setDirty(true);
        paintProgress();
      },
    });
    paintSkillBoxes();
  }

  const pickers = {};

  let meId = session.userId || session.id || "me";
  let pendingFile = null;
  let cvObjectUrl = "";
  let hasCv = false;
  let draftAvailable = false;
  let currentDraftId = null;
  let draftSaveTimer = null;

  function photoKey() {
    return "hirelink.photo." + meId;
  }

  function initials(name) {
    const parts = String(name || "C").trim().split(/\s+/).filter(Boolean);
    return ((parts[0] || "C")[0] + (parts[1] ? parts[1][0] : "")).toUpperCase();
  }

  function showPhoto(dataUrl, name) {
    const img = document.getElementById("pf-photo");
    const fallback = document.getElementById("pf-photo-fallback");
    if (dataUrl && img) {
      img.src = dataUrl;
      img.hidden = false;
      if (fallback) fallback.hidden = true;
    } else {
      if (img) img.hidden = true;
      if (fallback) {
        fallback.hidden = false;
        fallback.textContent = initials(name);
      }
    }
    if (window.HireLinkApp) HireLinkApp.paintProfile();
  }

  async function loadPhoto(name) {
    try {
      const res = await HireLinkAPI.authFetch("/account/avatar?t=" + Date.now());
      if (res.ok && res.status !== 204) {
        showPhoto(URL.createObjectURL(await res.blob()), name);
        return;
      }
    } catch (_) { /* réseau indisponible : on retombe sur la copie locale */ }
    const legacy = localStorage.getItem(photoKey());
    showPhoto(legacy, name);
    if (!legacy) return;
    // Photo enregistrée avant la mise à jour, dans ce navigateur seulement : envoi unique au serveur.
    try {
      const blob = await (await fetch(legacy)).blob();
      const body = new FormData();
      body.append("file", new File([blob], "avatar.jpg", { type: blob.type || "image/jpeg" }));
      const res = await HireLinkAPI.authFetch("/account/avatar", { method: "POST", body });
      if (res.ok) {
        localStorage.removeItem(photoKey());
        if (window.HireLinkApp) HireLinkApp.paintProfile();
      }
    } catch (_) { /* signalée à la prochaine ouverture de la fenêtre Photo */ }
  }

  function openPhotoPicker() {
    const input = document.getElementById("pf-photo-file");
    if (input) input.click();
  }

  function multiPicker(rootId, hiddenId, o) {
    const root = document.getElementById(rootId);
    const hidden = document.getElementById(hiddenId);
    root.classList.add("mp");
    const selected = document.createElement("div");
    selected.className = "choice-chips";
    selected.setAttribute("aria-live", "polite");
    const quick = document.createElement("div");
    quick.className = "choice-chips";
    root.append(selected);
    let input = null;
    if (o.kind) {
      input = document.createElement("input");
      input.type = "text";
      input.className = "form-control mp-input";
      input.placeholder = o.placeholder;
      input.setAttribute("aria-label", o.label);
      if (o.propose) input.dataset.catalogProposal = "true";
      root.append(input);
    }
    if (o.quick) root.append(quick);

    const values = () => hidden.value.split(",").map((x) => x.trim()).filter(Boolean);
    const has = (v) => values().some((x) => HireLinkSearch.compact(x) === HireLinkSearch.compact(v));
    function write(list) {
      hidden.value = list.join(", ");
      setDirty(true);
      paint();
      paintProgress();
    }
    function toggle(v) {
      const list = values();
      const i = list.findIndex((x) => HireLinkSearch.compact(x) === HireLinkSearch.compact(v));
      if (i >= 0) list.splice(i, 1);
      else list.push(v);
      write(list);
    }
    function chip(label, on, flag) {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "choice-chip" + (on ? " is-on" : "");
      b.setAttribute("aria-pressed", on ? "true" : "false");
      b.textContent = (flag ? flag + " " : "") + label;
      b.addEventListener("click", () => toggle(label));
      return b;
    }
    function paint() {
      selected.replaceChildren();
      values().forEach((v) => {
        const b = chip(v, true, o.flags ? HireLinkPlaces.flagOf(v) : "");
        b.textContent += "  ✕";
        b.setAttribute("aria-label", "Retirer " + v);
        selected.appendChild(b);
      });
      quick.replaceChildren();
      (o.quick || []).forEach((v) => { if (!has(v)) quick.appendChild(chip(v, false, "")); });
    }
    function add(v) {
      const clean = String(v || "").replace(/\s+/g, " ").trim();
      if (clean && !has(clean)) write(values().concat(clean));
      if (input) input.value = "";
    }
    if (input) {
      HireLinkSearch.combobox(input, {
        minChars: 1,
        emptyText: "Aucune proposition : Entrée pour ajouter votre saisie.",
        fetch: (q) => HireLinkAPI.api("/catalog/suggest?kind=" + o.kind + "&q=" + encodeURIComponent(q))
          .then((rows) => {
            const out = (rows || []).map((r) => ({ key: r.label, label: r.label, flag: r.flag, sub: r.country }));
            const exists = out.some((item) => HireLinkSearch.compact(item.label) === HireLinkSearch.compact(q));
            if (o.propose && q.trim() && !exists) {
              out.push({ key: "custom:" + q.trim(), label: "Ajouter « " + q.trim() + " » à mon profil", custom: true, value: q.trim() });
              out.push({ key: "proposal:" + q.trim(), label: "Proposer « " + q.trim() + " » au catalogue", custom: true, proposal: true, value: q.trim() });
            }
            return out;
          })
          .catch(() => []),
        onPick: (item) => {
          add(item.value || item.label);
          if (item.proposal) {
            HireLinkAPI.api("/catalog/contributions", { method: "POST", body: { kind: o.kind, label: item.value } })
              .then((result) => App.toast(result.submitted ? "Proposition envoyée" : "Déjà proposée", result.message, result.submitted ? "ok" : "warn"))
              .catch((error) => App.toast("Proposition non envoyée", error.message || "Réessayez plus tard.", "danger"));
          }
        },
        onEnter: add,
      });
    }
    paint();
    return { refresh: paint };
  }

  function paintFacts(p) {
    const box = document.getElementById("pf-facts");
    if (!box) return;
    const list = (v) => String(v || "").split(",").map((x) => x.trim()).filter(Boolean).join(", ");
    const bits = [p.jobTitle || p.experienceLevel, list(p.preferredLocations)].filter(Boolean);
    box.textContent = bits.join(" · ") || "Complétez la recherche et les compétences.";
  }

  function progressProjection() {
    return {
      profile: currentProfilePayload(),
      career: { experiences, educations },
      sections: readSections(),
      items: [...appliedExtractProposals, ...extractProposals],
      confirmedLanguages: confirmedLanguages || !!(savedDraftPayload && savedDraftPayload.confirmedLanguages),
      hasCv: durableCvPresent() || !!(pendingFile && draftAvailable),
    };
  }

  function formatPercent(value) {
    return new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 1 }).format(value);
  }

  async function paintProgress() {
    const el = document.getElementById("pf-progress");
    if (!el) return;
    const revision = ++progressRevision;
    const isDraft = !!(draftAvailable || pendingFile);
    el.textContent = "Calcul de la progression…";
    el.removeAttribute("title");
    try {
      const progress = await HireLinkAPI.api("/me/progress", {
        method: "POST",
        body: isDraft ? progressProjection() : {},
      });
      if (revision !== progressRevision) return;
      const percent = Number(progress.percent);
      if (!Number.isFinite(percent) || percent < 0 || percent > 100) {
        throw new Error("Réponse de progression invalide");
      }
      document.dispatchEvent(new CustomEvent("hirelink:progress", { detail: progress }));
      latestProgress = progress;
      el.textContent = isDraft
        ? "Brouillon : " + formatPercent(percent) + " %"
        : "Profil à " + formatPercent(percent) + " %, prochaine étape : " + progress.nextStepLabel;
      updateProfileStepper();
    } catch (err) {
      if (revision !== progressRevision) return;
      el.textContent = "Progression indisponible";
      el.title = err.message;
    }
  }

  function sectionValue(sections, key) {
    if (!sections) return "";
    const value = sections[key];
    return value == null ? "" : String(value);
  }

  const EXP_KINDS = [
    ["STAGE", "Stage"],
    ["ALTERNANCE", "Alternance"],
    ["EMPLOI", "Emploi"],
    ["PROJET", "Projet académique / PFA-PFE"]
  ];
  const EXP_KIND_LABELS = Object.fromEntries(EXP_KINDS);

  function careerField(label, value, opts) {
    const wrap = document.createElement("label");
    if (opts && opts.full) wrap.className = "field-full";
    wrap.appendChild(document.createTextNode(label));
    let input;
    if (opts && opts.area) {
      input = document.createElement("textarea");
      input.rows = opts.rows || 2;
      input.value = value || "";
      if (opts.max) input.maxLength = opts.max;
      input.className = "form-control";
    } else if (opts && opts.check) {
      input = document.createElement("input");
      input.type = "checkbox";
      input.checked = !!value;
    } else if (opts && opts.options) {
      input = document.createElement("select");
      input.className = "form-control";
      (opts.options || []).forEach(([val, label]) => {
        const option = document.createElement("option");
        option.value = val;
        option.textContent = label;
        input.appendChild(option);
      });
      input.value = value || (opts.defaultValue || "");
      if (!input.value) input.value = opts.defaultValue || (opts.options[0] || [""])[0];
    } else {
      input = document.createElement("input");
      input.type = (opts && opts.type) || "text";
      input.value = value || "";
      if (opts && opts.max) input.maxLength = opts.max;
      if (opts && opts.placeholder) input.placeholder = opts.placeholder;
      input.className = "form-control";
    }
    input.dataset.field = opts.field;
    if (opts && opts.kind) {
      input.dataset.suggest = opts.kind;
      input.autocomplete = "off";
      if (opts.propose) input.dataset.catalogProposal = "true";
    }
    input.addEventListener("input", () => { setDirty(true); syncCareerFromDom(); });
    input.addEventListener("change", () => { setDirty(true); syncCareerFromDom(); });
    wrap.appendChild(input);
    return wrap;
  }

  function syncCareerFromDom() {
    experiences = Array.from(document.querySelectorAll("#pf-exp-list .career-card")).map((card) => {
      const v = (f) => { const n = card.querySelector("[data-field='" + f + "']"); return n ? (n.type === "checkbox" ? n.checked : n.value.trim()) : ""; };
      return {
        kind: v("kind") || "EMPLOI",
        title: v("title"),
        company: v("company"),
        location: v("location"),
        startDate: v("startDate"),
        endDate: v("endDate"),
        current: !!v("current"),
        missions: v("missions"),
        achievements: v("achievements"),
      };
    }).filter((r) => r.title || r.company);
    educations = Array.from(document.querySelectorAll("#pf-edu-list .career-card")).map((card) => {
      const v = (f) => { const n = card.querySelector("[data-field='" + f + "']"); return n ? n.value.trim() : ""; };
      return {
        school: v("school"),
        degree: v("degree"),
        domain: v("domain"),
        startDate: v("startDate"),
        endDate: v("endDate"),
        description: v("description"),
      };
    }).filter((r) => r.school || r.degree);
    const ee = document.getElementById("pf-exp-empty");
    const ed = document.getElementById("pf-edu-empty");
    if (ee) ee.hidden = experiences.length > 0;
    if (ed) ed.hidden = educations.length > 0;
    document.querySelectorAll("#pf-exp-list .career-card").forEach((card) => {
      const kind = card.querySelector("[data-field='kind']");
      const title = card.querySelector("[data-field='title']");
      const company = card.querySelector("[data-field='company']");
      const dates = [card.querySelector("[data-field='startDate']"), card.querySelector("[data-field='endDate']")]
        .map((field) => field && field.value).filter(Boolean).join(" – ");
      const summary = card.querySelector(".career-summary-text");
      const kindLabel = kind && kind.value && kind.value !== "EMPLOI" ? EXP_KIND_LABELS[kind.value] : "";
      if (summary) summary.textContent = [kindLabel, title && title.value, company && company.value, dates].filter(Boolean).join(" · ") || "Nouvelle expérience à compléter";
    });
    document.querySelectorAll("#pf-edu-list .career-card").forEach((card) => {
      const school = card.querySelector("[data-field='school']");
      const degree = card.querySelector("[data-field='degree']");
      const dates = [card.querySelector("[data-field='startDate']"), card.querySelector("[data-field='endDate']")]
        .map((field) => field && field.value).filter(Boolean).join(" – ");
      const summary = card.querySelector(".career-summary-text");
      if (summary) summary.textContent = [degree && degree.value, school && school.value, dates].filter(Boolean).join(" · ") || "Nouvelle formation à compléter";
    });
    paintProgress();
  }

  function renderCareer() {
    const expList = document.getElementById("pf-exp-list");
    const eduList = document.getElementById("pf-edu-list");
    if (expList) {
      expList.replaceChildren();
      experiences.forEach((row, idx) => {
        const card = document.createElement("div");
        card.className = "career-card";
        const grid = document.createElement("div");
        grid.className = "career-grid";
        grid.append(
          careerField("Type", row.kind || "EMPLOI", { field: "kind", options: EXP_KINDS, defaultValue: "EMPLOI" }),
          careerField("Intitulé", row.title, { field: "title", max: 120, kind: "job", propose: true, placeholder: "Poste, stage ou projet (PFA / PFE)" }),
          careerField("Entreprise ou école", row.company, { field: "company", max: 120, kind: "company" }),
          careerField("Lieu", row.location, { field: "location", max: 120, kind: "place", propose: true }),
          careerField("Début", row.startDate, { field: "startDate", type: "text", max: 10, placeholder: "AAAA-MM ou AAAA" }),
          careerField("Fin", row.endDate, { field: "endDate", type: "text", max: 10, placeholder: "AAAA-MM ou AAAA" }),
          careerField("Poste actuel", row.current, { field: "current", check: true }),
          careerField("Missions", row.missions, { field: "missions", area: true, full: true, max: 2000 }),
          careerField("Réalisations", row.achievements, { field: "achievements", area: true, full: true, max: 2000 })
        );
        const summary = document.createElement("div");
        summary.className = "career-summary";
        const summaryText = document.createElement("strong");
        summaryText.className = "career-summary-text";
        summaryText.textContent = [row.kind && row.kind !== "EMPLOI" ? EXP_KIND_LABELS[row.kind] : "", row.title, row.company, row.startDate, row.endDate].filter(Boolean).join(" · ") || "Nouvelle expérience à compléter";
        const edit = document.createElement("button");
        edit.type = "button";
        edit.className = "btn btn-ghost btn-sm";
        edit.textContent = "Modifier";
        edit.setAttribute("aria-expanded", "false");
        edit.addEventListener("click", () => {
          const opening = !card.classList.contains("is-editing");
          card.classList.toggle("is-editing", opening);
          edit.textContent = opening ? "Fermer" : "Modifier";
          edit.setAttribute("aria-expanded", String(opening));
          if (opening) grid.querySelector("input,textarea")?.focus();
        });
        summary.append(summaryText, edit);
        const editor = document.createElement("div");
        editor.className = "career-editor";
        editor.appendChild(grid);
        card.classList.toggle("is-editing", !row.title && !row.company);
        if (card.classList.contains("is-editing")) {
          edit.textContent = "Fermer";
          edit.setAttribute("aria-expanded", "true");
        }
        card.append(summary, editor);
        const actions = document.createElement("div");
        actions.className = "career-actions";
        const improve = document.createElement("button");
        improve.type = "button";
        improve.className = "btn btn-ghost btn-sm";
        improve.textContent = "Reformuler (IA)";
        improve.setAttribute("data-ai-cost", "");
        improve.addEventListener("click", () => {
          const draft = [row.title, row.company, row.missions, row.achievements].filter(Boolean).join("\n");
          if (!draft.trim()) {
            HireLink.toast("IA", "Renseignez d’abord le poste ou les missions.", "info");
            return;
          }
          improve.disabled = true;
          const missions = grid.querySelector("[data-field='missions']");
          proposeField("EXPERIENCE", 6, draft, (text) => {
            if (!missions) return;
            missions.value = String(text || "");
            setDirty(true);
            syncCareerFromDom();
          }).finally(() => { improve.disabled = false; });
        });
        const remove = document.createElement("button");
        remove.type = "button";
        remove.className = "btn btn-ghost btn-sm";
        remove.textContent = "Supprimer";
        remove.addEventListener("click", () => {
          experiences.splice(idx, 1);
          setDirty(true);
          renderCareer();
        });
        actions.append(improve, remove);
        editor.appendChild(actions);
        expList.appendChild(card);
      });
    }
    if (eduList) {
      eduList.replaceChildren();
      educations.forEach((row, idx) => {
        const card = document.createElement("div");
        card.className = "career-card";
        const grid = document.createElement("div");
        grid.className = "career-grid";
        grid.append(
          careerField("Établissement", row.school, { field: "school", max: 160, kind: "school", propose: true }),
          careerField("Diplôme", row.degree, { field: "degree", max: 120 }),
          careerField("Domaine", row.domain, { field: "domain", max: 120, kind: "domain", propose: true }),
          careerField("Début", row.startDate, { field: "startDate", type: "month" }),
          careerField("Fin", row.endDate, { field: "endDate", type: "month" }),
          careerField("Description", row.description, { field: "description", area: true, full: true, max: 1000 })
        );
        const summary = document.createElement("div");
        summary.className = "career-summary";
        const summaryText = document.createElement("strong");
        summaryText.className = "career-summary-text";
        summaryText.textContent = [row.degree, row.school, row.startDate, row.endDate].filter(Boolean).join(" · ") || "Nouvelle formation à compléter";
        const edit = document.createElement("button");
        edit.type = "button";
        edit.className = "btn btn-ghost btn-sm";
        edit.textContent = "Modifier";
        edit.setAttribute("aria-expanded", "false");
        edit.addEventListener("click", () => {
          const opening = !card.classList.contains("is-editing");
          card.classList.toggle("is-editing", opening);
          edit.textContent = opening ? "Fermer" : "Modifier";
          edit.setAttribute("aria-expanded", String(opening));
          if (opening) grid.querySelector("input,textarea")?.focus();
        });
        summary.append(summaryText, edit);
        const editor = document.createElement("div");
        editor.className = "career-editor";
        editor.appendChild(grid);
        card.classList.toggle("is-editing", !row.school && !row.degree);
        if (card.classList.contains("is-editing")) {
          edit.textContent = "Fermer";
          edit.setAttribute("aria-expanded", "true");
        }
        card.append(summary, editor);
        const actions = document.createElement("div");
        actions.className = "career-actions";
        const remove = document.createElement("button");
        remove.type = "button";
        remove.className = "btn btn-ghost btn-sm";
        remove.textContent = "Supprimer";
        remove.addEventListener("click", () => {
          educations.splice(idx, 1);
          setDirty(true);
          renderCareer();
        });
        actions.appendChild(remove);
        editor.appendChild(actions);
        eduList.appendChild(card);
      });
    }
    syncCareerFromDom();
    if (window.HireLinkSuggest) HireLinkSuggest.boot();
    HireLinkCredits.paintCosts(document.getElementById("view-profile"));
  }

  function fillSections(sections, experienceRows, note, suggestedSkills, keepReview) {
    document.getElementById("cv-identity").value = sectionValue(sections, "identity");
    document.getElementById("cv-experience").value = sectionValue(sections, "experience");
    document.getElementById("cv-education").value = sectionValue(sections, "education");
    document.getElementById("cv-skills-read").value = sectionValue(sections, "skills");
    document.getElementById("cv-languages").value = sectionValue(sections, "languages");
    const projects = document.getElementById("cv-projects");
    if (projects) projects.value = sectionValue(sections, "projects");
    const rows = Array.isArray(experienceRows) ? experienceRows : (sections && Array.isArray(sections.experiences) ? sections.experiences : []);
    renderCvExperiences(rows, note || (sections && sections.extractionNote) || "");
    if (keepReview === false) {
      extractProposals = [];
      appliedExtractProposals = [];
      const review = document.getElementById("cv-extract-review");
      if (review) review.hidden = true;
      // CV déjà en base avec sections : extraction considérée faite ; validation = déjà confirmé auparavant
      cvExtracted = !!(sections && (sectionValue(sections, "identity") || sectionValue(sections, "skills") || rows.length));
      cvValidated = cvExtracted;
    } else {
      buildExtractProposals(sections || {}, rows, suggestedSkills);
      cvExtracted = true;
      cvValidated = false;
      saveCompletedThisSession = false;
    }
    updateProfileStepper();
    paintAnalysis();
  }

  function experienceSummary(rows) {
    return rows.map(function (row) {
      return [row.kind, row.title, row.organization, row.start ? (row.start + (row.end ? "–" + row.end : row.datesIncomplete ? " (dates incomplètes)" : "")) : ""]
        .filter(Boolean).join(" · ");
    }).join("\n");
  }

  function readExperienceRows() {
    return Array.from(document.querySelectorAll("#cv-exp-list .cv-exp-row")).map(function (row) {
      const value = function (name) { return (row.querySelector("[data-field='" + name + "']") || {}).value || ""; };
      return {
        title: value("title").trim(),
        organization: value("organization").trim(),
        kind: value("kind") || "EMPLOI",
        start: value("start").trim(),
        end: value("end").trim(),
        datesIncomplete: !value("start").trim() || (!value("end").trim() && !/depuis|présent|present/i.test(value("start")))
      };
    }).filter(function (row) { return row.title || row.organization; });
  }

  function renderCvExperiences(rows, note) {
    const list = document.getElementById("cv-exp-list");
    const noteEl = document.getElementById("cv-exp-note");
    if (!list) return;
    list.innerHTML = "";
    (rows || []).forEach(function (row) { list.appendChild(cvExperienceRow(row)); });
    if (noteEl) noteEl.textContent = note || "";
    syncExperienceText();
  }

  function cvExperienceRow(row) {
    const box = document.createElement("div");
    box.className = "cv-exp-row";
    const field = function (name, label, value) {
      const wrap = document.createElement("label");
      wrap.textContent = label;
      const input = document.createElement("input");
      input.dataset.field = name;
      input.value = value || "";
      input.maxLength = 160;
      input.addEventListener("input", syncExperienceText);
      wrap.appendChild(input);
      return wrap;
    };
    box.appendChild(field("title", "Poste", row.title));
    box.appendChild(field("organization", "Entreprise", row.organization));
    const kindWrap = document.createElement("label");
    kindWrap.appendChild(document.createTextNode("Type"));
    const kind = document.createElement("select");
    kind.dataset.field = "kind";
    EXP_KINDS.forEach(function (item) {
      const option = document.createElement("option");
      option.value = item[0];
      option.textContent = item[1];
      if (item[0] === (row.kind || "EMPLOI")) option.selected = true;
      kind.appendChild(option);
    });
    kind.addEventListener("change", syncExperienceText);
    kindWrap.appendChild(kind);
    box.appendChild(kindWrap);
    box.appendChild(field("start", "Début", row.start));
    box.appendChild(field("end", "Fin", row.end));
    const remove = document.createElement("button");
    remove.type = "button";
    remove.className = "btn btn-ghost btn-sm";
    remove.textContent = "Retirer";
    remove.addEventListener("click", function () { box.remove(); syncExperienceText(); });
    box.appendChild(remove);
    if (!row.organization) {
      const warn = document.createElement("p");
      warn.className = "muted cv-exp-warn";
      warn.textContent = "Entreprise non lue : à compléter, ou à retirer si la détection est fausse.";
      box.appendChild(warn);
    } else if (row.datesIncomplete) {
      const warn = document.createElement("p");
      warn.className = "muted cv-exp-warn";
      warn.textContent = "Dates incomplètes : rien n'a été inventé.";
      box.appendChild(warn);
    }
    return box;
  }

  function syncExperienceText() {
    const summary = experienceSummary(readExperienceRows());
    const field = document.getElementById("cv-experience");
    if (field && summary) field.value = summary;
    paintAnalysis();
    scheduleDraftSave();
  }

  function readSections() {
    const experienceRows = readExperienceRows();
    const summary = experienceSummary(experienceRows);
    if (summary) document.getElementById("cv-experience").value = summary;
    return {
      identity: document.getElementById("cv-identity").value.trim(),
      experience: document.getElementById("cv-experience").value.trim(),
      education: document.getElementById("cv-education").value.trim(),
      skills: document.getElementById("cv-skills-read").value.trim(),
      languages: document.getElementById("cv-languages").value.trim(),
      projects: (document.getElementById("cv-projects") || {}).value ? document.getElementById("cv-projects").value.trim() : "",
      experiences: experienceRows
    };
  }

  function buildExtractProposals(sections, rows, suggestedSkills) {
    extractProposals = [];
    appliedExtractProposals = [];
    confirmedLanguages = false;
    const skillsNow = (document.getElementById("pf-skills") || {}).value || "";
    const skillsNew = sectionValue(sections, "skills");
    const skillTerms = (Array.isArray(suggestedSkills) ? suggestedSkills : [])
      .map((value) => String(value || "").replace(/\s+/g, " ").trim())
      .filter((value) => value && value.length <= 80);
    if (!skillTerms.length) {
      String(skillsNew || "").split(/[,\n;|•]+/).forEach((value) => {
        const clean = value.replace(/\s+/g, " ").trim();
        if (clean && clean.length <= 80) skillTerms.push(clean);
      });
    }
    const uniqueSkills = [...new Set(skillTerms)].slice(0, 20);
    const proposedSkills = mergeCsv("", uniqueSkills.join(", "), 500).value;
    if (proposedSkills && proposedSkills !== skillsNow.trim()) {
      extractProposals.push({
        id: "skills",
        label: "Compétences",
        current: skillsNow,
        proposed: proposedSkills,
      });
    }
    const firstName = sectionValue(sections, "firstName");
    const lastName = sectionValue(sections, "lastName");
    if (firstName.trim()) {
      extractProposals.push({
        id: "firstName",
        label: "Prénom",
        current: (document.getElementById("pf-first") || {}).value || "",
        proposed: firstName.trim(),
      });
    }
    if (lastName.trim()) {
      extractProposals.push({
        id: "lastName",
        label: "Nom",
        current: (document.getElementById("pf-last") || {}).value || "",
        proposed: lastName.trim(),
      });
    }
    const jobTitleAi = sectionValue(sections, "jobTitle");
    if (jobTitleAi.trim()) {
      extractProposals.push({
        id: "jobTitle",
        label: "Métier / titre",
        current: (document.getElementById("pf-job-title") || {}).value || "",
        proposed: jobTitleAi.trim(),
      });
    }
    const soughtRoles = sectionValue(sections, "sought_roles") || jobTitleAi;
    if (soughtRoles.trim()) {
      const rolesNow = (document.getElementById("pf-roles") || {}).value || "";
      if (soughtRoles.trim() !== rolesNow.trim()) {
        extractProposals.push({
          id: "sought_roles",
          label: "Métiers recherchés",
          current: rolesNow,
          proposed: soughtRoles.trim(),
        });
      }
    }
    const phoneAi = sectionValue(sections, "phone");
    if (phoneAi.trim()) {
      extractProposals.push({
        id: "phone",
        label: "Téléphone",
        current: (document.getElementById("pf-phone") || {}).value || "",
        proposed: phoneAi.trim(),
      });
    }
    const cityAi = sectionValue(sections, "city");
    if (cityAi.trim()) {
      extractProposals.push({
        id: "city",
        label: "Ville",
        current: (document.getElementById("pf-city") || {}).value || "",
        proposed: cityAi.trim(),
      });
    }
    const contractsAi = sectionValue(sections, "preferred_contracts");
    if (contractsAi.trim()) {
      extractProposals.push({
        id: "preferred_contracts",
        label: "Contrats recherchés",
        current: (document.getElementById("pf-contracts") || {}).value || "",
        proposed: contractsAi.trim(),
      });
    }
    const levelAi = sectionValue(sections, "experience_level");
    if (levelAi.trim()) {
      extractProposals.push({
        id: "experience_level",
        label: "Niveau d'expérience",
        current: (document.getElementById("pf-level") || {}).value || "",
        proposed: levelAi.trim(),
      });
    }
    const schoolAi = sectionValue(sections, "education_school");
    if (schoolAi.trim()) {
      extractProposals.push({
        id: "school",
        label: "École / université",
        current: (document.getElementById("pf-school") || {}).value || "",
        proposed: schoolAi.trim(),
      });
    }
    const domainAi = sectionValue(sections, "education_domain");
    if (domainAi.trim()) {
      extractProposals.push({
        id: "education_domain",
        label: "Domaine de formation",
        current: (document.getElementById("pf-domain") || {}).value || "",
        proposed: domainAi.trim(),
      });
    }
    const identityNew = sectionValue(sections, "identity");
    if (identityNew.trim()) extractProposals.push({
      id: "identity",
      label: "Identité (texte)",
      current: "",
      proposed: identityNew,
    });
    const languagesNew = sectionValue(sections, "languages");
    if (languagesNew && languagesNew.trim()) {
      extractProposals.push({
        id: "languages",
        label: "Langues",
        current: "",
        proposed: languagesNew,
      });
    }
    const eduNew = sectionValue(sections, "education");
    const structuredEducation = {
      school: sectionValue(sections, "education_school"),
      degree: sectionValue(sections, "education_degree"),
      domain: sectionValue(sections, "education_domain"),
      startDate: sectionValue(sections, "education_start"),
      endDate: sectionValue(sections, "education_end"),
      graduationYear: sectionValue(sections, "graduation_year"),
    };
    if (Object.values(structuredEducation).some((value) => value.trim())) {
      extractProposals.push({
        id: "education_structured",
        label: "Formation structurée",
        current: educations.map((e) => [e.school, e.degree, e.domain, e.startDate, e.endDate].filter(Boolean).join(" · ")).join(" ; "),
        proposed: Object.values(structuredEducation).filter(Boolean).join(" · "),
        accepted: false,
        education: structuredEducation,
      });
    } else if (eduNew && eduNew.trim().length > 8) {
      extractProposals.push({
        id: "education_text",
        label: "Formation (texte extrait)",
        current: educations.map((e) => [e.degree, e.school].filter(Boolean).join(" · ")).join(" ; "),
        proposed: eduNew,
        accepted: false,
      });
    }
    const preferredLocations = sectionValue(sections, "preferred_locations");
    if (preferredLocations && preferredLocations.trim()) {
      extractProposals.push({
        id: "preferred_locations",
        label: "Lieux recherchés",
        current: (document.getElementById("pf-loc") || {}).value || "",
        proposed: preferredLocations,
        accepted: false,
      });
    }
    const workMode = sectionValue(sections, "work_mode");
    if (workMode && workMode.trim()) {
      extractProposals.push({
        id: "work_mode",
        label: "Mode de travail",
        current: (document.getElementById("pf-mode") || {}).value || "",
        proposed: workMode,
        accepted: false,
      });
    }
    const jobs = rows || [];
    jobs.forEach((row, i) => {
      if (!row.title && !row.organization) return;
      extractProposals.push({
        id: "exp_" + i,
        label: row.kind === "PROJET" ? "Projet détecté (PFA / PFE)" : "Expérience détectée",
        current: "",
        proposed: [row.title, row.organization, row.start, row.end].filter(Boolean).join(" · "),
        experience: {
          kind: row.kind || "EMPLOI",
          title: row.title || "",
          company: row.organization || "",
          location: "",
          startDate: row.start || "",
          endDate: row.end || "",
          current: false,
          missions: "",
          achievements: "",
          datesIncomplete: !!row.datesIncomplete,
        },
      });
    });
    const experienceText = sectionValue(sections, "experience");
    if (!jobs.length && experienceText.trim()) {
      extractProposals.push({
        id: "experience_text",
        label: "Expérience (texte extrait)",
        current: "",
        proposed: experienceText,
        status: "VERIFY",
      });
    }
    const projectsNew = sectionValue(sections, "projects");
    if (projectsNew.trim()) {
      extractProposals.push({
        id: "projects",
        label: "Projets académiques",
        current: "",
        proposed: projectsNew,
      });
    }
    const expected = [
      ["identity", "Identité", identityNew],
      ["experience", "Expérience", experienceText || jobs.length],
      ["education", "Formation", eduNew || Object.values(structuredEducation).join("")],
      ["skills", "Compétences", skillsNew || proposedSkills],
      ["languages", "Langues", sectionValue(sections, "languages")],
      ["projects", "Projets académiques", projectsNew],
    ];
    expected.forEach(([id, label, value]) => {
      if (value) return;
      extractProposals.push({
        id: "missing_" + id,
        label,
        current: "",
        proposed: "Non détecté",
        status: "MISSING",
        missing: true,
      });
    });
    extractProposals.forEach((proposal) => {
      proposal.status = proposal.status || (proposal.accepted ? "ACCEPTED" : "DETECTED");
      if (proposal.status === "DETECTED" && proposal.experience && proposal.experience.datesIncomplete) {
        proposal.status = "VERIFY";
      }
      if (proposal.status === "DETECTED" && proposal.education
          && !proposal.education.startDate && !proposal.education.endDate
          && proposal.education.graduationYear) {
        proposal.status = "VERIFY";
      }
      delete proposal.accepted;
    });
    paintExtractReview();
  }

  const extractStatusLabels = {
    DETECTED: "Détecté",
    ACCEPTED: "Accepté",
    MODIFIED: "Modifié",
    REFUSED: "Refusé",
    MISSING: "Manquant",
    VERIFY: "À vérifier",
  };

  function paintExtractReview() {
    const box = document.getElementById("cv-extract-review");
    const items = document.getElementById("cv-extract-items");
    if (!box || !items) return;
    box.hidden = false;
    items.replaceChildren();
    const applyButton = document.getElementById("cv-extract-apply");
    if (applyButton) {
      applyButton.disabled = !extractProposals.some((p) =>
        !p.missing && ["ACCEPTED", "MODIFIED"].includes(p.status));
    }
    const acceptButton = document.getElementById("cv-extract-accept-all");
    if (acceptButton) {
      acceptButton.disabled = !extractProposals.some((p) => !p.missing);
    }
    if (!extractProposals.length) {
      const empty = document.createElement("p");
      empty.className = "muted";
      empty.textContent = "Non détecté dans ce CV. Vous pouvez l’ajouter à la main.";
      items.appendChild(empty);
      return;
    }
    extractProposals.forEach((p, idx) => {
      const row = document.createElement("div");
      row.className = "cv-extract-item";
      const diff = document.createElement("div");
      diff.className = "diff";
      const title = document.createElement("strong");
      title.textContent = p.label;
      const body = document.createElement("div");
      if (p.current) {
        const was = document.createElement("span");
        was.className = "was";
        was.textContent = "Actuel : " + p.current.slice(0, 160);
        body.appendChild(was);
      }
      const prop = document.createElement("span");
      prop.textContent = "CV : " + p.proposed.slice(0, 240);
      body.append(title, document.createElement("br"), prop);
      diff.appendChild(body);
      const arrow = document.createElement("span");
      arrow.className = "cv-extract-arrow";
      arrow.setAttribute("aria-hidden", "true");
      arrow.textContent = "→";
      const status = document.createElement("select");
      status.className = "form-control cv-extract-status";
      status.setAttribute("aria-label", "État de " + p.label);
      Object.entries(extractStatusLabels).forEach(([value, label]) => {
        const option = document.createElement("option");
        option.value = value;
        option.textContent = label;
        option.selected = value === (p.status || "DETECTED");
        status.appendChild(option);
      });
      status.addEventListener("change", () => {
        extractProposals[idx].status = status.value;
        paintExtractReview();
        scheduleProgress();
        scheduleDraftSave();
      });
      row.append(diff, arrow, status);
      items.appendChild(row);
    });
  }

  function applyAcceptedExtract() {
    const accepted = extractProposals.filter((p) =>
      !p.missing && ["ACCEPTED", "MODIFIED"].includes(p.status));
    if (!accepted.length) {
      HireLink.toast("Lecture du CV", "Aucune proposition acceptée à appliquer.", "info");
      return;
    }

    let careerChanged = false;
    let appliedCount = 0;
    let omittedSkills = 0;
    accepted.forEach((p) => {
      let applied = false;
      if (p.id === "skills") {
        const merged = mergeCsv((document.getElementById("pf-skills") || {}).value, p.proposed, 500);
        mountSkills(merged.value);
        const skillsRead = document.getElementById("cv-skills-read");
        if (skillsRead) skillsRead.value = merged.value;
        omittedSkills += merged.omitted;
        applied = true;
      } else if (p.id === "firstName") {
        const el = document.getElementById("pf-first");
        if (el) { el.value = String(p.proposed || "").slice(0, 80); applied = true; }
      } else if (p.id === "lastName") {
        const el = document.getElementById("pf-last");
        if (el) { el.value = String(p.proposed || "").slice(0, 80); applied = true; }
      } else if (p.id === "jobTitle") {
        const el = document.getElementById("pf-job-title");
        if (el) { el.value = String(p.proposed || "").slice(0, 120); applied = true; }
        const roles = document.getElementById("pf-roles");
        if (roles && !(roles.value || "").trim()) {
          roles.value = String(p.proposed || "").slice(0, 400);
          if (pickers.roles) pickers.roles.refresh();
        }
      } else if (p.id === "sought_roles") {
        const roles = document.getElementById("pf-roles");
        if (roles) {
          roles.value = mergeCsv(roles.value, p.proposed, 400).value;
          if (pickers.roles) pickers.roles.refresh();
          applied = true;
        }
      } else if (p.id === "phone") {
        const el = document.getElementById("pf-phone");
        if (el) { el.value = String(p.proposed || "").slice(0, 40); applied = true; }
      } else if (p.id === "city") {
        const el = document.getElementById("pf-city");
        if (el) { el.value = String(p.proposed || "").slice(0, 80); applied = true; }
      } else if (p.id === "preferred_contracts") {
        const contracts = document.getElementById("pf-contracts");
        if (contracts) {
          contracts.value = mergeCsv(contracts.value, p.proposed, 300).value;
          if (pickers.contracts) pickers.contracts.refresh();
          applied = true;
        }
      } else if (p.id === "experience_level") {
        const level = document.getElementById("pf-level");
        if (level) {
          const wanted = String(p.proposed || "").trim();
          if (wanted && ![].some.call(level.options, (o) => o.value === wanted || o.textContent === wanted)) {
            const opt = document.createElement("option");
            opt.value = wanted;
            opt.textContent = wanted;
            level.appendChild(opt);
          }
          level.value = wanted;
          applied = true;
        }
      } else if (p.id === "school") {
        const el = document.getElementById("pf-school");
        if (el) { el.value = String(p.proposed || "").slice(0, 160); applied = true; }
      } else if (p.id === "education_domain") {
        const el = document.getElementById("pf-domain");
        if (el) { el.value = String(p.proposed || "").slice(0, 120); applied = true; }
      } else if (p.id === "languages") {
        const languages = document.getElementById("cv-languages");
        if (languages) {
          languages.value = mergeCsv(languages.value, p.proposed, 1500).value;
          confirmedLanguages = true;
          applied = true;
        }
      } else if (p.id === "preferred_locations") {
        const loc = document.getElementById("pf-loc");
        if (loc) {
          loc.value = String(p.proposed || "").slice(0, 300);
          if (pickers.loc) pickers.loc.refresh();
          applied = true;
        }
      } else if (p.id === "work_mode") {
        const mode = document.getElementById("pf-mode");
        if (mode) {
          const raw = String(p.proposed || "").trim();
          const normalized = /tele/i.test(raw) ? "Télétravail"
            : /hybride|hybrid/i.test(raw) ? "Hybride"
              : /site|present/i.test(raw) ? "Sur site" : raw;
          mode.value = normalized;
          applied = true;
        }
      } else if (p.id === "identity" || p.id === "experience_text" || p.id === "projects") {
        const fieldId = p.id === "identity" ? "cv-identity"
          : p.id === "experience_text" ? "cv-experience" : "cv-projects";
        const field = document.getElementById(fieldId);
        if (field) {
          field.value = p.proposed;
          applied = true;
        }
      } else if (p.experience) {
        experiences.push({
          kind: p.experience.kind || "EMPLOI",
          title: p.experience.title || "",
          company: p.experience.organization || p.experience.company || "",
          location: p.experience.location || "",
          startDate: p.experience.start || p.experience.startDate || "",
          endDate: p.experience.end || p.experience.endDate || "",
          current: !!p.experience.current,
          missions: p.experience.missions || "",
          achievements: p.experience.achievements || "",
        });
        careerChanged = true;
        applied = true;
      } else if (p.id === "education_structured") {
        educations.push({
          school: p.education.school,
          degree: p.education.degree,
          domain: p.education.domain,
          startDate: p.education.startDate,
          endDate: p.education.endDate,
          description: "Lu dans votre CV — à vérifier.",
        });
        const school = document.getElementById("pf-school");
        if (school && p.education.school && !(school.value || "").trim()) {
          school.value = String(p.education.school).slice(0, 160);
        }
        const domain = document.getElementById("pf-domain");
        if (domain && p.education.domain && !(domain.value || "").trim()) {
          domain.value = String(p.education.domain).slice(0, 120);
        }
        const graduation = document.getElementById("pf-grad-year");
        if (graduation && p.education.graduationYear) graduation.value = p.education.graduationYear;
        careerChanged = true;
        applied = true;
      } else if (p.id === "education_text") {
        educations.push({
          school: "",
          degree: String(p.proposed || "").slice(0, 120),
          domain: "",
          startDate: "",
          endDate: "",
          description: "Lu dans votre CV — à vérifier.",
        });
        careerChanged = true;
        applied = true;
      }
      if (applied) {
        appliedCount += 1;
        appliedExtractProposals.push({ ...p, applied: true });
      }
    });
    extractProposals = extractProposals.filter((p) =>
      !["ACCEPTED", "MODIFIED"].includes(p.status));
    if (appliedCount) {
      cvValidated = true;
      setDirty(true);
      if (careerChanged) renderCareer();
      let message = appliedCount + " proposition(s) validée(s). Vérifiez le profil puis enregistrez (étape 3).";
      if (omittedSkills) message += " " + omittedSkills + " compétence(s) dépassait la limite.";
      HireLink.toast("Lecture du CV", message, "ok");
      saveCvDraft("REVIEW", pendingFile || undefined);
      if (typeof setProfileView === "function") setProfileView("profile");
      else {
        activeProfileStep = "profile";
        updateProfileStepper();
      }
      const firstFilled = document.getElementById("pf-first")
        || document.getElementById("pf-job-title")
        || document.getElementById("pf-skills-picker");
      if (firstFilled) firstFilled.scrollIntoView({ behavior: "smooth", block: "center" });
    }
    paintExtractReview();
    scheduleProgress();
  }

  function mergeCsv(a, b, maxLength) {
    const set = new Set();
    String(a || "").split(/[,;\n]/).concat(String(b || "").split(/[,;\n]+/)).forEach((x) => {
      const t = x.trim();
      if (t) set.add(t);
    });
    const limit = Number.isFinite(maxLength) ? maxLength : Number.POSITIVE_INFINITY;
    const values = [];
    let omitted = 0;
    let length = 0;
    set.forEach((value) => {
      const nextLength = length + (values.length ? 2 : 0) + value.length;
      if (nextLength > limit) {
        omitted += 1;
      } else {
        values.push(value);
        length = nextLength;
      }
    });
    return { value: values.join(", "), omitted };
  }

  function showDocument(url, kind) {
    const frame = document.getElementById("cv-frame");
    const raw = document.getElementById("cv-raw");
    const stage = document.getElementById("cv-workbench");
    frame.hidden = kind !== "pdf";
    raw.hidden = kind !== "text";
    if (kind === "pdf") frame.src = url;
    if (kind === "text") raw.textContent = url || "";
    if (stage) stage.classList.toggle("is-text", kind === "text");
    const open = document.getElementById("cv-open");
    if (open) {
      open.hidden = kind === "text";
      if (kind !== "text") open.href = url;
    }
    const zoom = document.querySelector(".cv-zoom");
    if (zoom) zoom.hidden = kind === "text";
  }

  function setConfirmCv(enabled) {
    const b = document.getElementById("btn-confirm-cv");
    if (!b) return;
    b.disabled = !enabled;
    b.title = enabled ? "" : "Déposez d’abord un CV (PDF texte ou DOCX) pour confirmer ses sections.";
  }

  function setCvDeleteVisible(on) {
    const b = document.getElementById("cv-delete");
    if (b) b.hidden = !on;
  }

  async function refreshCancelableImport() {
    const button = document.getElementById("cv-cancel-import");
    const status = document.getElementById("cv-cancel-import-status");
    const container = document.getElementById("cv-import-cancel");
    if (!button || !status || !container) return;
    try {
      const state = await HireLinkAPI.api("/me/cv/cancelable-import");
      // Un message d'expiration ne concerne qu'une version précise : sans version en attente,
      // il n'y a rien à annuler et l'avertissement reste masqué.
      const showExpired = !!state.expired && state.versionId != null;
      button.dataset.versionId = state.versionId == null ? "" : String(state.versionId);
      button.hidden = !state.available;
      status.textContent = showExpired ? state.message : "";
      status.hidden = !showExpired;
      container.hidden = !state.available && !showExpired;
    } catch (err) {
      button.hidden = true;
      status.textContent = "Statut de l’annulation indisponible : " + err.message;
      status.hidden = false;
      container.hidden = false;
    }
  }

  function showCvEmpty() {
    const empty = document.getElementById("cv-empty");
    const bench = document.getElementById("cv-workbench");
    if (bench) bench.hidden = false;
    if (empty) {
      empty.innerHTML = "<p class='muted'>Aucun CV pour le moment. Déposez un PDF texte ou un DOCX, ou <button type='button' class='btn btn-ghost btn-sm' id='cv-empty-manual'>complétez le profil à la main</button>.</p>";
      const manual = document.getElementById("cv-empty-manual");
      if (manual) manual.addEventListener("click", startManualEntry);
    }
    hasCv = false;
    committedCv = false;
    replacePending = false;
    cvExtracted = false;
    cvValidated = false;
    setCvDeleteVisible(false);
    const review = document.getElementById("cv-extract-review");
    if (review) review.hidden = true;
    const reviewItems = document.getElementById("cv-extract-items");
    if (reviewItems) reviewItems.replaceChildren();
    const open = document.getElementById("cv-open");
    if (open) {
      open.removeAttribute("href");
      open.removeAttribute("download");
    }
    updateProfileStepper();
    paintAnalysis();
    paintProgress();
  }

  function sectionsPreviewText(sections) {
    if (!sections || typeof sections !== "object") return "";
    const keys = ["identity", "experience", "education", "skills", "languages", "projects"];
    return keys.map((key) => {
      const value = sectionValue(sections, key);
      return value ? (key + " :\n" + value) : "";
    }).filter(Boolean).join("\n\n");
  }

  async function showSavedCv(profile) {
    const label = document.getElementById("cv-file-label");
    let sections = null;
    try {
      sections = profile.cvSections ? JSON.parse(profile.cvSections) : null;
    } catch (_) {}
    committedCv = !!profile.cvFileName;
    replacePending = false;
    profileSavedOnServer = !!profile.profileComplete;
    setConfirmCv(!!profile.cvFileName);
    hasCv = !!profile.cvFileName;
    setCvDeleteVisible(!!profile.cvFileName);
    if (!profile.cvFileName) {
      if (label) label.textContent = "Formats acceptés : PDF avec texte sélectionnable ou DOCX.";
      // Ne vide pas l’UI si un brouillon durable sera repris juste après.
      hasCv = false;
      committedCv = false;
      replacePending = false;
      cvExtracted = false;
      cvValidated = false;
      setCvDeleteVisible(false);
      updateProfileStepper();
      return;
    }
    manualEntry = false;
    if (label) label.textContent = profile.cvFileName + " · enregistré sur votre compte";
    document.getElementById("cv-workbench").hidden = false;
    document.getElementById("cv-empty").innerHTML = "";
    fillSections(sections, null, null, null, false);
    try {
      const res = await HireLinkAPI.authFetch("/me/cv", {});
      if (!res.ok) throw new Error("CV introuvable");
      const blob = await res.blob();
      if (cvObjectUrl) URL.revokeObjectURL(cvObjectUrl);
      cvObjectUrl = URL.createObjectURL(blob);
      const name = profile.cvFileName.toLowerCase();
      const open = document.getElementById("cv-open");
      if (open) {
        open.hidden = false;
        open.href = cvObjectUrl;
        open.download = profile.cvFileName;
      }
      if (name.endsWith(".pdf")) {
        showDocument(cvObjectUrl, "pdf");
      } else {
        // Pas de nouvel appel /cv/read (crédits) : aperçu depuis les sections déjà enregistrées.
        const preview = sectionsPreviewText(sections)
          || "Document Word enregistré. Utilisez « Ouvrir / télécharger » pour le consulter.";
        showDocument(preview, "text");
      }
    } catch (_) {
      const preview = sectionsPreviewText(sections)
        || "CV enregistré, mais le fichier n’a pas pu être prévisualisé. Réessayez plus tard.";
      showDocument(preview, "text");
    }
    paintProgress();
  }

  async function loadCareer() {
    try {
      const c = await HireLinkAPI.api("/me/career");
      experiences = Array.isArray(c.experiences) ? c.experiences : [];
      educations = Array.isArray(c.educations) ? c.educations : [];
      if (c.presentation != null) document.getElementById("pf-presentation").value = c.presentation;
      if (c.jobTitle != null && !(document.getElementById("pf-job-title").value || "").trim()) {
        document.getElementById("pf-job-title").value = c.jobTitle;
      }
      if (c.country != null && !(document.getElementById("pf-country").value || "").trim()) {
        document.getElementById("pf-country").value = c.country;
      }
      renderCareer();
    } catch (_) {
      experiences = [];
      educations = [];
      renderCareer();
    }
  }

  /** Libellés affichés pour chaque point du CV : [titre, si complet, si à compléter]. */
  const CV_CHECK_FR = {
    cv_file: ["CV ajouté", "Votre CV est enregistré.", "Ajoutez votre CV."],
    text_extractable: ["CV lisible", "Le contenu de votre CV a pu être lu.", "Le CV n’a pas pu être lu : complétez votre profil à la main ou ajoutez un PDF texte."],
    contact: ["Coordonnées", "E-mail et téléphone ou ville renseignés.", "Ajoutez un téléphone ou une ville."],
    identity_section: ["Identité", "Nom et présentation renseignés.", "Complétez la partie identité."],
    experience_section: ["Expériences", "Au moins une expérience renseignée.", "Ajoutez au moins une expérience."],
    education_section: ["Formation", "Au moins une formation renseignée.", "Ajoutez au moins une formation."],
    skills: ["Compétences", "Au moins 3 compétences.", "Ajoutez au moins 3 compétences."],
    languages: ["Langues", "Langues renseignées.", "Indiquez les langues que vous parlez."],
  };

  async function paintQuality() {
    try {
      const q = await HireLinkAPI.api("/me/cv-quality");
      const scoreEl = document.getElementById("cv-score");
      const legend = document.getElementById("cv-score-legend");
      const list = document.getElementById("cv-findings");
      if (scoreEl) scoreEl.textContent = (q.passed || 0) + " / " + (q.total || 0);
      if (legend) legend.textContent = "Diagnostic technique du fichier CV. Ce nombre n’est pas un pourcentage de profil.";
      if (list) {
        list.innerHTML = (q.checks || []).map((c) => {
          const fr = CV_CHECK_FR[c.id] || null;
          const label = fr ? fr[0] : String(c.label || "");
          const detail = fr ? (c.ok ? fr[1] : fr[2]) : String(c.detail || "");
          return '<li class="' + (c.ok ? "is-ok" : "is-ko") + '"><span><strong>' +
            label.replace(/</g, "") + "</strong> — " + detail.replace(/</g, "") + "</span></li>";
        }).join("");
      }
    } catch (_) {
      paintAnalysisLocal();
    }
  }

  function paintAnalysisLocal() {
    const s = sectionState();
    const checks = [
      { label: "CV ajouté", ok: hasCv, detail: hasCv ? "Votre CV est enregistré." : "Ajoutez votre CV." },
      { label: "CV lisible", ok: (s.identity + s.experience + s.education + s.skills).length > 40, detail: "Parties du CV confirmées ou à compléter." },
      { label: "Compétences", ok: s.skills.split(/[,;\n]/).filter((x) => x.trim()).length >= 3, detail: "Au moins 3 compétences." },
    ];
    const scoreEl = document.getElementById("cv-score");
    const legend = document.getElementById("cv-score-legend");
    const list = document.getElementById("cv-findings");
    if (scoreEl) scoreEl.textContent = "Partiel";
    if (legend) legend.textContent = "Diagnostic local incomplet : le service de contrôle du CV est indisponible.";
    if (list) {
      list.innerHTML = checks.map((c) =>
        '<li class="' + (c.ok ? "is-ok" : "is-ko") + '"><span><strong>' + c.label + "</strong> — " + c.detail + "</span></li>"
      ).join("");
    }
  }

  function sectionState() {
    return {
      identity: (document.getElementById("cv-identity") || {}).value || "",
      experience: (document.getElementById("cv-experience") || {}).value || "",
      education: (document.getElementById("cv-education") || {}).value || "",
      skills: (document.getElementById("cv-skills-read") || {}).value || (document.getElementById("pf-skills") || {}).value || "",
      languages: (document.getElementById("cv-languages") || {}).value || "",
    };
  }

  function paintAnalysis() {
    paintQuality();
  }

  function toastSaved(title, message) {
    HireLink.toast(title, message, "ok");
  }

  function draftPayload() {
    const sections = readSections();
    sections.experiences = readExperienceRows();
    return {
      sections,
      experiences: sections.experiences,
      extractProposals: [...appliedExtractProposals, ...extractProposals],
      confirmedLanguages,
      extractionNote: ((document.getElementById("cv-exp-note") || {}).textContent || ""),
    };
  }

  async function saveCvDraft(step, file) {
    const fd = new FormData();
    if (file) fd.append("file", file);
    fd.append("step", step || "REVIEW");
    fd.append("payload", JSON.stringify(draftPayload()));
    if (draftUpdatedAt) fd.append("expectedUpdatedAt", draftUpdatedAt);
    try {
      const res = await HireLinkAPI.authFetch("/me/cv-draft", { method: "POST", body: fd });
      const data = await res.json().catch(() => ({}));
      if (res.status === 409) {
        HireLink.toast("Brouillon CV", "Un brouillon plus récent existe (autre onglet ou ancienne session). La dernière version a été rechargée : vérifiez vos informations puis réessayez.", "warn");
        await loadCvDraft();
        return null;
      }
      if (!res.ok) throw new Error(data.message || data.error || "Enregistrement du brouillon impossible");
      draftAvailable = true;
      currentDraftId = data && data.draft ? data.draft.id : currentDraftId;
      draftUpdatedAt = data && data.draft && data.draft.updatedAt ? data.draft.updatedAt : draftUpdatedAt;
      savedDraftPayload = draftPayload();
      savedDraftHasFile = !!(pendingFile || file || savedDraftHasFile);
      const button = document.getElementById("cv-resume-draft");
      if (button) button.hidden = false;
      const label = document.getElementById("cv-file-label");
      if (label && step === "REVIEW") label.textContent = (pendingFile || file ? (pendingFile || file).name : "CV") + " · brouillon enregistré";
      return data;
    } catch (err) {
      HireLink.toast("Brouillon CV", err.message, "danger");
      return null;
    }
  }

  function scheduleDraftSave() {
    // Persiste dès qu’un fichier / brouillon existe (sinon le CV disparaît au refresh).
    if (!draftAvailable && !pendingFile && !savedDraftHasFile) return;
    if (!cvExtracted && !cvValidated && !pendingFile) return;
    clearTimeout(draftSaveTimer);
    draftSaveTimer = setTimeout(() => saveCvDraft(cvValidated ? "REVIEW" : "READING", pendingFile || undefined), 700);
  }

  async function deleteCvDraft() {
    clearTimeout(draftSaveTimer);
    try {
      await HireLinkAPI.api("/me/cv-draft", { method: "DELETE" });
      draftAvailable = false;
      currentDraftId = null;
      draftUpdatedAt = null;
      savedDraftPayload = null;
      savedDraftHasFile = false;
      extractProposals = [];
      appliedExtractProposals = [];
      confirmedLanguages = false;
      const button = document.getElementById("cv-resume-draft");
      if (button) button.hidden = true;
    } catch (err) {
      HireLink.toast("Brouillon CV", "Le brouillon n’a pas pu être supprimé : " + err.message, "danger");
    }
  }

  async function loadCvDraft() {
    try {
      const data = await HireLinkAPI.api("/me/cv-draft");
      const draft = data && data.draft;
      const button = document.getElementById("cv-resume-draft");
      if (!draft) {
        draftAvailable = false;
        currentDraftId = null;
        draftUpdatedAt = null;
        savedDraftPayload = null;
        savedDraftHasFile = false;
        extractProposals = [];
        appliedExtractProposals = [];
        confirmedLanguages = false;
        if (button) button.hidden = true;
        return;
      }
      draftAvailable = true;
      currentDraftId = draft.id || null;
      draftUpdatedAt = draft.updatedAt || null;
      savedDraftPayload = draft.payload || {};
      savedDraftHasFile = !!draft.fileName;
      confirmedLanguages = !!savedDraftPayload.confirmedLanguages;
      if (button) {
        button.hidden = false;
        button.textContent = "Reprendre mon import";
      }
      const label = document.getElementById("cv-file-label");
      if (label) label.textContent = (draft.fileName || "CV") + " · brouillon disponible";
    } catch (err) {
      HireLink.toast("Brouillon CV", err.message, "danger");
    }
  }

  async function resumeCvDraft(options) {
    const quiet = !!(options && options.quiet);
    const data = await HireLinkAPI.api("/me/cv-draft");
    const draft = data && data.draft;
    if (!draft) {
      draftAvailable = false;
      currentDraftId = null;
      draftUpdatedAt = null;
      savedDraftPayload = null;
      savedDraftHasFile = false;
      extractProposals = [];
      appliedExtractProposals = [];
      confirmedLanguages = false;
      const button = document.getElementById("cv-resume-draft");
      if (button) button.hidden = true;
      if (!quiet) HireLink.toast("Brouillon CV", "Aucun brouillon à reprendre.", "info");
      return;
    }
    const payload = draft.payload || {};
    savedDraftPayload = payload;
    savedDraftHasFile = !!draft.fileName;
    confirmedLanguages = !!payload.confirmedLanguages;
    currentDraftId = draft.id || null;
    draftUpdatedAt = draft.updatedAt || null;
    const sections = payload.sections || payload;
    fillSections(sections, sections.experiences || payload.experiences || [], payload.extractionNote || "");
    if (Array.isArray(payload.extractProposals)) {
      appliedExtractProposals = payload.extractProposals.filter((p) => p.applied);
      extractProposals = payload.extractProposals.filter((p) => !p.applied);
      paintExtractReview();
    }
    if (draft.fileName) {
      const response = await HireLinkAPI.authFetch("/me/cv-draft/file");
      if (!response.ok) throw new Error("Fichier du brouillon introuvable");
      const blob = await response.blob();
      const name = draft.fileName.toLowerCase();
      // Le serveur peut répondre en octet-stream : on retype le blob selon l’extension,
      // sinon le navigateur affiche la source PDF brute au lieu du document.
      const type = name.endsWith(".pdf")
        ? "application/pdf"
        : "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
      const typedBlob = new Blob([blob], { type: blob.type && blob.type !== "application/octet-stream" ? blob.type : type });
      pendingFile = new File([typedBlob], draft.fileName, { type: typedBlob.type });
      if (cvObjectUrl) URL.revokeObjectURL(cvObjectUrl);
      cvObjectUrl = URL.createObjectURL(typedBlob);
      const open = document.getElementById("cv-open");
      if (open) {
        open.hidden = false;
        open.href = cvObjectUrl;
        open.download = draft.fileName;
      }
      if (name.endsWith(".pdf")) {
        showDocument(cvObjectUrl, "pdf");
      } else {
        showDocument(sectionsPreviewText(sections)
          || "Brouillon DOCX repris. Utilisez « Ouvrir / télécharger » pour le fichier.", "text");
      }
      hasCv = true;
      setCvDeleteVisible(true);
      setConfirmCv(true);
      document.getElementById("cv-workbench").hidden = false;
      document.getElementById("cv-empty").innerHTML = "";
      document.getElementById("cv-file-label").textContent = draft.fileName + " · brouillon repris";
    }
    if (appliedExtractProposals.length) {
      cvValidated = true;
    }
    updateProfileStepper();
    if (!quiet) {
      const edit = document.querySelector("#cv-section .cv-edit");
      if (edit) edit.scrollIntoView({ behavior: "smooth", block: "center" });
    }
    paintProgress();
    guide({ phase: "review" });
    if (!quiet) {
      HireLink.toast("Import repris", "Votre CV et les sections précédemment lues sont de nouveau disponibles.", "ok");
    }
  }

  function sentDateFormat(value) {
    return value ? window.HireLinkDates.date(value, "") : "";
  }

  async function openSentCv(applicationId) {
    try {
      const res = await HireLinkAPI.authFetch("/applications/" + applicationId + "/cv");
      if (!res.ok) throw new Error("CV envoyé introuvable");
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      window.open(url, "_blank", "noopener");
      setTimeout(() => URL.revokeObjectURL(url), 60_000);
    } catch (err) {
      HireLink.toast("CV envoyé", err.message, "danger");
    }
  }

  /** Historique des CV envoyés : chaque candidature a gardé sa copie figée au dépôt. */
  async function paintSentCvHistory() {
    const host = document.getElementById("cv-sent-history");
    if (!host) return;
    host.innerHTML = "";
    let rows = [];
    try {
      rows = await HireLinkAPI.api("/applications/mine").catch(() => []);
    } catch (_) {
      rows = [];
    }
    if (!Array.isArray(rows) || !rows.length) {
      const p = document.createElement("p");
      p.className = "muted";
      p.textContent = "Aucun CV envoyé pour l’instant. Le premier apparaîtra ici après votre première candidature.";
      host.appendChild(p);
      return;
    }
    const list = document.createElement("ul");
    list.className = "cv-lib-list";
    rows.slice().sort((a, b) => {
      const da = new Date(a.submittedAt || a.appliedAt || 0).getTime() || 0;
      const db = new Date(b.submittedAt || b.appliedAt || 0).getTime() || 0;
      return db - da;
    }).forEach((a) => {
      const li = document.createElement("li");
      li.className = "cv-lib-item";
      const main = document.createElement("div");
      main.className = "cv-lib-main";
      const title = document.createElement("strong");
      title.textContent = a.jobTitle || "Offre";
      main.appendChild(title);
      const sub = document.createElement("span");
      sub.className = "rc-cell-sub";
      const sent = sentDateFormat(a.submittedAt || a.appliedAt);
      sub.textContent = [a.organizationName, sent ? "envoyé le " + sent : "", a.cvFileName || "CV joint"]
        .filter(Boolean).join(" · ");
      main.appendChild(sub);
      const acts = document.createElement("div");
      acts.className = "cv-lib-acts";
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "btn btn-ghost btn-sm";
      btn.textContent = "Consulter le CV envoyé";
      btn.addEventListener("click", () => openSentCv(a.id));
      acts.appendChild(btn);
      li.append(main, acts);
      list.appendChild(li);
    });
    host.appendChild(list);
  }

  async function load() {
    try {
      const p = await HireLinkAPI.api("/me");
      meId = p.id || meId;
      document.getElementById("pf-name").textContent = p.fullName || "Profil";
      document.getElementById("pf-email").textContent = p.email || "";
      document.getElementById("pf-email-edit").value = p.email || "";
      document.getElementById("pf-first").value = p.firstName || "";
      document.getElementById("pf-last").value = p.lastName || "";
      document.getElementById("pf-phone").value = p.phone || "";
      document.getElementById("pf-city").value = p.city || "";
      document.getElementById("pf-country").value = p.country || "";
      document.getElementById("pf-job-title").value = p.jobTitle || "";
      document.getElementById("pf-presentation").value = p.companyPresentation || "";
      document.getElementById("pf-availability").value = p.availability || "";
      document.getElementById("pf-mode").value = ["Sur site", "Hybride", "Télétravail"].includes(p.workMode) ? p.workMode : "";
      document.getElementById("pf-nat").value = p.nationality || "";
      document.getElementById("pf-birth").value = p.birthDate || "";
      document.getElementById("pf-gender").value = p.gender || "";
      document.getElementById("pf-school").value = p.school || "";
      document.getElementById("pf-domain").value = p.educationDomain || "";
      document.getElementById("pf-grad-year").value = p.graduationYear != null ? p.graduationYear : "";
      if (p.pendingEmail) {
        const pend = document.getElementById("pf-email-pending");
        const box = document.getElementById("pf-email-change");
        const code = document.getElementById("pf-email-code");
        const conf = document.getElementById("pf-email-confirm");
        if (box) box.hidden = false;
        if (pend) { pend.hidden = false; pend.textContent = "Changement en cours vers " + p.pendingEmail; }
        if (code) code.hidden = false;
        if (conf) conf.hidden = false;
      }
      document.getElementById("pf-skills").value = p.skills || "";
      mountSkills(p.skills || "");
      document.getElementById("pf-roles").value = p.soughtRoles || "";
      document.getElementById("pf-loc").value = p.preferredLocations || "";
      if (document.getElementById("pf-contracts")) document.getElementById("pf-contracts").value = "";
      const lvlSel = document.getElementById("pf-level");
      const lvl = mapExperienceLevel(p.experienceLevel) || (p.experienceLevel || "");
      if (lvl && ![].some.call(lvlSel.options, (o) => o.value === lvl)) {
        const opt = document.createElement("option");
        opt.value = lvl;
        opt.textContent = lvl;
        lvlSel.appendChild(opt);
      }
      lvlSel.value = lvl;
      await HireLinkPlaces.ready();
      const contracts = await HireLinkAPI.api("/catalog/suggest?kind=contract&q=").catch(() => []);
      if (!pickers.roles) {
        pickers.roles = multiPicker("pf-role-chips", "pf-roles", { kind: "job", propose: true, label: "Ajouter un métier recherché", placeholder: "Un métier : Développeuse Full-Stack, Data Analyst…" });
        pickers.loc = multiPicker("pf-loc-chips", "pf-loc", { kind: "place", propose: true, flags: true, label: "Ajouter un lieu", placeholder: "Une ville ou un pays : Tétouan, Paris…" });
        if (document.getElementById("pf-contract-chips") && document.getElementById("pf-contracts")) {
          pickers.contracts = multiPicker("pf-contract-chips", "pf-contracts", { kind: "contract", propose: true, quick: (contracts || []).map((c) => c.label) });
        }
      }
      Object.values(pickers).forEach((x) => x.refresh());
      paintFacts(p);
      if (window.HireLinkSuggest) HireLinkSuggest.boot();
      loadPhoto(p.fullName);
      await loadCareer();
      await showSavedCv(p);
      await loadCvDraft();
      if (savedDraftHasFile) {
        try {
          if (committedCv) replacePending = true;
          await resumeCvDraft({ quiet: true });
        } catch (err) {
          replacePending = false;
          HireLink.toast("Brouillon CV", err.message, "danger");
        }
      } else if (!committedCv) {
        const empty = document.getElementById("cv-empty");
        if (empty && !(empty.innerHTML || "").trim()) showCvEmpty();
        if (!location.hash && typeof setProfileView === "function") setProfileView("cv");
      }
      profileLoaded = true;
      setDirty(false);
      updateProfileStepper();
      paintProgress();
      guide({ phase: "clear", refresh: true });
    } catch (err) {
      HireLink.toast("Profil", err.message, "danger");
    } finally {
      await refreshCancelableImport();
    }
  }

  function startManualEntry() {
    manualEntry = true;
    cvExtracted = true;
    cvValidated = true;
    updateProfileStepper();
    if (typeof setProfileView === "function") setProfileView("profile");
    HireLink.toast("Saisie manuelle", "Complétez votre profil à la main, puis enregistrez.", "ok");
    const first = document.getElementById("pf-first");
    if (first) first.focus();
  }

  function currentProfilePayload() {
    const graduation = parseInt(document.getElementById("pf-grad-year").value, 10);
    return {
      firstName: document.getElementById("pf-first").value.trim(),
      lastName: document.getElementById("pf-last").value.trim(),
      phone: document.getElementById("pf-phone").value.trim(),
      city: document.getElementById("pf-city").value.trim(),
      country: document.getElementById("pf-country").value.trim(),
      jobTitle: document.getElementById("pf-job-title").value.trim(),
      companyPresentation: document.getElementById("pf-presentation").value.trim(),
      availability: document.getElementById("pf-availability").value.trim(),
      workMode: document.getElementById("pf-mode").value,
      skills: document.getElementById("pf-skills").value,
      soughtRoles: document.getElementById("pf-roles").value,
      preferredLocations: document.getElementById("pf-loc").value,
      
      experienceLevel: document.getElementById("pf-level").value,
      nationality: document.getElementById("pf-nat").value.trim(),
      birthDate: document.getElementById("pf-birth").value,
      gender: document.getElementById("pf-gender").value,
      school: document.getElementById("pf-school").value.trim(),
      educationDomain: document.getElementById("pf-domain").value.trim(),
      graduationYear: Number.isNaN(graduation) ? null : graduation,
    };
  }

  async function commitCvImport() {
    syncCareerFromDom();
    const payload = {
      draftId: currentDraftId,
      profile: currentProfilePayload(),
      career: {
        experiences,
        educations,
        presentation: document.getElementById("pf-presentation").value.trim(),
        jobTitle: document.getElementById("pf-job-title").value.trim(),
        country: document.getElementById("pf-country").value.trim(),
      },
      sections: readSections(),
      items: [...appliedExtractProposals, ...extractProposals],
    };
    const fd = new FormData();
    if (pendingFile) fd.append("file", pendingFile);
    fd.append("payload", JSON.stringify(payload));
    const res = await HireLinkAPI.authFetch("/me/cv/commit", { method: "POST", body: fd });
    const data = await res.json();
    if (!res.ok) throw new Error(data.message || data.error || "Enregistrement unique impossible");
    pendingFile = null;
    hasCv = true;
    committedCv = true;
    replacePending = false;
    profileSavedOnServer = true;
    setCvDeleteVisible(true);
    extractProposals = [];
    appliedExtractProposals = [];
    setDirty(false);
    await deleteCvDraft();
    await refreshCancelableImport();
    toastSaved("CV et profil enregistrés", "Le fichier, les sections et le profil ont été sauvegardés ensemble.");
    paintAnalysis();
    paintProgress();
    guide({ refresh: true });
    return data;
  }

  async function saveProfileOnly() {
    await HireLinkAPI.api("/me", { method: "PATCH", body: currentProfilePayload() });
    await HireLinkAPI.api("/me/career", {
      method: "PUT",
      body: {
        experiences,
        educations,
        presentation: document.getElementById("pf-presentation").value.trim(),
        jobTitle: document.getElementById("pf-job-title").value.trim(),
        country: document.getElementById("pf-country").value.trim(),
      },
    });
  }

  document.getElementById("profile-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    syncCareerFromDom();
    const btn = document.getElementById("btn-save-profile");
    if (btn) btn.disabled = true;
    try {
      // Commit seulement s’il reste un import non finalisé (fichier en mémoire ou brouillon fichier).
      const needsCvCommit = !!(pendingFile || (savedDraftHasFile && (!committedCv || replacePending)));
      if (needsCvCommit) await commitCvImport();
      else await saveProfileOnly();
      const name = (document.getElementById("pf-first").value + " " + document.getElementById("pf-last").value).trim();
      if (name) document.getElementById("pf-name").textContent = name;
      setDirty(false);
      saveCompletedThisSession = true;
      profileSavedOnServer = true;
      cvExtracted = true;
      cvValidated = true;
      activeProfileStep = "save";
      updateProfileStepper();
      if (!needsCvCommit) toastSaved("Profil enregistré", "Parcours et préférences à jour");
      paintProgress();
      animateSavedSteps();
      guide({ refresh: true });
      paintAnalysis();
    } catch (err) {
      HireLink.toast("Erreur", err.message, "danger");
    } finally {
      if (btn) btn.disabled = false;
    }
  });

  const emailRequest = document.getElementById("pf-email-request");
  if (emailRequest) {
    emailRequest.addEventListener("click", async () => {
      const email = document.getElementById("pf-email-edit").value.trim();
      const password = document.getElementById("pf-email-password").value;
      try {
        const data = await HireLinkAPI.api("/account/email/change-request", {
          method: "POST",
          body: { email, currentPassword: password },
        });
        document.getElementById("pf-email-code").hidden = false;
        document.getElementById("pf-email-confirm").hidden = false;
        const pend = document.getElementById("pf-email-pending");
        if (pend) { pend.hidden = false; pend.textContent = data.message || "Code envoyé."; }
        HireLink.toast("E-mail", "Code envoyé à la nouvelle adresse", "ok");
      } catch (err) {
        HireLink.toast("E-mail", err.message, "danger");
      }
    });
  }
  const emailConfirm = document.getElementById("pf-email-confirm");
  if (emailConfirm) {
    emailConfirm.addEventListener("click", async () => {
      try {
        const data = await HireLinkAPI.api("/account/email/confirm", {
          method: "POST",
          body: { code: document.getElementById("pf-email-code").value.trim() },
        });
        document.getElementById("pf-email").textContent = data.email || "";
        document.getElementById("pf-email-edit").value = data.email || "";
        document.getElementById("pf-email-change").hidden = true;
        HireLink.toast("E-mail", data.message || "E-mail mis à jour", "ok");
      } catch (err) {
        HireLink.toast("E-mail", err.message, "danger");
      }
    });
  }

  document.getElementById("pf-exp-add").addEventListener("click", () => {
    experiences.push({ title: "", company: "", location: "", startDate: "", endDate: "", current: false, missions: "", achievements: "" });
    setDirty(true);
    renderCareer();
  });
  document.getElementById("pf-edu-add").addEventListener("click", () => {
    educations.push({ school: "", degree: "", domain: "", startDate: "", endDate: "", description: "" });
    setDirty(true);
    renderCareer();
  });

  const photoBtn = document.getElementById("btn-photo");
  const photoFile = document.getElementById("pf-photo-file");
  if (photoBtn) photoBtn.addEventListener("click", openPhotoPicker);
  if (photoFile) photoFile.addEventListener("change", (e) => {
    const file = e.target.files && e.target.files[0];
    if (!file) return;
    if (!/^image\/(jpeg|png|webp)$/.test(file.type)) {
      HireLink.toast("Photo", "Formats acceptés : JPEG, PNG, WebP.", "danger");
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      const img = new Image();
      img.onload = () => {
        const size = 320;
        const canvas = document.createElement("canvas");
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext("2d");
        const side = Math.min(img.width, img.height);
        ctx.drawImage(img, (img.width - side) / 2, (img.height - side) / 2, side, side, 0, 0, size, size);
        canvas.toBlob((blob) => {
          if (!blob) {
            HireLink.toast("Photo", "Image illisible.", "danger");
            return;
          }
          const body = new FormData();
          body.append("file", new File([blob], "avatar.jpg", { type: "image/jpeg" }));
          HireLinkAPI.authFetch("/account/avatar", { method: "POST", body }).then(async (res) => {
            if (!res.ok) {
              let msg = "Image refusée";
              try { msg = (await res.json()).message || msg; } catch (_) {}
              throw new Error(msg);
            }
            showPhoto(URL.createObjectURL(blob), document.getElementById("pf-name").textContent);
            HireLink.toast("Photo", "Photo enregistrée.", "ok");
          }).catch((err) => HireLink.toast("Photo", err.message, "danger"));
        }, "image/jpeg", 0.82);
      };
      img.src = reader.result;
    };
    reader.readAsDataURL(file);
    e.target.value = "";
  });

  function isAllowedCvFile(file) {
    if (!file || !file.name) return { ok: false, message: "Aucun fichier sélectionné." };
    const name = file.name.toLowerCase();
    const type = (file.type || "").toLowerCase();
    const extOk = name.endsWith(".pdf") || name.endsWith(".docx");
    const mimeOk = !type
      || type === "application/pdf"
      || type === "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
      || type === "application/octet-stream";
    if (name.endsWith(".doc") && !name.endsWith(".docx")) {
      return { ok: false, message: "Format .doc refusé. Enregistrez en PDF texte ou DOCX." };
    }
    if (/\.(png|jpe?g|gif|webp|bmp|tiff?|txt|rtf|odt|pages|html?)$/i.test(name)
        || type.startsWith("image/")) {
      return { ok: false, message: "Images et autres formats refusés. Uniquement PDF texte ou DOCX." };
    }
    if (!extOk || !mimeOk) {
      return { ok: false, message: "Format refusé. Seuls les fichiers .pdf (texte) et .docx sont acceptés." };
    }
    return { ok: true };
  }

  document.getElementById("cv-file").addEventListener("change", async (e) => {
    const file = e.target.files && e.target.files[0];
    if (!file) return;
    const name = file.name.toLowerCase();
    const allowed = isAllowedCvFile(file);
    if (!allowed.ok) {
      HireLink.toast("Import CV", allowed.message, "danger");
      const label = document.getElementById("cv-file-label");
      if (label) label.textContent = allowed.message;
      e.target.value = "";
      return;
    }
    if (file.size > 8 * 1024 * 1024) {
      HireLink.toast("Import CV", "Fichier trop volumineux (max. 8 Mo).", "danger");
      e.target.value = "";
      return;
    }
    const isReplace = !!committedCv;
    if (isReplace) {
      const ok = window.confirm(
        "Remplacer le CV enregistré ? L’ancien fichier sera retiré de votre espace après validation et enregistrement du nouveau. Les candidatures déjà envoyées conservent leur pièce jointe."
      );
      if (!ok) {
        e.target.value = "";
        return;
      }
    }
    pendingFile = file;
    replacePending = isReplace;
    cvValidated = false;
    saveCompletedThisSession = false;
    setConfirmCv(true);
    document.getElementById("cv-file-label").textContent = file.name
      + (isReplace ? " · remplacement · lecture en cours" : " · lecture en cours");
    guide({ phase: "extracting" });
    const fd = new FormData();
    fd.append("file", file);
    try {
      const res = await HireLinkAPI.authFetch("/cv/read", {
        method: "POST",
        body: fd,
      });
      const data = await res.json();
      if (res.status === 402) {
        throw new Error(data.message || "Crédits IA insuffisants pour lire le CV.");
      }
      if (!res.ok) throw new Error(data.message || data.error || "Lecture échouée");
      if (typeof HireLinkCredits !== "undefined" && HireLinkCredits.spend) HireLinkCredits.spend();
      manualEntry = false;
      document.getElementById("cv-workbench").hidden = false;
      document.getElementById("cv-empty").innerHTML = "";
      const chars = data.chars || 0;
      fillSections(data.sections || {}, data.experiences || [], data.extractionNote || "", data.suggestedSkills || []);
      if (cvObjectUrl) URL.revokeObjectURL(cvObjectUrl);
      cvObjectUrl = URL.createObjectURL(file);
      const open = document.getElementById("cv-open");
      if (open) {
        open.hidden = false;
        open.href = cvObjectUrl;
        open.download = file.name;
      }
      if (name.endsWith(".pdf") || file.type === "application/pdf") showDocument(cvObjectUrl, "pdf");
      else showDocument(data.textPreview || "", "text");
      hasCv = true;
      // Un nouveau fichier est déposé (brouillon ou remplacement) : on peut le retirer
      // pour en déposer un autre, même sans CV déjà enregistré sur le compte.
      setCvDeleteVisible(true);
      await saveCvDraft("READING", file);
      document.getElementById("cv-file-label").textContent = file.name
        + " · " + chars + " caractères lus · "
        + (isReplace ? "remplacement en brouillon" : "brouillon enregistré");
      const review = document.getElementById("cv-extract-review");
      if (review) review.scrollIntoView({ behavior: "smooth", block: "start" });
      HireLink.toast(
        isReplace ? "Nouveau CV lu" : "CV lu",
        isReplace
          ? "Validez les propositions puis enregistrez : l’ancien fichier sera alors remplacé."
          : "Brouillon sauvegardé. Validez les propositions puis enregistrez le profil.",
        "ok"
      );
      updateProfileStepper();
      paintProgress();
      guide({ phase: "review", refresh: true });
    } catch (err) {
      pendingFile = null;
      if (isReplace) replacePending = false;
      setConfirmCv(committedCv || draftAvailable);
      setCvDeleteVisible(!!committedCv || savedDraftHasFile);
      guide({ phase: "clear" });
      document.getElementById("cv-file-label").textContent = file.name + " · " + err.message;
      HireLink.toast("Import CV", err.message, "danger");
      updateProfileStepper();
    } finally {
      e.target.value = "";
    }
  });

  const extractApply = document.getElementById("cv-extract-apply");
  if (extractApply) extractApply.addEventListener("click", applyAcceptedExtract);
  const extractAccept = document.getElementById("cv-extract-accept-all");
  if (extractAccept) extractAccept.addEventListener("click", () => {
    let count = 0;
    extractProposals.forEach((proposal) => {
      if (!proposal.missing) {
        proposal.status = "ACCEPTED";
        count += 1;
      }
    });
    paintExtractReview();
    scheduleDraftSave();
    HireLink.toast("Lecture du CV",
      count ? count + " proposition(s) acceptée(s). Cliquez sur « Valider et enregistrer le brouillon »."
        : "Aucune proposition détectée à accepter.",
      count ? "ok" : "info");
  });
  const extractRefuse = document.getElementById("cv-extract-refuse-all");
  if (extractRefuse) extractRefuse.addEventListener("click", () => {
    extractProposals.forEach((proposal) => { proposal.status = "REFUSED"; });
    paintExtractReview();
    HireLink.toast("Lecture du CV", "Toutes les propositions ont été refusées.", "info");
  });
  const extractManual = document.getElementById("cv-extract-add-manual");
  if (extractManual) extractManual.addEventListener("click", () => {
    const firstField = document.getElementById("cv-identity") || document.getElementById("cv-education");
    if (firstField) {
      firstField.focus();
      firstField.scrollIntoView({ behavior: "smooth", block: "center" });
    }
  });

  const cvDelete = document.getElementById("cv-delete");
  if (cvDelete) {
    cvDelete.addEventListener("click", async () => {
      const ok = window.confirm(
        "Retirer le CV de votre espace ? Le fichier et le brouillon d’import seront supprimés. Les candidatures déjà envoyées conservent leur pièce jointe."
      );
      if (!ok) return;
      try {
        if (committedCv) {
          await HireLinkAPI.api("/me/cv", { method: "DELETE" });
        }
        pendingFile = null;
        replacePending = false;
        await deleteCvDraft();
        if (cvObjectUrl) URL.revokeObjectURL(cvObjectUrl);
        cvObjectUrl = "";
        const frame = document.getElementById("cv-frame");
        const raw = document.getElementById("cv-raw");
        if (frame) { frame.src = "about:blank"; frame.hidden = true; }
        if (raw) { raw.textContent = ""; raw.hidden = true; }
        showCvEmpty();
        // Le contenu affiché venait du CV supprimé : on remet la zone de lecture à zéro.
        fillSections({}, [], "", [], false);
        const fileLabel = document.getElementById("cv-file-label");
        if (fileLabel) fileLabel.textContent = "PDF texte ou DOCX uniquement. Les PDF scannés ne sont pas acceptés.";
        const fileInput = document.getElementById("cv-file");
        if (fileInput) fileInput.value = "";
        setConfirmCv(false);
        updateProfileStepper();
        HireLink.toast("CV", "CV retiré de votre espace", "ok");
        guide({ phase: "clear", refresh: true });
      } catch (err) {
        HireLink.toast("CV", err.message, "danger");
      }
    });
  }

  const cancelCvImport = document.getElementById("cv-cancel-import");
  if (cancelCvImport) {
    cancelCvImport.addEventListener("click", async () => {
      const versionId = Number(cancelCvImport.dataset.versionId);
      if (!Number.isSafeInteger(versionId) || versionId <= 0) {
        HireLink.toast("Import CV", "Aucune version annulable n’a été identifiée.", "danger");
        return;
      }
      if (!window.confirm("Annuler cet import et restaurer le profil ainsi que le CV précédents ?")) return;
      cancelCvImport.disabled = true;
      try {
        const result = await HireLinkAPI.api("/me/cv/cancel-import", {
          method: "POST",
          body: { versionId: versionId },
        });
        HireLink.toast("Import annulé", result.message, "ok");
        window.location.reload();
      } catch (err) {
        const status = document.getElementById("cv-cancel-import-status");
        if (status) {
          status.textContent = err.message;
          status.hidden = false;
        }
        await refreshCancelableImport();
        HireLink.toast("Import CV", err.message, "danger");
      } finally {
        cancelCvImport.disabled = false;
      }
    });
  }

  const addExperience = document.getElementById("cv-exp-add");
  if (addExperience) addExperience.addEventListener("click", function () {
    const list = document.getElementById("cv-exp-list");
    if (list) list.appendChild(cvExperienceRow({ kind: "EMPLOI", datesIncomplete: true }));
    syncExperienceText();
  });

  document.getElementById("cv-sections").addEventListener("submit", async (e) => {
    e.preventDefault();
    cvExtracted = true;
    cvValidated = true;
    if (typeof setProfileView === "function") setProfileView("profile");
    else updateProfileStepper();
    const form = document.getElementById("profile-form");
    if (form && typeof form.requestSubmit === "function") form.requestSubmit();
  });

  const cvSections = document.getElementById("cv-sections");
  if (cvSections) {
    cvSections.addEventListener("input", scheduleDraftSave);
    cvSections.addEventListener("change", scheduleDraftSave);
  }
  const resumeDraft = document.getElementById("cv-resume-draft");
  if (resumeDraft) resumeDraft.addEventListener("click", async () => {
    resumeDraft.disabled = true;
    try {
      await resumeCvDraft();
    } catch (err) {
      HireLink.toast("Brouillon CV", err.message, "danger");
    } finally {
      resumeDraft.disabled = false;
    }
  });

  const coachLog = document.getElementById("coach-log");
  function cvText() {
    const parts = ["identity", "experience", "education", "skills", "languages"].map((key) => {
      const el = document.getElementById("cv-" + (key === "skills" ? "skills-read" : key));
      return el && el.value ? key + " : " + el.value : "";
    }).filter(Boolean);
    return parts.join("\n") || (document.getElementById("pf-skills") || {}).value || "";
  }
  function pushCoach(who, text, keep) {
    if (!coachLog) return;
    coachLog.hidden = false;
    if (!keep) coachLog.innerHTML = "";
    const row = document.createElement("article");
    row.className = "coach-msg";
    const title = document.createElement("strong");
    title.textContent = who;
    const body = document.createElement("div");
    body.textContent = text;
    row.appendChild(title);
    row.appendChild(body);
    coachLog.appendChild(row);
  }

  let cvZoom = 100;
  function applyZoom() {
    const scale = document.getElementById("cv-scale");
    const label = document.getElementById("cv-zoom-label");
    if (scale) scale.style.transform = "scale(" + (cvZoom / 100) + ")";
    if (label) label.textContent = cvZoom + "%";
  }
  const zoomIn = document.getElementById("cv-zoom-in");
  const zoomOut = document.getElementById("cv-zoom-out");
  if (zoomIn) zoomIn.addEventListener("click", function () { cvZoom = Math.min(160, cvZoom + 10); applyZoom(); });
  if (zoomOut) zoomOut.addEventListener("click", function () { cvZoom = Math.max(70, cvZoom - 10); applyZoom(); });
  const more = document.getElementById("cv-more");
  if (more) more.addEventListener("click", function () {
    const panel = document.querySelector(".cv-edit");
    if (panel) panel.scrollIntoView({ behavior: "smooth", block: "start" });
  });

  async function summarizeCv() {
    if (synthesizeBusy) return;
    const text = cvText();
    if (!text.trim()) {
      HireLink.toast("Synthèse", "Déposez d’abord un CV et confirmez les sections.", "info");
      return;
    }
    const send = document.getElementById("coach-analyze");
    const status = document.getElementById("coach-status");
    synthesizeBusy = true;
    if (send) send.disabled = true;
    if (status) status.textContent = "Synthèse en cours (jusqu’à ~1 min)…";
    pushCoach("HireLink", "Analyse en cours…");
    try {
      const data = await HireLinkCredits.run("/ai/cv-summary", { cvText: text }, { timeoutMs: 60000 });
      pushCoach("Synthèse", data.content || "Pas de synthèse.");
      if (status) status.textContent = "Synthèse terminée.";
    } catch (err) {
      pushCoach("Erreur", err.message || "Échec de la synthèse.");
      if (status) status.textContent = "";
      if (!err.handled) HireLink.toast("Synthèse", err.message, "danger");
    } finally {
      synthesizeBusy = false;
      if (send) send.disabled = false;
    }
  }
  const analyze = document.getElementById("coach-analyze");
  if (analyze) analyze.addEventListener("click", summarizeCv);

  const rewrite = document.getElementById("profile-rewrite");
  if (rewrite) {
    rewrite.addEventListener("click", () => {
      rewrite.disabled = true;
      showAi("/ai/profile-rewrite", {
        skills: document.getElementById("pf-skills").value,
        roles: document.getElementById("pf-roles").value,
        level: document.getElementById("pf-level").value,
      }).finally(() => { rewrite.disabled = false; });
    });
  }

  /* T3 : accroche et présentation passent par une proposition validée, comme les missions. */
  [["pf-headline-ai", "HEADLINE", 1, "pf-job-title"],
   ["pf-presentation-ai", "PRESENTATION", 4, "pf-presentation"]].forEach(([btnId, field, rows, targetId]) => {
    const btn = document.getElementById(btnId);
    if (!btn) return;
    btn.addEventListener("click", () => {
      btn.disabled = true;
      proposeField(field, rows, "", (text) => writeProfileField(targetId, text))
        .finally(() => { btn.disabled = false; });
    });
  });

  function setProfileView(view) {
    const isCv = view === "cv";
    activeProfileStep = view === "save" ? "save" : (isCv ? "cv" : "profile");
    const vp = document.getElementById("view-profile");
    const vc = document.getElementById("view-cv");
    const openingProfile = vp && vp.classList.contains("is-hidden") && !isCv;
    if (vp) vp.classList.toggle("is-hidden", isCv);
    if (vc) vc.classList.toggle("is-hidden", !isCv);
    if (openingProfile && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      vp.classList.remove("profile-entering");
      void vp.offsetWidth;
      vp.classList.add("profile-entering");
      const lastPanel = vp.querySelector("form .panel:last-of-type");
      if (lastPanel) lastPanel.addEventListener("animationend", () => vp.classList.remove("profile-entering"), { once: true });
    }
    updateProfileStepper();
    try {
      history.replaceState(null, "", isCv ? "#cv" : "#profil");
    } catch (_) {}
    if (isCv) paintAnalysis();
  }
  document.querySelector(".profile-stepper")?.addEventListener("click", (event) => {
    const button = event.target.closest("[data-profile-step]");
    if (!button || button.disabled) return;
    const step = button.dataset.profileStep;
    if (step === "profile" && importInProgress() && !cvExtracted) {
      HireLink.toast("Profil", "Attendez la fin de la lecture du CV, ou choisissez « Continuer sans CV ».", "info");
      setProfileView("cv");
      return;
    }
    if (step === "save") {
      if (importInProgress() && !cvValidated) {
        HireLink.toast("Profil", "Validez les propositions extraites, ou saisissez le profil à la main.", "info");
        setProfileView(cvExtracted ? "cv" : "cv");
        return;
      }
      if (!importInProgress() && !profileFilledEnough() && !committedCv) {
        HireLink.toast("Profil", "Renseignez au moins identité ou compétences avant d’enregistrer.", "info");
        setProfileView("profile");
        return;
      }
      setProfileView("profile");
      document.getElementById("profile-form")?.requestSubmit();
      return;
    }
    setProfileView(step === "save" ? "profile" : step);
  });
  window.setCandidateProfileView = setProfileView;
  setProfileView(location.hash === "#profil" ? "profile" : "cv");

  const manualEntryBtn = document.getElementById("cv-manual-entry");
  if (manualEntryBtn) manualEntryBtn.addEventListener("click", startManualEntry);

  bindDirty();
  const cvLanguages = document.getElementById("cv-languages");
  if (cvLanguages) {
    cvLanguages.addEventListener("input", () => {
      confirmedLanguages = true;
      scheduleProgress();
      scheduleDraftSave();
    });
  }
  setDirty(false);
  load();
  paintSentCvHistory();
  HireLinkCredits.paintCosts();
})();
