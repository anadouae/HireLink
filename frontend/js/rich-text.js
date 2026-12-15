/* Mise en forme sûre des présentations d'experts.
   Le texte est d'abord échappé (aucun HTML saisi n'est jamais interprété), puis un petit sous-ensemble est appliqué :
   « > phrase » en tête de ligne = accroche mise en avant, **gras**, *italique*, « - » = puce, ligne vide = paragraphe. */
(function (global) {
  function esc(s) {
    return String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }
  function inline(t) {
    return t
      .replace(/\*\*([^*\n]{1,200})\*\*/g, "<strong>$1</strong>")
      .replace(/(^|[^*])\*([^*\n]{1,200})\*(?!\*)/g, "$1<em>$2</em>")
      .replace(/(^|\s)_([^_\n]{1,200})_(?=\s|$|[.,;:!?])/g, "$1<em>$2</em>");
  }
  function render(text) {
    const src = String(text == null ? "" : text).replace(/\r\n?/g, "\n").trim();
    if (!src) return "";
    const out = [];
    src.split(/\n{2,}/).forEach((block) => {
      const lines = block.split("\n");
      let para = [];
      let list = [];
      const flushP = () => { if (para.length) { out.push("<p>" + para.map((l) => inline(esc(l))).join("<br />") + "</p>"); para = []; } };
      const flushL = () => { if (list.length) { out.push('<ul class="rt-list">' + list.map((l) => "<li>" + inline(esc(l)) + "</li>").join("") + "</ul>"); list = []; } };
      lines.forEach((raw) => {
        const l = raw.trim();
        if (/^>\s?/.test(l)) { flushP(); flushL(); out.push('<p class="rt-hook">' + inline(esc(l.replace(/^>\s?/, ""))) + "</p>"); return; }
        if (/^[-•]\s+/.test(l)) { flushP(); list.push(l.replace(/^[-•]\s+/, "")); return; }
        flushL();
        if (l) para.push(l);
      });
      flushP(); flushL();
    });
    return out.join("");
  }
  /** Texte sans marques de mise en forme (aperçus courts, cartes). */
  function plain(text) {
    return String(text == null ? "" : text).replace(/\*\*|__/g, "").replace(/(^|\s)[*_]|[*_](?=\s|$)/g, "$1").replace(/^>\s?/gm, "").replace(/^[-•]\s+/gm, "").replace(/\s+/g, " ").trim();
  }
  /** Première accroche « > … » si l'expert en a écrit une. */
  function hook(text) {
    const m = String(text || "").match(/^\s*>\s?(.+)$/m);
    return m ? plain(m[1]) : "";
  }
  global.HireLinkRichText = { render, plain, hook };
})(window);
