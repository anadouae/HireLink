/**
 * Shell partagé des trois espaces (recruteur, candidat, administrateur) :
 * sidebar, topbar, notifications, menu profil, thème, mobile,
 * cache stale-while-revalidate, états (chargement / vide / erreur) et helpers.
 * Une seule définition de la navigation par rôle ; le rôle vient de <body data-role>.
 */
(function (global) {
  "use strict";

  /* ------------------------------------------------------------------ utils */
  var STATUS_FR = {
    SUBMITTED: "Envoyée", SCREENING: "Présélection", SHORTLISTED: "Shortlist", INTERVIEW: "Entretien",
    REJECTED: "Refusée", WITHDRAWN: "Retirée",
  };
  var ACTIVE = ["SUBMITTED", "SCREENING", "SHORTLISTED", "INTERVIEW"];
  var INTERVIEW_TYPE_UI = {
    VISIO: { label: "Visioconférence", icon: "video", cls: "t-visio" },
    ONSITE: { label: "Sur site", icon: "building", cls: "t-onsite" },
    PHONE: { label: "Téléphone", icon: "phone", cls: "t-phone" },
  };
  // ASYNC et les modes venus d'un ancien import n'ont ni lien ni numéro utilisables : l'étiquette reste sobre, le détail porte l'instruction saisie.
  var INTERVIEW_TYPE_AUTRE = { label: "Entretien", icon: "calendar", cls: "t-unknown" };
  var interviewTypeUi = function (type) { return INTERVIEW_TYPE_UI[type] || INTERVIEW_TYPE_AUTRE; };
  var ROLE_FR = { OWNER: "Créateur", RECRUTEUR: "Recruteur", HIRING_MANAGER: "Accès limité" };

  function esc(s) {
    return String(s == null ? "" : s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;").replace(/'/g, "&#39;");
  }
  function initials(name) {
    var p = String(name || "?").replace(/\s*\([^)]*\)\s*/g, " ").trim().split(/\s+/).filter(Boolean);
    if (!p.length) return "?";
    return (p.length === 1 ? p[0].slice(0, 2) : p[0][0] + p[p.length - 1][0]).toUpperCase();
  }
  var Dates = global.HireLinkDates;
  function fmtDate(v) {
    return Dates.date(v);
  }
  function fmtDateTime(v) {
    return Dates.dateTime(v);
  }
  /** Mois libellé pour les axes de graphiques (« déc. 26 »), jamais pour une date de document. */
  function fmtMonth(v) {
    var d = Dates.parse(v && String(v).length === 7 ? String(v) + "-01" : v);
    return d ? Dates.month(d) : "—";
  }
  /** Date du jour dans le fuseau du poste, au format attendu par les champs type="date". */
  function localDate(v) {
    return Dates.iso(v);
  }
  function ago(v) {
    if (!v) return "";
    var s = Math.round((Date.now() - new Date(v).getTime()) / 1000);
    if (s < 60) return "à l’instant";
    if (s < 3600) return "il y a " + Math.floor(s / 60) + " min";
    if (s < 86400) return "il y a " + Math.floor(s / 3600) + " h";
    if (s < 86400 * 7) return "il y a " + Math.floor(s / 86400) + " j";
    return fmtDate(v);
  }
  function plural(n, one, many) { return n + " " + (n > 1 ? many || one + "s" : one); }
  function debounce(fn, ms) {
    var t;
    return function () { var a = arguments, c = this; clearTimeout(t); t = setTimeout(function () { fn.apply(c, a); }, ms || 160); };
  }

  /* ------------------------------------------------------------------ icônes */
  var P = {
    home: '<path d="M3.5 11 12 4l8.5 7"/><path d="M5.5 9.8V20h13V9.8"/><path d="M10 20v-5h4v5"/>',
    columns: '<rect x="4" y="4" width="4.5" height="16" rx="1.2"/><rect x="10" y="4" width="4.5" height="10" rx="1.2"/><rect x="16" y="4" width="4.5" height="13" rx="1.2"/>',
    users: '<circle cx="9" cy="8.5" r="3.2"/><path d="M3.2 19c.6-3 2.8-4.7 5.8-4.7s5.2 1.7 5.8 4.7"/><path d="M16 5.6a3 3 0 0 1 0 5.8M17.6 14.6c1.8.5 3 2 3.4 4.4"/>',
    calendar: '<rect x="3.5" y="5" width="17" height="15" rx="2.2"/><path d="M3.5 10h17M8 3v4M16 3v4"/>',
    mic: '<rect x="9" y="3.5" width="6" height="10" rx="3"/><path d="M6.5 11a5.5 5.5 0 0 0 11 0M12 16.5V20.5M9 20.5h6"/>',
    briefcase: '<rect x="3.5" y="7.5" width="17" height="12" rx="2"/><path d="M9 7.5V6.2A1.7 1.7 0 0 1 10.7 4.5h2.6A1.7 1.7 0 0 1 15 6.2v1.3M3.5 13h17"/>',
    spark: '<path d="M12 3.5 13.6 9 19 10.6 13.6 12.2 12 17.7 10.4 12.2 5 10.6 10.4 9z"/><path d="M18.5 16.5l.7 1.8 1.8.7-1.8.7-.7 1.8-.7-1.8-1.8-.7 1.8-.7z"/>',
    bell: '<path d="M6.2 16.2h11.6l-1.1-1.5V11a4.7 4.7 0 1 0-9.4 0v3.7l-1.1 1.5z"/><path d="M10 16.2a2 2 0 0 0 4 0"/>',
    building: '<path d="M5 20.5V5.2A1.2 1.2 0 0 1 6.2 4h7.1a1.2 1.2 0 0 1 1.2 1.2v15.3"/><path d="M14.5 9.5h3.3a1.2 1.2 0 0 1 1.2 1.2v9.8M8 8h2M8 12h2M8 16h2M3.5 20.5h17"/>',
    settings: '<circle cx="12" cy="12" r="3"/><path d="M12 3.2v2.3M12 18.5v2.3M3.2 12h2.3M18.5 12h2.3M5.8 5.8l1.6 1.6M16.6 16.6l1.6 1.6M18.2 5.8l-1.6 1.6M7.4 16.6l-1.6 1.6"/>',
    search: '<circle cx="11" cy="11" r="6.2"/><path d="m16 16 4.5 4.5"/>',
    crown: '<path d="M4.5 16.5 7 8.5l5 4.2 5-4.2 2.5 8H4.5z"/><path d="M5 18.8h14"/>',
    moon: '<path d="M21 12.8A9 9 0 1 1 11.2 3 7 7 0 0 0 21 12.8z"/>',
    sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2M12 19.5v2M4.6 4.6 6 6M18 18l1.4 1.4M2.5 12h2M19.5 12h2M4.6 19.4 6 18M18 6l1.4-1.4"/>',
    menu: '<path d="M4 7h16M4 12h16M4 17h16"/>',
    help: '<circle cx="12" cy="12" r="8.5"/><path d="M9.6 9.5a2.5 2.5 0 1 1 3.4 2.3c-.8.4-1.2 1-1.2 1.8v.4M12 17.2h.01"/>',
    check: '<path d="m5 12.5 4.2 4.2L19 7"/>',
    logout: '<path d="M9.5 7V5.4A1.4 1.4 0 0 1 10.9 4h7.2a1.4 1.4 0 0 1 1.4 1.4v13.2a1.4 1.4 0 0 1-1.4 1.4h-7.2a1.4 1.4 0 0 1-1.4-1.4V17"/><path d="M13.5 12H4.8M7.2 9.2 4.5 12l2.7 2.8"/>',
    user: '<circle cx="12" cy="8" r="3.4"/><path d="M5.2 19.5c.7-3 3-4.6 6.8-4.6s6.1 1.6 6.8 4.6"/>',
    inbox: '<path d="M4 13.5 6.2 5.5h11.6L20 13.5v5a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5z"/><path d="M4 13.5h4.5l1 2.2h5l1-2.2H20"/>',
    alert: '<path d="M12 4 3.5 19h17z"/><path d="M12 10v4M12 16.8h.01"/>',
    flag: '<path d="M6 20.5V4.5"/><path d="M6 5h10.5l-2 3.8 2 3.7H6"/>',
    chart: '<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>',
    file: '<path d="M7 3.5h7.2L19.5 9v11.5A1.5 1.5 0 0 1 18 22H7a1.5 1.5 0 0 1-1.5-1.5v-17A1.5 1.5 0 0 1 7 3.5z"/><path d="M14 3.5V9h5.5M8.5 13h7M8.5 16.5h7"/>',
    card: '<rect x="3" y="5.5" width="18" height="13" rx="2.2"/><path d="M3 10h18M7 15h3"/>',
    ban: '<circle cx="12" cy="12" r="8.5"/><path d="m6 6 12 12"/>',
    sidebar: '<rect x="3.5" y="4.5" width="17" height="15" rx="2.5"/><path d="M9.5 4.5v15M6 9h1.5M6 12h1.5"/>',
    shield: '<path d="M12 3.2 5 6v5.6c0 4.2 2.9 7.6 7 9.2 4.1-1.6 7-5 7-9.2V6z"/><path d="m9.2 12.2 2 2 3.6-4"/>',
  };
  try { if (localStorage.getItem("hirelink.sidebar.collapsed") === "1") document.documentElement.classList.add("rc-collapsed"); } catch (_) {}
  function svg(name) {
    return '<svg viewBox="0 0 24 24" aria-hidden="true">' + (P[name] || "") + "</svg>";
  }

  /* ----------------------------------------------------------------- cache */
  var CK = "hirelink.rc.cache.";
  function cacheGet(key, maxAge) {
    try {
      var raw = sessionStorage.getItem(CK + key);
      if (!raw) return null;
      var o = JSON.parse(raw);
      if (maxAge && Date.now() - o.t > maxAge) return null;
      return o.v;
    } catch (_) { return null; }
  }
  function cacheSet(key, v) {
    try { sessionStorage.setItem(CK + key, JSON.stringify({ t: Date.now(), v: v })); } catch (_) {}
  }
  function cacheClear(prefix) {
    try {
      Object.keys(sessionStorage).forEach(function (k) {
        if (k.indexOf(CK + (prefix || "")) === 0) sessionStorage.removeItem(k);
      });
    } catch (_) {}
  }
  var inflight = {};
  /**
   * Stale-while-revalidate : appelle onData(cache) tout de suite si présent, puis
   * onData(frais) quand le réseau répond (si différent). Requêtes identiques dédupliquées.
   */
  function swr(key, path, onData, onError) {
    var cached = cacheGet(key, 5 * 60 * 1000);
    var sig = null;
    if (cached != null) { sig = JSON.stringify(cached); onData(cached, true); }
    var p = inflight[key] || (inflight[key] = HireLinkAPI.api(path).finally(function () { delete inflight[key]; }));
    return p.then(function (fresh) {
      cacheSet(key, fresh);
      if (JSON.stringify(fresh) !== sig) onData(fresh, false);
      return fresh;
    }).catch(function (err) {
      if (cached == null && onError) onError(err);
      else if (cached != null) toast("Connexion", "Impossible d’actualiser : " + err.message, "warn");
      return null;
    });
  }
  var data = {
    pipeline: function (cb, err) { return swr("pipeline", "/applications/pipeline", cb, err); },
    offers: function (cb, err) { return swr("offers", "/offers/mine", cb, err); },
    org: function (cb, err) { return swr("org", "/organizations/mine", cb, err); },
    pace: function (cb, err) { return swr("pace", "/applications/pace", cb, err); },
    invalidate: function () { cacheClear("pipeline"); cacheClear("offers"); cacheClear("pace"); },
  };

  /* ---------------------------------------------------------------- états */
  function skeleton(el, rows, h) {
    var s = "";
    for (var i = 0; i < (rows || 4); i++) s += '<span class="rc-skel" style="height:' + (h || 54) + 'px"></span>';
    el.innerHTML = '<div class="rc-skel-list" aria-busy="true" aria-label="Chargement">' + s + "</div>";
  }
  function empty(el, o) {
    o = o || {};
    el.innerHTML =
      '<div class="rc-state rc-fade"><div class="rc-state-mascotte">' + Mascotte.markup({ pose: "vide" }) + "</div><h3>" + esc(o.title || "Rien à afficher") + "</h3><p>" +
      esc(o.text || "") + "</p>" + (o.action ? '<a class="btn btn-primary btn-sm" href="' + esc(o.action.href) + '">' + esc(o.action.label) + "</a>" : "") + "</div>";
  }
  function errorState(el, message, retry) {
    el.innerHTML =
      '<div class="rc-state is-error rc-fade"><div class="rc-state-mascotte">' + Mascotte.markup({ pose: "erreur" }) + "</div><h3>Chargement impossible</h3><p>" + esc(message || "Erreur réseau") +
      '</p><button type="button" class="btn btn-primary btn-sm" data-retry>Réessayer</button></div>';
    var b = el.querySelector("[data-retry]");
    if (b && retry) b.addEventListener("click", retry);
  }
  var toast = Mascotte.toast;
  function busy(btn, on) { if (btn) { btn.classList.toggle("is-loading", !!on); btn.disabled = !!on; } }

  /* --------------------------------------------------------------- session */
  var session = null;
  var orgInfo = null;
  function role() { return orgInfo && orgInfo.myRole; }
  function isHM() { return role() === "HIRING_MANAGER"; }
  function isOwner() { return role() === "OWNER"; }
  /** Le créateur est le seul compte à gouverner l'espace : équipe, fiche et formule. */
  function isCreator() { return role() === "OWNER"; }
  function canManage() { return !isHM(); }

  /** Créateur, ou recruteur sans département : traite toutes les offres de l'entreprise. */
  function canTreatAllDepartments() {
    if (isHM()) return false;
    if (isCreator()) return true;
    var o = orgInfo || cacheGet("org");
    return !o || !o.myDepartmentId;
  }

  /** Traiter (modifier, pipeline, répondre) vs consulter une offre d'un autre département. */
  function canTreatOffer(offer) {
    if (isHM()) return false;
    if (canTreatAllDepartments()) return true;
    var o = orgInfo || cacheGet("org");
    var mine = o && o.myDepartmentId;
    if (!mine) return true;
    if (!offer) return false;
    return offer.departmentId != null && String(offer.departmentId) === String(mine);
  }

  /** Offre réellement ouverte aux candidatures : publiée, non suspendue, ni clôturée ni archivée. */
  function isLiveOffer(o) { return !!(o && o.published && !o.suspended && !o.closedAt && !o.archivedAt); }

  /**
   * Les trois faits du cycle de vie, plus la suspension de modération, réduits en un seul état lisible.
   * Le recruteur et l'admin voient le même mot pour la même offre.
   */
  function offerState(o) {
    if (!o) return { key: "draft", label: "Hors ligne" };
    if (o.suspended) return { key: "suspended", label: "Suspendue" };
    if (o.archivedAt) return { key: "archived", label: "Archivée" };
    if (o.closedAt) return { key: "closed", label: "Clôturée" };
    if (o.published) return { key: "online", label: "En ligne" };
    return { key: "draft", label: "Hors ligne" };
  }

  /* ------------------------------------------------------------------- nav */
  var ROLES = {
    RECRUTEUR: {
      home: "recruiter.html", label: "Espace recruteur", plans: "recruiter-settings.html#plans",
      checkout: "../checkout.html?plan=recruiter", premiumKey: "recruiter",
      search: "Rechercher un candidat, une offre…", searchGo: function (q) { return "recruiter-pipeline.html?view=list&q=" + encodeURIComponent(q); },
      nav: [
        { id: "dashboard", href: "recruiter.html", label: "Tableau de bord", icon: "home" },
        { id: "offers", href: "recruiter-offers.html", label: "Mes offres", icon: "briefcase", manage: true },
        { id: "pipeline", href: "recruiter-pipeline.html", label: "Candidatures", icon: "columns" },
        { id: "interviews", href: "recruiter-interviews.html", label: "Entretiens", icon: "mic" },
        { id: "agenda", href: "recruiter-agenda.html", label: "Agenda", icon: "calendar" },
        { id: "assistant", href: "recruiter-assistant.html", label: "Assistant IA", icon: "spark" },
        { section: "Organisation" },
        { id: "parcours", href: "parcours.html", label: "Mon parcours", icon: "flag" },
        { id: "verification", href: "verification.html", label: "Vérification", icon: "shield" },
        { id: "notifications", href: "notifications.html", label: "Notifications", icon: "bell", badge: true },
        { id: "team", href: "recruiter-team.html", label: "Entreprise & équipe", icon: "building" },
        { id: "security", href: "security.html", label: "Sécurité", icon: "shield" },
        { id: "settings", href: "recruiter-settings.html", label: "Paramètres", icon: "settings" },
      ],
      menu: [["recruiter-settings.html#compte", "user", "Mon compte"], ["recruiter-team.html", "building", "Entreprise & équipe"], ["security.html", "shield", "Sécurité"], ["recruiter-settings.html", "settings", "Paramètres"], ["../help.html", "help", "Help"], ["../support.html", "inbox", "Support"]],
    },
    CANDIDAT: {
      home: "candidate-dashboard.html", label: "Espace candidat", plans: "candidate-settings.html#plans",
      checkout: "../checkout.html?plan=candidate", premiumKey: "candidate",
      search: "Poste, entreprise, ville, compétence…", searchGo: function (q) { return "candidate.html?q=" + encodeURIComponent(q); },
      nav: [
        { id: "dashboard", href: "candidate-dashboard.html", label: "Tableau de bord", icon: "home" },
        { id: "offers", href: "candidate.html", label: "Rechercher des offres", icon: "briefcase" },
        { id: "applications", href: "candidate-applications.html", label: "Mes candidatures", icon: "inbox" },
        { id: "profile", href: "candidate-profile.html", label: "Profil & CV", icon: "file" },
        { id: "companies", href: "candidate-companies.html", label: "Entreprises suivies", icon: "building" },
        { id: "prep", href: "candidate-prep.html", label: "Préparation professionnelle", icon: "spark" },
        { section: "Compte" },
        { id: "parcours", href: "parcours.html", label: "Mon parcours", icon: "flag" },
        { id: "notifications", href: "notifications.html", label: "Notifications", icon: "bell", badge: true },
        { id: "security", href: "security.html", label: "Sécurité", icon: "shield" },
        { id: "settings", href: "candidate-settings.html", label: "Paramètres", icon: "settings" },
      ],
      menu: [["candidate-profile.html", "user", "Mon profil"], ["security.html", "shield", "Sécurité"], ["candidate-settings.html", "settings", "Paramètres"], ["../help.html", "help", "Help"], ["../support.html", "inbox", "Support"]],
    },
    ADMINISTRATEUR: {
      home: "admin.html", label: "Administration", plans: null, premiumKey: null, noBell: true, noSearch: false, adminChrome: true,
      nav: [
        { id: "dash", href: "admin.html#dash", label: "Aperçu", icon: "chart" },
        { id: "verification", href: "admin.html#verification", label: "Vérification", icon: "shield", badgeKey: "verification" },
        { id: "sources", href: "admin.html#sources", label: "Sources de recherche", icon: "search" },
        { id: "billing", href: "admin.html#billing", label: "Facturation", icon: "card", badgeKey: "billing" },
        { id: "users", href: "admin.html#users", label: "Utilisateurs", icon: "users", badgeKey: "users" },
        { id: "orgs", href: "admin.html#orgs", label: "Entreprises", icon: "building", badgeKey: "orgs" },
        { id: "offers", href: "admin.html#offers", label: "Offres", icon: "briefcase", badgeKey: "offers" },
        { id: "apps", href: "admin.html#apps", label: "Candidatures", icon: "columns", badgeKey: "apps" },
        { id: "prep", href: "admin.html#prep", label: "Préparation & experts", icon: "spark" },
        { id: "logs", href: "admin.html#logs", label: "Journaux", icon: "file", badgeKey: "logs" },
        { id: "settings", href: "admin.html#settings", label: "Réglages", icon: "settings" },
      ],
      menu: [["account.html", "user", "Mon compte"], ["security.html", "shield", "Sécurité"]],
    },
    FORMATEUR: {
      home: "trainer.html", label: "Espace expert", plans: null, premiumKey: null,
      search: "Candidat, pack…", searchGo: function (q) { return "trainer.html?q=" + encodeURIComponent(q); },
      nav: [
        { id: "dashboard", href: "trainer.html#tableau", label: "Tableau de bord", icon: "home" },
        { id: "clients", href: "trainer.html#clients", label: "Clients & packs", icon: "users" },
        { id: "planning", href: "trainer.html#planning", label: "Planning", icon: "calendar" },
        { id: "payments", href: "trainer.html#paiements", label: "Paiements", icon: "card" },
        { id: "history", href: "trainer.html#historique", label: "Historique", icon: "briefcase" },
        { id: "profile", href: "trainer.html#profil", label: "Profil", icon: "user" },
        { id: "verification", href: "verification.html", label: "Mon dossier", icon: "shield" },
        { section: "Compte" },
        { id: "parcours", href: "parcours.html", label: "Mon parcours", icon: "flag" },
        { id: "notifications", href: "notifications.html", label: "Notifications", icon: "bell", badge: true },
        { id: "security", href: "security.html", label: "Sécurité", icon: "shield" },
      ],
      menu: [["security.html", "shield", "Sécurité"], ["../help.html", "help", "Help"], ["../support.html", "inbox", "Support"]],
    },
  };
  var CFG = ROLES.RECRUTEUR;

  function setActive(id) {
    document.querySelectorAll("#rc-sidebar .rc-link").forEach(function (a) {
      var on = a.getAttribute("data-nav") === id;
      a.classList.toggle("is-active", on);
      if (on) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current");
    });
  }

  function buildSidebar(active) {
    var side = document.getElementById("rc-sidebar");
    if (!side) return;
    var logo = (location.pathname.indexOf("/app/") >= 0 ? "../" : "") + "assets/logo-hirelink-icon.png";
    var collapsed = document.documentElement.classList.contains("rc-collapsed");
    var html = '<div class="rc-brandrow"><a class="rc-brand" href="' + CFG.home + '"><img src="' + logo + '" alt="" width="30" height="30" /><span>Hire<b>Link</b></span></a>' +
      '<button type="button" class="rc-collapse" id="rc-collapse" aria-expanded="' + !collapsed + '" aria-label="' + (collapsed ? "Déplier le menu" : "Replier le menu") + '" data-tip="' + (collapsed ? "Déplier le menu" : "Replier le menu") + '">' + svg("sidebar") + '</button></div><nav class="rc-nav" aria-label="Navigation principale">';
    CFG.nav.forEach(function (n) {
      if (n.section) { html += '<div class="rc-nav-label">' + n.section + "</div>"; return; }
      var badge = n.badge
        ? '<b class="rc-count" id="rc-nav-count" hidden>0</b>'
        : (n.badgeKey ? '<b class="rc-count" data-badge="' + esc(n.badgeKey) + '" hidden>0</b>' : "");
      html += '<a class="rc-link' + (n.id === active ? " is-active" : "") + '" href="' + n.href + '" data-nav="' + n.id + '"' + (n.manage ? ' data-manage="1"' : "") +
        (n.id === active ? ' aria-current="page"' : "") + ' data-tip="' + n.label + '">' + svg(n.icon) + "<span>" + n.label + "</span>" +
        badge + "</a>";
    });
    var isRec = session.role === "RECRUTEUR";
    var isAdmin = session.role === "ADMINISTRATEUR";
    var cardHref = isRec ? "recruiter-team.html" : session.role === "CANDIDAT" ? "candidate-profile.html" : session.role === "FORMATEUR" ? "trainer.html" : "account.html";
    html += '</nav>';
    if (isAdmin) {
      html += '<div class="adm-side-account">' +
        '<div class="adm-side-who"><div class="rc-orgmark" id="rc-orgmark">·</div><div><strong id="rc-orgname">' + esc(session.fullName || "Admin") + '</strong><span id="rc-orgrole">Administrateur</span></div></div>' +
        '<div class="adm-side-acts"><a class="btn btn-ghost btn-sm" href="account.html">Profil</a>' +
        '<button type="button" class="btn btn-soft btn-sm" id="adm-side-logout">Déconnexion</button></div></div>';
    } else {
      html += '<a class="rc-orgcard" href="' + cardHref + '" id="rc-orgcard" data-tip="' + esc(isRec ? "Entreprise & équipe" : "Profil & CV") + '"><div class="rc-orgmark" id="rc-orgmark">·</div><div><strong id="rc-orgname">' + esc(isRec ? "Organisation" : session.fullName || CFG.label) + '</strong><span id="rc-orgrole">' + (isRec ? "&nbsp;" : esc(CFG.label)) + "</span></div></a>";
    }
    side.innerHTML = html;
    bindCollapse(side);
    if (isRec) paintOrg();
    else {
      var mark = document.getElementById("rc-orgmark");
      if (mark) mark.textContent = initials(session.fullName || CFG.label).charAt(0);
    }
    var logoutBtn = document.getElementById("adm-side-logout");
    if (logoutBtn) logoutBtn.addEventListener("click", function () { logout(); });
  }

  /** Badges de navigation : HireLinkApp.setNavBadges({ users: 3, billing: 12 }). */
  function setNavBadges(map) {
    if (!map) return;
    Object.keys(map).forEach(function (key) {
      var n = Number(map[key] || 0);
      document.querySelectorAll('#rc-sidebar [data-badge="' + key + '"]').forEach(function (el) {
        el.hidden = !(n > 0);
        el.textContent = n > 99 ? "99+" : String(Math.max(0, Math.floor(n)));
      });
    });
  }

  function paintAdminTop() {
    var bar = document.getElementById("rc-topbar");
    if (!bar || document.getElementById("adm-top-identity")) return;
    var el = document.createElement("div");
    el.id = "adm-top-identity";
    el.className = "adm-top-identity";
    el.innerHTML = '<div class="adm-top-who"><strong>' + esc(session.fullName || "Administrateur") + "</strong><span>Administrateur</span></div>";
    var actions = bar.querySelector(".rc-actions");
    if (actions) bar.insertBefore(el, actions);
    else bar.appendChild(el);
  }

  /* Barre latérale repliable (bureau) : icônes seules + infobulles, choix mémorisé. */
  function bindCollapse(side) {
    var btn = document.getElementById("rc-collapse");
    var tip = document.createElement("div");
    tip.className = "rc-tip"; tip.setAttribute("role", "tooltip"); tip.hidden = true;
    document.body.appendChild(tip);
    btn.addEventListener("click", function () {
      var on = !document.documentElement.classList.contains("rc-collapsed");
      document.documentElement.classList.toggle("rc-collapsed", on);
      try { localStorage.setItem("hirelink.sidebar.collapsed", on ? "1" : "0"); } catch (_) {}
      var label = on ? "Déplier le menu" : "Replier le menu";
      btn.setAttribute("aria-expanded", String(!on)); btn.setAttribute("aria-label", label); btn.dataset.tip = label;
      tip.hidden = true;
      global.dispatchEvent(new Event("resize"));
    });
    function show(e) {
      var el = e.target.closest && e.target.closest("[data-tip]");
      if (!el || !document.documentElement.classList.contains("rc-collapsed") || global.innerWidth <= 960) return;
      var r = el.getBoundingClientRect();
      tip.textContent = el.dataset.tip;
      tip.style.top = Math.round(r.top + r.height / 2) + "px";
      tip.style.left = Math.round(r.right + 10) + "px";
      tip.hidden = false;
    }
    side.addEventListener("mouseover", show);
    side.addEventListener("focusin", show);
    side.addEventListener("mouseleave", function () { tip.hidden = true; });
    side.addEventListener("focusout", function () { tip.hidden = true; });
  }

  function paintOrg() {
    /* Seul l'Owner peut souscrire : la couronne « Passer Premium » est masquée pour les autres rôles. */
    var crownEl = document.querySelector(".rc-crown"), og = orgInfo || cacheGet("org");
    if (crownEl && og && og.myRole) crownEl.hidden = og.myRole !== "OWNER" && !HireLinkAPI.isPremium();
    var name = document.getElementById("rc-orgname");
    if (!name) return;
    var o = orgInfo || cacheGet("org");
    if (!o) return;
    name.textContent = o.name || "Organisation";
    document.getElementById("rc-orgrole").textContent = (o.roleLabel || ROLE_FR[o.myRole] || "Recruteur") + (o.verified ? " · vérifiée" : " · non vérifiée");
    var mark = document.getElementById("rc-orgmark");
    var src = o.logoUrl ? HireLinkAPI.mediaUrl(o.logoUrl) : "";
    if (src) {
      mark.innerHTML = '<img alt="" src="' + esc(src) + '" />';
      mark.firstChild.onerror = function () { mark.textContent = initials(o.name).charAt(0); };
    } else mark.textContent = initials(o.name).charAt(0);
    document.querySelectorAll("[data-manage]").forEach(function (a) { a.hidden = !canManage(); });
    document.querySelectorAll("[data-creator]").forEach(function (a) { a.hidden = !isCreator(); });
  }

  /** swr() reste muet sans second callback : la carte entreprise ne doit pas rester figée sur son libellé de chargement. */
  function paintOrgUnavailable(err) {
    var name = document.getElementById("rc-orgname");
    if (name) name.textContent = "Indisponible";
    var role = document.getElementById("rc-orgrole");
    if (role) role.textContent = "Chargement impossible";
    var mark = document.getElementById("rc-orgmark");
    if (mark) mark.textContent = "?";
    toast("Entreprise", "Fiche entreprise injoignable : " + err.message, "warn");
    document.querySelectorAll("[data-manage]").forEach(function (a) { a.hidden = true; });
  }

  /* --------------------------------------------------------------- topbar */
  function paintProfile() {
    var b = document.getElementById("rc-profile");
    if (!b) return;
    b.textContent = initials(session.fullName);
    if (!global.HireLinkAPI || !HireLinkAPI.authFetch) return;
    HireLinkAPI.authFetch("/account/avatar").then(function (res) {
      if (!res.ok || res.status === 204) return null;
      return res.blob();
    }).then(function (blob) {
      if (!blob || !blob.size) return;
      b.innerHTML = '<img alt="" src="' + URL.createObjectURL(blob) + '" />';
    }).catch(function () {});
  }
  function premiumOn() { return !!CFG.premiumKey && HireLinkAPI.isPremium(); }
  function plansHref() {
    if (premiumOn() || !CFG.checkout) return CFG.plans || "#";
    var file = (location.pathname.split("/").pop() || "").split("?")[0];
    var back = /^[\w.-]+\.html$/.test(file) ? "&back=" + encodeURIComponent(file) : "";
    return CFG.checkout + back;
  }

  function buildTopbar(opts) {
    var bar = document.getElementById("rc-topbar");
    if (!bar) return;
    var dark = global.HireLinkTheme && HireLinkTheme.current() === "dark";
    bar.innerHTML =
      '<button type="button" class="rc-iconbtn rc-burger" id="rc-burger" aria-label="Ouvrir le menu">' + svg("menu") + "</button>" +
      (CFG.noSearch ? '<span class="rc-spacer"></span>' : '<label class="rc-search">' + svg("search") + '<input type="search" id="rc-search" placeholder="' + esc((opts.search && opts.search.placeholder) || CFG.search) + '" autocomplete="off" aria-label="Rechercher" /></label>') +
      '<div class="rc-actions">' +
      (session && session.role === "CANDIDAT" ? '<a class="rc-packbadge" id="rc-packbadge" href="candidate-prep.html#prep-mine-t" hidden></a>' : "") +
      (CFG.plans ? '<a class="rc-crown' + (premiumOn() ? " is-on" : "") + '" href="' + plansHref() + '" title="Formules">' + svg("crown") + "<span>" + (premiumOn() ? (HireLinkAPI.planLabel ? HireLinkAPI.planLabel((session && session.planTier) || "") : "Formule active") : "Voir les formules") + "</span></a>" : "") +
      '<button type="button" class="rc-iconbtn" id="rc-theme" aria-label="Changer de thème">' + svg(dark ? "sun" : "moon") + "</button>" +
      (CFG.noBell ? "" : '<button type="button" class="rc-iconbtn" id="rc-bell" aria-label="Notifications" aria-haspopup="true">' + svg("bell") + '<span class="rc-dot" id="rc-bell-dot" hidden>0</span></button>') +
      '<button type="button" class="rc-profile" id="rc-profile" aria-label="Menu du compte" aria-haspopup="true"></button></div>';
    if (CFG.plans && global.HireLinkCredits) global.HireLinkCredits.mountMeter(bar.querySelector(".rc-actions"));
    paintProfile();

    var side = document.getElementById("rc-sidebar");
    var scrim = document.getElementById("rc-scrim");
    function closeSide() { side.classList.remove("is-open"); document.body.classList.remove("rc-menu-open"); }
    document.getElementById("rc-burger").addEventListener("click", function () { side.classList.add("is-open"); document.body.classList.add("rc-menu-open"); });
    if (scrim) scrim.addEventListener("click", closeSide);
    side.addEventListener("click", function (e) { if (e.target.closest("a")) closeSide(); });

    document.getElementById("rc-theme").addEventListener("click", function () {
      if (!global.HireLinkTheme) return;
      HireLinkTheme.toggle();
      this.innerHTML = svg(HireLinkTheme.current() === "dark" ? "sun" : "moon");
    });

    var input = document.getElementById("rc-search");
    if (!input) { buildPopovers(); return; }
    var q = new URLSearchParams(location.search).get("q");
    if (q && opts.search) input.value = q;
    if (opts.search && opts.search.onQuery) {
      input.addEventListener("input", debounce(function () { opts.search.onQuery(input.value.trim()); }, 120));
      input.addEventListener("search", function () { opts.search.onQuery(input.value.trim()); });
      input.addEventListener("keydown", function (e) { if (e.key === "Enter") e.preventDefault(); });
    } else {
      input.addEventListener("keydown", function (e) {
        if (e.key === "Enter" && input.value.trim()) location.href = CFG.searchGo(input.value.trim());
      });
    }
    buildPopovers();
  }

  var pops = {};
  function makePop(id, cls) {
    var el = document.createElement("div");
    el.className = "rc-pop " + (cls || "");
    el.id = id; el.setAttribute("role", "dialog");
    document.body.appendChild(el);
    pops[id] = el;
    return el;
  }
  function placePop(pop, anchor) {
    var r = anchor.getBoundingClientRect();
    var w = pop.offsetWidth || 340;
    pop.style.top = Math.round(r.bottom + 8) + "px";
    pop.style.left = Math.max(12, Math.min(window.innerWidth - w - 12, r.right - w)) + "px";
  }
  function togglePop(pop, anchor, on) {
    Object.keys(pops).forEach(function (k) { if (pops[k] !== pop) pops[k].classList.remove("is-open"); });
    var open = on == null ? !pop.classList.contains("is-open") : on;
    if (open) placePop(pop, anchor);
    pop.classList.toggle("is-open", open);
  }

  var notifRows = [];
  var notifError = null;
  function paintBell(unread) {
    var dot = document.getElementById("rc-bell-dot");
    if (dot) { dot.hidden = !unread; dot.textContent = unread > 9 ? "9+" : String(unread); }
    var c = document.getElementById("rc-nav-count");
    if (c) { c.hidden = !unread; c.textContent = unread > 99 ? "99+" : String(unread); }
  }
  var lastUnread = null;
  /** Une notification arrive : toast unique, quelle que soit la voie (flux ou lecture). */
  function announce(n) {
    toast(n.title, n.body, "info");
  }
  /** Lecture périodique : annonce la plus récente non lue si le compteur a augmenté depuis la dernière actualisation. */
  function announceNewNotification(unread) {
    var fresh = lastUnread !== null && unread > lastUnread && notifRows.find(function (n) { return !n.read; });
    lastUnread = unread;
    if (fresh) announce(fresh);
  }
  /**
   * « force » : une page qui affiche la liste doit vraiment interroger le serveur, même si l'onglet est
   * considéré caché (webview, onglet ouvert en arrière-plan). Sans cela, elle montrerait « Aucune notification ».
   */
  function pullNotifs(force) {
    if (document.hidden && !force) return Promise.resolve();
    return HireLinkAPI.api("/notifications").then(function (rows) {
      notifError = null;
      notifRows = rows || [];
      var unread = notifRows.filter(function (n) { return !n.read; }).length;
      paintBell(unread);
      announceNewNotification(unread);
      if (pops["rc-pop-notif"] && pops["rc-pop-notif"].classList.contains("is-open")) renderNotifPop();
      document.dispatchEvent(new CustomEvent("rc:notifications", { detail: notifRows }));
    }).catch(function (e) {
      // L'échec est mémorisé : la page l'affiche au lieu de laisser croire à une liste vide.
      notifError = e;
    });
  }
  /**
   * Temps réel : flux SSE ouvert avec un ticket à usage unique (le jeton d'accès ne passe pas dans l'URL).
   * Reconnexion automatique avec attente croissante ; la lecture périodique reste le filet de sécurité.
   */
  var live = false;
  var liveSource = null;
  var liveRetry = 2000;
  var liveStopped = false;
  function onPush(n) {
    if (notifRows.some(function (x) { return x.id === n.id; })) return;
    notifRows.unshift(n);
    var unread = notifRows.filter(function (x) { return !x.read; }).length;
    lastUnread = unread;
    paintBell(unread);
    if (pops["rc-pop-notif"] && pops["rc-pop-notif"].classList.contains("is-open")) renderNotifPop();
    document.dispatchEvent(new CustomEvent("rc:notifications", { detail: notifRows }));
    document.dispatchEvent(new CustomEvent("hirelink:push", { detail: n }));
    announce(n);
  }
  function openStream() {
    if (liveStopped || !global.EventSource) return;
    HireLinkAPI.api("/notifications/stream-ticket", { method: "POST" }).then(function (t) {
      if (liveStopped) return;
      var es = new EventSource(HireLinkAPI.API_BASE + "/notifications/stream?ticket=" + encodeURIComponent(t.ticket));
      liveSource = es;
      es.addEventListener("ready", function () { live = true; liveRetry = 2000; pullNotifs(); });
      es.addEventListener("notification", function (e) { try { onPush(JSON.parse(e.data)); } catch (_) { /* message illisible : ignoré */ } });
      es.onerror = function () {
        es.close();
        live = false;
        if (!liveStopped) setTimeout(openStream, liveRetry = Math.min(liveRetry * 2, 60000));
      };
    }).catch(function () {
      live = false;
      if (!liveStopped) setTimeout(openStream, liveRetry = Math.min(liveRetry * 2, 60000));
    });
  }
  document.addEventListener("hirelink:signout", function () {
    liveStopped = true;
    live = false;
    if (liveSource) liveSource.close();
  });
  function renderNotifPop() {
    var pop = pops["rc-pop-notif"];
    var rows = notifRows.slice(0, 6);
    pop.innerHTML =
      '<div class="rc-pop-head"><span>Notifications</span><button type="button" id="rc-readall">Tout marquer comme lu</button></div><div class="rc-pop-body">' +
      (rows.length ? rows.map(function (n) {
        return '<div class="rc-notif' + (n.read ? "" : " is-unread") + '" data-id="' + n.id + '"><i></i><div><strong>' + esc(n.title) + "</strong><p>" + esc(n.body) + "</p><time>" + esc(ago(n.at)) + "</time></div></div>";
      }).join("") : '<div class="rc-state" style="padding:1.6rem"><p style="margin:0">Aucune notification pour le moment.</p></div>') +
      '</div><div class="rc-pop-foot"><a href="notifications.html">Voir toutes les notifications</a></div>';
    pop.querySelectorAll(".rc-notif").forEach(function (row) {
      row.addEventListener("click", function () {
        var n = notifRows.find(function (x) { return String(x.id) === row.getAttribute("data-id"); });
        markRead(row.getAttribute("data-id")).then(function () { if (n) openNotif(n); });
      });
    });
    var all = pop.querySelector("#rc-readall");
    if (all) all.addEventListener("click", markAllRead);
  }
  /**
   * Page où mène une notification, selon le rôle et sa cible (« application:12 », « interview:12 », « offer:5 »,
   * « team », « security »). Le paramètre ?focus= fait défiler jusqu'à l'élément et l'entoure d'un halo.
   */
  function notifTarget(n) {
    var k = n && n.kind;
    var link = String((n && n.link) || "");
    var type = link.split(":")[0];
    var id = link.split(":")[1] || "";
    var f = function (page, key) { return page + (page.indexOf("?") < 0 ? "?" : "&") + "focus=" + encodeURIComponent(key || link); };
    if (type === "security") return f("security.html", "security");
    if (session.role === "CANDIDAT") {
      if ((type === "application" || type === "interview") && id) return f("candidate-applications.html?id=" + encodeURIComponent(id), "application:" + id);
      // Une offre signalée a un candidat (nouvelle offre d'une entreprise suivie) : la fiche de l'offre, pas sa candidature.
      if (type === "offer" && id) return "candidate.html?offer=" + encodeURIComponent(id);
      if (type === "prep") return "candidate-prep.html";
      return "candidate-applications.html";
    }
    if (session.role === "ADMINISTRATEUR") return "admin.html";
    if (session.role === "FORMATEUR") return type === "prep" || type === "security" ? (type === "security" ? "security.html" : "trainer.html") : "trainer.html";
    if (type === "interview" && id) return f("recruiter-agenda.html", "interview:" + id);
    if (type === "application" && id) return f("recruiter-pipeline.html", "application:" + id);
    if (type === "offer" && id) return isHM() ? "recruiter-pipeline.html" : f("recruiter-offers.html", "offer:" + id);
    if (type === "team") return f("recruiter-team.html", "team");
    if (k === "INTERVIEW") return "recruiter-agenda.html";
    if (k === "MODERATION") return "recruiter-offers.html";
    if (k === "SYSTEM") return "recruiter-team.html";
    return "recruiter-pipeline.html";
  }
  /** Va vers la cible d'une notification : même page → halo sans rechargement ; sinon navigation. */
  function openNotif(n) {
    var url = notifTarget(n);
    var u = new URL(url, location.href);
    var key = u.searchParams.get("focus");
    if (key && u.pathname === location.pathname) { closePops(); spotlightKey(key); return; }
    location.href = url;
  }
  function closePops() { Object.keys(pops).forEach(function (k) { pops[k].classList.remove("is-open"); }); }

  /* ------------------------------------------------------------ spotlight */
  var reduceMotion = function () { return global.matchMedia && global.matchMedia("(prefers-reduced-motion: reduce)").matches; };
  /** Halo lumineux autour d'un élément : anneau qui tourne et pulse quelques secondes, puis s'efface. */
  function spotlight(el, ms) {
    if (!el) return;
    ms = ms || 4200;
    var halo = document.createElement("div");
    halo.className = "hl-spot" + (reduceMotion() ? " is-static" : "");
    halo.setAttribute("aria-hidden", "true");
    halo.innerHTML = "<i></i>";
    document.body.appendChild(halo);
    el.classList.add("hl-spot-target");
    var radius = parseFloat(getComputedStyle(el).borderTopLeftRadius) || 12;
    var alive = true;
    function place() {
      if (!alive) return;
      var r = el.getBoundingClientRect();
      var pad = 6;
      halo.style.left = r.left - pad + "px";
      halo.style.top = r.top - pad + "px";
      halo.style.width = r.width + pad * 2 + "px";
      halo.style.height = r.height + pad * 2 + "px";
      halo.style.borderRadius = radius + pad + "px";
      halo.style.display = r.width || r.height ? "" : "none";
      requestAnimationFrame(place);
    }
    place();
    requestAnimationFrame(function () { halo.classList.add("is-on"); });
    setTimeout(function () {
      halo.classList.remove("is-on");
      halo.classList.add("is-off");
      el.classList.remove("hl-spot-target");
      setTimeout(function () { alive = false; halo.remove(); }, 650);
    }, ms);
  }
  function findFocus(key) {
    var all = document.querySelectorAll("[data-focus]");
    for (var i = 0; i < all.length; i++) {
      if (all[i].getAttribute("data-focus").split(/\s+/).indexOf(key) >= 0 && all[i].getClientRects().length) return all[i];
    }
    return null;
  }
  /**
   * Cherche [data-focus~="type:id"] (la page peut l'afficher plus tard : données asynchrones), le fait défiler
   * au centre puis l'entoure du halo. Avant, un événement « hirelink:focus-request » permet à la page de se
   * préparer (changer de vue, de date, de filtre…).
   */
  function spotlightKey(key) {
    if (!key) return;
    document.dispatchEvent(new CustomEvent("hirelink:focus-request", { detail: { key: key } }));
    var started = Date.now();
    var done = false;
    var mo;
    function stop() {
      done = true;
      if (mo) mo.disconnect();
      document.removeEventListener("hirelink:focus-handled", onHandled);
    }
    /** Une page peut prendre la cible en charge sans élément visible (dossier ouvert en panneau) : elle prévient ici. */
    function onHandled(e) {
      if (!done && e.detail && e.detail.key === key) stop();
    }
    document.addEventListener("hirelink:focus-handled", onHandled);
    function attempt() {
      if (done) return;
      var el = findFocus(key);
      if (el) {
        stop();
        el.scrollIntoView({ behavior: reduceMotion() ? "auto" : "smooth", block: "center", inline: "center" });
        setTimeout(function () { spotlight(el); }, reduceMotion() ? 30 : 420);
        document.dispatchEvent(new CustomEvent("hirelink:focused", { detail: { key: key, el: el } }));
      } else if (Date.now() - started > 9000) {
        stop();
        toast("Élément introuvable", "Il a peut-être été supprimé, ou il n’est pas dans votre périmètre.", "warn");
      }
    }
    mo = new MutationObserver(function () { setTimeout(attempt, 60); });
    mo.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ["hidden", "data-focus", "class"] });
    setTimeout(attempt, 80);
    setTimeout(attempt, 9100);
  }
  var pendingFocus = (function () {
    try {
      var u = new URL(location.href);
      var key = u.searchParams.get("focus");
      if (key) { u.searchParams.delete("focus"); history.replaceState(history.state, "", u.pathname + u.search + u.hash); }
      return key;
    } catch (_) { return null; }
  })();
  function markRead(id) {
    var n = notifRows.find(function (x) { return String(x.id) === String(id); });
    if (!n || n.read) return Promise.resolve();
    n.read = true;
    paintBell(notifRows.filter(function (x) { return !x.read; }).length);
    if (pops["rc-pop-notif"] && pops["rc-pop-notif"].classList.contains("is-open")) renderNotifPop();
    return HireLinkAPI.api("/notifications/" + id + "/read", { method: "POST" }).catch(function () {});
  }
  function markAllRead() {
    var unread = notifRows.filter(function (n) { return !n.read; });
    return Promise.all(unread.map(function (n) { return markRead(n.id); })).then(function () {
      document.dispatchEvent(new CustomEvent("rc:notifications", { detail: notifRows }));
    });
  }

  function buildPopovers() {
    var bell = document.getElementById("rc-bell");
    if (bell) {
      var np = makePop("rc-pop-notif");
      bell.addEventListener("click", function (e) { e.stopPropagation(); renderNotifPop(); togglePop(np, bell); pullNotifs(true); });
    }
    var mp = makePop("rc-pop-menu", "rc-menu");
    var prof = document.getElementById("rc-profile");
    mp.innerHTML =
      '<div class="rc-menu-who"><strong>' + esc(session.fullName || "Compte") + "</strong><span>" + esc(session.email || "") + "</span></div>" +
      CFG.menu.map(function (m) { return '<a href="' + m[0] + '">' + svg(m[1]) + esc(m[2]) + "</a>"; }).join("") +
      (global.HireLinkHelp && session.role !== "ADMINISTRATEUR" ? '<button type="button" data-help>' + svg("help") + "Aide</button>" : "") +
      '<button type="button" data-logout>' + svg("logout") + "Déconnexion</button>";
    prof.addEventListener("click", function (e) { e.stopPropagation(); togglePop(mp, prof); });
    var helpBtn = mp.querySelector("[data-help]");
    if (helpBtn) helpBtn.addEventListener("click", function (event) {
      event.preventDefault();
      event.stopPropagation();
      togglePop(mp, prof, false);
      if (global.HireLinkHelp && global.HireLinkHelp.openHelp) global.HireLinkHelp.openHelp(session.role);
    });
    mp.querySelector("[data-logout]").addEventListener("click", function () { togglePop(mp, prof, false); logout(); });
    Object.keys(pops).forEach(function (k) { pops[k].addEventListener("click", function (e) { e.stopPropagation(); }); });
    document.addEventListener("click", function () { Object.keys(pops).forEach(function (k) { pops[k].classList.remove("is-open"); }); });
    document.addEventListener("keydown", function (e) { if (e.key === "Escape") Object.keys(pops).forEach(function (k) { pops[k].classList.remove("is-open"); }); });
    window.addEventListener("resize", function () { Object.keys(pops).forEach(function (k) { pops[k].classList.remove("is-open"); }); });
  }

  function logout() {
    Mascotte.confirm({ title: "Voulez-vous vraiment vous déconnecter ?", description: "Vous devrez vous reconnecter pour accéder à votre espace.", confirmLabel: "Déconnexion", danger: true }).then(function (ok) {
      if (!ok) return;
      cacheClear("");
      Mascotte.goodbye(session);
      HireLinkAPI.logout().then(function () {
        var prefix = location.pathname.includes("/app/") ? "../" : "";
        location.href = prefix + "auth.html?mode=login";
      });
    });
  }

  /** Le plan peut changer côté serveur (administration, propriétaire) : on resynchronise la couronne. */
  function syncPlan() {
    HireLinkAPI.api("/ai/credits").then(function (c) {
      var before = HireLinkAPI.isPremium();
      HireLinkAPI.setPlanTier(c.plan);
      if (before !== HireLinkAPI.isPremium()) {
        var crown = document.querySelector(".rc-crown");
        if (crown) {
          crown.classList.toggle("is-on", HireLinkAPI.isPremium());
          var paid = HireLinkAPI.isPremium();
          crown.querySelector("span").textContent = paid
            ? (HireLinkAPI.planLabel ? HireLinkAPI.planLabel(c.plan) : "Formule active")
            : "Voir les formules";
        }
      }
      if (c && c.allowed === false && window.HireLinkGrowth) {
        HireLinkGrowth.maybeSuggest({ aiExhausted: true, aiLimit: c.limit, role: (session && session.role) || "RECRUTEUR" });
      }
    }).catch(function () {});
  }

  function suggestFromOrg(o) {
    if (!o || !window.HireLinkGrowth) return;
    HireLinkGrowth.maybeSuggest({
      seatsUsed: o.memberCount,
      seatsMax: o.maxMembers,
      // Gratuit : quota d'offres publiées dans le mois (illimité en HireLink Pro).
      offersUsed: o.offersPublishedThisMonth,
      offersMax: o.monthlyPublishLimit != null && Number(o.monthlyPublishLimit) > 0 ? Number(o.monthlyPublishLimit) : null,
      tier: o.planTier,
    });
  }

  /* ------------------------------------------------- pack acheté (barre du haut) */
  // Règle : le pack payé le plus récent encore en cours (non terminé) ; à défaut le dernier pack payé.
  // Les demandes annulées ou non payées ne sont jamais affichées.
  function packCacheKey() { return "hirelink.packBadge." + String((session && (session.userId || session.id || session.email)) || ""); }
  function paintPackBadge(info) {
    var el = document.getElementById("rc-packbadge");
    if (!el) return;
    if (!info || !info.label) { el.hidden = true; el.innerHTML = ""; return; }
    el.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M21 8l-9-5-9 5 9 5 9-5z"/><path d="M3 8v8l9 5 9-5V8"/><path d="M12 13v8"/></svg><span>Pack : ' + esc(info.label) + "</span>";
    el.title = info.title || ("Pack : " + info.label);
    el.setAttribute("aria-label", el.title);
    el.hidden = false;
  }
  function refreshPackBadge() {
    if (!session || session.role !== "CANDIDAT" || !global.HireLinkAPI) return;
    try { paintPackBadge(JSON.parse(sessionStorage.getItem(packCacheKey()) || "null")); } catch (e) { /* cache illisible */ }
    HireLinkAPI.api("/prep/reservations", { noDedupe: true }).then(function (rows) {
      var paid = (Array.isArray(rows) ? rows : []).filter(function (r) { return r.paymentStatus === "PAID" && r.status !== "CANCELLED"; });
      paid.sort(function (a, b) { return String(b.updatedAt || b.createdAt || "").localeCompare(String(a.updatedAt || a.createdAt || "")); });
      var active = paid.filter(function (r) { return r.status !== "COMPLETED"; });
      var pick = active[0] || paid[0];
      var info = null;
      if (pick) {
        var others = (active.length ? active : paid).map(function (r) { return r.packLabel; });
        info = { label: pick.packLabel, title: active.length > 1 ? active.length + " packs en cours : " + others.join(", ") : "Pack : " + pick.packLabel + (pick.status === "COMPLETED" ? " (terminé)" : "") };
      }
      try { sessionStorage.setItem(packCacheKey(), JSON.stringify(info)); } catch (e) { /* ignore */ }
      paintPackBadge(info);
    }).catch(function () { /* badge laissé tel quel */ });
  }

  /* ------------------------------------------------- d'orientation par rôle */
  // Bannière persistante en haut des pages : chaque rôle sait où il en est et clique vers son parcours.
  var onboardingState = null;
  function paintOnboarding(state) {
    onboardingState = state || null;
    var host = document.querySelector(".rc-main");
    if (!host) return;
    var bar = document.getElementById("rc-onbanner");
    if (!state || !state.showBanner || !state.banner) {
      if (bar) bar.remove();
      return;
    }
    if (!bar) {
      bar = document.createElement("div");
      bar.id = "rc-onbanner";
      var content = document.getElementById("rc-content");
      host.insertBefore(bar, content);
    }
    var b = state.banner;
    bar.className = "rc-onbanner tone-" + esc(b.tone || "info") + " rc-fade";
    bar.setAttribute("role", "status");
    bar.innerHTML = '<div class="rc-onbanner-text"><strong>' + esc(b.headline || "") + "</strong><span>" + esc(b.message || "") + "</span></div>" +
      (b.ctaHref ? '<a class="btn btn-primary btn-sm rc-onbanner-cta" href="' + esc(b.ctaHref) + '">' + esc(b.ctaLabel || "Voir mon parcours") + "</a>" : "");
  }
  function refreshOnboarding() {
    if (!session || !global.HireLinkAPI) return Promise.resolve(null);
    if (session.role === "ADMINISTRATEUR") { paintOnboarding(null); return Promise.resolve(null); }
    return HireLinkAPI.api("/onboarding/me", { noDedupe: true }).then(function (st) {
      paintOnboarding(st);
      document.dispatchEvent(new CustomEvent("rc:onboarding", { detail: st }));
      return st;
    }).catch(function () { return null; });
  }

  /* ----------------------------------------------------------------- mount */
  function mount(opts) {
    opts = opts || {};
    var want = document.body.getAttribute("data-role") || "RECRUTEUR";
    session = HireLinkAPI.getSession();
    if (want === "ANY" && session) want = session.role;
    if (!session || !HireLinkAPI.getToken() || session.role !== want) {
      HireLinkAPI.requireAuth([want]);
      return null;
    }
    CFG = ROLES[want];
    document.body.classList.add("rc");
    if (CFG.adminChrome) document.body.classList.add("adm-chrome");
    if (want === "RECRUTEUR") orgInfo = cacheGet("org");
    buildSidebar(opts.active || document.body.getAttribute("data-active"));
    buildTopbar(opts);
    if (CFG.adminChrome) paintAdminTop();
    document.documentElement.classList.remove("rc-pending");
    if (opts.title) document.title = opts.title + " — HireLink";

    if (want === "RECRUTEUR") data.org(function (o) {
      orgInfo = o;
      paintOrg();
      suggestFromOrg(o);
      document.dispatchEvent(new CustomEvent("rc:org", { detail: o }));
    }, paintOrgUnavailable);
    refreshOnboarding();
    if (!CFG.noBell) {
      // Le premier appel n'est jamais ignoré : sans lui la cloche afficherait « rien à voir » alors que la
      // page n'a pas interrogé le serveur (onglet ouvert en arrière-plan, webview considérée cachée).
      pullNotifs(true);
      openStream();
      setInterval(function () { if (!live) pullNotifs(); }, 45000);
      setInterval(pullNotifs, 300000);
      document.addEventListener("visibilitychange", function () { if (!document.hidden) pullNotifs(); });
    }
    window.addEventListener("storage", function (e) { if (String(e.key || "").indexOf("hirelink.photo.") === 0) paintProfile(); });
    if (CFG.premiumKey) syncPlan();
    if (want === "CANDIDAT") refreshPackBadge();
    Mascotte.welcome(session);
    if (pendingFocus) { var fk = pendingFocus; pendingFocus = null; setTimeout(function () { spotlightKey(fk); }, 0); }
    return session;
  }

  /** Charge une fonction page : exécute run(), capture toute erreur synchrone dans l'élément cible. */
  global.HireLinkApp = {
    mount: mount, setActive: setActive, STATUS_FR: STATUS_FR, ACTIVE: ACTIVE,
    interviewTypeUi: interviewTypeUi, ROLE_FR: ROLE_FR,
    esc: esc, initials: initials, fmtDate: fmtDate, fmtDateTime: fmtDateTime, fmtMonth: fmtMonth, localDate: localDate, ago: ago, plural: plural, debounce: debounce,
    svg: svg, data: data, swr: swr, cacheGet: cacheGet, cacheSet: cacheSet, cacheClear: cacheClear,
    skeleton: skeleton, empty: empty, errorState: errorState, toast: toast, busy: busy,
    isHM: isHM, isOwner: isOwner, isCreator: isCreator, canManage: canManage, canTreatAllDepartments: canTreatAllDepartments, canTreatOffer: canTreatOffer, isLiveOffer: isLiveOffer, offerState: offerState, getOrg: function () { return orgInfo; }, getSession: function () { return session; },
    focus: spotlightKey, spotlight: spotlight,
    notifications: { target: notifTarget, open: openNotif, all: function () { return notifRows; }, error: function () { return notifError; }, markRead: markRead, markAllRead: markAllRead, refresh: function () { return pullNotifs(true); } },
    paintProfile: paintProfile, logout: logout, setNavBadges: setNavBadges, refreshPackBadge: refreshPackBadge,
    refreshOnboarding: refreshOnboarding, onboarding: function () { return onboardingState; },
  };
})(window);
