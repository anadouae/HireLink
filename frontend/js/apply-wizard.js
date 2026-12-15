/**
 * Parcours candidature : Offre (lecture) → CV → Lettre → Votre situation → Questions (si l'offre en a) → Envoi.
 * Pas de choix du type de contrat, ni des compétences, ni du mode de travail / mobilité déjà fixés par l'offre.
 */
(function (global) {
  const STEPS = [
    { id: "offer", label: "Offre" },
    { id: "cv", label: "CV" },
    { id: "letter", label: "Lettre" },
    { id: "avail", label: "Votre situation" },
    { id: "review", label: "Envoi" },
  ];

  function stepsOf(state) {
    const base = STEPS.slice();
    if (state && state.questions && state.questions.length) {
      const review = base.pop();
      base.push({ id: "questions", label: "Questions" });
      base.push(review);
    }
    return base;
  }
  function stepId(state) {
    const steps = stepsOf(state);
    return (steps[state.step] || steps[0]).id;
  }
  function profileAvailability(profile) {
    const a = profile && profile.availability ? String(profile.availability).trim() : "";
    if (!a) return null;
    if (/^imm[eé]diat(?:e|es|ement)?$/i.test(a) || /^now$/i.test(a) || /^asap$/i.test(a)) {
      return { availability: "NOW" };
    }
    if (/^\d{4}-\d{2}-\d{2}$/.test(a)) return { availability: "DATE", availableFrom: a };
    const delay = a.match(/^(?:dans\s+|sous\s+)?(\d+)\s*(mois|semaines?|jours?)$/i);
    if (delay) {
      const n = delay[1];
      let u = delay[2].toLowerCase();
      if (u === "semaine") u = "semaines";
      if (u === "jour") u = "jours";
      return { availability: "DELAY", delayText: n + " " + u };
    }
    return null;
  }
  function contractLabel(type) {
    if (!type) return "";
    if (global.HireLinkOffer && HireLinkOffer.contractLabel) return HireLinkOffer.contractLabel(type);
    if (String(type) === "Stage d'été" || String(type) === "Stage d’été") return "Stage d’été";
    return String(type);
  }
  function salaryUnit(o) {
    if (global.HireLinkOffer && HireLinkOffer.salaryUnit) return HireLinkOffer.salaryUnit(o);
    const cur = (o && o.currency) || "MAD";
    const per = o && o.salaryPeriod === "YEAR" ? "an" : o && o.salaryPeriod === "DAY" ? "jour" : o && o.salaryPeriod === "HOUR" ? "heure" : "mois";
    const basis = o && o.salaryBasis === "GROSS" ? "brut" : "net";
    return cur + " " + basis + " / " + per;
  }
  const LETTER_FORMATS = "PDF texte, DOCX, TXT, MD";
  function offerFactsHtml(o) {
    const city = (global.HireLinkPlaces && HireLinkPlaces.cityOf)
      ? (HireLinkPlaces.cityOf(o.location, o.companyCity) || o.location || "")
      : (o.location || "");
    const mode = o.workMode === "REMOTE" ? "Télétravail" : o.workMode === "HYBRID" ? "Hybride" : o.workMode === "ONSITE" ? "Sur site" : "";
    let salary = "";
    if (o.compensationType === "NEGOTIABLE") salary = "Négociable";
    else if (o.compensationType === "UNPAID") salary = "Non rémunéré";
    else if (o.compensationType === "PAID" && o.salaryMin) {
      const cur = o.currency || "MAD";
      const per = o.salaryPeriod === "YEAR" ? " / an" : o.salaryPeriod === "DAY" ? " / jour" : o.salaryPeriod === "HOUR" ? " / h" : " / mois";
      salary = o.salaryMax && o.salaryMax !== o.salaryMin
        ? Number(o.salaryMin).toLocaleString("fr-FR") + " – " + Number(o.salaryMax).toLocaleString("fr-FR") + " " + cur + per
        : Number(o.salaryMin).toLocaleString("fr-FR") + " " + cur + per;
    }
    const rows = [
      ["Contrat", contractLabel(o.contractType)],
      ["Ville", city],
      ["Mode de travail", mode],
      ["Rémunération", salary],
    ].filter((r) => r[1]);
    if (!rows.length) return "";
    return '<div class="hl-review-list" style="margin:.75rem 0">' + rows.map((r) => "<div><strong>" + esc(r[0]) + "</strong><span>" + esc(r[1]) + "</span></div>").join("") + "</div>";
  }

  function esc(s) {
    return String(s == null ? "" : s)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;").replace(/'/g, "&#39;");
  }

  function ensureCss() {
    if (document.getElementById("hl-apply-css")) return;
    const s = document.createElement("style");
    s.id = "hl-apply-css";
    s.textContent =
      ".hl-apply-overlay{position:fixed;inset:0;z-index:9200;background:rgba(18,12,14,.55);backdrop-filter:blur(10px);display:flex;align-items:center;justify-content:center;padding:1rem;opacity:0;pointer-events:none;visibility:hidden;transition:opacity .28s ease,visibility 0s .28s}" +
      ".hl-apply-overlay.is-open{opacity:1;pointer-events:auto;visibility:visible;transition:opacity .28s ease,visibility 0s 0s}" +
      ".hl-apply-card{background:#fff;border-radius:20px;width:min(760px,100%);max-height:min(92vh,900px);display:flex;flex-direction:column;box-shadow:0 32px 80px rgba(0,0,0,.32);border:1px solid rgba(122,32,50,.16);overflow:hidden;transform:translateY(16px) scale(.98);transition:transform .35s cubic-bezier(.22,1,.36,1)}" +
      ".hl-apply-overlay.is-open .hl-apply-card{transform:none}" +
      ".hl-apply-top{padding:1.2rem 1.4rem .9rem;border-bottom:1px solid rgba(26,18,20,.08);flex-shrink:0;background:linear-gradient(180deg,#fffaf7,#fff)}" +
      ".hl-apply-top h2{font-family:var(--font-display);margin:0 0 .2rem;font-size: var(--text-xl);color:#1a1214}" +
      ".hl-apply-top .sub{margin:0;color:#5e5558;font-size: var(--text-base)}" +
      ".hl-apply-steps{display:flex;gap:.35rem;flex-wrap:wrap;margin-top:.9rem}" +
      ".hl-apply-step{flex:1;min-width:56px;text-align:center;font-size: var(--text-2xs);font-weight:700;letter-spacing:.04em;text-transform:uppercase;color:#8a8285;padding:.4rem .2rem;border-radius:999px;background:#f4f0ec;transition:all .25s ease}" +
      ".hl-apply-step.is-done{background:rgba(122,32,50,.12);color:#7a2032}" +
      ".hl-apply-step.is-current{background:linear-gradient(135deg,#7a2032,#e87030);color:#fff;box-shadow:0 6px 16px rgba(122,32,50,.28)}" +
      ".hl-apply-body{padding:1.2rem 1.4rem;overflow:auto;flex:1;min-height:0}" +
      ".hl-apply-foot{padding:1rem 1.4rem;border-top:1px solid rgba(26,18,20,.08);display:flex;justify-content:space-between;gap:.65rem;flex-wrap:wrap;background:#faf8f6;flex-shrink:0}" +
      ".hl-offer-detail h3{margin:0 0 .5rem;font-size: var(--text-lg)}" +
      ".hl-offer-detail .chips{display:flex;flex-wrap:wrap;gap:.4rem;margin:.75rem 0}" +
      ".hl-offer-detail .desc{white-space:pre-wrap;line-height:1.55;color:#3a3335;font-size: var(--text-md);background:#f7f4f1;border-radius:12px;padding:1rem;border:1px solid rgba(26,18,20,.06);max-height:200px;overflow:auto}" +
      ".hl-cv-choice{display:grid;gap:.65rem}" +
      ".hl-cv-opt{display:flex;gap:.85rem;align-items:flex-start;padding:1rem;border-radius:14px;border:1.5px solid rgba(26,18,20,.1);cursor:pointer;transition:border-color .15s,background .15s,transform .15s}" +
      ".hl-cv-opt:hover{border-color:rgba(122,32,50,.35);transform:translateY(-1px)}" +
      ".hl-cv-opt.is-on{border-color:#7a2032;background:rgba(122,32,50,.06)}" +
      ".hl-cv-opt.is-disabled{opacity:.55;cursor:not-allowed}" +
      ".hl-cv-opt.is-disabled:hover{transform:none;border-color:rgba(26,18,20,.1)}" +
      ".hl-cv-opt input{margin-top:.2rem}" +
      ".hl-cv-opt strong{display:block;margin-bottom:.2rem}" +
      ".hl-cv-opt span{font-size: var(--text-base);color:#5e5558}" +
      ".hl-file-row{margin-top:.75rem;padding:.85rem;border-radius:12px;background:#f7f4f1;border:1px dashed rgba(122,32,50,.3)}" +
      ".hl-review-list{display:grid;gap:.55rem}" +
      ".hl-review-list div{display:flex;justify-content:space-between;gap:1rem;padding:.65rem .75rem;border-radius:10px;background:#f7f4f1;font-size: var(--text-base)}" +
      ".hl-review-list strong{color:#5e5558;font-weight:600}" +
      ".hl-optional{font-size: var(--text-xs);font-weight:700;color:#e87030;text-transform:uppercase;letter-spacing:.05em}" +
      ".hl-progress{height:3px;background:rgba(122,32,50,.1);border-radius:99px;margin-top:.85rem;overflow:hidden}" +
      ".hl-av-grid{display:grid;grid-template-columns:1fr 1fr;gap:.9rem}.hl-av-full{grid-column:1/-1}.hl-av-grid fieldset{border:0;margin:0;padding:0}.hl-av-grid legend,.hl-av-f>span{display:block;font-weight:600;font-size: var(--text-base);margin-bottom:.35rem}.hl-av-f small{font-weight:400;color:#8a8285}.hl-av-f .input,.hl-av-f select{width:100%}.hl-av-f input[type=number]{box-sizing:border-box;height:2.6rem;padding:0 .85rem;border:1px solid var(--line);border-radius:12px;background:var(--surface,#fff);color:var(--ink);font:inherit;-moz-appearance:textfield}.hl-av-f input[type=number]:focus{outline:none;border-color:var(--hl-wine);box-shadow:0 0 0 3px rgba(122,32,50,.15)}" +
      ".hl-seg{display:inline-flex;gap:.3rem;padding:.25rem;border-radius:999px;background:#f4f0ec}.hl-seg input{position:absolute;opacity:0;pointer-events:none}.hl-seg span{display:block;padding:.45rem .95rem;border-radius:999px;font-size: var(--text-base);cursor:pointer;transition:all .2s}.hl-seg input:checked+span{background:#7a2032;color:#fff;box-shadow:0 4px 12px rgba(122,32,50,.25)}.hl-seg input:focus-visible+span{outline:2px solid #c9a66b}" +
      "@media(max-width:600px){.hl-av-grid{grid-template-columns:1fr}}" +
      "html[data-theme=dark] .hl-seg{background:rgba(255,255,255,.06)}" +
      ".hl-progress>span{display:block;height:100%;background:linear-gradient(90deg,#7a2032,#e87030);border-radius:99px;transition:width .35s cubic-bezier(.22,1,.36,1)}" +
      ".hl-q-item{margin:0 0 1rem;padding:1rem;border:1px solid rgba(26,18,20,.08);border-radius:14px;background:#faf8f6}" +
      ".hl-q-item strong{display:block;margin-bottom:.55rem}" +
      ".hl-q-item label{display:flex;gap:.6rem;align-items:center;padding:.45rem .6rem;border-radius:10px;cursor:pointer}" +
      ".hl-q-item label:hover{background:rgba(122,32,50,.06)}";
    document.head.appendChild(s);
  }

  /* Disponibilité : brouillon par offre, sinon dernières préférences du candidat. */
  const NOTICE = ["Aucun", "1 semaine", "2 semaines", "1 mois", "2 mois", "3 mois"];
  const SOURCES = ["Site HireLink", "LinkedIn", "Recommandation", "Site de l’entreprise", "Salon ou école", "Autre"];
  function loadDetails(offer) {
    const base = { availability: "NOW", availableFrom: "", delayText: "", notice: "Aucun", salary: "", source: "" };
    try {
      const draft = JSON.parse(localStorage.getItem("hirelink.apply.draft." + offer.id) || "null");
      if (draft) {
        const merged = Object.assign({}, base, draft);
        delete merged.workMode;
        delete merged.relocation;
        if (merged.source == null) merged.source = "";
        return merged;
      }
      const prefs = JSON.parse(localStorage.getItem("hirelink.apply.prefs") || "null");
      if (prefs) {
        const merged = Object.assign({}, base, prefs, { source: "" });
        delete merged.workMode;
        delete merged.relocation;
        return merged;
      }
    } catch (_) {}
    return base;
  }
  function saveDraft(state) {
    try { localStorage.setItem("hirelink.apply.draft." + state.offer.id, JSON.stringify(state.details)); } catch (_) {}
  }
  function opts(list, cur) { return list.map((v) => '<option' + (v === cur ? " selected" : "") + ">" + esc(v) + "</option>").join(""); }
  function availText(d) {
    if (d.availability === "NOW") return "Immédiatement";
    if (d.availability === "DELAY") {
      const t = (d.delayText || "").trim();
      if (!t) return "Délai indiqué";
      return /^dans\s/i.test(t) ? t : "Dans " + t;
    }
    if (!d.availableFrom) return "À préciser";
    return "À partir du " + window.HireLinkDates.date(d.availableFrom, "");
  }

  async function start(offer, onDone) {
    ensureCss();

    let profile = {};
    try {
      profile = await HireLinkAPI.api("/me");
    } catch (_) {}

    try {
      const full = await HireLinkAPI.api("/offers/" + offer.id);
      if (full) offer = Object.assign({}, offer, full);
    } catch (_) {}
    const questions = Array.isArray(offer.applicationQuestions) ? offer.applicationQuestions.slice() : [];
    const hasProfileCv = !!(profile.cvFileName && String(profile.cvFileName).trim());
    let library = [];
    try { library = await HireLinkAPI.api("/me/cvs", { noDedupe: true }); } catch (_) {}
    if (!Array.isArray(library)) library = [];
    const details = loadDetails(offer);
    const fromProfile = profileAvailability(profile);
    let availFromProfile = false;
    if (fromProfile) {
      details.availability = fromProfile.availability;
      if (fromProfile.availableFrom) details.availableFrom = fromProfile.availableFrom;
      if (fromProfile.delayText) details.delayText = fromProfile.delayText;
      availFromProfile = true;
    }
    const state = {
      step: 0,
      dir: "fwd",
      offer,
      profile,
      onDone,
      hasProfileCv,
      cvLibrary: library,
      cvId: null,
      cvSource: hasProfileCv ? "PROFILE" : (library.length ? "LIBRARY" : "UPLOAD"),
      cvFileName: hasProfileCv ? profile.cvFileName : "",
      cvFile: null,
      coverLetter: "",
      letterFile: null,
      letterFileName: "",
      skillsCsv: profile.skills || "",
      submitting: false,
      details,
      questions,
      answers: {},
      availFromProfile,
    };

    let overlay = document.getElementById("hl-apply-overlay");
    if (!overlay) {
      overlay = document.createElement("div");
      overlay.id = "hl-apply-overlay";
      overlay.className = "hl-apply-overlay";
      document.body.appendChild(overlay);
    }

    function close() {
      overlay.classList.remove("is-open");
      if (overlay._hlRelease) {
        overlay._hlRelease();
        overlay._hlRelease = null;
      }
    }

    // Le voile est peint à chaque étape : le piège clavier se pose sur le conteneur, qui survit aux redessins.
    if (global.HireLink && HireLink.trapDialog) {
      overlay._hlRelease = HireLink.trapDialog(overlay, close);
    }

    function renderSteps() {
      return stepsOf(state).map((s, i) => {
        let cls = "hl-apply-step";
        if (i < state.step) cls += " is-done";
        if (i === state.step) cls += " is-current";
        return '<span class="' + cls + '">' + s.label + "</span>";
      }).join("");
    }

    function bodyHtml() {
      const o = state.offer;
      const anim = "hl-wiz-panel" + (state.dir === "back" ? " is-back" : "");
      if (stepId(state) === "offer") {
        const skills = (o.requiredSkills || "")
          .split(",")
          .map((x) => x.trim())
          .filter(Boolean)
          .slice(0, 12);
        const match =
          o.matchScore != null ? Math.round(o.matchScore) + " % de correspondance" : "Matching non disponible";
        const pace = HireLinkOffer.paceOf(o);
        return (
          '<div class="' +
          anim +
          ' hl-offer-detail"><h3>' +
          esc(o.title) +
          "</h3>" +
          '<p class="muted" style="margin:0 0 .5rem">' +
          esc(o.recruiterName || "Entreprise") +
          " · " +
          esc(HireLinkPlaces.cityOf(o.location, o.companyCity) || "—") +
          " · " +
          esc(contractLabel(o.contractType) || "—") +
          "</p>" +
          '<div class="chips">' +
          (o.matchLocked ? "" : '<span class="badge badge-rose">' +
          esc(match) +
          "</span>") +
          (pace.badge ? '<span class="badge badge-brass badge-pop" title="' + esc(pace.title) + '">' + esc(pace.badge) + "</span>" : "") +
          skills.map((sk) => '<span class="badge badge-chrome">' + esc(sk) + "</span>").join("") +
          "</div>" +
          '<div id="hl-offer-facts"></div>' +
          '<p class="muted" style="margin:.5rem 0 .35rem;font-size: var(--text-sm);font-weight:700;text-transform:uppercase;letter-spacing:.06em">Ces éléments viennent de l’offre, vous n’avez rien à y choisir.</p>' +
          '<p class="muted" style="margin:.5rem 0 .35rem;font-size: var(--text-sm);font-weight:700;text-transform:uppercase;letter-spacing:.06em">Description</p>' +
          '<div class="desc">' +
          esc(o.description || "Aucune description.") +
          "</div></div>"
        );
      }
      if (stepId(state) === "cv") {
        const libs = state.cvLibrary || [];
        const libOpts = libs.map((c) =>
          '<label class="hl-cv-opt' + (state.cvSource === "LIBRARY" && Number(state.cvId) === Number(c.id) ? " is-on" : "") +
          '" data-src="LIBRARY" data-cvid="' + c.id + '"><input type="radio" name="cvsrc" value="LIBRARY"' +
          (state.cvSource === "LIBRARY" && Number(state.cvId) === Number(c.id) ? " checked" : "") +
          ' /><div><strong>' + esc(c.label || c.fileName) + '</strong><span>' +
          esc(c.fileName) + (c.primary ? " — principal" : "") + "</span></div></label>"
        ).join("");
        const profileHint = state.hasProfileCv
          ? ("CV principal : " + (state.profile.cvFileName || "fichier"))
          : "Aucun CV principal. Choisissez un CV de la bibliothèque ou téléversez-en un.";
        return (
          '<div class="' + anim + '"><p class="muted" style="margin-top:0">Quel CV le recruteur verra-t-il ?</p>' +
          '<div class="hl-cv-choice">' +
          (libs.length ? ('<p class="muted" style="margin:0 0 .35rem;font-size:var(--text-sm);font-weight:700">Bibliothèque</p>' + libOpts) : "") +
          '<label class="hl-cv-opt' + (state.cvSource === "PROFILE" ? " is-on" : "") + (state.hasProfileCv ? "" : " is-disabled") +
          '" data-src="PROFILE"><input type="radio" name="cvsrc" value="PROFILE"' +
          (state.cvSource === "PROFILE" ? " checked" : "") + (state.hasProfileCv ? "" : " disabled") +
          ' /><div><strong>CV principal du profil</strong><span>' + esc(profileHint) + "</span></div></label>" +
          '<label class="hl-cv-opt' + (state.cvSource === "UPLOAD" ? " is-on" : "") +
          '" data-src="UPLOAD"><input type="radio" name="cvsrc" value="UPLOAD"' +
          (state.cvSource === "UPLOAD" ? " checked" : "") +
          ' /><div><strong>Nouveau CV</strong><span>PDF texte ou DOCX — ajouté à la bibliothèque</span></div></label>' +
          "</div>" +
          '<div class="hl-file-row" id="hl-cv-upload"' + (state.cvSource === "UPLOAD" ? "" : " hidden") + ">" +
          '<label class="btn btn-soft btn-sm" style="cursor:pointer">Choisir un fichier' +
          '<input type="file" id="hl-cv-file" accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" hidden /></label>' +
          '<p class="muted" id="hl-cv-name" style="margin:.55rem 0 0">' +
          (state.cvFileName ? "Fichier : " + esc(state.cvFileName) : "Aucun fichier") + "</p></div>" +
          '<button type="button" class="btn btn-soft btn-sm" id="hl-cv-preview" style="margin-top:.75rem">Aperçu du CV</button></div>'
        );
      }
      if (stepId(state) === "letter") {
        return (
          '<div class="' +
          anim +
          '"><p class="muted" style="margin-top:0"><span class="hl-optional">Optionnel</span> — Lettre de motivation : rédigez-la ou importez un fichier (' + LETTER_FORMATS + '). Le texte extrait sera envoyé, pas le fichier.</p>' +
          '<textarea id="hl-letter-text" class="input" rows="7" maxlength="5000" placeholder="Pourquoi ce poste, pourquoi vous ?" style="width:100%">' +
          esc(state.coverLetter) +
          "</textarea>" +
          '<div class="hl-file-row" style="margin-top:.75rem">' +
          '<label class="btn btn-soft btn-sm" style="cursor:pointer">Importer une lettre' +
          '<input type="file" id="hl-letter-file" accept=".pdf,.docx,.txt,.md,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document,text/plain,text/markdown" hidden /></label>' +
          '<button type="button" class="btn btn-ghost btn-sm" id="hl-letter-preview" style="margin-left:.5rem"' +
          (state.letterFile || state.coverLetter ? "" : " disabled") +
          ">Aperçu</button>" +
          '<p class="muted" id="hl-letter-name" style="margin:.55rem 0 0">' +
          (state.letterFileName
            ? "Fichier : " + esc(state.letterFileName) + " (texte importé dans la zone ci-dessus)"
            : "Formats : " + LETTER_FORMATS + " — ou rédigez directement. Le texte extrait sera envoyé, pas le fichier.") +
          "</p></div></div>"
        );
      }
      if (stepId(state) === "avail") {
        const d = state.details;
        const today = new Date(); const iso = today.getFullYear() + "-" + String(today.getMonth() + 1).padStart(2, "0") + "-" + String(today.getDate()).padStart(2, "0");
        const availBlock = state.availFromProfile
          ? ('<p class="muted hl-av-full">Disponibilité déjà renseignée sur votre profil : <strong>' + esc(availText(d)) + "</strong>. Elle est transmise avec cette candidature. <button type=\"button\" class=\"btn btn-ghost btn-sm\" id=\"hl-av-override\" style=\"margin-left:.35rem\">Modifier pour cette candidature seulement</button></p>")
          : ('<fieldset class="hl-av-full"><legend>Disponibilité</legend><div class="hl-seg">' +
            '<label><input type="radio" name="hl-av" value="NOW"' + (d.availability === "NOW" ? " checked" : "") + "/><span>Immédiatement</span></label>" +
            '<label><input type="radio" name="hl-av" value="DATE"' + (d.availability === "DATE" ? " checked" : "") + "/><span>À partir d’une date</span></label></div>" +
            '<div id="hl-av-date-wrap"' + (d.availability === "DATE" ? "" : " hidden") + ' style="margin-top:.6rem"><label for="hl-av-date" style="display:block;font-weight:600;margin-bottom:.35rem">Date de disponibilité</label><input type="date" id="hl-av-date" class="input" min="' + iso + '" value="' + esc(d.availableFrom) + '"/></div></fieldset>');
        const unit = salaryUnit(o);
        const salaryBlock = o.askSalaryExpectation
          ? ('<label class="hl-av-f hl-av-full"><span>Prétentions salariales <small>(facultatif, ' + esc(unit) + ')</small></span><input type="number" id="hl-av-salary" class="input" min="0" max="500000" step="500" inputmode="numeric" placeholder="ex. 12 000" title="Montant indicatif pour le recruteur, exprimé en ' + esc(unit) + '. Il n’entre pas dans le score." value="' + esc(d.salary) + '"/><small class="muted">Indicatif, en ' + esc(unit) + '. Visible par le recruteur. Il ne change pas le pourcentage de correspondance.</small></label>')
          : "";
        const sourceOpts = '<option value="">Choisir</option>' + opts(SOURCES, d.source);
        return '<div class="' + anim + '">' +
          '<p class="muted" style="margin-top:0">Ces informations aident le recruteur à vous proposer le bon calendrier.</p>' +
          '<div class="hl-av-grid">' +
          availBlock +
          '<label class="hl-av-f"><span>Préavis</span><select id="hl-av-notice" class="input" title="Délai avant de pouvoir commencer, transmis au recruteur. Il n’entre pas dans le score.">' + opts(NOTICE, d.notice) + '</select><small class="muted">Délai avant de commencer. Le recruteur le voit ; le score ne l’utilise pas.</small></label>' +
          "</div>" +
          (salaryBlock ? '<div class="hl-av-grid" style="margin-top:1rem">' + salaryBlock + "</div>" : "") +
          '<div class="hl-av-grid" style="margin-top:1rem">' +
          '<label class="hl-av-f hl-av-full"><span>Comment avez-vous connu l’offre ? <small>(facultatif)</small></span><select id="hl-av-source" class="input">' + sourceOpts + "</select></label>" +
          "</div></div>";
      }
      if (stepId(state) === "questions") {
        const items = (state.questions || []).map((q) => {
          const choices = (q.choices || []).map((c) => {
            const on = state.answers[q.id] === c;
            return '<label><input type="radio" name="hl-q-' + q.id + '" value="' + esc(c) + '"' + (on ? " checked" : "") + "/><span>" + esc(c) + "</span></label>";
          }).join("");
          return '<div class="hl-q-item"><strong>' + esc(q.question) + '</strong><div class="hl-seg" style="flex-wrap:wrap">' + choices + "</div></div>";
        }).join("");
        return '<div class="' + anim + '"><p class="muted" style="margin-top:0">Le recruteur a ajouté ces questions pour cette offre seulement. Une réponse est requise pour chacune.</p>' + items + "</div>";
      }
      const dd = state.details;
      const qReview = (state.questions || []).map((q) =>
        "<div><strong>" + esc(q.question) + "</strong><span>" + esc(state.answers[q.id] || "—") + "</span></div>"
      ).join("");
      return (
        '<div class="' +
        anim +
        '"><p class="muted" style="margin-top:0">Dernière vérif — la réponse de l’entreprise arrive dans votre espace candidat. ' +
        esc(HireLinkOffer.paceOf(o).sentence) +
        "</p>" +
        '<div class="hl-review-list">' +
        "<div><strong>Poste</strong><span>" +
        esc(o.title) +
        "</span></div>" +
        "<div><strong>CV</strong><span>" +
        (state.cvSource === "UPLOAD" ? "Nouveau · " + esc(state.cvFileName || "—") : state.cvSource === "LIBRARY" ? "Bibliothèque" : "Profil HireLink") +
        "</span></div>" +
        "<div><strong>Lettre</strong><span>" +
        (state.coverLetter
          ? "Oui (" + state.coverLetter.length + " / 5000 car." + (state.letterFileName ? " · texte extrait de " + state.letterFileName + ", le fichier n’est pas joint" : "") + ")"
          : "Non jointe") +
        "</span></div>" +
        "<div><strong>Disponibilité</strong><span>" + esc(availText(dd)) + (dd.notice && dd.notice !== "Aucun" ? " · préavis " + esc(dd.notice) : "") + "</span></div>" +
        (o.askSalaryExpectation && dd.salary ? "<div><strong>Prétentions</strong><span>" + esc(Number(dd.salary).toLocaleString("fr-FR")) + " " + esc(salaryUnit(o)) + "</span></div>" : "") +
        (dd.source ? "<div><strong>Comment avez-vous connu l’offre ?</strong><span>" + esc(dd.source) + "</span></div>" : "") +
        qReview +
        "</div></div>"
      );
    }

    function capture() {
      if (stepId(state) === "letter") {
        const ta = overlay.querySelector("#hl-letter-text");
        if (ta) state.coverLetter = ta.value.trim();
      }
      if (stepId(state) === "avail" && overlay.querySelector("#hl-av-notice")) {
        const d = state.details;
        if (!state.availFromProfile) {
          const r = overlay.querySelector('input[name="hl-av"]:checked');
          d.availability = r ? r.value : d.availability || "NOW";
          d.availableFrom = (overlay.querySelector("#hl-av-date") || {}).value || d.availableFrom || "";
        }
        d.notice = overlay.querySelector("#hl-av-notice").value;
        const salEl = overlay.querySelector("#hl-av-salary");
        if (salEl) {
          const sal = String(salEl.value || "").replace(/\D/g, "");
          d.salary = sal ? String(Math.min(500000, Number(sal))) : "";
        } else {
          d.salary = "";
        }
        d.source = overlay.querySelector("#hl-av-source").value;
        saveDraft(state);
      }
      if (stepId(state) === "questions") {
        (state.questions || []).forEach((q) => {
          const r = overlay.querySelector('input[name="hl-q-' + q.id + '"]:checked');
          if (r) state.answers[q.id] = r.value;
        });
      }
    }

    function showPreviewModal(title, bodyHtml, revokeUrl) {
      // Aperçu superposé : le parcours de candidature reste ouvert en dessous.
      HireLink.openPreview({ title: title, bodyHtml: bodyHtml }).then(() => {
        if (revokeUrl) URL.revokeObjectURL(revokeUrl);
      });
    }

    function previewLocalFile(file, title) {
      if (!file) {
        showPreviewModal(title, "<p class='muted'>Aucun fichier.</p>");
        return;
      }
      let url = null;
      let body;
      if (/pdf$/i.test(file.name || "") || (file.type || "").indexOf("pdf") >= 0) {
        url = URL.createObjectURL(file);
        body =
          '<iframe src="' +
          url +
          '" title="Aperçu" style="width:100%;height:420px;border:0;border-radius:12px;background:#fff"></iframe>';
      } else if (/\.(txt|md)$/i.test(file.name || "") || (file.type || "").indexOf("text") >= 0) {
        const reader = new FileReader();
        reader.onload = () => {
          showPreviewModal(
            title,
            "<pre style='white-space:pre-wrap;max-height:420px;overflow:auto;margin:0;font:inherit'>" +
              esc(String(reader.result || "").slice(0, 12000)) +
              "</pre>"
          );
        };
        reader.readAsText(file);
        return;
      } else {
        body =
          "<p><strong>" +
          esc(file.name) +
          "</strong></p><p class='muted'>Aperçu intégré pour PDF et texte. Le fichier sera joint / lu si le format est supporté.</p>";
      }
      showPreviewModal(title, body, url);
    }

    async function previewLibraryCv(id) {
      try {
        const res = await HireLinkAPI.authFetch("/me/cvs/" + id + "/file");
        if (!res.ok) throw new Error("Aperçu impossible");
        const blob = await res.blob();
        const url = URL.createObjectURL(blob);
        showPreviewModal("Aperçu du CV", '<iframe src="' + url + '" style="width:100%;height:70vh;border:0" title="CV"></iframe>');
        setTimeout(() => URL.revokeObjectURL(url), 60000);
      } catch (err) { HireLink.toast("Aperçu", err.message, "danger"); }
    }

    async function previewProfileCv() {
      if (!state.hasProfileCv) {
        HireLink.toast("CV manquant", "Déposez d'abord un CV dans Mon profil.", "warn");
        return;
      }
      try {
        const res = await HireLinkAPI.authFetch("/me/cv");
        if (!res.ok) throw new Error("CV introuvable");
        const blob = await res.blob();
        const type = (blob.type || "").toLowerCase();
        const name = state.profile.cvFileName || "cv.pdf";
        if (type.indexOf("pdf") >= 0 || /\.pdf$/i.test(name)) {
          const url = URL.createObjectURL(blob);
          showPreviewModal(
            "Aperçu — " + name,
            '<iframe src="' +
              url +
              '" title="Aperçu CV" style="width:100%;height:420px;border:0;border-radius:12px;background:#fff"></iframe>',
            url
          );
          return;
        }
        if (type.indexOf("text") >= 0 || /\.(txt|md)$/i.test(name)) {
          const text = await blob.text();
          showPreviewModal(
            "Aperçu — " + name,
            "<pre style='white-space:pre-wrap;max-height:420px;overflow:auto;margin:0;font:inherit'>" +
              esc(text.slice(0, 12000)) +
              "</pre>"
          );
          return;
        }
        if (/\.docx$/i.test(name)) {
          const fd = new FormData();
          fd.append("file", new File([blob], name, { type: blob.type }));
          const read = await HireLinkAPI.authFetch("/cv/read", { method: "POST", body: fd });
          const data = await read.json().catch(() => ({}));
          if (!read.ok) throw new Error(data.message || data.error || "Lecture du DOCX impossible");
          showPreviewModal(
            "Aperçu — " + name,
            "<pre style='white-space:pre-wrap;max-height:420px;overflow:auto;margin:0;font:inherit'>" +
              esc(String(data.textPreview || "").slice(0, 12000)) +
              "</pre>"
          );
          return;
        }
        showPreviewModal(
          "Aperçu — " + name,
          "<p>Fichier enregistré : <strong>" +
            esc(name) +
            "</strong> (" +
            Math.round(blob.size / 1024) +
            " Ko).</p><p class='muted'>Aperçu intégré pour PDF et texte. Le recruteur pourra télécharger le fichier.</p>"
        );
      } catch (err) {
        HireLink.toast("Aperçu", (err && err.message) || "Impossible d'ouvrir le CV", "danger");
      }
    }

    async function importLetterFile(f) {
      state.letterFile = f;
      state.letterFileName = f.name;
      const isText = /\.(txt|md)$/i.test(f.name) || (f.type || "").indexOf("text") >= 0;
      if (isText) {
        const text = await f.text();
        state.coverLetter = String(text || "").trim().slice(0, 5000);
        HireLink.toast("Lettre", "Texte importé depuis " + f.name, "ok");
        paint();
        return;
      }
      try {
        const fd = new FormData();
        fd.append("file", f);
        const res = await HireLinkAPI.authFetch("/cv/read", { method: "POST", body: fd });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.message || "Lecture impossible");
        const text = String(data.text || data.textPreview || "").replace(/…$/, "").trim();
        if (!text) throw new Error("Aucun texte extrait");
        state.coverLetter = text.slice(0, 5000);
        HireLink.toast("Lettre", "Texte extrait de " + f.name, "ok");
      } catch (err) {
        HireLink.toast(
          "Lettre",
          (err && err.message) || ("Formats lus : " + LETTER_FORMATS + ". Collez le texte ou convertissez en PDF."),
          "warn"
        );
      }
      paint();
    }

    function bindBody() {
      if (stepId(state) === "offer") {
        const slot = overlay.querySelector("#hl-offer-facts");
        if (slot && global.HireLinkOffer && HireLinkOffer.facts) {
          slot.replaceWith(HireLinkOffer.facts(state.offer));
        } else if (slot) {
          slot.innerHTML = offerFactsHtml(state.offer);
        }
      }
      if (stepId(state) === "avail") {
        const over = overlay.querySelector("#hl-av-override");
        if (over) {
          over.onclick = () => {
            if (state.details.availability !== "NOW" && state.details.availability !== "DATE") {
              state.details.availability = "NOW";
            }
            state.availFromProfile = false;
            state.availLocalOnly = true;
            paint();
          };
        }
        const wrap = overlay.querySelector("#hl-av-date-wrap");
        overlay.querySelectorAll('input[name="hl-av"]').forEach((r) => r.addEventListener("change", () => { if (wrap) wrap.hidden = r.value !== "DATE" || !r.checked; capture(); }));
        overlay.querySelector(".hl-apply-body").addEventListener("change", capture);
        if (global.HLUI && HLUI.enhance) HLUI.enhance(overlay);
      }
      if (stepId(state) === "cv") {
        overlay.querySelectorAll(".hl-cv-opt").forEach((el) => {
          el.onclick = () => {
            const src = el.getAttribute("data-src");
            if (src === "PROFILE" && !state.hasProfileCv) {
              HireLink.toast(
                "CV requis",
                "Le profil HireLink doit contenir un CV. Allez dans Mon profil ou choisissez « Nouveau CV ».",
                "warn"
              );
              return;
            }
            state.cvSource = src;
            state.cvId = src === "LIBRARY" ? Number(el.getAttribute("data-cvid")) : null;
            if (src === "LIBRARY") {
              const hit = (state.cvLibrary || []).find((c) => Number(c.id) === state.cvId);
              state.cvFileName = hit ? (hit.fileName || hit.label) : state.cvFileName;
            }
            if (src === "PROFILE" && state.hasProfileCv) {
              state.cvFileName = state.profile.cvFileName || state.cvFileName;
            }
            paint();
          };
        });
        const file = overlay.querySelector("#hl-cv-file");
        if (file) {
          file.onchange = async () => {
            const f = file.files && file.files[0];
            if (!f) return;
            const n = (f.name || "").toLowerCase();
            const t = (f.type || "").toLowerCase();
            if (!(n.endsWith(".pdf") || n.endsWith(".docx"))
                || t.startsWith("image/")
                || /\.(png|jpe?g|gif|webp|txt|doc)$/i.test(n) && !n.endsWith(".docx")) {
              HireLink.toast("CV", "Format refusé. Seuls les fichiers PDF texte et DOCX sont acceptés.", "danger");
              file.value = "";
              return;
            }
            state.cvFile = f;
            state.cvFileName = f.name;
            state.cvSource = "UPLOAD";
            paint();
            try {
              const fd = new FormData();
              fd.append("file", f);
              const res = await HireLinkAPI.authFetch("/cv/read", {
                method: "POST",
                body: fd,
              });
              const data = await res.json().catch(() => ({}));
              if (!res.ok) {
                throw new Error(data.message || data.error || "PDF texte ou DOCX requis.");
              }
              // Lecture de contrôle uniquement : les compétences ne sont plus proposées pendant la candidature.
            } catch (err) {
              state.cvFile = null;
              state.cvFileName = "";
              state.cvSource = state.hasProfileCv ? "PROFILE" : "UPLOAD";
              HireLink.toast("CV", err && err.message ? err.message : "PDF texte ou DOCX requis.", "danger");
              paint();
            }
          };
        }
        const prev = overlay.querySelector("#hl-cv-preview");
        if (prev) {
          prev.onclick = () => {
            if (state.cvSource === "UPLOAD" && state.cvFile) {
              previewLocalFile(state.cvFile, "Aperçu du CV");
              return;
            }
            if (state.cvSource === "PROFILE") {
              previewProfileCv();
              return;
            }
            if (state.cvSource === "LIBRARY" && state.cvId) {
              previewLibraryCv(state.cvId);
              return;
            }
            HireLink.toast("Aperçu", "Choisissez un CV à prévisualiser", "info");
          };
        }
      }
      if (stepId(state) === "letter") {
        const letterFile = overlay.querySelector("#hl-letter-file");
        if (letterFile) {
          letterFile.onchange = () => {
            const f = letterFile.files && letterFile.files[0];
            if (f) importLetterFile(f);
          };
        }
        const letterPrev = overlay.querySelector("#hl-letter-preview");
        if (letterPrev) {
          letterPrev.onclick = () => {
            capture();
            if (state.letterFile) {
              previewLocalFile(state.letterFile, "Aperçu de la lettre");
              return;
            }
            if (state.coverLetter) {
              showPreviewModal(
                "Aperçu de la lettre",
                "<pre style='white-space:pre-wrap;max-height:420px;overflow:auto;margin:0;font:inherit'>" +
                  esc(state.coverLetter) +
                  "</pre>"
              );
              return;
            }
            HireLink.toast("Lettre", "Rien à prévisualiser", "info");
          };
        }
      }
    }

    function canGoNext() {
      if (stepId(state) === "avail" && !state.availFromProfile && state.details.availability === "DATE" && !state.details.availableFrom) {
        HireLink.toast("Disponibilité", "Choisissez la date à partir de laquelle vous êtes disponible.", "warn");
        return false;
      }
      if (stepId(state) === "questions") {
        const missing = (state.questions || []).find((q) => !state.answers[q.id]);
        if (missing) {
          HireLink.toast("Questions", "Répondez à la question « " + missing.question + " ».", "warn");
          return false;
        }
      }
      if (stepId(state) === "cv") {
        if (state.cvSource === "PROFILE" && !state.hasProfileCv) {
          HireLink.toast(
            "CV requis",
            "Le profil HireLink n'a pas de CV. Déposez-en un ou choisissez « Nouveau CV ».",
            "warn"
          );
          return false;
        }
        if (state.cvSource === "LIBRARY" && !state.cvId) {
          HireLink.toast("CV requis", "Choisissez un CV de votre bibliothèque", "warn");
          return false;
        }
        if (state.cvSource === "UPLOAD" && !state.cvFileName) {
          HireLink.toast("CV requis", "Choisissez un fichier PDF ou DOCX", "warn");
          return false;
        }
      }
      return true;
    }

    async function submit() {
      if (state.submitting) return;
      state.submitting = true;
      paint();
      try {
        const details = {
          availability: state.details.availability,
          availableFrom: state.details.availability === "DATE" ? state.details.availableFrom : null,
          notice: state.details.notice,
        };
        if (state.details.availability === "DELAY" && state.details.delayText) {
          details.delayText = state.details.delayText;
        }
        if (state.details.source) details.source = state.details.source;
        if (state.offer.askSalaryExpectation && state.details.salary) {
          details.salary = Number(state.details.salary);
          details.salaryUnit = salaryUnit(state.offer);
        }
        // « Nouveau CV » : le fichier entre d'abord dans la bibliothèque, puis la candidature le choisit.
        // Une seule opération visible : si l'import échoue, aucune candidature sans CV n'est créée.
        let cvSource = state.cvSource;
        let cvId = state.cvSource === "LIBRARY" ? state.cvId : null;
        let cvFileName = state.cvSource === "UPLOAD" ? state.cvFileName : state.cvFileName || "Profil HireLink";
        if (state.cvSource === "UPLOAD" && state.cvFile) {
          const fd = new FormData();
          fd.append("file", state.cvFile);
          fd.append("label", String(state.cvFileName || "CV candidature").replace(/\.[^.]+$/, "").slice(0, 120));
          const saved = await HireLinkAPI.api("/me/cvs", { method: "POST", formData: fd });
          cvSource = "LIBRARY";
          cvId = saved && saved.id;
          cvFileName = (saved && saved.fileName) || state.cvFileName;
        }
        await HireLinkAPI.api("/applications", {
          method: "POST",
          body: {
            jobOfferId: state.offer.id,
            cvSource: cvSource,
            cvId: cvId,
            cvFileName: cvFileName,
            coverLetter: state.coverLetter || null,
            details: JSON.stringify(details),
            questionAnswers: (state.questions || [])
              .filter((q) => state.answers[q.id])
              .map((q) => ({ questionId: q.id, choice: state.answers[q.id] })),
          },
        });
        try {
          localStorage.removeItem("hirelink.apply.draft." + state.offer.id);
          const pr = Object.assign({}, state.details);
          delete pr.source;
          delete pr.workMode;
          delete pr.relocation;
          localStorage.setItem("hirelink.apply.prefs", JSON.stringify(pr));
        } catch (_) {}
        close();
        HireLink.toast("Candidature envoyée", "Suivez-la dans Mes candidatures", "ok");
        if (typeof state.onDone === "function") state.onDone();
      } catch (err) {
        const raw = err.message || "Échec";
        const msg = /déjà existante/i.test(raw) ? "Vous avez déjà postulé à cette offre" : raw;
        HireLink.toast("Candidature", msg, "warn");
        state.submitting = false;
        paint();
      }
    }

    function paint() {
      const o = state.offer;
      const stepsNow = stepsOf(state);
      const isLast = state.step === stepsNow.length - 1;
      const pct = Math.round(((state.step + 1) / stepsNow.length) * 100);
      overlay.innerHTML =
        '<div class="hl-apply-card" role="dialog" aria-modal="true">' +
        '<div class="hl-apply-top">' +
        "<h2>Postuler sur HireLink</h2>" +
        '<p class="sub">' +
        esc(o.title) +
        "</p>" +
        '<div class="hl-progress"><span style="width:' +
        pct +
        '%"></span></div>' +
        '<div class="hl-apply-steps">' +
        renderSteps() +
        "</div></div>" +
        '<div class="hl-apply-body">' +
        bodyHtml() +
        "</div>" +
        '<div class="hl-apply-foot">' +
        '<button type="button" class="btn btn-ghost" id="hl-apply-cancel">Annuler</button>' +
        "<div style='display:flex;gap:.5rem;flex-wrap:wrap'>" +
        (state.step > 0
          ? '<button type="button" class="btn btn-soft" id="hl-apply-back">Retour</button>'
          : "") +
        (stepId(state) === "letter"
          ? '<button type="button" class="btn btn-ghost" id="hl-apply-skip">Passer</button>'
          : "") +
        '<button type="button" class="btn btn-primary" id="hl-apply-next"' +
        (state.submitting ? " disabled" : "") +
        ">" +
        (state.submitting ? "Envoi…" : isLast ? "Envoyer ma candidature" : "Continuer") +
        "</button></div></div></div>";

      overlay.querySelector("#hl-apply-cancel").onclick = close;
      const back = overlay.querySelector("#hl-apply-back");
      if (back) {
        back.onclick = () => {
          capture();
          state.dir = "back";
          state.step--;
          paint();
        };
      }
      const skip = overlay.querySelector("#hl-apply-skip");
      if (skip) {
        skip.onclick = () => {
          state.coverLetter = "";
          state.letterFile = null;
          state.letterFileName = "";
          state.dir = "fwd";
          state.step++;
          paint();
        };
      }
      overlay.querySelector("#hl-apply-next").onclick = () => {
        capture();
        if (!canGoNext()) return;
        if (isLast) submit();
        else {
          state.dir = "fwd";
          state.step++;
          paint();
        }
      };
      overlay.onclick = (e) => {
        if (e.target === overlay) close();
      };
      bindBody();
    }

    paint();
    requestAnimationFrame(() => overlay.classList.add("is-open"));
  }

  global.HireLinkApply = { start };
})(window);
