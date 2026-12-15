// E2E 2 : historique en libellés d'étape, refus depuis une étape personnalisée, vue « toutes les offres ».
import { chromium } from "playwright";
import fs from "fs";
import path from "path";
const FE = process.env.HL_FE || "http://localhost:5500";
const API = process.env.HL_API || "http://127.0.0.1:8081/api/v1";
const OUT = path.resolve("live-results/pipeline-etapes");
const OFFER = Number(process.env.HL_OFFER || 193), APP = Number(process.env.HL_APP || 279);
const log = [];
const note = (k, v) => { log.push({ k, v }); console.log(k, typeof v === "string" ? v : JSON.stringify(v)); };
async function api(method, p, { token, body } = {}) {
  const headers = { "X-HireLink-CSRF": "1" };
  if (token) headers.Authorization = "Bearer " + token;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const res = await fetch(API + p, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await res.text(); let json = null; try { json = JSON.parse(text); } catch {}
  return { status: res.status, json, text };
}
const login = async (email) => (await api("POST", "/auth/login", { body: { email, password: process.env.HIRELINK_DEMO_PASSWORD } })).json;
async function session(ctx, a) {
  const page = await ctx.newPage();
  await page.goto(FE + "/auth.html", { waitUntil: "domcontentloaded" });
  await page.evaluate(({ a, apiBase }) => {
    localStorage.setItem("hirelink.token", a.accessToken);
    localStorage.setItem("hirelink.session", JSON.stringify({ userId: a.userId, email: a.email, fullName: a.fullName || "", role: a.role, planTier: a.planTier || null, emailVerified: true, mfaEnabled: false }));
    localStorage.setItem("hirelink.api", apiBase);
  }, { a, apiBase: API });
  return page;
}
let n = 17;
async function shot(page, name) { n++; const f = path.join(OUT, n + "-" + name + ".png"); await page.screenshot({ path: f }); note("shot", f); }
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

const rec = await login("pro.recruteur@hirelink.test");
const cand = await login("gratuit.candidat@hirelink.test");
const cand2 = await login("pro.candidat@hirelink.test");
const browser = await chromium.launch({ headless: true });
const ctx = await browser.newContext({ viewport: { width: 1360, height: 900 }, locale: "fr-FR" });
const page = await session(ctx, rec);

// a) Historique recruteur : libellés d'étape
await page.goto(FE + "/app/recruiter-pipeline.html?offer=" + OFFER, { waitUntil: "networkidle" });
await wait(1200);
const mm = page.locator("#pipe-minmatch");
if (await mm.count()) { await mm.selectOption({ index: (await mm.locator("option").count()) - 1 }).catch(() => {}); await wait(500); }
await page.locator(".rc-col", { hasText: "Test technique" }).locator(".js-view").first().click();
await wait(900);
note("dossier.description", await page.locator(".drawer, #hl-overlay").first().innerText().then((t) => t.slice(0, 160)).catch(() => ""));
await page.click("#btn-tl");
await wait(900);
note("historique", await page.locator(".hl-timeline").last().innerText().catch(() => ""));
await shot(page, "recruteur-historique-libelles-etapes");
await page.keyboard.press("Escape"); await wait(300); await page.keyboard.press("Escape");

// b) Vue « toutes les offres » : Avancer depuis Shortlist doit aller vers l'étape personnalisée
let r = await api("POST", "/applications", { token: cand2.accessToken, body: { jobOfferId: OFFER, cvSource: "UPLOAD", cvFileName: "cv-e2e-pipeline-etapes-2.pdf", coverLetter: "[E2E pipeline-etapes] 2e candidature" } });
note("apply2", { status: r.status, id: r.json?.id, msg: r.json?.message });
const app2 = r.json?.id;
const st = (await api("GET", `/offers/${OFFER}/pipeline-stages`, { token: rec.accessToken })).json;
for (const code of ["SCREENING", "SHORTLISTED"]) {
  const s = st.find((x) => x.systemCode === code);
  r = await api("PATCH", `/applications/${app2}/status`, { token: rec.accessToken, body: { status: code, stageId: s.id, confirmIdentity: true, confirmCvReviewed: true } });
  note("app2." + code, r.status);
}
await page.goto(FE + "/app/recruiter-pipeline.html", { waitUntil: "networkidle" });
await wait(1200);
const sel = page.locator("#pipe-offer"); if (await sel.count()) { await sel.selectOption("all").catch(() => {}); await wait(800); }
if (await mm.count()) { await mm.selectOption({ index: (await mm.locator("option").count()) - 1 }).catch(() => {}); await wait(500); }
const search = page.locator("#rc-search"); if (await search.count()) { await search.fill(cand2.fullName || ""); await wait(700); }
const card = page.locator(".rc-col", { hasText: "Shortlist" }).locator(".rc-card-k", { hasText: cand2.fullName || "" }).first();
if (await card.count()) {
  await card.locator(".js-adv").click();
  await wait(900);
  note("toutes-offres.bandeau", await page.locator(".hl-step-banner").first().innerText().catch(() => ""));
  await shot(page, "toutes-offres-avancer-vers-etape-perso");
  for (const id of ["chk-id", "chk-cv", "chk-sla"]) { const c = page.locator("#" + id); if (await c.count()) await c.check().catch(() => {}); }
  await page.locator("button", { hasText: "Confirmer l’étape" }).first().click();
  await wait(1500);
} else note("warning", "carte introuvable en vue toutes offres");
const a2 = (await api("GET", `/applications/${app2}/journey`, { token: cand2.accessToken })).json;
note("app2.journey.current", a2 && a2.currentLabel);

// c) Refus depuis l'étape personnalisée
const reasons = (await api("GET", "/refusal-reasons", { token: rec.accessToken })).json || [];
const reason = (Array.isArray(reasons) ? reasons : reasons.items || []).find((x) => x.active !== false) || {};
r = await api("PATCH", `/applications/${APP}/status`, { token: rec.accessToken, body: { status: "REJECTED", rejectionReason: reason.code, confirmIdentity: true, confirmCvReviewed: true } });
note("reject", { status: r.status, appStatus: r.json?.status, stageId: r.json?.pipelineStageId, candStage: r.json?.candidateStageLabel, msg: r.json?.message });
note("journey.afterReject", (await api("GET", `/applications/${APP}/journey`, { token: cand.accessToken })).json);
await page.goto(FE + "/app/recruiter-pipeline.html?offer=" + OFFER, { waitUntil: "networkidle" });
await wait(1200);
if (await mm.count()) { await mm.selectOption({ index: (await mm.locator("option").count()) - 1 }).catch(() => {}); await wait(500); }
await shot(page, "kanban-apres-refus-plus-dans-colonne");
const cpage = await session(ctx, cand);
await cpage.goto(FE + "/app/candidate-applications.html", { waitUntil: "networkidle" });
await wait(1000);
await cpage.locator(".cand-app-row", { hasText: "Développeur Java" }).first().click();
await wait(1500);
await shot(cpage, "candidat-refus-apres-etape-perso");
fs.writeFileSync(path.join(OUT, "resultats-2.json"), JSON.stringify({ app2, log }, null, 2));
await browser.close();
