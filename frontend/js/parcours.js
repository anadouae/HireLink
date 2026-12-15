/** Page « Mon parcours » : étapes faites / à faire par rôle, et profil professionnel du recruteur. */
(function (global) {
  "use strict";

  var session = HireLinkApp.mount({ active: "parcours", title: "Mon parcours" });
  if (!session) return;

  var RC = HireLinkApp;
  var esc = RC.esc;
  var $ = function (id) { return document.getElementById(id); };
  var role = session.role;
  var state = null;
  var me = null;
  var org = null;
  var saving = false;

  function fail(msg) {
    RC.toast("Parcours", msg || "Erreur inattendue.", "danger");
  }

  function showError(msg) {
    $("pr-error").hidden = false;
    $("pr-error-msg").textContent = msg || "Impossible de charger votre parcours.";
    $("pr-steps").innerHTML = "";
    $("pr-extra").innerHTML = "";
    $("pr-lead").textContent = "Le parcours n’a pas pu être chargé.";
  }

  function load() {
    $("pr-error").hidden = true;
    var calls = [HireLinkAPI.api("/onboarding/me", { noDedupe: true })];
    if (role === "RECRUTEUR") {
      calls.push(HireLinkAPI.api("/me", { noDedupe: true }).catch(function () { return null; }));
      calls.push(HireLinkAPI.api("/organizations/mine", { noDedupe: true }).catch(function () { return null; }));
    }
    return Promise.all(calls).then(function (res) {
      state = res[0];
      if (role === "RECRUTEUR") {
        me = res[1];
        org = res[2];
      }
      render();
      fillRecruiterForm();
      return state;
    }).catch(function (err) {
      showError(err && err.message);
    });
  }

  function currentIndex(steps) {
    if (!state || state.complete) return -1;
    for (var i = 0; i < steps.length; i++) {
      if (!steps[i].done && !steps[i].optional) return i;
    }
    return -1;
  }

  function hrefOf(raw) {
    if (!raw) return "";
    if (raw.indexOf("parcours.html#") === 0) return "#" + raw.slice("parcours.html#".length);
    if (raw === "parcours.html") return "#pr-steps";
    return raw;
  }

  function renderSteps() {
    var steps = state.steps || [];
    var cur = currentIndex(steps);
    $("pr-steps").innerHTML = steps.map(function (s, i) {
      var isDone = !!s.done;
      var isCur = i === cur;
      var tag = isDone ? "Fait" : isCur ? "À faire maintenant" : s.optional ? "Facultatif" : "À venir";
      var tagCls = isDone ? "pr-tag--done" : isCur ? "pr-tag--current" : s.optional ? "pr-tag--optional" : "pr-tag--todo";
      var cls = "pr-step" + (isDone ? " is-done" : "") + (isCur ? " is-current" : "");
      var href = hrefOf(s.actionHref);
      var action = !isDone && s.actionLabel && href
        ? '<a class="btn ' + (isCur ? "btn-primary" : "btn-soft") + ' btn-sm" href="' + esc(href) + '">' + esc(s.actionLabel) + "</a>"
        : "";
      return '<li class="' + cls + '">' +
        '<span class="pr-step-dot" aria-hidden="true">' + (isDone ? "✓" : String(i + 1)) + "</span>" +
        '<div class="pr-step-body">' +
          '<div class="pr-step-top"><h2>' + esc(s.title || "") + '</h2><span class="pr-tag ' + tagCls + '">' + tag + "</span></div>" +
          '<p class="pr-step-desc">' + esc(s.description || "") + "</p>" +
          (action ? '<div class="pr-step-foot">' + action + "</div>" : "") +
        "</div></li>";
    }).join("");
  }

  function renderExtra() {
    var f = state.flags || {};
    var bits = [];
    if (state.role === "CANDIDAT") {
      if (!f.hasProfileData) {
        bits.push('<section class="pr-card"><h2>Correspondance non calculée</h2>' +
          "<p>Sans compétences, langues, expériences ou formations confirmées, aucun score de correspondance n’est calculé — <strong>même avec l’abonnement Pro</strong>. Vous pouvez quand même parcourir les offres et postuler.</p></section>");
      } else {
        bits.push('<section class="pr-card"><h2>Correspondance active</h2>' +
          "<p>La correspondance est calculée à partir des éléments confirmés de votre profil. Vous pouvez modifier votre profil à tout moment ; les offres restent accessibles avec ou sans score.</p>" +
          '<div class="pr-step-foot"><a class="btn btn-soft btn-sm" href="candidate-profile.html">Modifier mon profil</a></div></section>');
      }
    } else if (state.role === "RECRUTEUR") {
      if (f.suspended) {
        bits.push('<section class="pr-card"><h2>Publication désactivée</h2>' +
          "<p>La vérification de votre entreprise est suspendue. La publication d’offres est désactivée ; contactez le support pour faire réexaminer votre dossier.</p>" +
          '<div class="pr-step-foot"><a class="btn btn-soft btn-sm" href="../support.html">Contacter le support</a></div></section>');
      } else if (f.canPublish) {
        bits.push('<section class="pr-card"><h2>Publication d’offres</h2>' +
          "<p>Votre profil professionnel est complet : vous pouvez publier une offre dès maintenant" +
          (f.organizationVerified
            ? '. Votre entreprise est vérifiée : le badge « Entreprise vérifiée » apparaît sur vos offres et votre fiche.'
            : ' avec la mention <strong>« Entreprise non vérifiée »</strong>. Le badge « Entreprise vérifiée » s’obtient en faisant valider votre dossier de vérification.') +
          "</p>" +
          '<div class="pr-step-foot"><a class="btn btn-primary btn-sm" href="recruiter-offers.html#new">Nouvelle offre</a>' +
          (f.organizationVerified ? "" : '<a class="btn btn-soft btn-sm" href="verification.html">Ouvrir mon dossier de vérification</a>') +
          "</div></section>");
      } else {
        bits.push('<section class="pr-card"><h2>Publication d’offres</h2>' +
          "<p>Complétez votre profil professionnel ci-dessous pour pouvoir publier vos offres. Tant que l’entreprise n’est pas vérifiée, les offres portent la mention « Entreprise non vérifiée » ; la vérification reste facultative pour publier et sert à obtenir le badge.</p></section>");
      }
    } else if (state.role === "FORMATEUR") {
      if (f.visibleToCandidates) {
        bits.push('<section class="pr-card"><h2>Profil visible</h2>' +
          "<p>Votre profil est validé : vous apparaissez dans les suggestions et les candidats peuvent réserver vos créneaux.</p>" +
          '<div class="pr-step-foot"><a class="btn btn-soft btn-sm" href="trainer.html">Ouvrir mon espace expert</a></div></section>');
      } else {
        bits.push('<section class="pr-card"><h2>Visibilité dans les suggestions</h2>' +
          "<p>Vous accédez à votre espace expert dès maintenant, mais vous n’apparaissez <strong>pas dans les suggestions</strong> et vous n’êtes <strong>pas réservable</strong> tant que votre profil professionnel, l’engagement expert, votre dossier de vérification et au moins une spécialité ne sont pas validés.</p>" +
          '<div class="pr-step-foot"><a class="btn btn-primary btn-sm" href="trainer.html">Compléter mon profil expert</a><a class="btn btn-soft btn-sm" href="verification.html">Ouvrir mon dossier</a></div></section>');
      }
    } else if (state.role === "ADMINISTRATEUR") {
      bits.push('<section class="pr-card"><h2>Administration</h2><p>Votre espace administrateur donne accès à la vérification, à la modération et à l’assistance.</p>' +
        '<div class="pr-step-foot"><a class="btn btn-soft btn-sm" href="admin.html">Ouvrir l’administration</a></div></section>');
    }
    $("pr-extra").innerHTML = bits.join("");
  }

  function render() {
    if (!state) return;
    $("pr-title").textContent = state.title || "Mon parcours";
    $("pr-lead").textContent = state.subtitle || "";
    var badge = $("pr-state");
    badge.hidden = false;
    badge.className = "pr-state " + (state.complete ? "is-done" : "is-todo");
    badge.textContent = state.complete ? "Parcours terminé" : "En cours";
    renderSteps();
    renderExtra();
    $("pr-recruteur-card").hidden = state.role !== "RECRUTEUR";
  }

  function isPlaceholderName(fullName, email) {
    var full = String(fullName || "").trim();
    if (!full) return true;
    var local = String(email || "").split("@")[0];
    return local && (full.toLowerCase() === local.toLowerCase());
  }

  function fillRecruiterForm() {
    if (role !== "RECRUTEUR" || !me) return;
    var hasParts = (me.firstName && String(me.firstName).trim()) || (me.lastName && String(me.lastName).trim());
    $("pr-fullname").value = hasParts || !isPlaceholderName(me.fullName, me.email) ? (me.fullName || "") : "";
    var orgName = org && org.name && org.name.trim() !== "Organisation" ? org.name : "";
    $("pr-company").value = orgName || me.company || "";
    $("pr-jobtitle").value = me.jobTitle || "";
    $("pr-phone").value = me.phone || "";
    $("pr-city").value = (me.city && String(me.city).trim()) || (org && org.city) || "";
    $("pr-website").value = (org && org.website) || "";
    $("pr-ice").value = (org && org.ice) || me.companyIce || "";
  }

  function setMsg(text, tone) {
    var el = $("pr-form-msg");
    el.textContent = text || "";
    el.className = "pr-form-msg" + (tone ? " is-" + tone : "");
  }

  function bindForm() {
    var form = $("pr-recruteur-form");
    if (!form) return;
    form.addEventListener("submit", function (e) {
      e.preventDefault();
      if (saving) return;
      if (!form.reportValidity()) return;
      var fullName = $("pr-fullname").value.trim();
      var company = $("pr-company").value.trim();
      var jobTitle = $("pr-jobtitle").value.trim();
      var phone = $("pr-phone").value.trim();
      var city = $("pr-city").value.trim();
      var website = $("pr-website").value.trim();
      var rawIce = $("pr-ice").value.trim();
      var ice = rawIce.replace(/\D/g, "");
      if (rawIce && ice.length !== 15) {
        setMsg("L’ICE doit contenir exactement 15 chiffres (ou rester vide).", "error");
        $("pr-ice").focus();
        return;
      }
      if (!fullName || !company || !jobTitle || !phone || !city) {
        setMsg("Renseignez tous les champs obligatoires.", "error");
        return;
      }
      var btn = $("pr-save");
      saving = true;
      RC.busy(btn, true);
      setMsg("Enregistrement…", "");
      var canEditOrg = !org || org.myRole === "OWNER" || org.myRole === "RECRUTEUR";
      HireLinkAPI.api("/me", {
        method: "PATCH",
        body: { fullName: fullName, company: company, jobTitle: jobTitle, phone: phone, city: city }
      }).then(function () {
        if (!canEditOrg) return null;
        var orgBody = { name: company, city: city, website: website };
        if (ice) orgBody.ice = ice;
        return HireLinkAPI.api("/organizations/mine", { method: "PUT", body: orgBody });
      }).then(function () {
        if (RC.paintProfile) RC.paintProfile();
        return RC.refreshOnboarding ? RC.refreshOnboarding() : null;
      }).then(function () {
        return load();
      }).then(function () {
        setMsg("Profil professionnel enregistré" + (canEditOrg ? "." : " (la fiche entreprise reste gérée par le créateur de l’espace)."), "ok");
        RC.toast("Parcours", "Profil professionnel enregistré.", "ok");
      }).catch(function (err) {
        var msg = err && err.message ? err.message : "Enregistrement impossible.";
        setMsg(msg, "error");
        fail(msg);
      }).finally(function () {
        saving = false;
        RC.busy(btn, false);
      });
    });
  }

  function scrollHash() {
    if (!location.hash) return;
    var target = document.getElementById(location.hash.slice(1));
    if (target) setTimeout(function () { target.scrollIntoView({ behavior: "smooth", block: "start" }); }, 60);
  }

  $("pr-retry").addEventListener("click", load);
  bindForm();
  load().then(scrollHash);
  window.addEventListener("hashchange", scrollHash);
  document.addEventListener("rc:onboarding", function (e) {
    if (!e.detail) return;
    state = e.detail;
    render();
  });
})(window);
