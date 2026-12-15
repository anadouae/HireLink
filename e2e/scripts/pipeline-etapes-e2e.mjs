// E2E « étapes personnalisées du pipeline » — HireLink local (base hirelink). Données taguées [E2E pipeline-etapes].
import { chromium } from "playwright";
import fs from "fs";
import path from "path";

const FE = process.env.HL_FE || "http://localhost:5500";
const API = process.env.HL_API || "http://localhost:8081/api/v1";
const OUT = process.env.HL_OUT || path.resolve("live-results/pipeline-etapes");
fs.mkdirSync(OUT, { recursive: true });
const TAG = "[E2E pipeline-etapes]";
const REC = { email: "pro.recruteur@hirelink.test", password: process.env.HIRELINK_DEMO_PASSWORD };
const CAND = { email: "gratuit.candidat@hirelink.test", password: process.env.HIRELINK_DEMO_PASSWORD };
const log = [];
const note = (k, v) => { log.push({ k, v }); console.log(k, typeof v === "string" ? v : JSON.stringify(v)); };

async function api(method, p, { token, body } = {}) {
  const headers = { "X-HireLink-CSRF": "1" };
  if (token) headers.Authorization = "Bearer " + token;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const res = await fetch(API + p, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await res.text();
  let json = null; try { json = JSON.parse(text); } catch {}
  return { status: res.status, json, text };
}
async function login(acc) {
  const r = await api("POST", "/auth/login", { body: acc });
  if (r.status !== 200 || !r.json?.accessToken) throw new Error("login " + acc.email + " " + r.status + " " + r.text.slice(0, 200));
  return r.json;
}
async function session(ctx, auth) {
  const page = await ctx.newPage();
  await page.addInitScript((a) => { window.HIRELINK_API_BASE = a; }, API);
  await page.goto(FE + "/auth.html", { waitUntil: "domcontentloaded" });
  await page.evaluate(({ a, apiBase }) => {
    localStorage.setItem("hirelink.token", a.accessToken);
    localStorage.setItem("hirelink.session", JSON.stringify({ userId: a.userId, email: a.email, fullName: a.fullName || "", role: a.role, planTier: a.planTier || null, emailVerified: true, mfaEnabled: false }));
    localStorage.setItem("hirelink.api", apiBase);
    try { sessionStorage.setItem("hirelink.api", apiBase); } catch {}
  }, { a: auth, apiBase: API });
  return page;
}
let n = 0;
async function shot(page, name, sel) {
  n++;
  const file = path.join(OUT, String(n).padStart(2, "0") + "-" + name + ".png");
  if (sel) { const el = page.locator(sel).first(); await el.screenshot({ path: file }).catch(async () => page.screenshot({ path: file })); }
  else await page.screenshot({ path: file, fullPage: false });
  note("shot", file);
  return file;
}
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const errText = async (page) => (await page.locator(".pst-error:not(:empty)").allTextContents()).join(" | ");

const rec = await login(REC);
const cand = await login(CAND);
note("recruiter", { id: rec.userId, role: rec.role });
note("candidate", { id: cand.userId, role: cand.role });

// ---- 1. Contrôles serveur (rien ne doit être créé) ----
const base = { title: TAG + " contrôle serveur", description: "Offre de contrôle E2E — ne doit jamais être créée en base.", requiredSkills: "Java", location: "Casablanca", contractType: "CDI", published: false, compensationType: "UNPAID", positions: 1 };
const defaults = [["Reçues", "SUBMITTED"], ["Présélection", "SCREENING"], ["Shortlist", "SHORTLISTED"], ["Entretien", "INTERVIEW"]].map(([label, systemCode]) => ({ label, systemCode }));
let r = await api("POST", "/offers", { token: rec.accessToken, body: { ...base, pipelineStages: [...defaults.slice(0, 3), { label: "   " }, defaults[3]] } });
note("server.create.emptyName", { status: r.status, msg: r.json?.message || r.text.slice(0, 160) });
r = await api("POST", "/offers", { token: rec.accessToken, body: { ...base, pipelineStages: [...defaults, { label: "  ENTRETIEN " }] } });
note("server.create.duplicate", { status: r.status, msg: r.json?.message || r.text.slice(0, 160) });

// ---- 2. Assistant de création (navigateur) ----
const browser = await chromium.launch({ headless: true });
const ctx = await browser.newContext({ viewport: { width: 1360, height: 1000 }, locale: "fr-FR" });
const page = await session(ctx, rec);
page.on("pageerror", (e) => note("pageerror", e.message));
await page.goto(FE + "/app/recruiter-offers.html", { waitUntil: "networkidle" });
await page.click("#btn-new-offer");
await page.waitForSelector(".ow-card");
await page.fill('[data-field="title"] input', TAG + " Développeur Java");
await page.fill('[data-field="description"] textarea', "Offre de test E2E pour vérifier les étapes personnalisées du pipeline de candidature. À supprimer après vérification.");
await page.fill('[data-field="location"] input', "Casablanca");
await page.keyboard.press("Escape").catch(() => {});
await page.click("#ow-next");
await wait(400);
const sal = page.locator('[data-field="salaryMin"] input');
if (await sal.count()) await sal.fill("12000");
await page.click("#ow-next");
await wait(500);
const skillIn = page.locator("#ow-requiredSkills input").first();
await skillIn.fill("Java");
await skillIn.press("Enter");
await wait(300);
await page.click("#ow-next");
await page.waitForSelector(".pst-row");
await wait(700);
await shot(page, "assistant-pipeline-etat-initial", ".ow-card");

await page.click(".pst-open-add");
await wait(300);
await shot(page, "assistant-formulaire-ajout", ".ow-card");

await page.click(".pst-submit");
await wait(200);
note("ui.wizard.emptyError", await errText(page));
await shot(page, "assistant-erreur-nom-vide", ".ow-card");

await page.fill("#pst-new-name", "entretien");
await page.click(".pst-submit");
await wait(200);
note("ui.wizard.duplicateError", await errText(page));
await shot(page, "assistant-erreur-nom-duplique", ".ow-card");

await page.fill("#pst-new-name", "Test technique");
await page.fill("#pst-new-cand", "Évaluation technique");
await wait(250);
await shot(page, "assistant-apercu-insertion", ".ow-card");
await page.click(".pst-submit");
await wait(400);
note("ui.wizard.afterAdd", await page.locator(".pst-row strong").allTextContents());
await shot(page, "assistant-etape-inseree-entre-defauts", ".ow-card");

// 2e étape : en fin, pour renommer / réordonner / supprimer
await page.click(".pst-open-add");
await page.fill("#pst-new-name", "Étude de cas");
await page.selectOption("#pst-new-pos", { index: (await page.locator("#pst-new-pos option").count()) - 1 });
await page.click(".pst-submit");
await wait(300);
const rowCase = page.locator(".pst-row", { hasText: "Étude de cas" });
await rowCase.locator(".pst-ren").click();
await page.fill(".pst-ren-input", "test TECHNIQUE");
await page.locator(".pst-inline .btn-primary").click();
await wait(200);
note("ui.wizard.renameDuplicateError", await errText(page));
await shot(page, "assistant-renommer-erreur-duplique", ".ow-card");
await page.fill(".pst-ren-input", "Étude de cas pratique");
await page.locator(".pst-inline .btn-primary").click();
await wait(300);
await shot(page, "assistant-renommee", ".ow-card");
await page.locator(".pst-row", { hasText: "Étude de cas pratique" }).locator(".pst-up").click();
await wait(300);
note("ui.wizard.afterReorder", await page.locator(".pst-row strong").allTextContents());
await shot(page, "assistant-reordonnee", ".ow-card");
await page.locator(".pst-row", { hasText: "Étude de cas pratique" }).locator(".pst-del").click();
await wait(200);
await shot(page, "assistant-confirmation-suppression", ".ow-card");
await page.locator(".pst-confirm .btn-danger").click();
await wait(300);
note("ui.wizard.afterDelete", await page.locator(".pst-row strong").allTextContents());
await shot(page, "assistant-apres-suppression", ".ow-card");

// Publication
await page.click("#ow-next");
await wait(500);
async function create() {
  await page.click("#ow-next");
  for (let i = 0; i < 40; i++) {
    await wait(500);
    if (!(await page.locator(".ow-card").count())) return "created";
    const modalBtn = page.locator("#hl-overlay .modal button", { hasText: "Publier quand même" });
    if (await modalBtn.count()) { await modalBtn.click(); continue; }
    const alert = page.locator(".ow-alert");
    if (await alert.count() && !(await page.locator("#ow-next[disabled]").count())) return "error: " + (await alert.textContent());
  }
  return "timeout";
}
let outcome = await create();
note("ui.wizard.create(published)", outcome);
if (outcome !== "created") {
  await shot(page, "assistant-publication-refusee", ".ow-card");
  await page.uncheck("#ow-published");
  outcome = await create();
  note("ui.wizard.create(draft)", outcome);
}
await wait(800);
const mine = await api("GET", "/offers/mine", { token: rec.accessToken });
const offers = Array.isArray(mine.json) ? mine.json : (mine.json?.content || mine.json?.items || []);
const offer = offers.filter((o) => (o.title || "").startsWith(TAG)).sort((a, b) => b.id - a.id)[0];
note("offer", offer ? { id: offer.id, published: offer.published } : mine.text.slice(0, 200));
if (!offer) { await browser.close(); fs.writeFileSync(path.join(OUT, "resultats.json"), JSON.stringify(log, null, 2)); process.exit(1); }
const oid = offer.id;
let stages = (await api("GET", `/offers/${oid}/pipeline-stages`, { token: rec.accessToken })).json;
note("stages.afterCreate", stages.map((s) => [s.id, s.label, s.candidateLabel, s.systemCode, s.position]));

// Contrôles serveur sur l'offre existante
r = await api("POST", `/offers/${oid}/pipeline-stages`, { token: rec.accessToken, body: { label: "" } });
note("server.stage.emptyName", { status: r.status, msg: r.json?.message });
r = await api("POST", `/offers/${oid}/pipeline-stages`, { token: rec.accessToken, body: { label: "  test   TECHNIQUE " } });
note("server.stage.duplicate", { status: r.status, msg: r.json?.message });
const custom = stages.find((s) => s.custom);
r = await api("PUT", `/offers/${oid}/pipeline-stages/${custom.id}`, { token: rec.accessToken, body: { label: "Shortlist" } });
note("server.stage.renameDuplicate", { status: r.status, msg: r.json?.message });

if (!offer.published) {
  note("warning", "Offre en brouillon : le candidat ne peut pas postuler. Arrêt avant candidature.");
}
// ---- 3. Candidature de test ----
r = await api("POST", "/applications", { token: cand.accessToken, body: { jobOfferId: oid, cvSource: "UPLOAD", cvFileName: "cv-e2e-pipeline-etapes.pdf", coverLetter: TAG + " candidature de test" } });
note("apply", { status: r.status, id: r.json?.id, msg: r.json?.message });
const appId = r.json?.id;
if (!appId) { await browser.close(); fs.writeFileSync(path.join(OUT, "resultats.json"), JSON.stringify(log, null, 2)); process.exit(1); }
const byCode = (c) => stages.find((s) => s.systemCode === c);
for (const st of [byCode("SCREENING"), byCode("SHORTLISTED")]) {
  r = await api("PATCH", `/applications/${appId}/status`, { token: rec.accessToken, body: { status: st.systemCode, stageId: st.id, confirmIdentity: true, confirmCvReviewed: true, confirmSlaAware: true } });
  note("advance." + st.systemCode, { status: r.status, appStatus: r.json?.status, stage: r.json?.pipelineStageId });
}

// ---- 4. Kanban : colonne personnalisée + modale d'étapes + déplacement vers l'étape personnalisée ----
await page.goto(FE + "/app/recruiter-pipeline.html?offer=" + oid, { waitUntil: "networkidle" });
await wait(800);
const sel = page.locator("#pipe-offer");
if (await sel.count()) { await sel.selectOption(String(oid)).catch(() => {}); await wait(900); }
const mm = page.locator("#pipe-minmatch");
if (await mm.count()) { await mm.selectOption({ index: (await mm.locator("option").count()) - 1 }).catch(() => {}); await wait(500); }
await shot(page, "kanban-avant-deplacement");
const stagesBtn = page.locator("#btn-stages");
if (await stagesBtn.isVisible().catch(() => false)) {
  await stagesBtn.click();
  await page.waitForSelector("#stage-editor-host .pst-row");
  await wait(500);
  await page.click("#stage-editor-host .pst-open-add");
  await page.fill("#pst-new-name", "ENTRETIEN");
  await page.click("#stage-editor-host .pst-submit");
  await wait(300);
  note("ui.kanbanModal.duplicateError", await errText(page));
  await shot(page, "kanban-modale-etapes-erreur-duplique");
  await page.locator("#stage-editor-host .pst-add .btn-ghost").click();
  await page.locator("#hl-overlay button", { hasText: "Fermer" }).first().click().catch(() => page.keyboard.press("Escape"));
  await wait(500);
}
const card = page.locator(".rc-card", { hasText: "" }).filter({ has: page.locator(".js-adv") });
const shortCol = page.locator(".rc-col", { has: page.locator(".rc-col-head", { hasText: "Shortlist" }) });
const adv = shortCol.locator(".js-adv").first();
if (await adv.count()) {
  await adv.click();
  await wait(600);
  for (const id of ["chk-id", "chk-cv", "chk-sla"]) { const c = page.locator("#" + id); if (await c.count()) await c.check().catch(() => {}); }
  await wait(200);
  await shot(page, "kanban-confirmer-deplacement-vers-etape-perso");
  await page.locator("button", { hasText: "Confirmer l’étape" }).first().click();
  await wait(1500);
} else note("warning", "bouton Avancer introuvable dans la colonne Shortlist");
await shot(page, "kanban-apres-deplacement-colonne-perso");
void card;

// ---- 5. Vue candidat ----
const cpage = await session(ctx, cand);
await cpage.goto(FE + "/app/candidate-applications.html", { waitUntil: "networkidle" });
await wait(1000);
await shot(cpage, "candidat-liste");
const row = cpage.locator(".cand-app-row", { hasText: "Développeur Java" }).first();
if (await row.count()) { await row.click(); await wait(1500); }
await shot(cpage, "candidat-detail-parcours");
r = await api("GET", `/applications/${appId}/journey`, { token: cand.accessToken });
note("journey", r.json);
r = await api("GET", `/applications/${appId}/journey`, { token: rec.accessToken });
note("journey.asRecruiter", { status: r.status });

fs.writeFileSync(path.join(OUT, "resultats.json"), JSON.stringify({ offerId: oid, appId, log }, null, 2));
await browser.close();
