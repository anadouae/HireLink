(function () {
  const s = HireLinkAPI.getSession();
  if (!s || !HireLinkAPI.getToken()) { location.href = "auth.html?mode=login"; return; }
  document.getElementById("form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const p1 = document.getElementById("password").value;
    const p2 = document.getElementById("password2").value;
    if (p1.length < 12) { HireLink.toast("Mot de passe", "12 caractères minimum : une phrase de passe convient très bien.", "warn"); return; }
    if (p1 !== p2) { HireLink.toast("Erreur", "Confirmation différente", "warn"); return; }
    try {
      const auth = await HireLinkAPI.api("/auth/set-password", { method: "POST", body: { password: p1 } });
      HireLinkAPI.setAuth(auth);
      HireLink.toast("OK", "Mot de passe enregistré", "ok");
      setTimeout(() => (location.href = HireLinkAPI.redirectForRole(auth.role)), 350);
    } catch (err) { HireLink.toast("Échec", err.message, "danger"); }
  });
})();
