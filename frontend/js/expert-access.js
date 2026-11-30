/* Lien d'accès expert : le jeton (dans le fragment #t=…) est échangé une seule fois contre une session. */
(function () {
  const info = document.getElementById("xa-info");
  const token = new URLSearchParams(location.hash.slice(1)).get("t") || "";
  // Le jeton ne reste ni dans la barre d'adresse ni dans l'historique.
  history.replaceState(null, "", location.pathname);
  function fail(msg) {
    info.textContent = msg;
    document.getElementById("xa-login").hidden = false;
  }
  if (!token) return fail("Ce lien est incomplet. Demandez un nouveau lien d’accès à l’équipe HireLink.");
  HireLinkAPI.api("/auth/expert-link", { method: "POST", body: { token } })
    .then((auth) => {
      if (!auth || !auth.accessToken) throw new Error("Une vérification supplémentaire est nécessaire : connectez-vous avec votre adresse e-mail.");
      HireLinkAPI.setAuth(auth);
      info.textContent = "Bienvenue. Redirection vers votre espace…";
      location.replace("app/trainer.html");
    })
    .catch((err) => fail(err.message || "Lien invalide ou expiré. Demandez un nouveau lien d’accès à l’équipe HireLink."));
})();
