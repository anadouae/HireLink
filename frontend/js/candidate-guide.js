/** Rappel candidat fondé sur la progression unique du serveur. */
(function (global) {
  "use strict";

  var state = { progress: null, transient: "", error: "" };
  var listening = false;

  function session() {
    return (global.HireLinkApp && HireLinkApp.getSession && HireLinkApp.getSession())
      || (global.HireLinkAPI && HireLinkAPI.getSession && HireLinkAPI.getSession())
      || null;
  }

  function isCandidate() {
    var current = session();
    return !!(current && current.role === "CANDIDAT");
  }

  function onProfilePage() {
    return /candidate-profile\.html$/.test(location.pathname);
  }

  function formatPercent(value) {
    return new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 1 }).format(value);
  }

  function label() {
    if (state.transient === "extracting") return "Lecture du CV…";
    if (state.transient === "review") return "Confirmer votre CV";
    if (state.error) return "Progression indisponible";
    if (!state.progress) return "";
    return state.progress.percent === 100
      ? "Profil complet"
      : "Étape suivante : " + state.progress.nextStepLabel;
  }

  function hint() {
    if (state.error) return "La progression n’a pas pu être chargée : " + state.error;
    if (!state.progress) return "Chargement de la progression du profil.";
    if (state.progress.draft) {
      return "Brouillon : " + formatPercent(state.progress.percent) + " %, prochaine étape : " + state.progress.nextStepLabel;
    }
    return "Profil à " + formatPercent(state.progress.percent) + " %, prochaine étape : " + state.progress.nextStepLabel;
  }

  function targetView() {
    return state.progress && state.progress.nextStepKey === "cv" ? "cv" : "profile";
  }

  function hrefFor(view) {
    return "candidate-profile.html" + (view === "cv" ? "#cv" : "#profil");
  }

  function goView(view) {
    if (onProfilePage() && typeof global.setCandidateProfileView === "function") {
      global.setCandidateProfileView(view);
      var main = document.getElementById("rc-content");
      if (main && main.scrollIntoView) main.scrollIntoView({ block: "start", behavior: "smooth" });
      return;
    }
    location.href = hrefFor(view);
  }

  function ensureNudge() {
    var bar = document.getElementById("rc-topbar");
    if (!bar) return null;
    var element = document.getElementById("cg-nav-nudge");
    if (element && bar.contains(element)) return element;
    element = document.createElement("a");
    element.id = "cg-nav-nudge";
    element.className = "cg-nav-nudge";
    element.hidden = true;
    element.innerHTML = '<span class="cg-nav-dot" aria-hidden="true"></span><strong></strong>';
    element.addEventListener("click", function (event) {
      if (!onProfilePage()) return;
      event.preventDefault();
      goView(targetView());
    });
    var actions = bar.querySelector(".rc-actions");
    if (actions) bar.insertBefore(element, actions);
    else bar.appendChild(element);
    return element;
  }

  function paint() {
    var element = ensureNudge();
    if (!element) return;
    if (!isCandidate() || (!state.progress && !state.error && !state.transient)) {
      element.hidden = true;
      return;
    }
    var text = label();
    element.hidden = false;
    element.href = hrefFor(targetView());
    element.title = hint();
    element.setAttribute("aria-label", text + ". " + hint());
    element.classList.toggle("is-busy", state.transient === "extracting");
    element.querySelector("strong").textContent = text;
  }

  function refresh() {
    if (!global.HireLinkAPI || !HireLinkAPI.api) return Promise.resolve();
    return HireLinkAPI.api("/me/progress", { method: "POST", body: {} })
      .then(function (progress) {
        state.progress = progress;
        state.error = "";
        paint();
      })
      .catch(function (error) {
        state.progress = null;
        state.error = error.message || "Erreur inconnue";
        paint();
      });
  }

  function mount() {
    if (!isCandidate()) return;
    paint();
    refresh();
    if (listening) return;
    listening = true;
    document.addEventListener("hirelink:guide", function (event) {
      var detail = (event && event.detail) || {};
      if (detail.phase === "extracting" || detail.phase === "review") state.transient = detail.phase;
      else if (detail.phase === "clear") state.transient = "";
      if (detail.refresh) {
        state.transient = detail.phase === "review" ? "review" : "";
        refresh();
      } else {
        paint();
      }
    });
    document.addEventListener("hirelink:progress", function (event) {
      if (!event || !event.detail) return;
      state.progress = event.detail;
      state.error = "";
      paint();
    });
    var top = document.getElementById("rc-topbar");
    if (top && global.MutationObserver) {
      new MutationObserver(function () {
        if (!document.getElementById("cg-nav-nudge")) paint();
      }).observe(top, { childList: true });
    }
  }

  global.CandidateGuide = { mount: mount, refresh: refresh, paint: paint };

  function boot() {
    if (global.HireLinkApp && document.getElementById("rc-topbar")) mount();
  }
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", function () { setTimeout(boot, 0); });
  } else {
    setTimeout(boot, 0);
  }
})(window);
