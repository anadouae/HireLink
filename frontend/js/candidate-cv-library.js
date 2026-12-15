/**
 * Bibliothèque multi-CV (T01) — liste, principal, renommer, télécharger, supprimer.
 * S'affiche sous la zone CV du profil sans remplacer l'import cascade existant.
 */
(function (global) {
  const $ = (id) => document.getElementById(id);

  function esc(s) {
    return String(s == null ? "" : s)
      .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
  }

  async function load() {
    const host = $("cv-library");
    if (!host || !global.HireLinkAPI) return;
    host.innerHTML = '<p class="muted">Chargement de la bibliothèque…</p>';
    try {
      const rows = await HireLinkAPI.api("/me/cvs", { noDedupe: true });
      paint(host, Array.isArray(rows) ? rows : []);
    } catch (err) {
      host.innerHTML = '<p class="muted">Impossible de charger la bibliothèque : ' + esc(err.message) + "</p>";
    }
  }

  function paint(host, rows) {
    const list = rows.length
      ? '<ul class="cv-lib-list">' + rows.map((r) =>
          '<li class="cv-lib-item' + (r.primary ? " is-primary" : "") + '" data-id="' + r.id + '">' +
          '<div class="cv-lib-main"><strong>' + esc(r.label || r.fileName) + "</strong>" +
          (r.primary ? ' <span class="rc-pill rc-pill--ok">Principal</span>' : "") +
          '<span class="rc-cell-sub">' + esc(r.fileName) + "</span></div>" +
          '<div class="cv-lib-acts">' +
          '<button type="button" class="btn btn-ghost btn-sm" data-act="open">Ouvrir</button>' +
          '<button type="button" class="btn btn-ghost btn-sm" data-act="rename">Renommer</button>' +
          (r.primary ? "" : '<button type="button" class="btn btn-soft btn-sm" data-act="primary">Définir principal</button>') +
          '<button type="button" class="btn btn-ghost btn-sm btn-danger-ghost" data-act="delete">Supprimer</button>' +
          "</div></li>").join("") + "</ul>"
      : '<p class="muted">Aucun CV dans la bibliothèque. Déposez-en un ci-dessus ou lors d’une candidature.</p>';

    host.innerHTML =
      '<div class="cv-lib-head"><h3>Ma bibliothèque de CV</h3>' +
      '<p class="muted">Plusieurs CV, un principal pour postuler rapidement. Les candidatures déjà envoyées gardent leur propre copie.</p></div>' +
      list +
      '<div class="cv-lib-upload"><label class="btn btn-soft btn-sm">Ajouter un CV' +
      '<input type="file" id="cv-lib-file" accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" hidden /></label>' +
      '<label class="cv-lib-check"><input type="checkbox" id="cv-lib-as-primary" /> En faire le principal</label></div>';

    const input = $("cv-lib-file");
    if (input) input.addEventListener("change", onUpload);
    host.querySelectorAll(".cv-lib-item").forEach((li) => {
      li.addEventListener("click", (e) => {
        const btn = e.target.closest("[data-act]");
        if (!btn) return;
        const id = Number(li.dataset.id);
        if (btn.dataset.act === "open") openFile(id);
        if (btn.dataset.act === "rename") rename(id, li.querySelector("strong").textContent);
        if (btn.dataset.act === "primary") setPrimary(id);
        if (btn.dataset.act === "delete") remove(id);
      });
    });
  }

  async function onUpload(e) {
    const file = e.target.files && e.target.files[0];
    e.target.value = "";
    if (!file) return;
    const fd = new FormData();
    fd.append("file", file);
    fd.append("label", file.name.replace(/\.[^.]+$/, ""));
    if ($("cv-lib-as-primary") && $("cv-lib-as-primary").checked) fd.append("primary", "true");
    try {
      await HireLinkAPI.api("/me/cvs", { method: "POST", formData: fd });
      HireLink.toast("Bibliothèque", "CV ajouté", "ok");
      load();
    } catch (err) {
      HireLink.toast("Bibliothèque", err.message, "danger");
    }
  }

  /** La ligne a disparu côté serveur (liste chargée avant un changement de données) :
   *  on rafraîchit la bibliothèque au lieu d'afficher « CV introuvable ». */
  function gone() {
    HireLink.toast("Bibliothèque", "Ce CV n’existe plus. La liste a été actualisée.", "ok");
    load();
  }

  async function openFile(id) {
    try {
      const res = await HireLinkAPI.authFetch("/me/cvs/" + id + "/file");
      if (res.status === 404) return gone();
      if (!res.ok) throw new Error("Ouverture impossible");
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      window.open(url, "_blank", "noopener");
      setTimeout(() => URL.revokeObjectURL(url), 60_000);
    } catch (err) {
      HireLink.toast("CV", err.message, "danger");
    }
  }

  async function rename(id, current) {
    const ok = await HireLink.openModal({
      title: "Renommer le CV",
      description: "Ce libellé n’apparaît que dans votre bibliothèque.",
      confirmLabel: "Enregistrer",
      bodyHtml: "<div class='rc-form'><div class='rc-field is-full'><label for='cv-lib-label'>Nom</label>" +
        "<input id='cv-lib-label' maxlength='120' value='" + esc(current || "") + "' /></div></div>"
    });
    if (!ok) return;
    const next = (document.getElementById("cv-lib-label").value || "").trim();
    if (!next) return HireLink.toast("Bibliothèque", "Nom requis.", "danger");
    try {
      await HireLinkAPI.api("/me/cvs/" + id, { method: "PATCH", body: { label: next } });
      HireLink.toast("Bibliothèque", "CV renommé", "ok");
      load();
    } catch (err) {
      if (err.status === 404) return gone();
      HireLink.toast("Bibliothèque", err.message, "danger");
    }
  }

  async function setPrimary(id) {
    try {
      await HireLinkAPI.api("/me/cvs/" + id, { method: "PATCH", body: { primary: true } });
      HireLink.toast("Bibliothèque", "CV principal mis à jour", "ok");
      load();
    } catch (err) {
      if (err.status === 404) return gone();
      HireLink.toast("Bibliothèque", err.message, "danger");
    }
  }

  async function remove(id) {
    const ok = window.Mascotte && Mascotte.confirm
      ? await Mascotte.confirm({
          title: "Supprimer ce CV ?",
          description: "Les candidatures déjà envoyées conservent leur pièce jointe.",
          confirmLabel: "Supprimer",
          cancelLabel: "Annuler",
          danger: true
        })
      : await HireLink.openModal({
          title: "Supprimer ce CV ?",
          description: "Les candidatures déjà envoyées conservent leur pièce jointe.",
          confirmLabel: "Supprimer"
        });
    if (!ok) return;
    try {
      await HireLinkAPI.api("/me/cvs/" + id, { method: "DELETE" });
      HireLink.toast("Bibliothèque", "CV supprimé", "ok");
      load();
    } catch (err) {
      if (err.status === 404) return gone();
      HireLink.toast("Bibliothèque", err.message, "danger");
    }
  }

  global.HireLinkCvLibrary = { load: load };
  document.addEventListener("DOMContentLoaded", load);
  // Un onglet laissé ouvert peut garder une liste périmée (CV supprimé entre-temps, données rechargées) :
  // au retour sur l'onglet, la bibliothèque se réaligne sur le serveur.
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible" && document.getElementById("cv-library")) load();
  });
})(window);
