/* Dossier de vérification professionnelle — recruteur et expert.
   Consomme /api/v1/verification/* ; les documents restent privés (propriétaire ou administration). */
(function (global) {
  "use strict";

  var role = (HireLinkAPI.getSession() || {}).role;
  if (role !== "RECRUTEUR" && role !== "FORMATEUR") {
    location.replace(HireLinkAPI.redirectForRole(role));
    return;
  }
  var session = HireLinkApp.mount({ active: "verification", title: "Dossier de vérification" });
  if (!session) return;

  var esc = HireLinkApp.esc;
  var $ = function (id) { return document.getElementById(id); };
  var state = null;
  var busy = false;
  var replacesId = null;
  var replacesLabel = "";

  /* Le catalogue des types, leurs portées valides et les types « lien seulement » viennent du serveur
     (kindCatalog / kindScopes / linkProofKinds) : rien n'est recopié ici. */
  var SCOPE_ORDER = ["CASE", "SPECIALTY", "ORGANIZATION", "REPRESENTATIVE"];
  var ACTION_FR = {
    SUBMITTED: "Dossier soumis",
    APPROVE: "Dossier approuvé",
    REJECT: "Dossier refusé",
    REQUEST_CHANGES: "Corrections demandées",
    SUSPEND: "Dossier suspendu",
    REOPEN: "Dossier réouvert",
    EVIDENCE_VALIDATE: "Justificatif validé",
    EVIDENCE_REFUSE: "Justificatif refusé",
    EVIDENCE_REQUEST_INFO: "Justificatif en cours d'examen",
    EVIDENCE_REPLACED: "Nouvelle version déposée",
    SPECIALTY_APPROVE: "Spécialité approuvée",
    SPECIALTY_REJECT: "Spécialité refusée",
    SPECIALTY_SUSPEND: "Spécialité suspendue",
  };
  var STATUS_FR = {
    NOT_STARTED: "Non commencé",
    DRAFT: "Brouillon",
    PENDING: "En attente",
    CHANGES_REQUESTED: "Corrections demandées",
    APPROVED: "Approuvé",
    REJECTED: "Refusé",
    SUSPENDED: "Suspendu",
    FOURNI: "Fourni",
    EN_COURS_DE_VERIFICATION: "En cours de vérification",
    VALIDE: "Validé",
    REFUSE: "Refusé",
    EXPIRE: "Expiré",
    REMPLACE: "Remplacé",
  };
  var SCOPE_FR = {
    CASE: "Dossier professionnel",
    ORGANIZATION: "Existence de l'organisation",
    REPRESENTATIVE: "Autorisation de représenter",
    SPECIALTY: "Compétence liée à une spécialité",
  };

  function tone(status) {
    if (status === "APPROVED") return "ok";
    if (status === "PENDING" || status === "CHANGES_REQUESTED" || status === "DRAFT" || status === "NOT_STARTED") return "warn";
    if (status === "REJECTED" || status === "SUSPENDED") return "danger";
    return "neutral";
  }

  function fmtDate(v) {
    if (!v) return "";
    var d = new Date(v);
    return isNaN(d.getTime()) ? "" : HireLinkApp.fmtDate(d);
  }

  function fmtSize(bytes) {
    if (!bytes) return "";
    if (bytes < 1024) return bytes + " o";
    if (bytes < 1048576) return Math.round(bytes / 1024) + " Ko";
    return (bytes / 1048576).toFixed(1).replace(".", ",") + " Mo";
  }

  function fail(err) {
    var msg = err && err.message ? err.message : "Erreur inattendue.";
    HireLinkApp.toast("Vérification", msg, "danger");
  }

  function load() {
    return HireLinkAPI.api("/verification/me", { noDedupe: true }).then(function (data) {
      state = data;
      render();
    }).catch(function (err) {
      $("vf-lead").textContent = err && err.message ? err.message : "Impossible de charger votre dossier.";
      HireLinkApp.toast("Vérification", "Le dossier n'a pas pu être chargé.", "danger");
    });
  }

  function render() {
    if (!state) return;
    var expert = state.type === "EXPERT";
    var status = state.status || "NOT_STARTED";

    $("vf-lead").textContent = expert
      ? "Le dossier vérifie votre identité, vos spécialités et vos compétences. Il ne remplace pas la vérification de votre e-mail."
      : "Le dossier vérifie votre organisation et votre qualité de représentant. Il ne remplace pas la vérification de votre e-mail.";

    var pill = $("vf-pill");
    pill.hidden = false;
    pill.textContent = state.statusLabel || status;
    pill.className = "vf-pill vf-pill--" + tone(status);

    var notice = $("vf-notice");
    notice.hidden = true;
    notice.className = "vf-notice";
    if (state.decisionNote && (status === "REJECTED" || status === "CHANGES_REQUESTED" || status === "SUSPENDED")) {
      notice.hidden = false;
      notice.classList.add("vf-notice--" + tone(status));
      notice.innerHTML = "<strong>" + esc(state.statusLabel || status) + "</strong><p>" + esc(state.decisionNote) + "</p>";
    } else if (status === "APPROVED" && state.nextReviewAt) {
      notice.hidden = false;
      notice.classList.add("vf-notice--ok");
      notice.innerHTML = "<strong>Dossier approuvé</strong><p>Prochaine revue prévue le " + esc(fmtDate(state.nextReviewAt)) + ".</p>";
    } else if (status === "PENDING") {
      notice.hidden = false;
      notice.classList.add("vf-notice--warn");
      notice.innerHTML = "<strong>Dossier en cours d'examen</strong><p>Chaque décision vous sera notifiée. Vous pouvez continuer à ajouter des justificatifs.</p>";
    }

    var progress = state.progress || { percent: 0, steps: [] };
    var bar = $("vf-bar");
    bar.setAttribute("aria-valuenow", String(progress.percent || 0));
    $("vf-bar-fill").style.width = (progress.percent || 0) + "%";
    $("vf-percent").textContent = (progress.percent || 0) + " %";
    $("vf-steps").innerHTML = (progress.steps || []).map(function (s) {
      return '<li class="' + (s.done ? "is-done" : "") + '"><span class="vf-step-dot" aria-hidden="true">' + (s.done ? "✓" : "") + "</span>" + esc(s.label) + "</li>";
    }).join("");

    var next = $("vf-next");
    next.hidden = !state.nextAction;
    next.textContent = state.nextAction || "";

    renderSubmit(status);
    renderKinds(expert);
    renderScopes(expert);
    renderSpecialtyCodeSelect(expert);
    renderEvidence();
    renderSpecialties(expert);
    renderHistory();
    renderOrg(expert);

    $("vf-role-hint").textContent = expert
      ? "Un dossier approuvé et au moins une spécialité approuvée rendent vos compétences visibles des candidats, une fois votre profil publié."
      : "Un dossier approuvé donne le badge « Entreprise vérifiée » sur vos offres et votre fiche. Vous pouvez publier sans dossier approuvé, avec la mention « Entreprise non vérifiée ».";
  }

  function renderSubmit(status) {
    var btn = $("vf-submit");
    var hint = $("vf-submit-hint");
    btn.hidden = true;
    if (status === "APPROVED") {
      hint.textContent = "Dossier approuvé : aucune soumission n'est nécessaire. Une modification ultérieure repasse par une nouvelle revue.";
    } else if (status === "PENDING") {
      hint.textContent = "Votre dossier est déjà en cours d'examen. Vous serez notifié de la décision.";
    } else {
      btn.hidden = false;
      btn.textContent = status === "NOT_STARTED" || status === "DRAFT" ? "Soumettre mon dossier" : "Soumettre à nouveau";
      hint.textContent = "La soumission vérifie la complétude côté serveur. Un dossier incomplet est refusé avec la liste exacte de ce qui manque.";
    }
  }

  /**
   * Types proposés : ordre et libellés du serveur, filtrés par les portées du dossier en cours.
   * La liste n'est plus recopiée dans le front : un type ajouté côté serveur apparaît ici sans modification.
   */
  function renderKinds(expert) {
    var catalog = state.kindCatalog || {};
    var allowed = state.kindScopes || {};
    var roleScopes = scopesOf(expert);
    var keys = Object.keys(catalog).filter(function (k) {
      return (allowed[k] || []).some(function (s) { return roleScopes.indexOf(s) >= 0; });
    });
    $("vf-kind").innerHTML = (keys.length ? keys : Object.keys(catalog)).map(function (k) {
      return '<option value="' + esc(k) + '">' + esc(catalog[k]) + "</option>";
    }).join("");
    syncKindRow();
  }

  /** Portées réellement utilisables : celles qu'au moins un type de preuve sert, côté serveur. */
  function scopesOf(expert) {
    var allowed = state.kindScopes || {};
    var wanted = expert ? ["CASE", "SPECIALTY"] : ["ORGANIZATION", "REPRESENTATIVE"];
    return SCOPE_ORDER.filter(function (s) {
      return wanted.indexOf(s) >= 0 && Object.keys(allowed).some(function (k) {
        return (allowed[k] || []).indexOf(s) >= 0;
      });
    });
  }

  function renderScopes(expert) {
    var select = $("vf-scope");
    var previous = select.value;
    var scopes = scopesOf(expert);
    select.innerHTML = scopes.map(function (s) {
      return '<option value="' + s + '">' + esc(SCOPE_FR[s] || s) + "</option>";
    }).join("");
    if (previous && scopes.indexOf(previous) >= 0) select.value = previous;
    select.onchange = function () { syncSpecialtyRow(); syncKindRow(); };
    syncSpecialtyRow();
    syncKindRow();
  }

  /** Le serveur refuse un type hors de portée : le front ne propose que les combinaisons acceptées. */
  function syncKindRow() {
    var select = $("vf-kind"), allowed = state.kindScopes || {};
    if (!select || !select.options.length) return;
    var scope = $("vf-scope").value;
    var previous = select.value;
    var keep = [];
    Array.prototype.forEach.call(select.options, function (o) {
      if ((allowed[o.value] || []).indexOf(scope) >= 0) keep.push(o.value);
    });
    if (keep.length) {
      select.innerHTML = keep.map(function (k) {
        return '<option value="' + esc(k) + '">' + esc((state.kindCatalog || {})[k] || k) + "</option>";
      }).join("");
    }
    if (previous && keep.indexOf(previous) >= 0) select.value = previous;
    syncProofFields();
  }

  /** Document obligatoire, lien réservé aux preuves qui SONT une page publique (LinkedIn, portfolio). */
  function syncProofFields() {
    var kind = $("vf-kind").value, link = $("vf-url"), file = $("vf-file");
    if (!link || !file) return;
    var byLink = (state.linkProofKinds || []).indexOf(kind) >= 0;
    $("vf-url-row").hidden = false;
    link.required = byLink;
    file.required = !byLink;
    $("vf-file-note").textContent = byLink
      ? "Facultatif : le lien suffit pour ce type de preuve."
      : "Obligatoire : un lien seul ne peut pas être vérifié.";
    $("vf-url-note").textContent = byLink
      ? (kind === "LINKEDIN" ? "Lien attendu : linkedin.com/in/…" : "Lien vers la page publique.")
      : "Sans objet pour ce type : déposez le document.";
    var note = $("vf-replaces-note");
    if (note && replacesId) note.textContent = "Ce dépôt remplacera la version « " + replacesLabel + " ». L'ancienne reste archivée et consultable dans l'historique.";
  }

  function setReplacement(id) {
    var row = (state.evidence || []).filter(function (e) { return String(e.id) === String(id); })[0];
    if (!row) return;
    replacesId = row.id;
    replacesLabel = row.label || row.kindLabel || "version précédente";
    var kind = $("vf-kind");
    if (kind) {
      var opt = Array.prototype.filter.call(kind.options, function (o) { return o.value === row.kind; })[0];
      if (opt) kind.value = row.kind;
    }
    var scope = $("vf-scope");
    if (row.scope && scope) {
      var so = Array.prototype.filter.call(scope.options, function (o) { return o.value === row.scope; })[0];
      if (so) { scope.value = row.scope; syncSpecialtyRow(); syncKindRow(); }
    }
    if (row.specialtyCode && $("vf-specialty-code")) $("vf-specialty-code").value = row.specialtyCode;
    syncProofFields();
    $("vf-replaces-note").hidden = false;
    $("vf-add").textContent = "Déposer la nouvelle version";
    $("vf-label").focus();
    $("vf-evidence-form").scrollIntoView({ behavior: "smooth", block: "center" });
  }

  function clearReplacement() {
    replacesId = null;
    replacesLabel = "";
    var note = $("vf-replaces-note");
    if (note) { note.hidden = true; note.textContent = ""; }
    var btn = $("vf-add");
    if (btn) btn.textContent = "Ajouter le justificatif";
  }

  function syncSpecialtyRow() {
    var row = $("vf-specialty-code-row");
    var expert = state && state.type === "EXPERT";
    var wanted = expert && $("vf-scope").value === "SPECIALTY";
    row.hidden = !wanted;
  }

  function renderSpecialtyCodeSelect(expert) {
    var select = $("vf-specialty-code");
    if (!expert) return;
    var rows = state.specialties || [];
    select.innerHTML = rows.length
      ? rows.map(function (s) {
          return '<option value="' + esc(s.code) + '">' + esc(s.label) + (s.status === "APPROVED" ? " (approuvée)" : "") + "</option>";
        }).join("")
      : '<option value="">Ajoutez d\'abord une spécialité</option>';
    syncSpecialtyRow();
  }

  function renderEvidence() {
    var list = $("vf-evidence-list");
    var rows = state.evidence || [];
    if (!rows.length) {
      list.innerHTML = '<li class="vf-empty">Aucun justificatif pour le moment.</li>';
      return;
    }
    list.innerHTML = rows.map(function (e) {
      var meta = [SCOPE_FR[e.scope] || e.scope, fmtDate(e.createdAt)].filter(Boolean).join(" · ");
      var file = e.hasFile ? '<span class="vf-ev-file">' + esc(e.fileName || "Fichier") + (e.fileSize ? " · " + esc(fmtSize(e.fileSize)) : "") + "</span>" : "";
      var refusal = e.refusalReason ? '<p class="vf-ev-refusal">Motif : ' + esc(e.refusalReason) + "</p>" : "";
      var archived = e.status === "REMPLACE";
      var canDelete = !archived && e.status !== "VALIDE";
      var canReplace = canDelete;
      var canOpen = e.hasFile || e.link;
      var specialty = e.specialtyCode ? ' <span class="vf-ev-spec">' + esc(e.specialtyCode) + "</span>" : "";
      var version = e.replacedBy ? '<span class="vf-ev-spec">version remplacée</span>' : "";
      var bank = e.bankDetail ? '<span class="vf-ev-spec">donnée de paiement, privée</span>' : "";
      var toneStatus = archived ? "REMPLACE" : e.status === "VALIDE" ? "APPROVED" : e.status === "REFUSE" ? "REJECTED" : "PENDING";
      return '<li class="vf-ev' + (archived ? " vf-ev--archived" : "") + '" data-id="' + e.id + '">' +
        '<div class="vf-ev-main">' +
          '<div class="vf-ev-title"><strong>' + esc(e.label || "Justificatif") + "</strong>" +
            '<span class="vf-ev-kind">' + esc(e.kindLabel || e.kind) + "</span>" + specialty + bank +
            '<span class="vf-badge vf-badge--' + tone(toneStatus) + '">' + esc(STATUS_FR[e.status] || e.statusLabel || e.status) + "</span></div>" +
          '<p class="vf-ev-meta">' + esc(meta) + " " + file + " " + version + "</p>" +
          refusal +
        "</div>" +
        '<div class="vf-ev-actions">' +
          (canOpen ? '<button type="button" class="btn btn-ghost btn-sm" data-open="' + e.id + '">Ouvrir</button>' : "") +
          (archived ? "" : '<button type="button" class="btn btn-ghost btn-sm" data-replace="' + e.id + '">Remplacer</button>') +
          (canDelete ? '<button type="button" class="btn btn-ghost btn-sm vf-danger" data-del="' + e.id + '">Retirer</button>' : "") +
        "</div>" +
      "</li>";
    }).join("");
  }

  function renderSpecialties(expert) {
    var card = $("vf-specialties-card");
    card.hidden = !expert;
    if (!expert) return;
    var rows = state.specialties || [];
    var proofKinds = state.specialtyProofKinds || {};
    var catalog = state.kindCatalog || {};
    $("vf-specialty-list").innerHTML = rows.length
      ? rows.map(function (s) {
          var approved = s.status === "APPROVED";
          var accepted = (proofKinds[s.code] || []).map(function (k) { return catalog[k] || k; });
          return '<li class="vf-spec" data-id="' + s.id + '">' +
            "<div><strong>" + esc(s.label) + "</strong>" +
              '<span class="vf-badge vf-badge--' + tone(approved ? "APPROVED" : s.status === "REJECTED" ? "REJECTED" : "PENDING") + '">' + esc(s.statusLabel || s.status) + "</span>" +
              (approved ? "" : '<p class="vf-ev-meta">Preuves acceptées pour cette spécialité : ' + esc(accepted.join(", ") || "aucune") + "</p>") +
              (s.note ? '<p class="vf-ev-meta">' + esc(s.note) + "</p>" : "") +
            "</div>" +
            (approved ? "" : '<button type="button" class="btn btn-ghost btn-sm" data-proof-spec="' + esc(s.code) + '">Déposer une preuve</button>' +
              '<button type="button" class="btn btn-ghost btn-sm vf-danger" data-del-spec="' + s.id + '">Retirer</button>') +
          "</li>";
        }).join("")
      : '<li class="vf-empty">Aucune spécialité demandée.</li>';
    var specialties = state.specialtyCatalog || {};
    var requested = {};
    rows.forEach(function (s) { requested[s.code] = true; });
    var options = Object.keys(specialties).filter(function (c) { return !requested[c]; }).map(function (c) {
      return '<option value="' + esc(c) + '">' + esc(specialties[c]) + "</option>";
    });
    $("vf-specialty-select").innerHTML = options.length ? options.join("") : '<option value="">Toutes vos spécialités sont déjà demandées</option>';
    $("vf-specialty-form").querySelector("button").disabled = !options.length;
  }

  /** Prépare le formulaire pour une preuve rattachée à une spécialité donnée. */
  function targetSpecialty(code) {
    var scope = $("vf-scope");
    var opt = Array.prototype.filter.call(scope.options, function (o) { return o.value === "SPECIALTY"; })[0];
    if (!opt) {
      HireLinkApp.toast("Spécialité", "Portée « spécialité » indisponible pour ce dossier.", "warn");
      return;
    }
    scope.value = "SPECIALTY";
    syncSpecialtyRow();
    syncKindRow();
    var select = $("vf-specialty-code");
    if (select) select.value = code;
    var kinds = (state.specialtyProofKinds || {})[code] || [];
    var kind = $("vf-kind");
    if (kinds.length && kind) {
      var usable = kinds.filter(function (k) {
        return Array.prototype.some.call(kind.options, function (o) { return o.value === k; });
      });
      if (usable.length) kind.value = usable[0];
    }
    syncProofFields();
    $("vf-evidence-form").scrollIntoView({ behavior: "smooth", block: "center" });
    $("vf-label").focus();
  }

  function renderHistory() {
    var rows = (state.history || []).slice().reverse();
    $("vf-history").innerHTML = rows.length
      ? rows.map(function (h) {
          var label = ACTION_FR[h.action] || h.action;
          var meta = [fmtDate(h.at)];
          if (h.toStatus && h.toStatus !== h.fromStatus) meta.push((STATUS_FR[h.fromStatus] || h.fromStatus || "État précédent") + " → " + (STATUS_FR[h.toStatus] || h.toStatus));
          if (h.evidenceLabel) meta.push("Justificatif : " + h.evidenceLabel);
          if (h.specialtyCode) meta.push("Spécialité : " + h.specialtyCode);
          if (h.checkedItems) meta.push("Points vérifiés : " + h.checkedItems);
          return '<li class="vf-hist vf-hist--' + tone(h.toStatus) + '">' +
            '<span class="vf-hist-dot" aria-hidden="true"></span>' +
            "<div><strong>" + esc(label) + "</strong>" +
            '<p class="vf-ev-meta">' + esc(meta.filter(Boolean).join(" · ")) + "</p>" +
            (h.reason ? '<p class="vf-hist-reason">' + esc(h.reason) + "</p>" : "") +
            "</div></li>";
        }).join("")
      : '<li class="vf-empty">Aucune décision enregistrée.</li>';
  }

  function renderOrg(expert) {
    var card = $("vf-org-card");
    card.hidden = expert;
    if (expert) return;
    var org = state.organization;
    $("vf-org").innerHTML = org
      ? [
          ["Nom", org.name],
          ["Identifiant légal (ICE)", org.ice],
          ["Site", org.website],
          ["Secteur", org.sector],
          ["Ville", org.city],
        ].filter(function (r) { return r[1]; }).map(function (r) {
          return "<dt>" + esc(r[0]) + "</dt><dd>" + esc(r[1]) + "</dd>";
        }).join("")
      : '<dt>Organisation</dt><dd>Aucune organisation rattachée à votre compte.</dd>';
  }

  /* --------------------------------------------------------------- actions */

  function addEvidence(ev) {
    ev.preventDefault();
    if (busy) return;
    var form = ev.target;
    var kind = $("vf-kind").value;
    var file = $("vf-file").files && $("vf-file").files[0];
    var url = $("vf-url").value.trim();
    var byLink = (state.linkProofKinds || []).indexOf(kind) >= 0;
    if (!file && !byLink) {
      HireLinkApp.toast("Justificatif", "Ajoutez le document : seul un profil LinkedIn ou un portfolio peut être donné par lien.", "warn");
      return;
    }
    if (!file && byLink && !url) {
      HireLinkApp.toast("Justificatif", "Ce justificatif est une page publique : indiquez le lien.", "warn");
      return;
    }
    if (url && !byLink) {
      HireLinkApp.toast("Justificatif", "Ce type de preuve se dépose en fichier : un lien ne peut pas être vérifié.", "warn");
      return;
    }
    if (kind === "LINKEDIN" && url && !/^(https?:\/\/)?(www\.)?linkedin\.com\/in\//i.test(url)) {
      HireLinkApp.toast("Justificatif", "Le lien doit pointer vers un profil LinkedIn (linkedin.com/in/…).", "warn");
      return;
    }
    if (file) {
      if (file.size > 5000000) {
        HireLinkApp.toast("Justificatif", "Le fichier dépasse 5 Mo.", "warn");
        return;
      }
      if (!/\.(pdf|jpe?g|png)$/i.test(file.name)) {
        HireLinkApp.toast("Justificatif", "Formats acceptés : PDF, JPG ou PNG.", "warn");
        return;
      }
    }
    if (!$("vf-specialty-code-row").hidden && !$("vf-specialty-code").value) {
      HireLinkApp.toast("Justificatif", "Choisissez la spécialité concernée par ce justificatif.", "warn");
      return;
    }
    var fd = new FormData();
    fd.append("kind", kind);
    fd.append("label", $("vf-label").value.trim());
    if ($("vf-purpose").value.trim()) fd.append("purpose", $("vf-purpose").value.trim());
    fd.append("scope", $("vf-scope").value);
    if (!$("vf-specialty-code-row").hidden && $("vf-specialty-code").value) fd.append("specialtyCode", $("vf-specialty-code").value);
    if (url) fd.append("url", url);
    if (file) fd.append("file", file);
    if (replacesId) fd.append("replaces", String(replacesId));
    busy = true;
    var btn = $("vf-add");
    btn.disabled = true;
    HireLinkAPI.api("/verification/me/evidence", { method: "POST", formData: fd }).then(function () {
      form.reset();
      clearReplacement();
      syncSpecialtyRow();
      syncKindRow();
      HireLinkApp.toast("Justificatif", "Justificatif ajouté. Il sera vérifié par l'équipe.", "ok");
      return load();
    }).catch(fail).finally(function () {
      busy = false;
      btn.disabled = false;
    });
  }

  function deleteEvidence(id) {
    var row = (state.evidence || []).filter(function (e) { return String(e.id) === String(id); })[0];
    Mascotte.confirm({
      title: "Retirer ce justificatif ?",
      description: (row ? "« " + (row.label || row.kindLabel) + " » " : "") + "sera supprimé définitivement. Un justificatif déjà validé ne peut plus être retiré.",
      confirmLabel: "Retirer",
      danger: true,
    }).then(function (yes) {
      if (!yes) return;
      HireLinkAPI.api("/verification/me/evidence/" + id, { method: "DELETE" })
        .then(function () { HireLinkApp.toast("Justificatif", "Justificatif retiré.", "ok"); return load(); })
        .catch(fail);
    });
  }

  function openEvidence(id) {
    var row = (state.evidence || []).filter(function (e) { return String(e.id) === String(id); })[0];
    if (!row) return;
    if (row.hasFile) {
      HireLinkAPI.openFile("/verification/evidence/" + id + "/file").catch(fail);
    } else if (row.link) {
      window.open(row.link, "_blank", "noopener");
    }
  }

  function addSpecialty(ev) {
    ev.preventDefault();
    var code = $("vf-specialty-select").value;
    if (!code) return;
    HireLinkAPI.api("/verification/me/specialties", {
      method: "POST",
      body: { code: code, note: $("vf-specialty-note").value.trim() || null },
    }).then(function () {
      $("vf-specialty-note").value = "";
      HireLinkApp.toast("Spécialité", "Demande envoyée : elle sera vérifiée séparément.", "ok");
      return load();
    }).catch(fail);
  }

  function deleteSpecialty(id) {
    Mascotte.confirm({
      title: "Retirer cette spécialité ?",
      description: "La demande sera supprimée. Une spécialité déjà approuvée ne peut pas être retirée par vous.",
      confirmLabel: "Retirer",
      danger: true,
    }).then(function (yes) {
      if (!yes) return;
      HireLinkAPI.api("/verification/me/specialties/" + id, { method: "DELETE" })
        .then(function () { HireLinkApp.toast("Spécialité", "Spécialité retirée.", "ok"); return load(); })
        .catch(fail);
    });
  }

  function submitDossier() {
    if (busy) return;
    Mascotte.confirm({
      title: "Soumettre mon dossier ?",
      description: "L'équipe HireLink vérifiera les éléments fournis. Une décision motivée vous sera notifiée.",
      confirmLabel: "Soumettre",
    }).then(function (yes) {
      if (!yes) return;
      busy = true;
      var btn = $("vf-submit");
      btn.disabled = true;
      HireLinkAPI.api("/verification/me/submit", { method: "POST" }).then(function (data) {
        state = data;
        render();
        HireLinkApp.toast("Dossier", "Dossier soumis. Vous serez notifié de la décision.", "ok");
      }).catch(function (err) {
        if (err && err.status === 400) {
          HireLinkApp.toast("Dossier incomplet", err.message, "warn");
          return load();
        }
        fail(err);
      }).finally(function () {
        busy = false;
        btn.disabled = false;
      });
    });
  }

  /* --------------------------------------------------------------- bindings */

  $("vf-evidence-form").addEventListener("submit", addEvidence);
  $("vf-specialty-form").addEventListener("submit", addSpecialty);
  $("vf-submit").addEventListener("click", submitDossier);
  $("vf-kind").addEventListener("change", syncProofFields);

  /* T3 : l'IA propose l'intitulé du justificatif ; Accepter l'écrit, Refuser garde la saisie. */
  var labelAi = $("vf-label-ai");
  if (labelAi) {
    labelAi.addEventListener("click", function () {
      if (!window.HireLinkCredits) return;
      var value = function (id) { return (($(id) || {}).value || "").trim(); };
      labelAi.disabled = true;
      HireLinkCredits.review({
        title: "Intitulé proposé",
        description: "Accepter écrit l'intitulé du justificatif · Refuser garde le vôtre.",
        fetch: function () {
          return HireLinkCredits.run("/ai/proof-description", {
            kind: value("vf-kind"),
            scope: value("vf-scope"),
            specialty: value("vf-specialty-code"),
            detail: value("vf-purpose") || value("vf-label"),
          }, { timeoutMs: 60000 }).then(function (data) {
            var s = (data && data.suggestion) || {};
            return [{ label: "Intitulé du justificatif", value: s.text || data.content || "", rows: 1, maxlength: s.maxLength || 200 }];
          });
        },
        onAccept: function (values) {
          var input = $("vf-label");
          if (!input) return;
          input.value = String(values[0] || "").slice(0, 200);
          input.focus();
          HireLinkApp.toast("Justificatif", "Intitulé appliqué — vous pouvez encore le modifier.", "ok");
        },
      }).catch(function (err) {
        if (!err || !err.handled) HireLinkApp.toast("Aide IA", (err && err.message) || "Analyse indisponible.", "danger");
      }).finally(function () {
        labelAi.disabled = false;
      });
    });
  }

  document.addEventListener("click", function (e) {
    var open = e.target.closest("[data-open]");
    if (open) { openEvidence(open.getAttribute("data-open")); return; }
    var replace = e.target.closest("[data-replace]");
    if (replace) { setReplacement(replace.getAttribute("data-replace")); return; }
    var proofSpec = e.target.closest("[data-proof-spec]");
    if (proofSpec) { targetSpecialty(proofSpec.getAttribute("data-proof-spec")); return; }
    var del = e.target.closest("[data-del]");
    if (del) { deleteEvidence(del.getAttribute("data-del")); return; }
    var delSpec = e.target.closest("[data-del-spec]");
    if (delSpec) deleteSpecialty(delSpec.getAttribute("data-del-spec"));
  });

  if (window.HireLinkCredits) HireLinkCredits.paintCosts(document);
  load();
})(window);
