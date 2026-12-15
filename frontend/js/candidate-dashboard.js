/** Tableau de bord candidat : l'essentiel, suivi des candidatures, prochaines étapes, profil et offres conseillées. */
(function (global) {
  const RC = HireLinkApp;
  const session = RC.mount({});
  if (!session) return;

  const $ = (id) => document.getElementById(id);
  const esc = RC.esc;
  const ico = (n) => (global.HLIcons ? HLIcons.svg(n) : "");
  const CLOSED = ["REJECTED", "WITHDRAWN"];
  const STEPS = [["SUBMITTED", "Envoyée"], ["SCREENING", "Étude"], ["SHORTLISTED", "Shortlist"], ["INTERVIEW", "Entretien"]];
  const KIND_FR = { HR: "Entretien RH", TECHNICAL: "Test technique", MANAGER: "Avec le manager", CASE: "Étude de cas", TEAM: "Rencontre d’équipe", FINAL: "Entretien final" };
  const NEXT = {
    SUBMITTED: "Le recruteur va étudier votre dossier.",
    SCREENING: "Votre dossier est en cours d’étude.",
    SHORTLISTED: "Vous êtes présélectionné : un entretien peut vous être proposé.",
    INTERVIEW: "Étape entretien.",
    REJECTED: "Candidature non retenue.",
    WITHDRAWN: "Vous avez retiré cette candidature.",
  };

  function tile(o) {
    const zero = !o.count;
    return '<a class="db-action' + (zero ? " is-zero" : "") + (o.tone ? " is-" + o.tone : "") + '" href="' + o.href + '"><span class="db-action-ico" aria-hidden="true">' + ico(o.icon) +
      '</span><span class="db-action-txt"><b>' + (o.big != null ? o.big : zero ? "—" : o.count) + "</b><strong>" + esc(o.title) + "</strong><small>" + esc(zero ? o.calm : o.sub) +
      '</small></span><span class="db-go" aria-hidden="true">' + ico("right") + "</span></a>";
  }

  /** L’étape « Entretien » n’est pas un créneau : le texte suit l’état réel du rendez-vous. */
  function suivi(a) {
    if (a.status !== "INTERVIEW") return NEXT[a.status] || "";
    if (a.interviewStatus === "CANCELLED") return "Étape entretien : le créneau a été annulé.";
    if (!a.interviewAt) return "Étape entretien : aucun créneau n’est encore fixé.";
    const when = new Date(a.interviewAt).getTime();
    if (when > Date.now() - 3600e3) return "Entretien planifié le " + RC.fmtDateTime(a.interviewAt) + ".";
    return "Étape entretien : le créneau prévu est passé.";
  }

  function tracker(a) {
    const closed = CLOSED.includes(a.status);
    let idx = STEPS.findIndex((s) => s[0] === a.status);
    if (closed) idx = -1;
    const dots = STEPS.map((s, i) => '<li class="' + (i < idx ? "is-done" : i === idx ? "is-now" : "") + '"><i></i><span>' + s[1] + "</span></li>").join("");
    return '<a class="db-trk' + (closed ? " is-closed" : "") + '" href="candidate-applications.html?id=' + a.id + '">' +
      '<div class="db-trk-head"><strong>' + esc(a.jobTitle || "Candidature") + '</strong><span class="rc-pill' + (closed ? " rc-pill--danger" : a.status === "INTERVIEW" ? " rc-pill--ok" : "") + '">' +
      esc(RC.STATUS_FR[a.status] || a.status) + "</span></div>" +
      (closed ? "" : '<ol class="db-steps">' + dots + "</ol>") +
      '<small class="db-trk-next">' + esc(suivi(a)) + " · envoyée " + esc(RC.ago(a.submittedAt)) + "</small></a>";
  }

  /** Forte ≥ 80 · Bonne ≥ 60 · Partielle ≥ 40 · Faible (au plus Partielle sous la moitié des obligatoires). */
  function matchBadge(o) {
    const s = Math.round(o.matchScore);
    const half = !!(o.matchBreakdown && o.matchBreakdown.requiredCoverageBelowHalf);
    const label = s >= 80 && !half ? "Forte" : s >= 60 && !half ? "Bonne" : s >= 40 ? "Partielle" : "Faible";
    const cls = { Forte: "badge-ok", Bonne: "badge-info", Partielle: "badge-warn", Faible: "badge-rose" }[label];
    return '<span class="badge ' + cls + '" title="Correspondance ' + label.toLowerCase() + '">' + s + " % · " + label + "</span>";
  }

  function formatPercent(value) {
    return new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 1 }).format(value);
  }

  function render(me, apps, offers, progress, onboard) {
    const sent = {};
    apps.forEach((a) => { if (a.status !== "WITHDRAWN") sent[a.jobOfferId] = true; });
    const active = apps.filter((a) => !CLOSED.includes(a.status));
    const now = Date.now();
    const upcoming = apps.filter((a) => a.status === "INTERVIEW" && a.interviewAt && a.interviewStatus !== "CANCELLED" && new Date(a.interviewAt).getTime() > now - 3600e3)
      .sort((a, b) => new Date(a.interviewAt) - new Date(b.interviewAt));
    const scoring = offers.some((o) => o.matchScore != null);
    // Gratuit : « offres pour vous » est inclus dans l'abonnement Pro (le serveur ne renvoie pas de score).
    const recoLocked = offers.some((o) => o.matchLocked);
    const noProfile = !!(onboard && onboard.flags && onboard.flags.hasProfileData === false);
    const reco = scoring
      ? offers.filter((o) => !sent[o.id] && o.matchScore != null).sort((a, b) => b.matchScore - a.matchScore).slice(0, 4)
      : [];
    // Gratuit : on montre les dernières offres publiées (sans score).
    const latest = recoLocked ? offers.filter((o) => !sent[o.id]).slice(0, 4) : [];
    const percent = Number(progress.percent);
    const nextHref = progress.nextStepKey === "cv" ? "candidate-profile.html#cv" : "candidate-profile.html#profil";
    const next = upcoming[0];

    $("hello").textContent = "Bonjour " + (String((me && me.fullName) || session.fullName || "").trim().split(/\s+/)[0] || "");
    $("hello-line").textContent = next
      ? "Prochain entretien " + RC.fmtDateTime(next.interviewAt) + " · " + (next.jobTitle || "")
      : active.length ? RC.plural(active.length, "candidature") + " en cours. Vous êtes notifié à chaque étape." : "Parcourez les offres et postulez à une première offre.";

    $("db-actions").innerHTML = [
      { icon: "calendar", title: "Entretiens à venir", count: upcoming.length, tone: "info", sub: next ? "Le " + RC.fmtDateTime(next.interviewAt) : "",
        calm: "Aucun créneau à venir", href: next ? "candidate-applications.html?id=" + next.id : "candidate-applications.html?status=INTERVIEW" },
      { icon: "hourglass", title: "Dossiers ouverts", count: active.length, sub: "Encore en cours, entretien compris", calm: "Aucune candidature en cours", href: "candidate-applications.html?status=active" },
      noProfile
        ? { icon: "target", title: "Offres pour vous", count: 0, sub: "", calm: "Complétez d’abord votre profil", href: "candidate-profile.html" }
        : recoLocked
          ? { icon: "target", title: "Offres pour vous", count: 0, sub: "", calm: "Inclus dans l’abonnement Pro", href: "../checkout.html?plan=candidate&back=candidate-dashboard.html" }
          : { icon: "target", title: "Offres pour vous", count: reco.length, sub: "Pas encore postulées", calm: "Revenez bientôt", href: "candidate.html" },
    ].map(tile).join("");

    // Prochaines étapes
    const steps = upcoming.slice(0, 3).map((a) => {
      const d = new Date(a.interviewAt);
      const t = RC.interviewTypeUi(a.interviewType);
      const soon = d.getTime() - now < 24 * 3600e3;
      return '<a class="db-ev ' + t.cls + (soon ? " is-soon" : "") + '" href="candidate-applications.html?id=' + a.id + '"><span class="db-ev-ico" aria-hidden="true">' + ico(t.icon) +
        '</span><span class="db-ev-main"><strong>' + esc(KIND_FR[a.interviewKind] || "Entretien") + "</strong><span>" + [t.label, esc(a.jobTitle || "")].filter((v) => v && v !== (KIND_FR[a.interviewKind] || "Entretien")).join(" · ") +
        '</span></span><span class="db-ev-when"><b>' + window.HireLinkDates.time(a.interviewAt) + "</b><small>" + window.HireLinkDates.dayMonth(a.interviewAt) + "</small></span></a>";
    });
    $("next-steps").innerHTML = steps.length ? steps.join("")
      : '<div class="db-empty">' + ico("calendar") + "<strong>Rien de prévu pour l’instant</strong><span>Vos entretiens apparaîtront ici dès qu’un recruteur vous en propose un.</span></div>";

    const progressText = percent === 100
      ? "Profil à 100 %, profil complet."
      : "Profil à " + formatPercent(percent) + " %, prochaine étape : " + progress.nextStepLabel;
    $("profile-pct").textContent = progressText;
    $("profile-bar").style.setProperty("--w", percent + "%");
    $("profile-checks").innerHTML = percent === 100
      ? '<li class="is-ok">' + ico("check") + "<span>Profil complet</span></li>"
      : '<li>' + ico("dot") + '<a href="' + nextHref + '">' + esc(progress.nextStepLabel) + "</a></li>";

    const ordered = apps.slice().sort((a, b) => (CLOSED.includes(a.status) - CLOSED.includes(b.status)) || new Date(b.updatedAt || b.submittedAt) - new Date(a.updatedAt || a.submittedAt));
    $("recent-list").innerHTML = ordered.length ? ordered.slice(0, 5).map(tracker).join("")
      : '<div class="db-empty">' + ico("briefcase") + '<strong>Aucune candidature</strong><span>Postulez à une offre pour suivre ici chaque étape.</span><a class="btn btn-soft btn-sm" href="candidate.html">Parcourir les offres</a></div>';

    const recoTitle = document.getElementById("reco-title");
    const recoLead = document.getElementById("reco-lead");
    if (recoLocked) {
      if (recoTitle) recoTitle.textContent = "Dernières offres publiées";
      if (recoLead) {
        if (noProfile) {
          recoLead.textContent = "Complétez votre profil (compétences, langues, expériences ou formations) pour activer la correspondance : sans ces données, aucun score n’est calculé, même avec l’abonnement Pro. ";
          const cp = document.createElement("a");
          cp.href = "candidate-profile.html";
          cp.textContent = "Compléter mon profil";
          recoLead.appendChild(cp);
        } else {
          recoLead.textContent = "Offres qui vous correspondent, score de compatibilité et alertes instantanées : inclus dans l’abonnement Pro. ";
          const up = document.createElement("a");
          up.href = "../checkout.html?plan=candidate&back=candidate-dashboard.html";
          up.textContent = "Découvrir Pro";
          recoLead.appendChild(up);
        }
      }
      $("reco-list").innerHTML = latest.length ? latest.map((o) => {
        const place = HireLinkPlaces.placeLabel(o.location, o.companyCity);
        return '<div class="rc-item"><div class="rc-item-main"><strong>' + esc(o.title) + "</strong><span>" + esc(o.companyName || "Entreprise") + (place ? " · " + esc(place) : "") +
          (o.contractType ? " · " + esc(o.contractType) : "") + '</span></div><a class="btn btn-primary btn-sm" href="candidate.html?apply=' + encodeURIComponent(o.id) + '">Postuler sur HireLink</a></div>';
      }).join("") : '<div class="db-empty">' + ico("target") + "<strong>Aucune nouvelle offre</strong><span>De nouvelles offres sont publiées chaque semaine.</span></div>";
      return;
    }
    if (recoTitle) recoTitle.textContent = scoring ? "Offres qui vous correspondent" : "Matching non disponible";
    if (recoLead) recoLead.textContent = scoring
      ? "Classées par le score pondéré de votre profil"
      : noProfile
        ? "Sans compétences, langues, expériences ou formations confirmées, aucune correspondance n’est calculée, même avec l’abonnement Pro. Complétez votre profil pour activer le score."
        : "Ajoutez une compétence, une expérience, une formation ou une langue confirmée. Ce n'est pas un score de 0 %.";
    if (reco.length) $("reco-list").innerHTML = reco.map((o) => {
      const place = HireLinkPlaces.placeLabel(o.location, o.companyCity);
      const score = o.matchScore != null ? matchBadge(o) : "";
      return '<div class="rc-item"><div class="rc-item-main"><strong>' + esc(o.title) + "</strong><span>" + '<a class="db-co-link" href="candidate-companies.html?name=' + encodeURIComponent(o.companyName || "") + '">' + esc(o.companyName || "Entreprise") + "</a>" + (place ? " · " + esc(place) : "") +
        (o.contractType ? " · " + esc(o.contractType) : "") + "</span></div>" + score + '<a class="btn btn-primary btn-sm" href="candidate.html?apply=' + encodeURIComponent(o.id) + '">Postuler sur HireLink</a></div>';
    }).join("");
    else $("reco-list").innerHTML = scoring
      ? '<div class="db-empty">' + ico("target") + "<strong>Aucune nouvelle offre</strong><span>De nouvelles offres sont publiées chaque semaine.</span></div>"
      : '<div class="db-empty">' + ico("target") + "<strong>Matching non disponible</strong><span>Le CV n'est pas exigé. Confirmez au moins une compétence, une expérience, une formation ou une langue.</span><a class=\"btn btn-soft btn-sm\" href=\"candidate-profile.html\">Compléter mon profil</a></div>";
  }

  RC.skeleton($("reco-list"), 3);
  RC.skeleton($("recent-list"), 3);
  Promise.all([
    HireLinkAPI.api("/me").catch(() => null),
    HireLinkAPI.api("/applications/mine"),
    HireLinkAPI.api("/offers/public").catch(() => []),
    HireLinkAPI.api("/me/progress", { method: "POST", body: {} }),
    HireLinkAPI.api("/onboarding/me", { noDedupe: true }).catch(() => null),
  ]).then((p) => render(p[0], p[1] || [], p[2] || [], p[3], p[4]))
    .catch((err) => RC.errorState($("recent-list"), err.message, () => location.reload()));
})(window);
