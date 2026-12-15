/**
 * Assistant d'offre : 5 étapes à la création (Poste, Conditions, Profil recherché, Pipeline, Publication),
 * 4 à la modification (Poste, Conditions, Profil recherché, Publication — le pipeline se gère ensuite depuis le Kanban).
 * Les champs de l'étape « Conditions » s'adaptent au type de contrat ; chaque champ est validé en ligne.
 */
(function (global) {
  const O = global.HireLinkOffer;
  const STEPS = ["Poste", "Conditions", "Profil recherché", "Publication"];
  const STEPS_CREATE = ["Poste", "Conditions", "Profil recherché", "Pipeline", "Publication"];

  /** Charge l'éditeur d'étapes à la demande (pas de balise à ajouter dans les pages qui ouvrent l'assistant). */
  function ensureStageEditor() {
    if (global.HireLinkStageEditor) return Promise.resolve(global.HireLinkStageEditor);
    if (!document.querySelector('link[data-pst]')) {
      const l = document.createElement("link");
      l.rel = "stylesheet"; l.href = "../css/pipeline-stages.css?v=20261130p1"; l.setAttribute("data-pst", "");
      document.head.appendChild(l);
    }
    return new Promise((resolve, reject) => {
      const sc = document.createElement("script");
      sc.src = "../js/pipeline-stage-editor.js?v=20261130p1";
      sc.onload = () => resolve(global.HireLinkStageEditor);
      sc.onerror = reject;
      document.head.appendChild(sc);
    });
  }

  const CONTRACTS = [
    { value: "CDI", hint: "Durée indéterminée" },
    { value: "CDD", hint: "Durée déterminée" },
    { value: "Stage", hint: "Stage classique" },
    { value: "PFE", hint: "Projet de fin d’études" },
    { value: "PFA", hint: "Projet de fin d’année" },
    { value: "Stage d'été", label: "Stage d’été", hint: "Quelques semaines" },
    { value: "Alternance", hint: "École + entreprise" },
    { value: "Freelance", hint: "Mission indépendante" },
    { value: "Temps partiel", hint: "Moins de 35 h / semaine" },
  ];
  const INTERNSHIPS = ["Stage", "PFE", "PFA", "Stage d'été"];
  const NO_DURATION = ["CDI", "Temps partiel"];
  const RHYTHMS = ["1 semaine école / 1 semaine entreprise", "2 semaines école / 2 semaines entreprise", "2 jours école / 3 jours entreprise", "1 mois école / 3 mois entreprise"];
  const BENEFITS = ["Transport", "Tickets restaurant", "Assurance santé", "Primes", "Télétravail partiel", "Formation", "Matériel fourni", "Mutuelle"];

  const isInternship = (s) => INTERNSHIPS.indexOf(s.contractType) >= 0;
  const hasDuration = (s) => NO_DURATION.indexOf(s.contractType) < 0;
  const hasProbation = (s) => s.contractType === "CDI" || s.contractType === "CDD";

  const today = () => global.HireLinkApp.localDate();

  function h(tag, attrs, children) {
    const e = document.createElement(tag);
    Object.keys(attrs || {}).forEach((k) => {
      if (attrs[k] == null || attrs[k] === false) return;
      if (k === "text") e.textContent = attrs[k];
      else e.setAttribute(k, attrs[k] === true ? "" : attrs[k]);
    });
    [].concat(children || []).forEach((c) => { if (c) e.append(c); });
    return e;
  }

  function legacyMode(offer) {
    if (offer.workMode) return offer.workMode;
    const hit = String(offer.location || "").match(/t[ée]l[ée]travail|remote|hybride|sur site|pr[ée]sentiel/i);
    if (!hit) return "";
    return /hybride/i.test(hit[0]) ? "HYBRID" : /sur site|pr[ée]sentiel/i.test(hit[0]) ? "ONSITE" : "REMOTE";
  }

  /** Valeurs par défaut d'une offre neuve, ou conversion d'une offre existante (anciennes offres comprises). */
  function initialState(o) {
    const known = o && CONTRACTS.some((c) => c.value === o.contractType);
    const hours = o && /(\d+)\s*h/i.exec(o.schedule || "");
    return {
      title: (o && o.title) || "",
      description: (o && o.description) || "",
      contractType: known ? o.contractType : "CDI",
      location: o ? O.placeOf(o) : "",
      workMode: o ? legacyMode(o) : "HYBRID",
      compensationType: (o && o.compensationType) || "PAID",
      salaryMin: o && o.salaryMin ? String(o.salaryMin) : "",
      salaryMax: o && o.salaryMax ? String(o.salaryMax) : "",
      salaryPeriod: (o && o.salaryPeriod) || "MONTH",
      salaryBasis: (o && o.salaryBasis) || "GROSS",
      currency: (o && o.currency) || "MAD",
      durationMonths: o && o.durationMonths ? String(o.durationMonths) : "",
      startAsap: o ? !!o.startAsap : true,
      startDate: (o && o.startDate) || "",
      deadline: (o && o.deadline) || "",
      agreementRequired: o && o.agreementRequired != null ? o.agreementRequired : true,
      hiringPossible: o && o.hiringPossible != null ? o.hiringPossible : false,
      probationMonths: o ? (o.probationMonths == null ? "" : String(o.probationMonths)) : "3",
      rhythm: o && o.contractType === "Alternance" ? o.schedule || "" : "",
      weeklyHours: o && o.contractType === "Temps partiel" && hours ? hours[1] : "",
      benefits: (o && o.benefits ? o.benefits.split(",").map((b) => b.trim()) : []),
      requiredSkills: (o && o.requiredSkills) || "",
      niceToHaveSkills: (o && o.niceToHaveSkills) || "",
      experienceLevel: (o && o.experienceLevel) || "",
      educationLevel: (o && o.educationLevel) || "",
      positions: o && o.positions ? String(o.positions) : "1",
      published: o ? !!o.published : true,
      departmentId: o && o.departmentId != null ? String(o.departmentId) : "",
      questions: (o && Array.isArray(o.applicationQuestions))
        ? o.applicationQuestions.map((q) => ({
            question: q.question || "",
            choices: Array.isArray(q.choices) && q.choices.length ? q.choices.slice() : ["", ""],
          }))
        : [],
      askSalaryExpectation: o && o.askSalaryExpectation != null ? !!o.askSalaryExpectation : true,
    };
  }

  /** Règles de validation par étape ; renvoie { champ: message }. Le serveur revalide tout. */
  function validate(step, s) {
    const e = {};
    const n = (v) => (v === "" || v == null ? NaN : Number(v));
    if (step === 0) {
      if (s.title.trim().length < 3) e.title = "Donnez un intitulé clair (3 caractères minimum).";
      if (s.description.trim().length < 20) e.description = "Décrivez les missions en quelques phrases (20 caractères minimum).";
      if (!s.location.trim() && s.workMode !== "REMOTE") e.location = "Indiquez la ville du poste, pas le pays.";
    }
    if (step === 1) {
      if (s.compensationType === "PAID") {
        const min = n(s.salaryMin);
        const max = n(s.salaryMax);
        if (!(min > 0)) e.salaryMin = "Indiquez le montant de la rémunération.";
        else if (!isNaN(max) && max < min) e.salaryMax = "Le maximum doit être supérieur ou égal au minimum.";
      }
      if (hasDuration(s)) {
        const d = n(s.durationMonths);
        if (isNaN(d) || d < 1) e.durationMonths = "Indiquez la durée en mois.";
        else if (isInternship(s) && d > 12) e.durationMonths = "Un stage dure au plus 12 mois.";
        else if (d > 60) e.durationMonths = "La durée ne peut pas dépasser 60 mois.";
      }
      if (s.contractType === "Alternance" && !s.rhythm.trim()) e.rhythm = "Indiquez le rythme d’alternance.";
      if (s.contractType === "Temps partiel") {
        const w = n(s.weeklyHours);
        if (isNaN(w) || w < 1 || w > 39) e.weeklyHours = "Indiquez un volume entre 1 et 39 heures par semaine.";
      }
      if (!s.startAsap && s.startDate && s.startDate < today()) e.startDate = "La date de début est déjà passée.";
      if (s.deadline && s.deadline < today()) e.deadline = "La date limite est déjà passée.";
      else if (s.deadline && !s.startAsap && s.startDate && s.deadline > s.startDate) e.deadline = "La date limite doit précéder la date de début.";
    }
    if (step === 2) {
      if (!s.requiredSkills.trim()) e.requiredSkills = "Ajoutez au moins une compétence.";
      const p = n(s.positions);
      if (isNaN(p) || p < 1 || p > 500) e.positions = "Indiquez un nombre de postes entre 1 et 500.";
      const qErr = validateQuestions(s);
      Object.keys(qErr).forEach((k) => { e[k] = qErr[k]; });
    }
    return e;
  }

  function schedule(s) {
    if (s.contractType === "Alternance") return s.rhythm.trim();
    if (s.contractType === "Temps partiel") return s.weeklyHours + " h / semaine";
    return null;
  }

  function defaultAskSalary(s) {
    if (s.compensationType === "NEGOTIABLE" || s.compensationType === "UNSPECIFIED" || s.compensationType === "UNPAID") return true;
    if (s.compensationType === "PAID" && (Number(s.salaryMin) > 0 || Number(s.salaryMax) > 0)) return false;
    return true;
  }

  function validateQuestions(s) {
    const e = {};
    const list = s.questions || [];
    const seenQ = [];
    list.forEach((q, i) => {
      const label = (q.question || "").trim();
      if (!label) { e["q" + i] = "Donnez un libellé à cette question."; return; }
      const key = label.toLowerCase();
      if (seenQ.indexOf(key) >= 0) e["q" + i] = "Une question « " + label + " » existe déjà.";
      seenQ.push(key);
      const choices = (q.choices || []).map((c) => (c || "").trim());
      if (choices.some((c) => !c)) { e["q" + i + "c"] = "Chaque choix doit avoir un libellé."; return; }
      if (choices.filter(Boolean).length < 2) { e["q" + i + "c"] = "Indiquez au moins deux choix."; return; }
      const seenC = [];
      choices.forEach((c) => {
        const ck = c.toLowerCase();
        if (seenC.indexOf(ck) >= 0) e["q" + i + "c"] = "Le choix « " + c + " » est en double.";
        seenC.push(ck);
      });
    });
    return e;
  }

  function toRequest(s) {
    const paid = s.compensationType === "PAID";
    const num = (v) => (v === "" ? null : Number(v));
    return {
      title: s.title.trim(),
      description: s.description.trim(),
      requiredSkills: s.requiredSkills,
      location: s.location.trim(),
      contractType: s.contractType,
      // Plus de champ « délai de réponse » : le serveur conserve la valeur existante ou son défaut.
      published: s.published,
      workMode: s.workMode || null,
      compensationType: s.compensationType,
      salaryMin: paid ? num(s.salaryMin) : null,
      salaryMax: paid ? num(s.salaryMax) : null,
      salaryPeriod: paid ? s.salaryPeriod : null,
      salaryBasis: paid && !isInternship(s) ? s.salaryBasis : null,
      currency: paid ? s.currency : null,
      durationMonths: hasDuration(s) ? num(s.durationMonths) : null,
      startAsap: s.startAsap,
      startDate: s.startAsap || !s.startDate ? null : s.startDate,
      deadline: s.deadline || null,
      agreementRequired: isInternship(s) ? s.agreementRequired : null,
      hiringPossible: isInternship(s) ? s.hiringPossible : null,
      probationMonths: hasProbation(s) ? num(s.probationMonths) : null,
      schedule: schedule(s),
      experienceLevel: s.experienceLevel || null,
      educationLevel: s.educationLevel || null,
      positions: num(s.positions),
      benefits: s.benefits.join(", ") || null,
      niceToHaveSkills: (s.niceToHaveSkills || "").trim() || null,
      // Création : pipeline préparé à l'étape « Pipeline » (ordre = ordre réel). Modification : géré depuis le Kanban.
      pipelineStages: Array.isArray(s.pipeline)
        ? s.pipeline.map((x) => ({ label: x.label, candidateLabel: x.candidateLabel || null, systemCode: x.systemCode || null }))
        : null,
      departmentId: (function () {
        const orgNow = (window.HireLinkApp && HireLinkApp.getOrg && HireLinkApp.getOrg()) || {};
        if (orgNow.myRole && orgNow.myRole !== "OWNER" && orgNow.myDepartmentId) return Number(orgNow.myDepartmentId);
        return s.departmentId === "" || s.departmentId == null ? 0 : Number(s.departmentId);
      })(),
      applicationQuestions: (s.questions || []).map((q) => ({
        question: (q.question || "").trim(),
        choices: (q.choices || []).map((c) => (c || "").trim()),
      })),
      askSalaryExpectation: !!s.askSalaryExpectation,
    };
  }

  function start(onDone, existing) {
    const state = initialState(existing);
    const org = (window.HireLinkApp && HireLinkApp.getOrg && HireLinkApp.getOrg()) || {};
    const lockedDeptId = org.myRole && org.myRole !== "OWNER" && org.myDepartmentId ? String(org.myDepartmentId) : "";
    const lockedDeptName = org.myDepartmentName || "";
    if (lockedDeptId) state.departmentId = lockedDeptId;
    const editId = existing && existing.id;
    const STEPS_NOW = editId ? STEPS : STEPS_CREATE;
    state.pipeline = null;
    ensureStageEditor().then((ed) => {
      if (!editId && !state.pipeline) state.pipeline = ed.defaults();
      if (STEPS_NOW[ui.step] === "Pipeline") render();
    }).catch(() => {});
    const ui = { step: 0, touched: new Set(), submitting: false, error: "", skills: null, departments: [], askSalaryTouched: !!editId };
    HireLinkAPI.api("/organizations/mine/departments").then((rows) => {
      ui.departments = Array.isArray(rows) ? rows : [];
      if (ui.step === 0) render();
    }).catch(() => {});

    const overlay = h("div", { class: "ow-overlay" });
    document.body.appendChild(overlay);
    requestAnimationFrame(() => overlay.classList.add("is-open"));

    let releaseTrap = function () {};
    function close() {
      releaseTrap();
      overlay.remove();
    }

    // Le contrat clavier (Escape, Tab, retour du focus) vient de ui.js ; le menu combo ouvert garde la main sur Escape.
    // Le piège se pose sur le conteneur : render() remplace la carte à chaque étape, l'overlay survit.
    if (global.HireLink && HireLink.trapDialog) {
      releaseTrap = HireLink.trapDialog(overlay, function (e) {
        if (document.querySelector(".hl-combo-menu:not([hidden])")) return false;
        close(e);
      });
    } else {
      function onKey(e) {
        if (e.key === "Escape" && !document.querySelector(".hl-combo-menu:not([hidden])")) close();
      }
      document.addEventListener("keydown", onKey);
      releaseTrap = function () {
        document.removeEventListener("keydown", onKey);
      };
    }

    // ----- champs -----------------------------------------------------------

    function errorsNow() {
      return validate(ui.step, state);
    }

    /** Affiche les messages des champs touchés (sans reconstruire le formulaire : le focus reste en place). */
    function refreshErrors() {
      const errs = errorsNow();
      overlay.querySelectorAll("[data-field]").forEach((wrap) => {
        const key = wrap.dataset.field;
        const msg = ui.touched.has(key) ? errs[key] : "";
        wrap.classList.toggle("has-error", !!msg);
        const out = wrap.querySelector(".ow-error");
        if (out) out.textContent = msg || "";
        wrap.querySelectorAll("input,select,textarea").forEach((c) => {
          if (msg) c.setAttribute("aria-invalid", "true"); else c.removeAttribute("aria-invalid");
        });
      });
    }

    function infoMark(id, label, text) {
      const tipId = id + "-info";
      const btn = h("button", { type: "button", class: "ow-info", "aria-label": "Explication : " + label, "aria-describedby": tipId, text: "i" });
      const tip = h("span", { id: tipId, class: "ow-info-tip", role: "tooltip", text });
      btn.addEventListener("click", (e) => {
        e.preventDefault();
        e.stopPropagation();
        const open = tip.classList.toggle("is-open");
        btn.setAttribute("aria-expanded", open ? "true" : "false");
      });
      return h("span", { class: "ow-info-wrap" }, [btn, tip]);
    }

    function field(key, label, control, opts) {
      const o = opts || {};
      const id = "ow-" + key;
      const wrap = h("div", { class: "ow-field" + (o.wide ? " is-wide" : ""), "data-field": key });
      const lab = h("label", { for: id, text: label });
      if (o.required) lab.append(h("span", { class: "ow-req", "aria-hidden": "true", text: " *" }));
      if (o.info) lab.append(infoMark(id, label, o.info));
      wrap.append(lab, control);
      if (o.hint) wrap.append(h("p", { class: "ow-hint", id: id + "-hint", text: o.hint }));
      wrap.append(h("p", { class: "ow-error", id: id + "-error", role: "alert" }));
      control.setAttribute("aria-describedby", id + "-error" + (o.hint ? " " + id + "-hint" : ""));
      return wrap;
    }

    function bind(control, key, after) {
      control.id = "ow-" + key;
      control.value = state[key];
      control.addEventListener("input", () => { state[key] = control.value; if (after) after(); refreshErrors(); });
      control.addEventListener("blur", () => { ui.touched.add(key); refreshErrors(); });
      return control;
    }

    const text = (key, attrs, after) => bind(h("input", Object.assign({ type: "text" }, attrs)), key, after);
    const number = (key, attrs) => bind(h("input", Object.assign({ type: "number", inputmode: "numeric" }, attrs)), key);
    const date = (key, attrs) => bind(h("input", Object.assign({ type: "date" }, attrs)), key);
    const select = (key, options, after) => {
      const s = h("select", {}, options.map((o) => h("option", { value: o[0], text: o[1] })));
      return bind(s, key, after);
    };

    /** Boutons radio présentés comme des pastilles : navigation clavier native. */
    function choice(key, options, onPick) {
      const group = h("div", { class: "ow-choice", role: "radiogroup" });
      options.forEach((o) => {
        const id = "ow-" + key + "-" + String(o.value).replace(/\W+/g, "_");
        const input = h("input", { type: "radio", name: "ow-" + key, id, value: o.value });
        input.checked = String(state[key]) === String(o.value);
        input.addEventListener("change", () => { state[key] = o.value; onPick(); });
        const label = h("label", { for: id }, [h("span", { text: o.label || o.value }), o.hint ? h("small", { text: o.hint }) : null]);
        group.append(input, label);
      });
      return group;
    }

    const yesNo = (key, yes, no) => choice(key, [{ value: true, label: yes }, { value: false, label: no }], () => {});

    function section(title, intro, children) {
      return h("section", { class: "ow-section" }, [h("h3", { text: title }), intro ? h("p", { class: "ow-intro", text: intro }) : null, h("div", { class: "ow-grid" }, children)]);
    }

    // ----- étapes ---------------------------------------------------------------

    // Marqueur interne : « Régénérer » referme la fenêtre avec cette valeur et relance l'appel.
    const AI_REGENERATE = "__ow_regenerate__";

    async function runOfferAssist(mode) {
      for (;;) {
        const outcome = await offerAssistStep(mode);
        if (outcome !== AI_REGENERATE) return;
      }
    }

    async function offerAssistStep(mode) {
      if (window.HireLinkCredits && !HireLinkCredits.preflight()) return false;
      const payload = {
        mode: mode,
        title: state.title,
        description: state.description,
        contractType: state.contractType,
        location: state.location,
        workMode: state.workMode,
        requiredSkills: state.requiredSkills,
        niceToHaveSkills: state.niceToHaveSkills,
        benefits: Array.isArray(state.benefits) ? state.benefits.join(", ") : (state.benefits || ""),
      };
      let data;
      try {
        data = window.HireLinkCredits
          ? await HireLinkCredits.run("/ai/offer-assist", payload, { timeoutMs: 60000 })
          : await HireLinkAPI.api("/ai/offer-assist", { method: "POST", body: payload, timeoutMs: 60000 });
      } catch (err) {
        if (!(err && err.handled)) HireLink.toast("Assistant offre", (err && err.message) || "Échec", "danger");
        return false;
      }
      const sug = (data && data.suggestion) || {};
      const captured = {
        description: sug.description || data.content || "",
        requiredSkills: sug.requiredSkills || "",
        niceToHaveSkills: sug.niceToHaveSkills || "",
        benefits: sug.benefits || "",
        qualifications: sug.qualifications || "",
      };
      const bodyHtml =
        '<p class="muted" style="margin:0 0 .55rem;font-size:var(--text-sm)">Prévisualisation — rien n’est appliqué tant que vous n’acceptez pas.</p>' +
        '<label style="display:block;font-weight:600;margin:.35rem 0 .2rem">Description</label>' +
        '<textarea id="ow-ai-desc" rows="8" style="width:100%"></textarea>' +
        (captured.requiredSkills ? '<label style="display:block;font-weight:600;margin:.55rem 0 .2rem">Compétences</label><input id="ow-ai-skills" style="width:100%"/>' : "") +
        (captured.niceToHaveSkills ? '<label style="display:block;font-weight:600;margin:.55rem 0 .2rem">Appréciées</label><input id="ow-ai-nice" style="width:100%"/>' : "") +
        (captured.benefits ? '<label style="display:block;font-weight:600;margin:.55rem 0 .2rem">Avantages</label><input id="ow-ai-ben" style="width:100%"/>' : "") +
        (captured.qualifications ? '<p class="muted" style="margin:.55rem 0 0;font-size:var(--text-sm)"><strong>Profil :</strong> <span id="ow-ai-qual"></span></p>' : "");
      const ok = await HireLink.openModal({
        title: (data && data.title) || "Proposition IA",
        description: "Accepter applique le texte · Refuser ignore la proposition.",
        bodyHtml: bodyHtml,
        confirmLabel: "Accepter",
        cancelLabel: "Refuser",
        large: true,
        zIndex: 9400,
        beforeConfirm: () => {
          const panel = document.querySelector("#hl-overlay .modal");
          if (!panel) return true;
          const d = panel.querySelector("#ow-ai-desc");
          const s = panel.querySelector("#ow-ai-skills");
          const n = panel.querySelector("#ow-ai-nice");
          const b = panel.querySelector("#ow-ai-ben");
          if (d) captured.description = d.value;
          if (s) captured.requiredSkills = s.value;
          if (n) captured.niceToHaveSkills = n.value;
          if (b) captured.benefits = b.value;
          return true;
        },
        onReady: (api) => {
          const d = api.root.querySelector("#ow-ai-desc");
          if (d) d.value = captured.description;
          const s = api.root.querySelector("#ow-ai-skills");
          if (s) s.value = captured.requiredSkills;
          const n = api.root.querySelector("#ow-ai-nice");
          if (n) n.value = captured.niceToHaveSkills;
          const b = api.root.querySelector("#ow-ai-ben");
          if (b) b.value = captured.benefits;
          const q = api.root.querySelector("#ow-ai-qual");
          if (q) q.textContent = captured.qualifications;
          if (window.HireLinkCredits && api.getConfirmButton) {
            const actions = api.root.querySelector(".modal-actions");
            if (actions) {
              const regen = h("button", { type: "button", class: "btn btn-ghost btn-sm", text: "Régénérer" });
              regen.appendChild(HireLinkCredits.costNote());
              regen.addEventListener("click", () => HireLink.closeModal(AI_REGENERATE));
              actions.insertBefore(regen, api.getConfirmButton());
            }
          }
        },
      });
      if (ok === AI_REGENERATE) return AI_REGENERATE;
      if (!ok) {
        HireLink.toast("Assistant offre", "Proposition refusée", "info");
        return false;
      }
      state.description = (captured.description || "").trim();
      if ((captured.requiredSkills || "").trim()) state.requiredSkills = captured.requiredSkills.trim();
      if ((captured.niceToHaveSkills || "").trim()) state.niceToHaveSkills = captured.niceToHaveSkills.trim();
      if ((captured.benefits || "").trim()) {
        state.benefits = captured.benefits.split(",").map((x) => x.trim()).filter(Boolean);
      }
      HireLink.toast("Assistant offre", "Proposition appliquée — vous pouvez encore la modifier", "ok");
      render();
      return true;
    }

    /** T3 : l'intitulé est lui aussi proposé, jamais écrit d'office — Accepter, Refuser ou Régénérer. */
    async function runTitleAssist(btn) {
      if (!state.title.trim() && !state.description.trim()) {
        HireLink.toast("Assistant offre", "Renseignez un intitulé ou une description à traiter.", "info");
        return;
      }
      btn.disabled = true;
      try {
        await HireLinkCredits.review({
          title: "Intitulé proposé",
          description: "Accepter remplace l’intitulé du poste · Refuser garde le vôtre.",
          fetch: () => HireLinkCredits.run("/ai/offer-assist",
            { mode: "TITLE", title: state.title, description: state.description },
            { timeoutMs: 60000 }).then((data) => {
              const s = (data && data.suggestion) || {};
              return [{ label: "Intitulé du poste", value: s.title || "", rows: 1, maxlength: 160 }];
            }),
          onAccept: (values) => {
            const next = String(values[0] || "").trim();
            if (!next) return;
            state.title = next;
            render();
            HireLink.toast("Assistant offre", "Intitulé appliqué — vous pouvez encore le modifier", "ok");
          },
        });
      } catch (err) {
        if (!(err && err.handled)) HireLink.toast("Assistant offre", (err && err.message) || "Échec", "danger");
      } finally {
        btn.disabled = false;
      }
    }

    function stepPoste() {
      const jobs = text("title", { maxlength: 160, placeholder: "Ex. Développeur Full-Stack Java", "data-suggest": "job", autocomplete: "off" });
      const titleAi = h("div", { class: "field-ai" });
      const titleAiBtn = h("button", { type: "button", class: "btn btn-ghost btn-sm", "data-ai-cost": "", text: "Proposer un intitulé" });
      titleAiBtn.addEventListener("click", () => runTitleAssist(titleAiBtn));
      titleAi.appendChild(titleAiBtn);
      const desc = bind(h("textarea", { rows: 6, maxlength: 10000, placeholder: "Missions, contexte de l’équipe, environnement technique, ce que vous offrez…" }), "description");
      const aiBar = h("div", { class: "ow-ai-bar rc-row", style: "flex-wrap:wrap;gap:.35rem;margin:.35rem 0 .15rem" });
      [
        ["GENERATE", "Générer"],
        ["CORRECT", "Corriger"],
        ["REFORMULATE", "Reformuler"],
        ["STRUCTURE", "Structurer"],
      ].forEach(([mode, label]) => {
        const btn = h("button", { type: "button", class: "btn btn-soft btn-sm", "data-ai-cost": "", text: label });
        btn.addEventListener("click", () => runOfferAssist(mode));
        aiBar.appendChild(btn);
      });
      if (window.HireLinkCredits) HireLinkCredits.paintCosts(aiBar);
      const contract = choice("contractType", CONTRACTS, () => { applyContractDefaults(); render(`#ow-contractType-${state.contractType.replace(/\W+/g, "_")}`); });
      const place = text("location", { maxlength: 120, placeholder: "Ville du poste : Tétouan, Casablanca, Paris…", "data-suggest": "city", autocomplete: "off" });
      const mode = choice("workMode", Object.keys(O.LABELS.workMode).map((k) => ({ value: k, label: O.LABELS.workMode[k] })), refreshErrors);
      return [
        section("Le poste", null, [
          field("title", "Intitulé du poste", jobs, { required: true, wide: true }),
          titleAi,
          field("description", "Description", h("div", { class: "ow-desc-ai" }, [aiBar, desc]), { required: true, wide: true, hint: "Assistant IA : prévisualisez puis acceptez ou refusez. Aucune invention de salaire ou d’entreprise." }),
        ]),
        h("section", { class: "ow-section" }, [
          h("h3", { text: "Type de contrat" }),
          h("p", { class: "ow-intro", text: "Les champs de l’étape suivante s’adaptent à votre choix." }),
          contract,
        ]),
        section("Lieu et organisation", null, [
          field("location", "Ville du poste", place, { required: state.workMode !== "REMOTE", hint: "Une ville, jamais un pays : le drapeau et le pays sont déduits de cette ville. En télétravail, indiquez la ville de rattachement de l’équipe.", info: "La ville sert à comparer le poste aux lieux que le candidat a indiqués. Ce n’est pas un pays." }),
          field("workMode", "Mode de travail", mode, { info: "Sur site, à distance ou hybride. Ce choix entre dans le score de correspondance avec les préférences du candidat." }),
          lockedDeptId
            ? field("departmentId", "Département",
                h("p", { class: "ow-locked-dept", text: "Rattaché automatiquement à « " + (lockedDeptName || "votre département") + " ». Vous ne pouvez pas choisir un autre département." }),
                { hint: "Ce rattachement suit le département qui vous a été assigné à l’invitation." })
            : field("departmentId", "Département", select("departmentId",
            [["", "Sans département"]].concat((ui.departments || []).map((d) => [String(d.id), d.name])),
            refreshErrors), { hint: "Gérez les départements depuis Entreprise & équipe." }),
        ]),
      ];
    }

    function applyContractDefaults() {
      if (isInternship(state)) state.salaryPeriod = "MONTH";
      else if (state.compensationType === "UNPAID") state.compensationType = "UNSPECIFIED";
      if (state.contractType === "Freelance") state.salaryPeriod = "DAY";
      else if (state.salaryPeriod === "DAY" || (state.salaryPeriod === "HOUR" && state.contractType !== "Temps partiel")) state.salaryPeriod = "MONTH";
      if (state.contractType === "CDD" && state.probationMonths === "3") state.probationMonths = "1";
      if (state.contractType === "CDI" && state.probationMonths === "1") state.probationMonths = "3";
    }

    function compensationSection() {
      const types = [{ value: "PAID", label: "Rémunéré" }];
      if (isInternship(state)) types.push({ value: "UNPAID", label: "Non rémunéré" });
      types.push({ value: "NEGOTIABLE", label: "Négociable" }, { value: "UNSPECIFIED", label: "Non précisé" });
      const kind = isInternship(state) ? "Gratification" : state.contractType === "Freelance" ? "Taux" : "Salaire";
      const children = [h("div", { class: "ow-field is-wide" }, [
        h("span", { class: "ow-label", text: "Rémunération" }),
        choice("compensationType", types, () => render("#ow-compensationType-" + state.compensationType)),
      ])];
      if (state.compensationType === "PAID") {
        const periods = isInternship(state) ? [["MONTH", "par mois"]]
          : state.contractType === "Freelance" ? [["DAY", "par jour (TJM)"], ["HOUR", "par heure"]]
            : state.contractType === "Temps partiel" ? [["HOUR", "par heure"], ["MONTH", "par mois"]]
              : [["MONTH", "par mois"], ["YEAR", "par an"]];
        const minLabel = state.contractType === "Freelance" ? "Taux journalier (TJM)" : kind + " minimum";
        children.push(
          field("salaryMin", minLabel, number("salaryMin", { min: 1, max: 10000000, placeholder: "8000" }), { required: true }),
          field("salaryMax", kind + " maximum", number("salaryMax", { min: 1, max: 10000000, placeholder: "10000" }), { hint: "Facultatif : laissez vide pour un montant fixe." }),
          field("currency", "Devise", select("currency", [["MAD", "MAD — dirham"], ["EUR", "EUR — euro"], ["USD", "USD — dollar"]])),
          field("salaryPeriod", "Période", select("salaryPeriod", periods)),
        );
        if (!isInternship(state)) {
          children.push(field("salaryBasis", "Montant", select("salaryBasis", [["GROSS", "Brut"], ["NET", "Net"]])));
        }
      }
      if (!ui.askSalaryTouched) state.askSalaryExpectation = defaultAskSalary(state);
      const ask = h("input", { type: "checkbox", id: "ow-askSalaryExpectation" });
      ask.checked = !!state.askSalaryExpectation;
      ask.addEventListener("change", () => { ui.askSalaryTouched = true; state.askSalaryExpectation = ask.checked; });
      return h("section", { class: "ow-section ow-money" }, [
        h("h3", { text: "Rémunération" }),
        h("p", { class: "ow-intro", text: isInternship(state) ? "Pour un stage, indiquez la gratification mensuelle." : "Une fourchette aide les candidats à se projeter." }),
        h("div", { class: "ow-grid" }, children),
        h("div", { class: "ow-field is-wide" }, [
          h("label", { for: "ow-askSalaryExpectation", class: "ow-switch" }, [ask, h("span", { text: "Demander ses prétentions au candidat" })]),
          h("p", { class: "ow-hint", text: "Le candidat pourra indiquer un montant indicatif, dans la même unité que l’offre (devise, brut ou net, période). Vous le verrez dans son dossier. Ça n’entre pas dans le score." }),
        ]),
      ]);
    }

    function contractSection() {
      const f = [];
      if (hasDuration(state)) {
        const label = isInternship(state) ? "Durée du stage (mois)" : state.contractType === "CDD" ? "Durée du contrat (mois)" : state.contractType === "Alternance" ? "Durée de l’alternance (mois)" : "Durée de la mission (mois)";
        f.push(field("durationMonths", label, number("durationMonths", { min: 1, max: 60, placeholder: "6" }), { required: true }));
      }
      f.push(h("div", { class: "ow-field" }, [
        h("label", { for: "ow-startAsap", class: "ow-switch" }, [
          (() => { const c = h("input", { type: "checkbox", id: "ow-startAsap" }); c.checked = state.startAsap; c.addEventListener("change", () => { state.startAsap = c.checked; render("#ow-startAsap"); }); return c; })(),
          h("span", { text: "Début dès que possible" }),
        ]),
      ]));
      if (!state.startAsap) f.push(field("startDate", "Date de début", date("startDate", { min: today() })));
      f.push(field("deadline", "Date limite de candidature", date("deadline", { min: today() }), { hint: "L’offre n’est plus affichée après cette date." }));
      if (state.contractType === "Alternance") {
        const rhythm = text("rhythm", { maxlength: 120, placeholder: "Ex. 2 semaines école / 2 semaines entreprise" });
        const presets = h("div", { class: "ow-presets" }, RHYTHMS.map((r) => {
          const b = h("button", { type: "button", class: "ow-preset", text: r });
          b.addEventListener("click", () => { state.rhythm = r; rhythm.value = r; ui.touched.add("rhythm"); refreshErrors(); });
          return b;
        }));
        const wrap = field("rhythm", "Rythme d’alternance", rhythm, { required: true, wide: true });
        wrap.insertBefore(presets, wrap.querySelector(".ow-error"));
        f.push(wrap);
      }
      if (state.contractType === "Temps partiel") {
        f.push(field("weeklyHours", "Heures par semaine", number("weeklyHours", { min: 1, max: 39, placeholder: "20" }), { required: true }));
      }
      if (hasProbation(state)) {
        const opts = [["", "Non précisée"], ["0", "Aucune"], ["1", "1 mois"], ["2", "2 mois"], ["3", "3 mois"], ["4", "4 mois"], ["6", "6 mois"]];
        f.push(field("probationMonths", "Période d’essai", select("probationMonths", opts)));
      }
      if (isInternship(state)) {
        f.push(
          h("div", { class: "ow-field" }, [h("span", { class: "ow-label", text: "Convention de stage" }), yesNo("agreementRequired", "Obligatoire", "Non exigée")]),
          h("div", { class: "ow-field" }, [h("span", { class: "ow-label", text: "Embauche possible à l’issue" }), yesNo("hiringPossible", "Oui", "Non")]),
        );
      }
      return h("section", { class: "ow-section" }, [h("h3", { text: "Durée et calendrier" }), h("div", { class: "ow-grid" }, f)]);
    }

    function benefitsSection() {
      const list = h("div", { class: "ow-benefits" });
      function paint() {
        list.replaceChildren();
        BENEFITS.concat(state.benefits.filter((b) => BENEFITS.indexOf(b) < 0)).forEach((b) => {
          const on = state.benefits.indexOf(b) >= 0;
          const btn = h("button", { type: "button", class: "ow-tag" + (on ? " is-on" : ""), "aria-pressed": on ? "true" : "false", text: b });
          btn.addEventListener("click", () => {
            state.benefits = on ? state.benefits.filter((x) => x !== b) : state.benefits.concat(b);
            paint();
            list.querySelectorAll(".ow-tag").forEach((t) => { if (t.textContent === b) t.focus(); });
          });
          list.appendChild(btn);
        });
      }
      paint();
      const extra = h("input", { type: "text", class: "ow-extra", maxlength: 60, id: "ow-benefit-extra", placeholder: "Autre avantage (Entrée pour ajouter)", "aria-label": "Ajouter un autre avantage" });
      extra.addEventListener("keydown", (e) => {
        if (e.key !== "Enter") return;
        e.preventDefault();
        const v = extra.value.replace(/[<>,;]/g, "").trim();
        if (v && state.benefits.indexOf(v) < 0 && state.benefits.join(", ").length + v.length < 380) state.benefits.push(v);
        extra.value = "";
        paint();
      });
      return h("section", { class: "ow-section" }, [h("h3", { text: "Avantages" }), h("p", { class: "ow-intro", text: "Facultatif : ce qui rend le poste attractif." }), list, extra]);
    }

    function stepConditions() {
      return [compensationSection(), contractSection(), benefitsSection()];
    }

    function stepProfil() {
      const picker = h("div", { id: "ow-requiredSkills" });
      const exp = select("experienceLevel", [["", "Non précisé"]].concat(Object.keys(O.LABELS.experience).map((k) => [k, O.LABELS.experience[k]])));
      const edu = select("educationLevel", [["", "Non précisé"]].concat(Object.keys(O.LABELS.education).map((k) => [k, O.LABELS.education[k]])));
      const skills = h("div", { class: "ow-field is-wide", "data-field": "requiredSkills" }, [
        h("label", { for: "ow-requiredSkills" }, [
          document.createTextNode("Compétences et langues demandées"),
          infoMark("ow-requiredSkills", "Compétences et langues demandées", "Compétences indispensables. Elles pèsent le plus dans le score (45 sur 100 au départ). Les langues saisies ici sont notées à part."),
        ]),
        picker,
        h("p", { class: "ow-error", role: "alert" }),
      ]);
      skills.querySelector("label").append(h("span", { class: "ow-req", "aria-hidden": "true", text: " *" }));
      const nicePicker = h("div", { id: "ow-niceToHaveSkills" });
      const nice = h("div", { class: "ow-field is-wide", "data-field": "niceToHaveSkills" }, [
        h("label", { for: "ow-niceToHaveSkills" }, [
          document.createTextNode("Compétences appréciées (facultatif)"),
          infoMark("ow-niceToHaveSkills", "Compétences appréciées", "Utiles, pas obligatoires. Poids de départ 10 sur 100. Si vous n’en indiquez aucune, cette ligne ne compte pas et les autres critères sont répartis sur 100."),
        ]),
        nicePicker,
        h("p", { class: "ow-hint", text: "Un plus, pas un prérequis : elles pèsent moins que les compétences demandées dans le score de compatibilité." }),
      ]);
      queueMicrotask(() => {
        ui.skills = global.HireLinkSkills.mount(picker, {
          value: state.requiredSkills,
          onChange: (csv) => { state.requiredSkills = csv; ui.touched.add("requiredSkills"); refreshErrors(); },
        });
        global.HireLinkSkills.mount(nicePicker, {
          value: state.niceToHaveSkills,
          onChange: (csv) => { state.niceToHaveSkills = csv; },
        });
      });
      return [
        h("section", { class: "ow-section" }, [h("h3", { text: "Compétences" }), h("div", { class: "ow-grid" }, [skills, nice])]),
        section("Profil", null, [
          field("experienceLevel", "Niveau d’expérience", exp, { info: "Niveau attendu pour le poste. Exemple : Junior pour un premier emploi, Confirmé pour plusieurs années de pratique. Comparé au niveau indiqué dans le profil du candidat. Poids de départ 15 sur 100." }),
          field("educationLevel", "Niveau d’études", edu),
          field("positions", "Nombre de postes", number("positions", { min: 1, max: 500 })),
        ]),
        questionsSection(),
      ];
    }

    function questionsSection() {
      const locked = !!(editId && existing && existing.published);
      const box = h("div", { class: "ow-q-list", id: "ow-q-list" });
      function paint() {
        box.replaceChildren();
        (state.questions || []).forEach((q, i) => {
          const card = h("div", { class: "ow-q-card", "data-field": "q" + i });
          const title = h("input", { type: "text", class: "input", maxlength: "200", id: "ow-q-" + i, placeholder: "Ex. Avez-vous le permis ?", "aria-label": "Libellé de la question " + (i + 1) });
          title.value = q.question || "";
          title.disabled = locked;
          title.addEventListener("input", () => { q.question = title.value; ui.touched.add("q" + i); refreshErrors(); });
          const choices = h("div", { class: "ow-q-choices" });
          (q.choices || []).forEach((c, j) => {
            const row = h("div", { class: "ow-q-choice" });
            const inp = h("input", { type: "text", class: "input", maxlength: "120", placeholder: j === 0 ? "Ex. Oui" : "Ex. Non", "aria-label": "Choix " + (j + 1) + " de la question " + (i + 1) });
            inp.value = c || "";
            inp.disabled = locked;
            inp.addEventListener("input", () => { q.choices[j] = inp.value; ui.touched.add("q" + i + "c"); refreshErrors(); });
            row.append(inp);
            if (!locked) {
              const rm = h("button", { type: "button", class: "btn btn-ghost", text: "Retirer" });
              rm.addEventListener("click", () => { q.choices.splice(j, 1); paint(); refreshErrors(); });
              row.append(rm);
            }
            choices.append(row);
          });
          const err = h("p", { class: "ow-error", role: "alert" });
          const actions = h("div", { class: "ow-q-actions" });
          if (!locked) {
            const addC = h("button", { type: "button", class: "btn btn-soft", text: "Ajouter un choix" });
            addC.addEventListener("click", () => {
              if ((q.choices || []).length >= 10) return;
              q.choices = (q.choices || []).concat([""]);
              paint();
            });
            const up = h("button", { type: "button", class: "btn btn-ghost", text: "↑", "aria-label": "Monter la question" });
            up.disabled = i === 0;
            up.addEventListener("click", () => {
              const arr = state.questions;
              if (i === 0) return;
              const tmp = arr[i - 1]; arr[i - 1] = arr[i]; arr[i] = tmp;
              paint();
            });
            const down = h("button", { type: "button", class: "btn btn-ghost", text: "↓", "aria-label": "Descendre la question" });
            down.disabled = i === state.questions.length - 1;
            down.addEventListener("click", () => {
              const arr = state.questions;
              if (i === arr.length - 1) return;
              const tmp = arr[i + 1]; arr[i + 1] = arr[i]; arr[i] = tmp;
              paint();
            });
            const del = h("button", { type: "button", class: "btn btn-ghost", text: "Supprimer la question" });
            del.addEventListener("click", () => { state.questions.splice(i, 1); paint(); refreshErrors(); });
            actions.append(addC, up, down, del);
          }
          card.append(
            h("p", { class: "ow-q-n", text: "Question " + (i + 1) }),
            h("div", { class: "ow-field is-wide" }, [h("label", { for: "ow-q-" + i, text: "Question" }), title]),
            h("div", { class: "ow-field is-wide", "data-field": "q" + i + "c" }, [h("span", { class: "ow-label", text: "Choix" }), choices, err]),
            actions
          );
          box.append(card);
        });
      }
      paint();
      const add = locked ? null : h("button", { type: "button", class: "btn btn-soft", id: "ow-add-question", text: "Ajouter une question" });
      if (add) add.addEventListener("click", () => {
        if ((state.questions || []).length >= 15) return;
        state.questions = (state.questions || []).concat([{ question: "", choices: ["", ""] }]);
        paint();
        const last = box.querySelector(".ow-q-card:last-child input");
        if (last) last.focus();
      });
      const intro = locked
        ? "Ces questions ne peuvent plus être modifiées une fois l’offre publiée. Les candidats les voient uniquement pour cette offre."
        : "Questions posées au candidat lorsqu’il postule à cette offre seulement. Chaque question propose des choix que vous saisissez. Le candidat doit y répondre pour envoyer sa candidature.";
      return h("section", { class: "ow-section", id: "ow-questions" }, [
        h("h3", { text: "Questions au candidat" }),
        h("p", { class: "ow-intro", text: intro }),
        box,
        add,
      ]);
    }

    function previewOffer() {
      // Le bouclier de l'aperçu doit refléter l'état réel : la fiche publique ne l'affiche que si le serveur a vérifié l'entreprise.
      const org = window.HireLinkApp && HireLinkApp.getOrg ? HireLinkApp.getOrg() : null;
      const verified = existing && typeof existing.companyVerified === "boolean"
        ? existing.companyVerified
        : !org || org.verified !== false;
      return Object.assign({ id: editId || 0, companyName: existing && existing.companyName || "Votre entreprise", companyLogo: existing && existing.companyLogo, companyVerified: verified }, toRequest(state));
    }

    function stepPipeline() {
      const host = h("div", { class: "ow-pipeline", id: "ow-pipeline" });
      if (global.HireLinkStageEditor && state.pipeline) {
        const ed = global.HireLinkStageEditor;
        ed.mount(host, {
          stages: state.pipeline,
          ops: ed.localOps(() => state.pipeline),
          onChange: (next) => { state.pipeline = next; },
        });
      } else {
        host.append(h("p", { class: "ow-hint", text: "Chargement des étapes…" }));
      }
      return [
        h("section", { class: "ow-section" }, [
          h("h3", { text: "Pipeline de candidature" }),
          h("p", { class: "ow-intro", text: "Les étapes que suivront les candidatures de cette offre, dans l’ordre. Ajoutez celles propres au poste (test technique, étude de cas…) : chacune devient une colonne de votre Kanban et une étape du suivi du candidat." }),
          host,
          h("p", { class: "ow-hint", text: "Rien n’est enregistré avant « Créer l’offre ». Vous pourrez encore modifier ces étapes ensuite, depuis Pipeline → Étapes." }),
        ]),
      ];
    }

    function stepPublication() {
      const pub = h("input", { type: "checkbox", id: "ow-published" });
      pub.checked = state.published;
      pub.addEventListener("change", () => { state.published = pub.checked; });
      const offer = previewOffer();
      return [
        h("section", { class: "ow-section" }, [
          h("h3", { text: "Aperçu de votre offre" }),
          h("p", { class: "ow-intro", text: "Voici comment les candidats la verront dans la liste." }),
          O.card(offer, { href: () => "#", onOpen: () => {} }),
          O.facts(offer),
        ]),
        section("Publication", null, [
          h("div", { class: "ow-field is-wide" }, [
            h("label", { for: "ow-published", class: "ow-switch" }, [pub, h("span", { text: "Publier immédiatement" })]),
            h("p", { class: "ow-hint", text: "Vous pouvez publier dès maintenant si votre profil professionnel est complet. Tant que l’entreprise n’est pas vérifiée, l’offre porte la mention « Entreprise non vérifiée » ; le badge « Entreprise vérifiée » s’obtient après validation du dossier de vérification." }),
            h("p", { class: "ow-hint", text: "Sans profil professionnel complet, l’enregistrement avec publication est refusé : complétez-le dans Mon parcours, ou décochez « Publier immédiatement » pour garder un brouillon." }),
          ]),
          h("p", { class: "ow-hint", text: "Publier ne promet aucun délai de réponse au candidat. HireLink observe vos premières réponses réelles et affiche un badge lorsqu’elles sont rapides." }),
        ]),
      ];
    }

    // ----- cadre ----------------------------------------------------------------

    function render(focusSelector) {
      const build = (editId ? [stepPoste, stepConditions, stepProfil, stepPublication] : [stepPoste, stepConditions, stepProfil, stepPipeline, stepPublication])[ui.step];
      const body = h("div", { class: "ow-body" }, h("div", { class: "ow-panel" }, build()));
      const last = ui.step === STEPS_NOW.length - 1;
      const next = h("button", { type: "button", class: "btn btn-primary", id: "ow-next", text: ui.submitting ? "Enregistrement…" : last ? (editId ? "Enregistrer les modifications" : "Créer l’offre") : "Continuer" });
      if (ui.submitting) next.disabled = true;
      next.addEventListener("click", () => (last ? submit() : go(ui.step + 1)));
      const back = ui.step > 0 ? h("button", { type: "button", class: "btn btn-soft", text: "Retour" }) : null;
      if (back) back.addEventListener("click", () => go(ui.step - 1, true));
      const cancel = h("button", { type: "button", class: "btn btn-ghost", text: "Annuler" });
      cancel.addEventListener("click", close);

      const steps = h("ol", { class: "ow-steps" }, STEPS_NOW.map((label, i) => {
        const li = h("li", { class: i < ui.step ? "is-done" : i === ui.step ? "is-current" : "", "aria-current": i === ui.step ? "step" : null }, [h("span", { class: "ow-step-n", text: i < ui.step ? "✓" : String(i + 1) }), h("span", { text: label })]);
        return li;
      }));
      const card = h("div", { class: "ow-card", role: "dialog", "aria-modal": "true", "aria-labelledby": "ow-title-h" }, [
        h("header", { class: "ow-top" }, [h("h2", { id: "ow-title-h", text: editId ? "Modifier l’offre" : "Nouvelle offre" }), steps]),
        ui.error ? h("div", { class: "ow-alert", role: "alert", text: ui.error }) : null,
        body,
        h("footer", { class: "ow-foot" }, [cancel, h("div", { class: "ow-foot-actions" }, [back, next])]),
      ]);
      overlay.replaceChildren(card);
      overlay.onmousedown = (e) => { if (e.target === overlay) close(); };
      if (global.HireLinkSuggest) global.HireLinkSuggest.boot();
      refreshErrors();
      const target = focusSelector && overlay.querySelector(focusSelector);
      if (target) target.focus();
    }

    function go(step, backwards) {
      if (!backwards) {
        const errs = validate(ui.step, state);
        const keys = Object.keys(errs);
        if (keys.length) {
          keys.forEach((k) => ui.touched.add(k));
          refreshErrors();
          const first = overlay.querySelector('[data-field="' + keys[0] + '"] input, [data-field="' + keys[0] + '"] select, [data-field="' + keys[0] + '"] textarea');
          if (first) first.focus();
          return;
        }
      }
      ui.step = step;
      ui.error = "";
      render();
      overlay.querySelector(".ow-body").scrollTop = 0;
    }

    async function submit() {
      for (let i = 0; i < STEPS_NOW.length - 1; i++) {
        if (Object.keys(validate(i, state)).length) { ui.step = i; go(i); return; }
      }
      ui.submitting = true;
      render();
      try {
        const lang = await HireLinkAPI.api("/ai/language-check", { method: "POST", body: { title: state.title, description: state.description } });
        if (lang.flagged) {
          const list = document.createElement("ul");
          (lang.suggestions || []).forEach((x) => list.appendChild(h("li", { text: x })));
          const cont = await HireLink.openModal({ title: "Formulation à revoir", description: lang.summary, bodyHtml: list.outerHTML, confirmLabel: "Publier quand même", cancelLabel: "Corriger", large: true });
          if (!cont) { ui.submitting = false; ui.step = 0; render(); return; }
        }
        const reqBody = toRequest(state);
        if (editId) delete reqBody.pipelineStages;
        await HireLinkAPI.api(editId ? "/offers/" + editId : "/offers", { method: editId ? "PUT" : "POST", body: reqBody });
        close();
        const celebrated = state.published && !editId && Mascotte.celebrate({ cle: "premiere-offre", title: "Votre première offre est en ligne !", description: "Les candidats peuvent désormais postuler." });
        if (!celebrated) {
          HireLink.toast(
            editId ? "Offre mise à jour" : "Offre créée",
            state.published ? "Publiée" : "Brouillon",
            "ok"
          );
        }
        if (typeof onDone === "function") onDone();
      } catch (err) {
        ui.submitting = false;
        ui.error = err.message;
        render();
      }
    }

    render();
    const first = overlay.querySelector(".ow-card input, .ow-card textarea, .ow-card select");
    if (first) first.focus();
  }

  global.HireLinkOfferWizard = { start: start, edit: (offer, onDone) => start(onDone, offer) };
})(window);
