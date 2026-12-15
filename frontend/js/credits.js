/**
 * Crédits IA : ce que coûte chaque action, ce qui reste, et ce que la formule suivante apporte.
 * Le solde vient toujours du serveur (/ai/credits) — jamais d'un compteur local.
 */
(function (global) {
  const FEATURES = {
    "cv-summary": "Synthèse de CV",
    "cv-extract": "Lecture / extraction de CV",
    "refusal-draft": "Brouillon de refus",
    "profile-rewrite": "Réécriture de profil",
    "match-explain": "Explication du matching",
    "score-explain": "Explication du score",
    "language-check": "Relecture de l’offre",
    "offer-assist": "Assistant description d’offre",
  };

  /** Repli si le catalogue n'est pas joignable : le palier payant de chaque espace (libellés Vague 2). */
  const NEXT_PLAN = { RECRUTEUR: "HireLink Pro · 299 MAD / mois", CANDIDAT: "Pro · 49 MAD / mois" };

  function plansHrefFor(role) {
    const file = (location.pathname.split("/").pop() || "").split("?")[0];
    const back = /^[\w.-]+\.html$/.test(file) ? "&back=" + encodeURIComponent(file) : "";
    if (role === "CANDIDAT") return "../checkout.html?plan=candidate" + back;
    if (role === "RECRUTEUR") return "../checkout.html?plan=recruiter" + back;
    return "admin.html#plans";
  }

  let status = null;
  let plans = null;
  let pending = null;
  let chip = null;
  let panel = null;
  let shown = 0; // valeur affichée par l'anneau, animée vers le solde réel

  function esc(s) {
    return String(s == null ? "" : s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
  }

  function label(feature) {
    return FEATURES[feature] || feature;
  }

  function cost() {
    return status && status.costPerAction != null ? status.costPerAction : 1;
  }

  function load(force) {
    if (status && !force) return Promise.resolve(status);
    if (pending && !force) return pending;
    pending = global.HireLinkAPI.api("/ai/credits")
      .then(function (c) { pending = null; status = c; paint(); return c; })
      .catch(function () { pending = null; return null; });
    loadPlans();
    return pending;
  }

  /** Prix et plafond du catalogue administrable — la comparaison gratuit/payant ne doit pas être un texte figé. */
  function loadPlans() {
    if (plans) return Promise.resolve(plans);
    // Expert et administrateur n'ont aucune formule à acheter : le catalogue leur répond 403.
    const role = roleNow();
    if (role === "FORMATEUR" || role === "ADMINISTRATEUR") return Promise.resolve(plans = []);
    return global.HireLinkAPI.api("/billing/plans")
      .then(function (rows) {
        plans = rows || [];
        // Prix affichés sur les cartes de formule : ceux du catalogue (modifiables dans l'administration).
        plans.forEach(function (p) {
          document.querySelectorAll('[data-plan-price="' + String(p.code || "").toUpperCase() + '"]').forEach(function (el) {
            if (Number(p.monthlyMad) > 0) el.textContent = String(p.monthlyMad);
          });
        });
        return plans;
      })
      .catch(function () { return []; });
  }

  /** Le palier payant de la même audience, avec son prix et son plafond réels. */
  function nextPlan() {
    const audience = roleNow() === "CANDIDAT" ? "CANDIDAT" : "RECRUTEUR";
    const up = (plans || [])
      .filter(function (p) { return p.audience === audience && Number(p.monthlyMad) > 0 && (!status || p.code !== status.plan); })
      .sort(function (a, b) { return Number(a.monthlyMad) - Number(b.monthlyMad); })[0];
    if (!up) return NEXT_PLAN[audience === "CANDIDAT" ? "CANDIDAT" : "RECRUTEUR"];
    if (audience === "RECRUTEUR") return up.label + " · " + up.monthlyMad + " MAD / mois · 5 crédits / semaine + " + up.credits + " crédits bonus / mois";
    return up.label + " · " + up.monthlyMad + " MAD / mois · " + up.credits + " crédits / mois";
  }

  /** Après une action IA : on resynchronise et l'anneau montre la baisse. */
  function spend() {
    return load(true);
  }

  function blocked() {
    if (!status) return false;
    return status.allowed === false || status.remaining < cost();
  }

  /* ------------------------------------------------------------------ compteur */

  function pct(value) {
    if (!status || !status.limit) return 0;
    return Math.max(0, Math.min(100, (value / status.limit) * 100));
  }

  function applyValue(value) {
    if (!chip) return;
    chip.style.setProperty("--p", String(pct(value)));
    const num = chip.querySelector(".rc-credits-num");
    if (num) num.textContent = String(Math.round(value));
  }

  function reduceMotion() {
    try {
      return window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    } catch (_) {
      return false;
    }
  }

  function tween(target) {
    const from = shown;
    // onglet caché / reduced-motion : valeur finale sans animation
    if (document.hidden || from === target || reduceMotion()) {
      shown = target;
      applyValue(target);
      return;
    }
    const start = performance.now();
    const step = function (now) {
      const k = Math.min(1, (now - start) / 650);
      const eased = 1 - Math.pow(1 - k, 3);
      shown = from + (target - from) * eased;
      applyValue(shown);
      if (k < 1) requestAnimationFrame(step);
      else { shown = target; applyValue(target); }
    };
    requestAnimationFrame(step);
  }

  function paint() {
    if (!chip || !status) return;
    // Formule sans crédits IA (Essentiel) : pas d’alerte « épuisé », seulement l’information.
    const none = Number(status.limit) <= 0;
    const low = !none && status.remaining <= 1;
    chip.classList.toggle("is-low", low);
    chip.classList.toggle("is-out", !none && !status.allowed);
    chip.title = none ? "Formule " + status.planLabel + " · IA non incluse" : summary();
    const lim = chip.querySelector(".rc-credits-limit");
    if (lim) lim.textContent = "/ " + status.limit;
    tween(status.remaining);
    if (panel && panel.classList.contains("is-open")) panel.innerHTML = panelHtml();
  }

  /** HireLink Pro : crédits de la semaine + bonus du mois (renvoyés par /ai/credits). */
  function weeklyLine(s) {
    if (!s || s.weeklyAllowance == null) return "";
    return s.weeklyRemaining + " / " + s.weeklyAllowance + " crédits cette semaine · " +
      s.bonusRemaining + " / " + s.monthlyBonus + " crédits bonus ce mois";
  }

  function summary() {
    if (!status) return "Crédits IA";
    if (status.weeklyAllowance != null) return "Formule " + status.planLabel + " · " + weeklyLine(status);
    const paid = status.monthlyMad > 0;
    return (
      "Formule " + status.planLabel + (paid ? " (" + status.monthlyMad + " MAD / mois)" : " (gratuite)") +
      " · " + status.remaining + " crédit" + (status.remaining > 1 ? "s" : "") + " restant" + (status.remaining > 1 ? "s" : "") +
      " sur " + status.limit + " ce mois"
    );
  }

  function panelHtml() {
    const s = status;
    if (!s) return "<p>Crédits IA indisponibles.</p>";
    const rows = (s.byFeature || []).slice(0, 6).map(function (f) {
      return '<li><span>' + esc(label(f.feature)) + '</span><b>' + f.actions +
        " action" + (f.actions > 1 ? "s" : "") + " · " + f.credits + " crédit" + (f.credits > 1 ? "s" : "") + '</b></li>';
    }).join("");
    const history = s.used
      ? '<h4>Ce mois-ci</h4><ul class="rc-credits-list">' + rows + "</ul>"
      : "<h4>Ce mois-ci</h4><p>Rien n’a encore été consommé.</p>";
    const upsell = s.allowed ? "" :
      '<p class="rc-credits-warn">Plus de crédit avant le rechargement, dans ' + s.daysToReset +
      " jour" + (s.daysToReset > 1 ? "s" : "") + ".</p>";
    const free = !s.monthlyMad;
    return (
      "<h3>" + esc(s.planLabel) + (s.monthlyMad > 0 ? " · " + s.monthlyMad + " MAD / mois" : " · gratuite") + "</h3>" +
      '<p class="rc-credits-balance"><b>' + s.remaining + "</b> / " + s.limit + " crédits restants</p>" +
      (s.weeklyAllowance != null
        ? "<p>" + esc(weeklyLine(s)) + ". Les crédits de la semaine sont utilisés en premier ; ils repartent chaque lundi" +
          (s.daysToWeeklyReset != null ? " (dans " + s.daysToWeeklyReset + " jour" + (s.daysToWeeklyReset > 1 ? "s" : "") + ")" : "") + ".</p>"
        : "") +
      "<p>" + s.costPerAction + " crédit par action IA réussie. Une action qui échoue n’est jamais débitée.</p>" +
      history + upsell +
      (free || !s.allowed ? '<p class="rc-credits-next">Formule suivante : ' + esc(nextPlan()) + "</p>" : "") +
      '<a class="btn btn-soft btn-sm" href="" data-credits-plans>Voir les formules</a>'
    );
  }

  function mountMeter(host) {
    if (!host || chip) return;
    chip = document.createElement("button");
    chip.type = "button";
    chip.id = "rc-credits";
    chip.className = "rc-credits";
    chip.setAttribute("aria-haspopup", "true");
    chip.innerHTML =
      '<span class="rc-credits-ring"></span>' +
      '<span class="rc-credits-num">0</span>' +
      '<span class="rc-credits-limit">/ —</span>';
    host.insertBefore(chip, host.firstChild);
    panel = document.createElement("div");
    panel.className = "rc-credits-panel";
    panel.hidden = true;
    host.appendChild(panel);

    chip.addEventListener("click", function (e) {
      e.stopPropagation();
      const open = !panel.hidden;
      panel.hidden = open;
      chip.classList.toggle("is-open", open);
      if (!open) { panel.innerHTML = panelHtml(); wirePanel(); }
    });
    document.addEventListener("click", function () { panel.hidden = true; chip.classList.remove("is-open"); });
    document.addEventListener("keydown", function (e) { if (e.key === "Escape") { panel.hidden = true; chip.classList.remove("is-open"); } });
    load();
  }

  function wirePanel() {
    const link = panel.querySelector("[data-credits-plans]");
    if (!link) return;
    link.href = plansHrefFor(roleNow());
  }

  /* ------------------------------------------------------------------ appels */

  /** Étiquette de prix réutilisable pour les boutons construits en JavaScript. */
  function costNote() {
    const tag = document.createElement("small");
    tag.className = "rc-ai-cost";
    const c = cost();
    tag.textContent = c + " crédit" + (c > 1 ? "s" : "");
    return tag;
  }

  /** Variante gratuite : le bouton annonce « Gratuit » au lieu d'un prix. */
  function freeNote() {
    const tag = document.createElement("small");
    tag.className = "rc-ai-cost rc-ai-free";
    tag.textContent = "Gratuit";
    return tag;
  }

  /**
   * Les boutons qui déclenchent une action IA portent data-ai-cost : on y inscrit le prix réel.
   * Un bouton sans crédit disponible est neutralisé avec l'accès aux formules, pas désactivé en silence.
   */
  function paintCosts(root) {
    const scope = root || document;
    return load().then(function () {
      scope.querySelectorAll("[data-ai-cost], [data-ai-free]").forEach(function (btn) {
        if (!status || btn.querySelector(".rc-ai-cost")) return;
        btn.appendChild(btn.hasAttribute("data-ai-free") ? freeNote() : costNote());
      });
    });
  }

  function roleNow() {
    const attr = document.body.getAttribute("data-role");
    if (attr && attr !== "ANY") return attr;
    return (global.HireLinkAPI.getSession() || {}).role || "";
  }

  /** Ouvre une suggestion non bloquante (ou modal légère) sur 402. Renvoie true si c'était un 402. */
  function guard(err) {
    if (!err || err.status !== 402) return false;
    load(true);
    const s = status || {};
    const role = roleNow();
    // L’espace expert n’a pas de formule IA à vendre : aucun renvoi vers un plan recruteur.
    if (role === "FORMATEUR") {
      const limit = Number(s.limit || 0);
      global.HireLink.openModal({
        title: "Crédits IA épuisés ce mois",
        description: err.message || "",
        bodyHtml: limit > 0
          ? "<p>Votre espace expert dispose de " + limit + " crédits IA par mois. Le compteur repart dans " +
              (s.daysToReset || 30) + " jours.</p><p>Les justificatifs, packs et séances restent disponibles.</p>"
          : "<p>L’espace expert n’inclut pas d’action IA dans sa formule actuelle.</p>" +
              "<p>Les justificatifs, packs et séances restent disponibles.</p>",
        confirmLabel: "Compris",
        cancelLabel: "Fermer",
      });
      return true;
    }
    const next = nextPlan();
    const growthRole = role === "CANDIDAT" ? "candidate" : "recruiter";
    // Formule sans crédits IA (Essentiel) : l’IA n’est pas incluse, elle n’est pas « épuisée ».
    if (s.limit != null && Number(s.limit) <= 0) {
      if (global.HireLink) {
        HireLink.toast("IA non incluse dans votre formule", "Pour utiliser l’IA : " + next + ".", "info");
      }
      return true;
    }
    if (global.HireLinkGrowth && HireLinkGrowth.maybeSuggest) {
      HireLinkGrowth.maybeSuggest({ aiExhausted: true, aiLimit: s.limit, role: role });
      if (global.HireLink) {
        HireLink.toast(
          "Crédits IA épuisés",
          "Les candidatures et entretiens restent disponibles. " + next + " relève le plafond.",
          "warn"
        );
      }
      return true;
    }
    if (global.HireLinkGrowth && HireLinkGrowth.showNudge) {
      HireLinkGrowth.showNudge({
        reason: "ai_credits_exhausted",
        role: growthRole,
        title: "Crédits IA épuisés ce mois",
        body: "Le compteur repart dans " + (s.daysToReset || 30) + " jours. " + next,
        cta: "Voir les formules",
      });
      return true;
    }
    global.HireLink.openModal({
      title: "Crédits IA épuisés pour ce mois",
      description: err.message || "",
      bodyHtml:
        "<p>Chaque action IA réussie consomme 1 crédit. Le compteur repart le 1er du mois, dans " +
        (s.daysToReset || 30) + " jours.</p>" +
        "<p>" + esc(next) + " relève le plafond sans attendre.</p>" +
        "<p>Les candidatures et entretiens restent disponibles.</p>",
      confirmLabel: "Voir les formules",
      cancelLabel: "Plus tard",
      onConfirm: function () {
        location.href = plansHrefFor(role);
        return false;
      },
    });
    return true;
  }

  /** Avant de lancer une action : vrai si le crédit est là, sinon la passerelle s'ouvre et ça retourne faux. */
  function preflight() {
    if (!blocked()) return true;
    const s = status || {};
    guard({
      status: 402,
      message: "Il vous reste " + (s.remaining != null ? s.remaining : 0) + " crédit" + (s.remaining > 1 ? "s" : "") +
        " sur " + (s.limit || 0) + " ce mois.",
    });
    return false;
  }

  /**
   * Une action IA de bout en bout : prévol, appel, resynchronisation du solde, passerelle sur 402.
   * opts.timeoutMs : délais longs (synthèse CV) — défaut API 20s trop court pour le LLM.
   */
  function run(endpoint, body, opts) {
    if (!preflight()) {
      return Promise.reject(Object.assign(new Error("Crédits IA épuisés pour ce mois"), { handled: true }));
    }
    const timeoutMs = opts && opts.timeoutMs != null ? opts.timeoutMs : 60000;
    return global.HireLinkAPI.api(endpoint, { method: "POST", body: body || {}, timeoutMs: timeoutMs }).then(function (data) {
      if (data && data.success === false) {
        spend();
        const err = Object.assign(new Error(data.message || "Analyse IA non aboutie. Aucun crédit débité."), {
          degraded: true,
          data: data,
        });
        throw err;
      }
      spend();
      return data;
    }, function (err) {
      if (err && (err.name === "AbortError" || /abort/i.test(String(err.message || "")))) {
        err.message = "Délai dépassé : l’analyse n’a pas répondu à temps. Vérifiez le solde — un échec ne doit pas débiter.";
      }
      if (guard(err)) err.handled = true;
      throw err;
    });
  }

  /* ------------------------------------------------------ validation explicite d’une proposition (T3) */

  // Marqueur interne : « Régénérer » ferme la fenêtre avec cette valeur pour relancer l’appel.
  const REGENERATE = "__regenerate__";

  function reviewFieldsHtml(fields) {
    return '<p class="rc-review-note">Rien n’est écrit dans le formulaire tant que vous n’avez pas cliqué « Accepter ». '
      + "Le texte proposé reste modifiable ici.</p>"
      + fields.map(function (f, i) {
        const id = "rc-review-" + i;
        const label = f.label ? '<label class="rc-review-label" for="' + id + '">' + esc(f.label) + "</label>" : "";
        const limit = f.maxlength ? ' maxlength="' + Number(f.maxlength) + '"' : "";
        const control = Number(f.rows) > 1
          ? '<textarea id="' + id + '" class="input rc-review-control" rows="' + Number(f.rows) + '"' + limit + "></textarea>"
          : '<input id="' + id + '" class="input rc-review-control" type="text"' + limit + " />";
        return '<div class="rc-review-field">' + label + control + "</div>";
      }).join("");
  }

  function readReviewFields(fields) {
    return fields.map(function (f, i) {
      const el = document.getElementById("rc-review-" + i);
      return el ? el.value : String(f.value == null ? "" : f.value);
    });
  }

  /**
   * T3 : une proposition IA passe toujours par Accepter / Refuser / Régénérer, avec son coût affiché.
   * opts.fetch() renvoie les champs proposés [{ label, value, rows, maxlength }] ; opts.onAccept(valeurs)
   * les écrit dans le formulaire. « Refuser » ne touche à rien : la rédaction d’origine est conservée.
   * opts.host : panneau déjà ouvert (tiroir du pipeline) — l’aperçu s’y installe au lieu d’une fenêtre.
   */
  function review(opts) {
    if (opts.host) return reviewIn(opts.host, opts);
    function step() {
      return Promise.resolve().then(opts.fetch).then(function (fields) {
        const list = fields || [];
        return global.HireLink.openModal({
          title: opts.title || "Proposition IA",
          description: opts.description || "Accepter applique le texte · Refuser garde votre rédaction.",
          bodyHtml: reviewFieldsHtml(list),
          confirmLabel: "Accepter",
          cancelLabel: "Refuser",
          large: list.some(function (f) { return Number(f.rows) > 3; }),
          zIndex: 9400,
          beforeConfirm: function () {
            opts.onAccept(readReviewFields(list));
            return true;
          },
          onReady: function (api) {
            list.forEach(function (f, i) {
              const el = document.getElementById("rc-review-" + i);
              if (el) el.value = f.value == null ? "" : String(f.value);
            });
            if (opts.regenerate === false) return;
            const actions = api.root.querySelector(".modal-actions");
            if (!actions) return;
            const btn = document.createElement("button");
            btn.type = "button";
            btn.className = "btn btn-ghost btn-sm";
            btn.textContent = "Régénérer";
            btn.appendChild(costNote());
            btn.addEventListener("click", function () {
              if (!preflight()) return;
              global.HireLink.closeModal(REGENERATE);
            });
            actions.insertBefore(btn, api.getConfirmButton());
          },
        }).then(function (choice) {
          if (choice === REGENERATE) return step();
          return choice === true;
        });
      });
    }
    return step();
  }

  /** Même contrat, sans fenêtre : pour une proposition demandée dans un panneau déjà ouvert. */
  function reviewIn(host, opts) {
    function paint(text) {
      host.hidden = false;
      host.innerHTML = "";
      const box = document.createElement("div");
      box.className = "rc-review rc-review--inline";
      const note = document.createElement("p");
      note.className = "rc-review-note";
      note.textContent = "Proposition IA — votre message reste intact tant que vous n’avez pas cliqué « Accepter ».";
      const body = document.createElement("p");
      body.className = "rc-review-text";
      body.textContent = text;
      const row = document.createElement("div");
      row.className = "rc-review-actions";
      const accept = document.createElement("button");
      accept.type = "button";
      accept.className = "btn btn-primary btn-sm";
      accept.textContent = "Accepter";
      accept.addEventListener("click", function () {
        opts.onAccept(body.textContent);
        clear();
      });
      const regen = document.createElement("button");
      regen.type = "button";
      regen.className = "btn btn-ghost btn-sm";
      regen.textContent = "Régénérer";
      regen.appendChild(costNote());
      regen.addEventListener("click", function () { ask(); });
      if (opts.regenerate === false) regen.hidden = true;
      const refuse = document.createElement("button");
      refuse.type = "button";
      refuse.className = "btn btn-ghost btn-sm";
      refuse.textContent = "Refuser";
      refuse.addEventListener("click", function () {
        clear();
        if (opts.onRefuse) opts.onRefuse();
      });
      row.append(accept, regen, refuse);
      box.append(note, body, row);
      host.appendChild(box);
    }
    function clear() {
      host.innerHTML = "";
      host.hidden = true;
    }
    function ask() {
      return Promise.resolve()
        .then(opts.fetch)
        .then(function (text) { paint(String(text == null ? "" : text)); })
        .catch(function (err) {
          clear();
          throw err;
        });
    }
    return ask();
  }

  global.HireLinkCredits = {
    load: load,
    spend: spend,
    run: run,
    review: review,
    status: function () { return status; },
    cost: cost,
    blocked: blocked,
    label: label,
    mountMeter: mountMeter,
    paintCosts: paintCosts,
    costNote: costNote,
    guard: guard,
    preflight: preflight,
  };
})(window);
