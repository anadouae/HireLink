(function () {
  const params = new URLSearchParams(location.search);
  let mode = params.get("mode") === "login" ? "login" : "register";
  /** Rôle demandé par le lien (insensible à la casse) ; « EXPERT » correspond au rôle FORMATEUR. */
  const ROLE_ALIASES = { CANDIDAT: "CANDIDAT", RECRUTEUR: "RECRUTEUR", EXPERT: "FORMATEUR", FORMATEUR: "FORMATEUR" };
  const urlRole = ROLE_ALIASES[String(params.get("role") || "").trim().toUpperCase()] || null;
  let role = urlRole || "CANDIDAT";
  let pendingEmail = "";
  let pendingAccount = null;
  let otpPurpose = "REGISTER";
  const LEGAL_DRAFT = { termsVersion: "cgu:2026-12-14", privacyVersion: "privacy:2026-12-14" };
  let legalVersions = Object.assign({}, LEGAL_DRAFT);
  const CONSENT_STORE = "hirelink.auth.draft";

  const pill = document.getElementById("tabs-pill");
  const pipe = document.getElementById("pipe-steps");
  const title = document.getElementById("auth-title");
  const sub = document.getElementById("auth-sub");
  const googleBlock = document.getElementById("google-block");

  const panels = {
    otp: document.getElementById("form-otp"),
    profile: document.getElementById("form-profile"),
    setpw: document.getElementById("form-setpw"),
    password: document.getElementById("form-password"),
    passkey: document.getElementById("form-passkey"),
    mfa: document.getElementById("form-mfa"),
    enroll: document.getElementById("form-enroll"),
    backup: document.getElementById("form-backup"),
    forgot: document.getElementById("form-forgot"),
    reset: document.getElementById("form-reset"),
  };
  /* Aucun client Google ni mode démo : le bloc Google reste masqué. */
  let googleOff = false;
  const NO_GOOGLE = ["otp", "setpw", "mfa", "enroll", "backup", "forgot", "reset", "passkey"];
  const NO_PIPE = ["password", "mfa", "enroll", "backup", "forgot", "reset", "passkey"];
  let mfaToken = "";
  let enrollToken = "";
  let pendingAuth = null;
  let resendTimer = null;

  /** Un code en cours d'attente rend le renvoi immédiat inutile : le délai est affiché plutôt que caché. */
  function startResendCooldown() {
    const btn = document.getElementById("btn-otp-resend");
    const clock = document.getElementById("otp-clock");
    if (!btn) return;
    let left = 60;
    if (resendTimer) clearInterval(resendTimer);
    btn.disabled = true;
    btn.textContent = "Renvoyer le code";
    const tick = () => {
      if (left <= 0) {
        clearInterval(resendTimer);
        resendTimer = null;
        btn.disabled = false;
        if (clock) { clock.hidden = true; clock.textContent = ""; }
        return;
      }
      if (clock) { clock.hidden = false; clock.textContent = "Un nouveau code pourra être demandé dans " + left + " s."; }
      left -= 1;
    };
    tick();
    resendTimer = setInterval(tick, 1000);
  }

  /* ------------------------------------------------------------ contrôle anti-robot */

  async function sendOtp(email, purpose) {
    await HireLinkAPI.api("/auth/request-otp", {
      method: "POST",
      body: { email, purpose },
    });
    document.getElementById("otp-hint").textContent =
      (purpose === "LOGIN" ? "Code de connexion envoyé à " : "Code envoyé à ") + email +
      ". Valable 15 minutes, vérifiez vos indésirables s’il n’arrive pas.";
    startResendCooldown();
    HireLink.toast("Code envoyé", email, "ok");
  }

  function showPanel(name) {
    Object.keys(panels).forEach((key) => {
      if (panels[key]) panels[key].classList.toggle("is-active", key === name);
    });
    if (name !== "otp" && resendTimer) { clearInterval(resendTimer); resendTimer = null; }
    if (googleBlock) googleBlock.hidden = googleOff || NO_GOOGLE.indexOf(name) >= 0;
    if (pipe) pipe.classList.toggle("is-hidden", mode !== "register" || NO_PIPE.indexOf(name) >= 0);
    const card = document.querySelector(".auth-card");
    if (card) card.classList.toggle("is-wide", name === "profile");
  }

  function setPipe(n) {
    if (!pipe) return;
    pipe.querySelectorAll(".pipe-step").forEach((li) => {
      const s = Number(li.dataset.step);
      li.classList.toggle("is-active", s === n);
      li.classList.toggle("is-done", s < n);
    });
  }

  const ROLE_HINTS = {
    CANDIDAT: "Vous entrerez dans votre espace avec votre e-mail. Vous complétez votre profil quand vous le souhaitez ; il est utile pour le score de compatibilité.",
    RECRUTEUR: "Vous entrerez dans votre espace avec votre e-mail. Vous complétez ensuite votre profil professionnel pour publier vos offres ; la vérification de l’entreprise se demande depuis votre espace.",
    FORMATEUR: "Vous entrerez dans votre espace avec votre e-mail. Vous complétez votre profil expert, votre engagement et votre dossier : vous n’apparaissez auprès des candidats qu’après validation."
  };

  function selectRole(r) {
    role = r;
    document.querySelectorAll(".role-option").forEach((btn) => {
      btn.classList.toggle("is-selected", btn.dataset.role === r);
    });
    const hint = document.getElementById("role-hint");
    if (hint) hint.textContent = ROLE_HINTS[r] || ROLE_HINTS.CANDIDAT;
    persistAuthDraft();
  }

  /** Une seule case couvre les conditions d'utilisation et la politique de confidentialité. */
  const LEGAL_BOXES = ["accept-legal-profile"];
  const legalChecked = () => LEGAL_BOXES.some((id) => !!(document.getElementById(id) || {}).checked);

  function persistAuthDraft() {
    try {
      const draft = {
        email: (document.getElementById("email") || {}).value || pendingEmail || "",
        role,
        acceptLegal: legalChecked(),
        termsVersion: legalVersions.termsVersion,
        privacyVersion: legalVersions.privacyVersion,
      };
      sessionStorage.setItem(CONSENT_STORE, JSON.stringify(draft));
    } catch (_) { /* ignore quota */ }
  }

  function restoreAuthDraft() {
    try {
      const raw = sessionStorage.getItem(CONSENT_STORE);
      if (!raw) return;
      const draft = JSON.parse(raw);
      const fill = (id, value) => {
        const el = document.getElementById(id);
        if (el && value && !el.value) el.value = value;
      };
      fill("email", draft.email);
      LEGAL_BOXES.forEach((id) => {
        const el = document.getElementById(id);
        if (el) el.checked = !!draft.acceptLegal;
      });
      if (ROLE_ALIASES[draft.role]) selectRole(ROLE_ALIASES[draft.role]);
    } catch (_) { /* ignore */ }
  }

  function consentPayload(requireChecked) {
    const ok = legalChecked();
    if (requireChecked && !ok) {
      HireLink.toast("Accord requis", "Cochez la case des conditions d’utilisation et de la politique de confidentialité.", "warn");
      return null;
    }
    if (!ok) return null;
    // Une case, deux accords enregistrés côté serveur (conditions + confidentialité).
    return {
      acceptTermsVersion: legalVersions.termsVersion,
      acceptPrivacyVersion: legalVersions.privacyVersion,
    };
  }

  /** Le texte s'ouvre dans une fenêtre, sans quitter le formulaire. Repli : la page complète dans un nouvel onglet. */
  async function openLegal(link) {
    persistAuthDraft();
    try {
      const res = await fetch(link.getAttribute("href"), { credentials: "same-origin" });
      if (!res.ok) throw new Error("indisponible");
      const doc = new DOMParser().parseFromString(await res.text(), "text/html");
      const main = doc.querySelector("[data-legal-body]");
      if (!main) throw new Error("indisponible");
      main.querySelectorAll("script, style, link, iframe").forEach((n) => n.remove());
      HireLink.openModal({
        title: "Conditions d’utilisation et confidentialité",
        description: "Ce que vous acceptez en créant un compte HireLink.",
        bodyHtml: '<div class="legal-modal">' + main.innerHTML + "</div>",
        confirmLabel: "J’ai lu, j’accepte",
        cancelLabel: "Fermer",
        large: true,
      }).then((accepted) => {
        if (!accepted) return;
        LEGAL_BOXES.forEach((id) => {
          const el = document.getElementById(id);
          if (el && el.offsetParent !== null) el.checked = true;
        });
        persistAuthDraft();
      });
    } catch (_) {
      window.open(link.getAttribute("href"), "_blank", "noopener");
    }
  }

  function wireConsentUi() {
    document.querySelectorAll("a[data-legal]").forEach((link) => {
      link.addEventListener("click", (e) => {
        e.preventDefault();
        openLegal(link);
      });
    });
    LEGAL_BOXES.forEach((id) => {
      const el = document.getElementById(id);
      if (el) el.addEventListener("change", persistAuthDraft);
    });
  }

  async function loadLegalVersions() {
    try {
      const cfg = await HireLinkAPI.api("/auth/legal");
      if (cfg && cfg.termsVersion) legalVersions.termsVersion = cfg.termsVersion;
      if (cfg && cfg.privacyVersion) legalVersions.privacyVersion = cfg.privacyVersion;
    } catch (_) {
      legalVersions = Object.assign({}, LEGAL_DRAFT);
    }
  }

  function applyMode() {
    const isReg = mode === "register";
    document.getElementById("tab-register").classList.toggle("is-active", isReg);
    document.getElementById("tab-login").classList.toggle("is-active", !isReg);
    if (pill) pill.classList.toggle("is-login", !isReg);
    if (isReg) {
      title.textContent = "Créer un compte";
      sub.textContent = "Choisissez votre espace et indiquez votre e-mail. Vous recevrez un code, puis vous définirez votre mot de passe.";
      setPipe(1);
      showPanel("profile");
    } else {
      title.textContent = "Connexion";
      sub.textContent = "Email et mot de passe, code par e-mail, ou Google.";
      showPanel("password");
    }
  }

  /** Retour vers la page demandée avant la connexion — chemins relatifs internes uniquement (anti open-redirect). */
  function nextTarget(authRole) {
    const n = params.get("next");
    if (!n) return null;
    // Refuse protocol-relative, absolu, traversal, etc.
    if (!/^[a-z0-9][a-z0-9./_-]*\.html([?#].*)?$/i.test(n)) return null;
    if (n.indexOf("://") >= 0 || n.indexOf("//") === 0 || n.indexOf("..") >= 0) return null;
    const file = n.split(/[?#]/)[0].toLowerCase().replace(/^app\//, "");
    const prefix = authRole === "RECRUTEUR" ? "recruiter" : authRole === "ADMINISTRATEUR" ? "admin" : authRole === "FORMATEUR" ? "trainer" : "candidate";
    const shared = {
      RECRUTEUR: ["notifications.html", "security.html"],
      CANDIDAT: ["notifications.html", "security.html"],
      ADMINISTRATEUR: ["account.html", "security.html"],
      FORMATEUR: ["notifications.html", "security.html", "trainer.html"],
    };
    // Pages publiques sûres (fiche entreprise, offres landing) — retour après login « Suivre », etc.
    const publicOk = ["company.html", "index.html", "about.html", "help.html", "support.html"];
    if (publicOk.indexOf(file) >= 0) {
      return n.indexOf("app/") === 0 ? n : (file === "index.html" ? n : "../" + n);
    }
    const ok = file.indexOf(prefix) === 0 || (shared[authRole] || []).indexOf(file) >= 0;
    if (!ok) return null;
    if (n.indexOf("app/") === 0) return n;
    return "app/" + n;
  }

  if (params.get("expired") === "1") {
    setTimeout(() => HireLink.toast("Session expirée", "Reconnectez-vous pour continuer.", "warn"), 400);
  }

  function enterApp(auth) {
    HireLinkAPI.setAuth(auth);
    setTimeout(() => {
      location.href = nextTarget(auth.role) || HireLinkAPI.redirectForRole(auth.role);
    }, 280);
  }

  /** Réponse d'authentification : défi TOTP, enrôlement obligatoire ou session ouverte. */
  function afterAuth(auth) {
    if (auth.mfaRequired && auth.mfaToken) {
      mfaToken = auth.mfaToken;
      mode = "login";
      title.textContent = "Double authentification";
      sub.textContent = "Un second facteur est demandé pour protéger ce compte.";
      showPanel("mfa");
      setTimeout(() => document.getElementById("mfa-code").focus(), 50);
      return;
    }
    if (auth.mfaEnrollRequired && auth.enrollToken) {
      startEnroll(auth.enrollToken);
      return;
    }
    land(auth);
  }

  async function startEnroll(token) {
    enrollToken = token;
    try {
      const r = await HireLinkAPI.api("/auth/mfa/enroll/start", { method: "POST", body: { enrollToken: token } });
      document.getElementById("enroll-qr").src = r.qr;
      document.getElementById("enroll-secret").value = r.secret;
      title.textContent = "Activez la double authentification";
      sub.textContent = "Obligatoire pour ce compte.";
      showPanel("enroll");
      setTimeout(() => document.getElementById("enroll-code").focus(), 50);
    } catch (err) {
      HireLink.toast("Double authentification", err.message, "danger");
    }
  }

  function backToLogin() {
    mode = "login";
    history.replaceState(null, "", "auth.html?mode=login");
    mfaToken = "";
    enrollToken = "";
    applyMode();
  }
  document.querySelectorAll("[data-back-login]").forEach((b) => b.addEventListener("click", backToLogin));

  panels.mfa.addEventListener("submit", async (e) => {
    e.preventDefault();
    const code = document.getElementById("mfa-code").value.trim();
    try {
      const auth = await HireLinkAPI.api("/auth/mfa/verify", { method: "POST", body: { mfaToken, code } });
      document.getElementById("mfa-code").value = "";
      enterApp(auth);
    } catch (err) {
      HireLink.toast("Code refusé", err.message, "danger");
    }
  });

  panels.enroll.addEventListener("submit", async (e) => {
    e.preventDefault();
    const code = document.getElementById("enroll-code").value.trim();
    try {
      const auth = await HireLinkAPI.api("/auth/mfa/enroll/finish", { method: "POST", body: { enrollToken, code } });
      pendingAuth = auth;
      HireLinkAPI.setAuth(auth);
      const list = document.getElementById("backup-list");
      list.innerHTML = "";
      (auth.backupCodes || []).forEach((c) => {
        const li = document.createElement("li");
        li.textContent = c;
        list.appendChild(li);
      });
      title.textContent = "Codes de secours";
      sub.textContent = "À conserver en lieu sûr.";
      showPanel("backup");
    } catch (err) {
      HireLink.toast("Code refusé", err.message, "danger");
    }
  });

  document.getElementById("btn-backup-copy").addEventListener("click", async () => {
    const text = Array.from(document.querySelectorAll("#backup-list li")).map((li) => li.textContent).join("\n");
    try {
      await navigator.clipboard.writeText(text);
      HireLink.toast("Copié", "Codes de secours copiés.", "ok");
    } catch (_) {
      HireLink.toast("Copie impossible", "Sélectionnez les codes et copiez-les à la main.", "warn");
    }
  });
  panels.backup.addEventListener("submit", (e) => {
    e.preventDefault();
    if (pendingAuth) enterApp(pendingAuth);
  });

  document.getElementById("btn-forgot").addEventListener("click", () => {
    mode = "login";
    title.textContent = "Mot de passe oublié";
    sub.textContent = "Nous vous envoyons un lien de réinitialisation.";
    const typed = document.getElementById("email-pw").value.trim();
    if (typed) document.getElementById("forgot-email").value = typed;
    showPanel("forgot");
  });
  panels.forgot.addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const r = await HireLinkAPI.api("/auth/forgot-password", { method: "POST", body: { email: document.getElementById("forgot-email").value.trim() } });
      HireLink.toast("Demande envoyée", r.message, "ok");
    } catch (err) {
      HireLink.toast("Échec", err.message, "danger");
    }
  });
  panels.reset.addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const r = await HireLinkAPI.api("/auth/reset-password", {
        method: "POST",
        body: { token: params.get("token") || "", newPassword: document.getElementById("reset-password").value },
      });
      HireLink.toast("Mot de passe modifié", r.message, "ok");
      history.replaceState(null, "", "auth.html?mode=login");
      document.getElementById("reset-password").value = "";
      backToLogin();
    } catch (err) {
      HireLink.toast("Réinitialisation impossible", err.message, "danger");
    }
  });

  const passkeyBtn = document.getElementById("btn-passkey");
  const pkFeedback = document.getElementById("pk-feedback");
  const pkEmailInput = document.getElementById("pk-email");
  const pkModeLogin = document.getElementById("pk-mode-login");
  const pkModeCreate = document.getElementById("pk-mode-create");
  const pkCreatePw = document.getElementById("pk-create-pw");

  function setPkFeedback(msg, tone) {
    if (!pkFeedback) return;
    if (!msg) { pkFeedback.hidden = true; pkFeedback.innerHTML = ""; return; }
    pkFeedback.className = "rc-banner " + (tone === "ok" ? "rc-banner--ok" : tone === "warn" ? "rc-banner--warn" : "rc-banner--danger");
    pkFeedback.innerHTML = "<div>" + msg + "</div>";
    pkFeedback.hidden = false;
  }

  function showPasskeyPanel() {
    title.textContent = "Connexion par Passkey";
    sub.textContent = "Empreinte, reconnaissance faciale ou code de l’appareil.";
    const pwEmail = (document.getElementById("email-pw") || {}).value || "";
    if (pkEmailInput && pwEmail && !pkEmailInput.value) pkEmailInput.value = pwEmail.trim();
    if (pkModeLogin) pkModeLogin.classList.remove("is-hidden");
    if (pkModeCreate) pkModeCreate.classList.add("is-hidden");
    setPkFeedback(null);
    showPanel("passkey");
    if (pkEmailInput) setTimeout(() => pkEmailInput.focus(), 100);
  }

  if (passkeyBtn && window.HireLinkWebAuthn && HireLinkWebAuthn.supported()) {
    passkeyBtn.hidden = false;
    passkeyBtn.addEventListener("click", showPasskeyPanel);
  }

  const btnPkRun = document.getElementById("btn-pk-run");
  if (btnPkRun) {
    btnPkRun.addEventListener("click", async () => {
      const email = (pkEmailInput ? pkEmailInput.value : "").trim();
      setPkFeedback(null);
      btnPkRun.disabled = true;
      try {
        if (email) {
          const st = await HireLinkAPI.api("/auth/passkey/status", { method: "POST", body: { email } });
          if (!st.hasPasskey) {
            setPkFeedback("<strong>Aucune passkey enregistrée</strong> pour ce compte sur cet appareil. Vous pouvez la créer immédiatement ci-dessous.", "warn");
            if (pkModeCreate) pkModeCreate.classList.remove("is-hidden");
            if (pkModeLogin) pkModeLogin.classList.add("is-hidden");
            if (pkCreatePw) setTimeout(() => pkCreatePw.focus(), 150);
            return;
          }
        }
        const opts = await HireLinkAPI.api("/auth/passkey/login/options", { method: "POST", body: email ? { email } : {} });
        const credential = await HireLinkWebAuthn.get(opts);
        const auth = await HireLinkAPI.api("/auth/passkey/login/finish", { method: "POST", body: { requestId: opts.requestId, credential } });
        setPkFeedback("<strong>Authentification réussie !</strong> Connexion en cours…", "ok");
        setTimeout(() => enterApp(auth), 400);
      } catch (err) {
        setPkFeedback("<strong>Échec de la passkey :</strong> " + (err.message || "Opération annulée ou refusée."), "danger");
      } finally {
        btnPkRun.disabled = false;
      }
    });
  }

  const btnPkSwitchCreate = document.getElementById("btn-pk-switch-create");
  if (btnPkSwitchCreate) {
    btnPkSwitchCreate.addEventListener("click", () => {
      setPkFeedback(null);
      if (pkModeCreate) pkModeCreate.classList.remove("is-hidden");
      if (pkModeLogin) pkModeLogin.classList.add("is-hidden");
      if (pkCreatePw) setTimeout(() => pkCreatePw.focus(), 100);
    });
  }

  const btnPkSwitchLogin = document.getElementById("btn-pk-switch-login");
  if (btnPkSwitchLogin) {
    btnPkSwitchLogin.addEventListener("click", () => {
      setPkFeedback(null);
      if (pkModeLogin) pkModeLogin.classList.remove("is-hidden");
      if (pkModeCreate) pkModeCreate.classList.add("is-hidden");
    });
  }

  const btnPkDoCreate = document.getElementById("btn-pk-do-create");
  if (btnPkDoCreate) {
    btnPkDoCreate.addEventListener("click", async () => {
      const email = (pkEmailInput ? pkEmailInput.value : "").trim();
      const pw = (pkCreatePw ? pkCreatePw.value : "").trim();
      if (!email || !email.includes("@")) {
        setPkFeedback("Saisissez l’adresse e-mail de votre compte.", "warn");
        if (pkEmailInput) pkEmailInput.focus();
        return;
      }
      if (!pw) {
        setPkFeedback("Saisissez votre mot de passe pour autoriser l'enregistrement de la passkey.", "warn");
        if (pkCreatePw) pkCreatePw.focus();
        return;
      }
      btnPkDoCreate.disabled = true;
      setPkFeedback("Préparation de l'enregistrement biométrique…", "ok");
      try {
        const opts = await HireLinkAPI.api("/auth/passkey/enroll/options", { method: "POST", body: { email, password: pw } });
        const credential = await HireLinkWebAuthn.create(opts);
        const auth = await HireLinkAPI.api("/auth/passkey/enroll/finish", {
          method: "POST",
          body: { email, requestId: opts.requestId, credential, name: "Passkey principale" }
        });
        setPkFeedback("<strong>Passkey enregistrée avec succès !</strong> Connexion en cours…", "ok");
        setTimeout(() => enterApp(auth), 600);
      } catch (err) {
        setPkFeedback("<strong>Création impossible :</strong> " + (err.message || "Erreur de configuration biométrique"), "danger");
      } finally {
        btnPkDoCreate.disabled = false;
      }
    });
  }

  /** Le compte est créé avec un e-mail prouvé : aucun formulaire professionnel n'est imposé avant le dashboard. */
  function land(auth) {
    if (auth && auth.mustSetPassword) {
      HireLinkAPI.setAuth(auth);
      location.href = "set-password.html";
      return;
    }
    enterApp(auth);
  }

  document.querySelectorAll(".auth-tab").forEach((tab) => {
    tab.addEventListener("click", () => {
      mode = tab.dataset.mode;
      history.replaceState(null, "", "auth.html?mode=" + mode);
      applyMode();
    });
  });

  document.querySelectorAll(".role-option").forEach((btn) => {
    btn.addEventListener("click", () => selectRole(btn.dataset.role));
  });

  function readAccountForm() {
    return {
      email: ((document.getElementById("email") || {}).value || "").trim(),
    };
  }

  panels.profile.addEventListener("submit", async (e) => {
    e.preventDefault();
    const account = readAccountForm();
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(account.email)) {
      HireLink.toast("Email invalide", "Indiquez une adresse e-mail valide.", "warn");
      document.getElementById("email").focus();
      return;
    }
    const consents = consentPayload(true);
    if (!consents) return;
    pendingAccount = Object.assign({}, account, consents, { role });
    pendingEmail = account.email;
    otpPurpose = "REGISTER";
    persistAuthDraft();
    try {
      await sendOtp(account.email, "REGISTER");
      setPipe(2);
      title.textContent = "Vérification";
      sub.textContent = "Saisissez le code reçu par email.";
      showPanel("otp");
      setTimeout(() => document.getElementById("otp").focus(), 50);
    } catch (err) {
      HireLink.toast("Échec", err.message, "danger");
    }
  });

  document.getElementById("btn-back-email").addEventListener("click", () => {
    if (otpPurpose === "LOGIN") {
      document.getElementById("email-pw").value = pendingEmail;
      otpPurpose = "REGISTER";
      applyMode();
      return;
    }
    setPipe(1);
    title.textContent = "Créer un compte";
    sub.textContent = "Choisissez votre espace et indiquez votre e-mail. Vous recevrez un code, puis vous définirez votre mot de passe.";
    showPanel("profile");
    setTimeout(() => document.getElementById("email").focus(), 50);
  });

  panels.otp.addEventListener("submit", async (e) => {
    e.preventDefault();
    const code = document.getElementById("otp").value.trim();
    try {
      if (otpPurpose === "LOGIN") {
        const auth = await HireLinkAPI.api("/auth/verify-login-otp", {
          method: "POST",
          body: { email: pendingEmail, code },
        });
        document.getElementById("otp").value = "";
        afterAuth(auth);
        return;
      }
      if (!pendingAccount) {
        HireLink.toast("Session interrompue", "Revenez au formulaire pour redemander un code.", "warn");
        setPipe(1);
        showPanel("profile");
        return;
      }
      const auth = await HireLinkAPI.api("/auth/register/verify", {
        method: "POST",
        body: {
          email: pendingEmail,
          code,
          role: pendingAccount.role,
          acceptTermsVersion: pendingAccount.acceptTermsVersion,
          acceptPrivacyVersion: pendingAccount.acceptPrivacyVersion,
        },
      });
      pendingAccount = null;
      document.getElementById("otp").value = "";
      HireLinkAPI.setAuth(auth);
      setPipe(3);
      title.textContent = "Votre mot de passe";
      sub.textContent = "Dernière étape avant votre espace : choisissez un mot de passe pour vous reconnecter.";
      showPanel("setpw");
      setTimeout(() => document.getElementById("reg-password").focus(), 50);
    } catch (err) {
      HireLink.toast(otpPurpose === "LOGIN" ? "Code invalide" : "Inscription impossible", err.message, "danger");
    }
  });

  panels.setpw.addEventListener("submit", async (e) => {
    e.preventDefault();
    const p1 = document.getElementById("reg-password").value;
    const p2 = document.getElementById("reg-password2").value;
    if (p1.length < 12) {
      HireLink.toast("Mot de passe", "12 caractères minimum : une phrase de passe convient très bien.", "warn");
      document.getElementById("reg-password").focus();
      return;
    }
    if (p1 !== p2) {
      HireLink.toast("Confirmation", "Les deux mots de passe ne correspondent pas.", "warn");
      document.getElementById("reg-password2").focus();
      return;
    }
    try {
      const auth = await HireLinkAPI.api("/auth/set-password", { method: "POST", body: { password: p1 } });
      HireLinkAPI.setAuth(auth);
      try { sessionStorage.removeItem(CONSENT_STORE); } catch (_) {}
      document.getElementById("reg-password").value = "";
      document.getElementById("reg-password2").value = "";
      HireLink.toast("Compte prêt", "Votre mot de passe est enregistré. Bienvenue dans votre espace.", "ok");
      enterApp(auth);
    } catch (err) {
      HireLink.toast("Mot de passe refusé", err.message, "danger");
    }
  });

  document.getElementById("btn-login-otp").addEventListener("click", async () => {
    const email = document.getElementById("email-pw").value.trim();
    if (!email) {
      HireLink.toast("Email requis", "Indiquez votre adresse avant de demander un code.", "warn");
      document.getElementById("email-pw").focus();
      return;
    }
    pendingEmail = email;
    otpPurpose = "LOGIN";
    try {
      await sendOtp(email, "LOGIN");
      title.textContent = "Connexion par code";
      sub.textContent = "Saisissez le code reçu par e-mail.";
      showPanel("otp");
    } catch (err) {
      HireLink.toast("Échec", err.message, "danger");
    }
  });

  document.getElementById("btn-otp-resend").addEventListener("click", async () => {
    if (!pendingEmail) return;
    const btn = document.getElementById("btn-otp-resend");
    btn.disabled = true;
    try {
      await sendOtp(pendingEmail, otpPurpose);
      const field = document.getElementById("otp");
      field.value = "";
      field.focus();
    } catch (err) {
      btn.disabled = false;
      HireLink.toast("Échec", err.message, "danger");
    }
  });

  panels.password.addEventListener("submit", async (e) => {
    e.preventDefault();
    const pwEmail = document.getElementById("email-pw").value.trim();
    if (!pwEmail || !document.getElementById("password").value) {
      HireLink.toast("Champs requis", "Indiquez votre e-mail et votre mot de passe.", "warn");
      (pwEmail ? document.getElementById("password") : document.getElementById("email-pw")).focus();
      return;
    }
    try {
      const auth = await HireLinkAPI.api("/auth/login", {
        method: "POST",
        body: {
          email: document.getElementById("email-pw").value.trim(),
          password: document.getElementById("password").value,
        },
      });
      afterAuth(auth);
    } catch (err) {
      HireLink.toast("Connexion refusée", err.message, "danger");
    }
  });

  function loadGoogleScript() {
    return new Promise((resolve, reject) => {
      if (window.google && google.accounts && google.accounts.id) {
        resolve();
        return;
      }
      const existing = document.querySelector("script[data-gsi]");
      if (existing) {
        existing.addEventListener("load", () => resolve());
        existing.addEventListener("error", () => reject(new Error("Script Google indisponible")));
        return;
      }
      const s = document.createElement("script");
      s.src = "https://accounts.google.com/gsi/client";
      s.async = true;
      s.defer = true;
      s.dataset.gsi = "1";
      s.onload = () => resolve();
      s.onerror = () => reject(new Error("Impossible de charger Google Identity"));
      document.head.appendChild(s);
    });
  }

  async function finishGoogle(idToken, extra) {
    const body = Object.assign({ idToken: idToken || null, role: mode === "register" ? role : null }, extra || {});
    if (mode === "register") {
      const consents = consentPayload(true);
      if (!consents) throw new Error("Cochez les accords avant de continuer avec Google.");
      Object.assign(body, consents);
    }
    const auth = await HireLinkAPI.api("/auth/google", {
      method: "POST",
      body,
    });
    afterAuth(auth);
  }

  async function mountGoogleButton(clientId) {
    const host = document.getElementById("google-btn-host");
    const fallback = document.getElementById("btn-google");
    if (!host) return;
    await loadGoogleScript();
    host.hidden = false;
    if (fallback) fallback.hidden = true;
    host.innerHTML = "";
    google.accounts.id.initialize({
      client_id: clientId,
      callback: async (response) => {
        try {
          if (!response || !response.credential) {
            HireLink.toast("Google", "Jeton manquant", "danger");
            return;
          }
          await finishGoogle(response.credential);
        } catch (err) {
          HireLink.toast("Google", err.message || "Échec", "danger");
        }
      },
      auto_select: false,
      cancel_on_tap_outside: true,
    });
    const width = Math.min(360, Math.max(280, host.clientWidth || 320));
    google.accounts.id.renderButton(host, {
      type: "standard",
      theme: "outline",
      size: "large",
      text: mode === "register" ? "signup_with" : "signin_with",
      shape: "pill",
      width,
      logo_alignment: "left",
    });
  }

  document.getElementById("btn-google").addEventListener("click", async () => {
    try {
      const ok = await HireLink.openModal({
        title: "Continuer avec Google",
        description: "Indiquez le compte Google à utiliser.",
        bodyHtml:
          '<div class="stack">' +
          '<div class="field"><label for="g-email">Email</label><input id="g-email" type="email" /></div>' +
          '<div class="field"><label for="g-name">Nom</label><input id="g-name" /></div>' +
          "</div>",
        confirmLabel: "Continuer",
        large: true,
      });
      if (!ok) return;
      await finishGoogle(null, {
        devEmail: (document.getElementById("g-email") || {}).value,
        devName: (document.getElementById("g-name") || {}).value,
      });
    } catch (err) {
      HireLink.toast("Google", err.message || "Échec", "danger");
    }
  });

  HireLinkAPI.api("/auth/config")
    .then(async (cfg) => {
      const hint = document.getElementById("google-hint");
      const fallback = document.getElementById("btn-google");
      if (hint) hint.textContent = "";
      if (cfg.googleConfigured && cfg.googleClientId) {
        // Google n'accepte pas 127.0.0.1 comme origine JavaScript : même page, servie sur localhost.
        if (location.hostname === "127.0.0.1") {
          location.replace(location.protocol + "//localhost" + (location.port ? ":" + location.port : "") +
            location.pathname + location.search + location.hash);
          return;
        }
        try {
          await mountGoogleButton(cfg.googleClientId);
        } catch (err) {
          if (hint) hint.textContent = "Google temporairement indisponible.";
          if (fallback) fallback.hidden = false;
        }
      } else if (cfg.googleDevBypass) {
        if (fallback) fallback.hidden = false;
      } else {
        googleOff = true;
        if (googleBlock) googleBlock.hidden = true;
      }
    })
    .catch(() => {
      googleOff = true;
      if (googleBlock) googleBlock.hidden = true;
    });

  selectRole(role);
  wireConsentUi();
  restoreAuthDraft();
  loadLegalVersions();
  if (params.get("mode") === "reset" && params.get("token")) {
    mode = "login";
    document.getElementById("tab-login").classList.add("is-active");
    document.getElementById("tab-register").classList.remove("is-active");
    if (pill) pill.classList.add("is-login");
    title.textContent = "Nouveau mot de passe";
    sub.textContent = "Choisissez un mot de passe que vous n’utilisez nulle part ailleurs.";
    showPanel("reset");
  } else {
    applyMode();
  }
})();
