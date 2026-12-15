/**
 * Éditeur des étapes du pipeline de candidature d'une offre.
 * Utilisé dans l'assistant de création (mode local, rien n'est envoyé avant « Créer l'offre »)
 * et dans le Kanban (mode serveur, chaque action appelle l'API).
 *
 * stage = { key, id?, label, candidateLabel, systemCode, custom, count? }
 * ops   = { add({label, candidateLabel, afterKey}), rename(key, {label, candidateLabel}), move(key, delta), remove(key, reassignKey) }
 *         Chaque opération renvoie (ou résout) la nouvelle liste d'étapes ; une erreur levée s'affiche sous le champ concerné.
 */
(function (global) {
  const DEFAULT_CANDIDATE = { SUBMITTED: "Candidature reçue", SCREENING: "En cours d’examen", SHORTLISTED: "Présélectionnée", INTERVIEW: "Entretien" };
  const MSG_EMPTY = "Donnez un nom à cette étape.";
  const MSG_LONG = "80 caractères au maximum.";
  const dupMsg = (name) => "Une étape « " + name + " » existe déjà.";

  function h(tag, attrs, children) {
    const e = document.createElement(tag);
    Object.keys(attrs || {}).forEach((k) => {
      const v = attrs[k];
      if (v == null || v === false) return;
      if (k === "text") e.textContent = v;
      else if (k.indexOf("on") === 0 && typeof v === "function") e.addEventListener(k.slice(2), v);
      else e.setAttribute(k, v === true ? "" : v);
    });
    [].concat(children || []).forEach((c) => { if (c != null && c !== false) e.append(c); });
    return e;
  }

  const clean = (v) => String(v == null ? "" : v).trim().replace(/\s+/g, " ");
  const norm = (v) => clean(v).toLocaleLowerCase("fr");

  /** Message d'erreur du nom, ou "" si valide. exceptKey : l'étape renommée. */
  function nameError(stages, raw, exceptKey) {
    const name = clean(raw);
    if (!name) return MSG_EMPTY;
    if (name.length > 80) return MSG_LONG;
    const clash = stages.find((s) => s.key !== exceptKey && norm(s.label) === norm(name));
    return clash ? dupMsg(name) : "";
  }

  /** Position par défaut : juste avant « Entretien » (là où se placent tests, études de cas…), sinon en fin. */
  function defaultAfterKey(stages) {
    const i = stages.findIndex((s) => s.systemCode === "INTERVIEW");
    if (i > 0) return stages[i - 1].key;
    if (i === 0) return "__start";
    return stages.length ? stages[stages.length - 1].key : "__start";
  }

  function mount(host, opts) {
    const o = opts || {};
    let stages = (o.stages || []).slice();
    const ui = { adding: false, renaming: null, confirming: null, busy: false, addErr: "", renErr: "", flash: null };
    const form = { label: "", candidateLabel: "", afterKey: null };

    host.classList.add("pst");
    host.replaceChildren();
    const head = h("div", { class: "pst-head" });
    const list = h("ol", { class: "pst-list", "aria-label": "Étapes du pipeline, dans l’ordre" });
    const addZone = h("div", { class: "pst-add-zone" });
    const live = h("p", { class: "pst-sr", "aria-live": "polite" });
    host.append(head, list, addZone, live);

    function announce(t) { live.textContent = t; }

    function paintHead() {
      const nCustom = stages.filter((s) => s.custom).length;
      head.replaceChildren(
        h("div", null, [
          h("strong", { text: stages.length + " étape" + (stages.length > 1 ? "s" : "") }),
          h("span", { class: "pst-head-sub", text: nCustom ? " · dont " + nCustom + " personnalisée" + (nCustom > 1 ? "s" : "") : " · étapes par défaut" }),
        ]),
        h("div", { class: "pst-legend" }, [
          h("span", { class: "pst-tag pst-tag--default", text: "Par défaut" }),
          h("span", { class: "pst-tag pst-tag--custom", text: "Personnalisée" }),
        ])
      );
    }

    /** Liste réelle + aperçu de l'étape en cours d'ajout, insérée à sa place. */
    function rowsWithPreview() {
      const rows = stages.map((s) => ({ s, preview: false }));
      if (!ui.adding) return rows;
      const name = clean(form.label);
      if (!name || nameError(stages, name, null)) return rows;
      const ghost = { s: { key: "__preview", label: name, candidateLabel: clean(form.candidateLabel) || name, custom: true }, preview: true };
      if (form.afterKey === "__start") rows.unshift(ghost);
      else {
        const i = rows.findIndex((r) => r.s.key === form.afterKey);
        rows.splice(i < 0 ? rows.length : i + 1, 0, ghost);
      }
      return rows;
    }

    function paintList(animate) {
      list.replaceChildren();
      rowsWithPreview().forEach((r, idx, all) => {
        const s = r.s;
        const li = h("li", {
          class: "pst-row" + (s.custom ? " is-custom" : " is-default") + (r.preview ? " is-preview" : "") +
            (ui.flash === s.key ? " is-flash" : "") + (animate ? " is-in" : ""),
          style: "--i:" + idx,
          "data-key": s.key,
        });
        const n = h("span", { class: "pst-n", "aria-hidden": "true", text: String(idx + 1) });
        const main = h("div", { class: "pst-main" });
        const title = h("div", { class: "pst-title" }, [
          h("strong", { text: s.label }),
          r.preview
            ? h("span", { class: "pst-tag pst-tag--preview", text: "Aperçu" })
            : h("span", { class: "pst-tag " + (s.custom ? "pst-tag--custom" : "pst-tag--default"), text: s.custom ? "Personnalisée" : "Par défaut" }),
          o.showCounts && !r.preview && s.count ? h("span", { class: "pst-count", text: s.count + " dossier" + (s.count > 1 ? "s" : "") }) : null,
        ]);
        main.append(title);
        const cand = s.candidateLabel || (s.systemCode ? DEFAULT_CANDIDATE[s.systemCode] : s.label);
        main.append(h("p", { class: "pst-cand", text: "Vu par le candidat : « " + cand + " »" }));
        li.append(n, main);

        if (r.preview) {
          main.append(h("p", { class: "pst-hint", text: "Sera ajoutée ici quand vous cliquerez sur « Ajouter l’étape »." }));
          list.append(li);
          return;
        }

        if (ui.renaming === s.key) {
          main.append(renameForm(s));
        } else if (ui.confirming === s.key) {
          main.append(deleteConfirm(s));
        } else {
          const realIdx = stages.findIndex((x) => x.key === s.key);
          const acts = h("div", { class: "pst-acts" }, [
            h("button", { type: "button", class: "btn btn-ghost btn-sm pst-ren", text: "Renommer", "aria-label": "Renommer l’étape " + s.label, onclick: () => { ui.renaming = s.key; ui.renErr = ""; ui.confirming = null; paintList(); focusIn(".pst-ren-input"); } }),
            h("button", { type: "button", class: "btn btn-ghost btn-sm pst-up", text: "↑", title: "Monter", "aria-label": "Monter l’étape " + s.label, disabled: realIdx <= 0 || ui.busy, onclick: () => run(() => o.ops.move(s.key, -1), s.key, "Étape « " + s.label + " » montée") }),
            h("button", { type: "button", class: "btn btn-ghost btn-sm pst-down", text: "↓", title: "Descendre", "aria-label": "Descendre l’étape " + s.label, disabled: realIdx >= stages.length - 1 || ui.busy, onclick: () => run(() => o.ops.move(s.key, 1), s.key, "Étape « " + s.label + " » descendue") }),
            s.custom
              ? h("button", { type: "button", class: "btn btn-ghost btn-sm pst-del", text: "Supprimer", "aria-label": "Supprimer l’étape " + s.label, onclick: () => { ui.confirming = s.key; ui.renaming = null; paintList(); focusIn(".pst-confirm .btn-danger"); } })
              : h("span", { class: "pst-lock", title: "Étape par défaut : elle peut être renommée ou déplacée, pas supprimée.", text: "🔒 Non supprimable" }),
          ]);
          main.append(acts);
        }
        list.append(li);
        void all;
      });
    }

    function focusIn(sel) {
      requestAnimationFrame(() => { const x = host.querySelector(sel); if (x) { x.focus(); if (x.select) x.select(); } });
    }

    function fieldBlock(id, label, input, err, hint) {
      const wrap = h("div", { class: "pst-field" + (err ? " has-error" : "") }, [
        h("label", { for: id, text: label }),
        input,
        hint ? h("p", { class: "pst-hint", text: hint }) : null,
        h("p", { class: "pst-error", id: id + "-err", role: "alert", text: err || "" }),
      ]);
      input.id = id;
      input.setAttribute("aria-describedby", id + "-err");
      if (err) input.setAttribute("aria-invalid", "true");
      return wrap;
    }

    function renameForm(s) {
      const nameIn = h("input", { type: "text", class: "pst-ren-input", maxlength: "80", value: s.label, autocomplete: "off" });
      const candIn = h("input", { type: "text", maxlength: "80", value: s.candidateLabel && s.candidateLabel !== s.label ? s.candidateLabel : "", placeholder: s.systemCode ? DEFAULT_CANDIDATE[s.systemCode] : "Par défaut : le nom de l’étape", autocomplete: "off" });
      const box = h("div", { class: "pst-inline" }, [
        fieldBlock("pst-ren-" + s.key, "Nouveau nom", nameIn, ui.renErr),
        fieldBlock("pst-ren-c-" + s.key, "Intitulé vu par le candidat (facultatif)", candIn, ""),
      ]);
      const save = () => {
        const err = nameError(stages, nameIn.value, s.key);
        if (err) { ui.renErr = err; paintList(); focusIn(".pst-ren-input"); return; }
        run(() => o.ops.rename(s.key, { label: clean(nameIn.value), candidateLabel: clean(candIn.value) }), s.key,
          "Étape renommée en « " + clean(nameIn.value) + " »", () => { ui.renaming = null; ui.renErr = ""; },
          (msg) => { ui.renErr = msg; });
      };
      [nameIn, candIn].forEach((x) => x.addEventListener("keydown", (e) => {
        if (e.key === "Enter") { e.preventDefault(); save(); }
        if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); ui.renaming = null; paintList(); }
      }));
      nameIn.addEventListener("input", () => {
        if (!ui.renErr) return;
        const err = nameError(stages, nameIn.value, s.key);
        const wrap = nameIn.closest(".pst-field");
        wrap.classList.toggle("has-error", !!err);
        wrap.querySelector(".pst-error").textContent = err;
        if (err) nameIn.setAttribute("aria-invalid", "true"); else nameIn.removeAttribute("aria-invalid");
      });
      box.append(h("div", { class: "pst-acts" }, [
        h("button", { type: "button", class: "btn btn-primary btn-sm", text: "Enregistrer", onclick: save }),
        h("button", { type: "button", class: "btn btn-ghost btn-sm", text: "Annuler", onclick: () => { ui.renaming = null; ui.renErr = ""; paintList(); } }),
      ]));
      return box;
    }

    function deleteConfirm(s) {
      const others = stages.filter((x) => x.key !== s.key);
      const needsMove = o.showCounts && s.count > 0;
      const sel = needsMove ? h("select", { class: "pst-reassign" }, others.map((x) => h("option", { value: x.key, text: x.label }))) : null;
      return h("div", { class: "pst-confirm", role: "group", "aria-label": "Confirmer la suppression" }, [
        h("p", { text: needsMove
          ? "« " + s.label + " » contient " + s.count + " dossier" + (s.count > 1 ? "s" : "") + " en cours. Déplacez-les vers :"
          : "Supprimer l’étape « " + s.label + " » ? Elle disparaîtra du pipeline et du parcours candidat." }),
        sel,
        h("div", { class: "pst-acts" }, [
          h("button", { type: "button", class: "btn btn-danger btn-sm", text: needsMove ? "Déplacer et supprimer" : "Supprimer", onclick: () => run(() => o.ops.remove(s.key, sel ? sel.value : null), null, "Étape « " + s.label + " » supprimée", () => { ui.confirming = null; }) }),
          h("button", { type: "button", class: "btn btn-ghost btn-sm", text: "Annuler", onclick: () => { ui.confirming = null; paintList(); } }),
        ]),
      ]);
    }

    function paintAdd() {
      addZone.replaceChildren();
      if (!ui.adding) {
        addZone.append(h("button", { type: "button", class: "btn btn-soft pst-open-add", text: "+ Ajouter une étape", disabled: stages.length >= 20, onclick: () => {
          ui.adding = true; ui.addErr = ""; ui.renaming = null; ui.confirming = null;
          form.label = ""; form.candidateLabel = ""; form.afterKey = defaultAfterKey(stages);
          paintAdd(); paintList(); focusIn("#pst-new-name");
        } }));
        if (stages.length >= 20) addZone.append(h("p", { class: "pst-hint", text: "20 étapes au maximum." }));
        return;
      }
      const nameIn = h("input", { type: "text", maxlength: "80", placeholder: "Ex. Test technique", autocomplete: "off", value: form.label });
      const candIn = h("input", { type: "text", maxlength: "80", placeholder: "Par défaut : le nom de l’étape", autocomplete: "off", value: form.candidateLabel });
      const posSel = h("select", null, [h("option", { value: "__start", text: "En tête du pipeline" })].concat(
        stages.map((s, i) => {
          const next = stages[i + 1];
          return h("option", { value: s.key, text: next ? "Entre « " + s.label + " » et « " + next.label + " »" : "Après « " + s.label + " » (en fin)" });
        })
      ));
      posSel.value = form.afterKey;
      const card = h("div", { class: "pst-add", role: "group", "aria-label": "Nouvelle étape personnalisée" }, [
        h("h4", { text: "Nouvelle étape personnalisée" }),
        h("div", { class: "pst-add-grid" }, [
          fieldBlock("pst-new-name", "Nom de l’étape", nameIn, ui.addErr, "80 caractères au maximum. Ex. : Test technique, Étude de cas, Échange avec l’équipe."),
          fieldBlock("pst-new-pos", "Position", posSel, "", "Par défaut, juste avant l’entretien."),
          fieldBlock("pst-new-cand", "Intitulé vu par le candidat (facultatif)", candIn, "", "Laissez vide pour afficher le nom de l’étape."),
        ]),
      ]);
      const submit = () => {
        form.label = nameIn.value; form.candidateLabel = candIn.value; form.afterKey = posSel.value;
        const err = nameError(stages, form.label, null);
        if (err) { ui.addErr = err; paintAdd(); paintList(); focusIn("#pst-new-name"); return; }
        const label = clean(form.label);
        run(() => o.ops.add({ label, candidateLabel: clean(form.candidateLabel), afterKey: form.afterKey === "__start" ? null : form.afterKey, atStart: form.afterKey === "__start" }),
          "__new:" + norm(label), "Étape « " + label + " » ajoutée",
          () => { ui.adding = false; ui.addErr = ""; },
          (msg) => { ui.addErr = msg; });
      };
      nameIn.addEventListener("input", () => {
        form.label = nameIn.value;
        // Erreur affichée seulement après une tentative ; elle s'efface dès que le nom redevient valide.
        if (ui.addErr) {
          const err = nameError(stages, nameIn.value, null);
          const wrap = nameIn.closest(".pst-field");
          wrap.classList.toggle("has-error", !!err);
          wrap.querySelector(".pst-error").textContent = err;
          if (err) nameIn.setAttribute("aria-invalid", "true"); else { nameIn.removeAttribute("aria-invalid"); ui.addErr = ""; }
        }
        paintList();
      });
      candIn.addEventListener("input", () => { form.candidateLabel = candIn.value; paintList(); });
      posSel.addEventListener("change", () => { form.afterKey = posSel.value; paintList(); });
      [nameIn, candIn].forEach((x) => x.addEventListener("keydown", (e) => {
        if (e.key === "Enter") { e.preventDefault(); submit(); }
        if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); ui.adding = false; paintAdd(); paintList(); }
      }));
      card.append(h("div", { class: "pst-acts" }, [
        h("button", { type: "button", class: "btn btn-primary btn-sm pst-submit", text: "Ajouter l’étape", onclick: submit }),
        h("button", { type: "button", class: "btn btn-ghost btn-sm", text: "Annuler", onclick: () => { ui.adding = false; ui.addErr = ""; paintAdd(); paintList(); } }),
      ]));
      addZone.append(card);
    }

    async function run(fn, flashKey, okText, onOk, onErr) {
      if (ui.busy) return;
      ui.busy = true;
      try {
        const next = await fn();
        if (Array.isArray(next)) stages = next;
        if (onOk) onOk();
        if (flashKey && flashKey.indexOf("__new:") === 0) {
          const hit = stages.find((s) => norm(s.label) === flashKey.slice(6));
          ui.flash = hit ? hit.key : null;
        } else ui.flash = flashKey;
        announce(okText);
        if (typeof o.onChange === "function") o.onChange(stages);
      } catch (err) {
        const msg = (err && err.message) || "Action impossible";
        if (onErr) onErr(msg);
        else if (global.HireLink && HireLink.toast) HireLink.toast("Pipeline", msg, "danger");
      } finally {
        ui.busy = false;
        paintHead(); paintAdd(); paintList();
        setTimeout(() => { if (ui.flash) { ui.flash = null; host.querySelectorAll(".is-flash").forEach((x) => x.classList.remove("is-flash")); } }, 1400);
      }
    }

    paintHead();
    paintList(true);
    paintAdd();
    return {
      get stages() { return stages.slice(); },
      set(next) { stages = next.slice(); paintHead(); paintList(); paintAdd(); },
    };
  }

  /** Les 4 étapes par défaut, en mode local (assistant). */
  function defaults() {
    return [
      { key: "SUBMITTED", label: "Reçues", candidateLabel: "Candidature reçue", systemCode: "SUBMITTED", custom: false },
      { key: "SCREENING", label: "Présélection", candidateLabel: "En cours d’examen", systemCode: "SCREENING", custom: false },
      { key: "SHORTLISTED", label: "Shortlist", candidateLabel: "Présélectionnée", systemCode: "SHORTLISTED", custom: false },
      { key: "INTERVIEW", label: "Entretien", candidateLabel: "Entretien", systemCode: "INTERVIEW", custom: false },
    ];
  }

  /** Opérations locales (aucun appel serveur) sur une liste d'étapes. */
  function localOps(getStages) {
    let seq = 0;
    return {
      add(d) {
        const list = getStages().slice();
        const err = nameError(list, d.label, null);
        if (err) throw new Error(err);
        const st = { key: "custom-" + Date.now().toString(36) + "-" + (++seq), label: d.label, candidateLabel: d.candidateLabel || d.label, systemCode: null, custom: true };
        if (d.atStart) list.unshift(st);
        else {
          const i = list.findIndex((s) => s.key === d.afterKey);
          list.splice(i < 0 ? list.length : i + 1, 0, st);
        }
        return list;
      },
      rename(key, d) {
        const list = getStages().slice();
        const err = nameError(list, d.label, key);
        if (err) throw new Error(err);
        return list.map((s) => s.key !== key ? s : Object.assign({}, s, {
          label: d.label,
          candidateLabel: d.candidateLabel || (s.systemCode ? DEFAULT_CANDIDATE[s.systemCode] : d.label),
        }));
      },
      move(key, delta) {
        const list = getStages().slice();
        const i = list.findIndex((s) => s.key === key);
        const j = i + delta;
        if (i < 0 || j < 0 || j >= list.length) return list;
        const t = list[i]; list[i] = list[j]; list[j] = t;
        return list;
      },
      remove(key) {
        const list = getStages();
        const st = list.find((s) => s.key === key);
        if (!st || !st.custom) throw new Error("Les étapes par défaut ne peuvent pas être supprimées.");
        return list.filter((s) => s.key !== key);
      },
    };
  }

  global.HireLinkStageEditor = { mount, defaults, localOps, nameError, DEFAULT_CANDIDATE };
})(window);
