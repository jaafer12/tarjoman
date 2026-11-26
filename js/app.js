/* ترجمان — main app logic */
(() => {
"use strict";
const APP_VERSION = self.APP_VERSION;
const $ = s => document.querySelector(s);
const $$ = s => [...document.querySelectorAll(s)];

const LANGS = {
  ar: { name: "العربية", speech: "ar-IQ", tts: "ar", mic: "احچي بالعربي" },
  fa: { name: "فارسی",  speech: "fa-IR", tts: "fa", mic: "فارسی صحبت کنید" },
};
const FA_ONLY = /[یکپچژگ]/; // ی ک پ چ ژ گ
const AR_ONLY = /[يكةى]/;             // ي ك ة ى

/* ---------- storage ---------- */
const store = {
  get(k, d) { try { const v = localStorage.getItem(k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch {} },
};
const settings = Object.assign({ autoSpeak: true, live: true, size: 1, theme: "system" }, store.get("settings", {}));
let history = store.get("history", []);
const memo = new Map(store.get("memo", []));
const saveMemo = () => store.set("memo", [...memo.entries()].slice(-400));

/* ---------- ui helpers ---------- */
let toastTimer;
function toast(msg, ms = 2600) {
  const t = $("#toast"); t.textContent = msg; t.hidden = false;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => (t.hidden = true), ms);
}
function el(tag, cls, text) { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; }
function icon(path) { const s = document.createElementNS("http://www.w3.org/2000/svg", "svg"); s.setAttribute("viewBox", "0 0 24 24"); const p = document.createElementNS("http://www.w3.org/2000/svg", "path"); p.setAttribute("d", path); s.append(p); return s; }
const IC_SPEAK = "M3 9v6h4l5 5V4L7 9H3Zm13.5 3A4.5 4.5 0 0 0 14 8v8a4.5 4.5 0 0 0 2.5-4Z";
const IC_STAR = "m12 17.3 6.2 3.7-1.7-7 5.5-4.8-7.2-.6L12 2 9.2 8.6 2 9.2l5.5 4.8-1.7 7L12 17.3Z";

function applySettings() {
  document.documentElement.style.setProperty("--scale", settings.size);
  if (settings.theme === "system") delete document.documentElement.dataset.theme;
  else document.documentElement.dataset.theme = settings.theme;
}
function saveSettings() { store.set("settings", settings); applySettings(); syncSettingsUI(); }

/* ---------- translation engine ---------- */
const norm = s => s.replace(/[ً-ْـ؟?!.,،]/g, "").replace(/[أإآ]/g, "ا").replace(/[ىی]/g, "ي").replace(/[ةه]/g, "ه").replace(/ک/g, "ك").replace(/\s+/g, " ").trim();
const phraseIndex = { ar: new Map(), fa: new Map() };
for (const c of PHRASES) for (const p of c.items) { phraseIndex.ar.set(norm(p.ar), p.fa); phraseIndex.fa.set(norm(p.fa), p.ar); }

async function gtx(text, sl, tl, signal) {
  const u = "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=" + sl + "&tl=" + tl + "&q=" + encodeURIComponent(text);
  const r = await fetch(u, { signal });
  if (!r.ok) throw new Error("http " + r.status);
  const j = await r.json();
  return j[0].map(x => x[0]).join("");
}
async function myMemory(text, sl, tl, signal) {
  const r = await fetch("https://api.mymemory.translated.net/get?q=" + encodeURIComponent(text) + "&langpair=" + sl + "|" + tl, { signal });
  const j = await r.json();
  if (String(j.responseStatus) !== "200") throw new Error("mymemory");
  return j.responseData.translatedText;
}
async function translate(text, sl, tl, signal) {
  text = text.trim();
  if (!text) return { text: "" };
  const key = sl + tl + ":" + text;
  const hit = phraseIndex[sl].get(norm(text));
  if (hit) return { text: hit, engine: "عبارة جاهزة" };
  if (memo.has(key)) return { text: memo.get(key), engine: "محفوظة" };
  try {
    const t = await gtx(text, sl, tl, signal);
    memo.set(key, t); saveMemo(); return { text: t, engine: "Google" };
  } catch (e) {
    if (e.name === "AbortError") throw e;
    try {
      const t = await myMemory(text, sl, tl, signal);
      memo.set(key, t); saveMemo(); return { text: t, engine: "MyMemory" };
    } catch (e2) {
      if (e2.name === "AbortError") throw e2;
      const err = new Error("failed"); err.offline = !navigator.onLine; throw err;
    }
  }
}
function detect(text, current) {
  if (current === "ar" && FA_ONLY.test(text)) return "fa";
  if (current === "fa" && AR_ONLY.test(text) && !FA_ONLY.test(text)) return "ar";
  return current;
}

/* ---------- speech out ---------- */
let speakId = 0, audio = null;
function chunk(t) {
  const out = []; let cur = "";
  for (const w of t.split(/\s+/)) { if ((cur + " " + w).length > 180) { if (cur) out.push(cur); cur = w; } else cur = cur ? cur + " " + w : w; }
  if (cur) out.push(cur); return out;
}
function stopSpeak() { speakId++; if (audio) { audio.pause(); audio = null; } try { speechSynthesis.cancel(); } catch {} $$(".playing").forEach(b => b.classList.remove("playing")); }
function systemSpeak(text, lang) {
  return new Promise(res => {
    try {
      const voices = speechSynthesis.getVoices();
      const v = voices.find(v => v.lang.toLowerCase().startsWith(lang));
      if (!v && lang === "fa") toast("هاتفك ما بيه صوت فارسي، استخدم «كبّر» خلّي الطرف يقرا");
      const u = new SpeechSynthesisUtterance(text); u.lang = LANGS[lang].speech; if (v) u.voice = v;
      u.onend = u.onerror = res; speechSynthesis.speak(u);
    } catch { res(); }
  });
}
async function speak(text, lang, btn) {
  stopSpeak(); if (!text) return;
  const id = speakId; btn?.classList.add("playing");
  try {
    if (!navigator.onLine) throw new Error("offline");
    for (const c of chunk(text)) {
      if (id !== speakId) return;
      await new Promise((res, rej) => {
        audio = new Audio("https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=" + LANGS[lang].tts + "&q=" + encodeURIComponent(c));
        audio.onended = res; audio.onerror = rej; audio.play().catch(rej);
      });
    }
  } catch { if (id === speakId) await systemSpeak(text, lang); }
  finally { if (id === speakId) btn?.classList.remove("playing"); }
}

/* ---------- speech in ---------- */
const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
let rec = null, recOwner = null;
function listen(lang, owner, { onInterim, onFinal, onState }) {
  if (!SR) { toast("المايك يحتاج متصفح Chrome. أو استخدم مايك الكيبورد"); return; }
  if (rec) { const same = recOwner === owner; rec.stop(); if (same) return; }
  stopSpeak();
  const r = new SR(); rec = r; recOwner = owner;
  r.lang = LANGS[lang].speech; r.interimResults = true; r.continuous = false; r.maxAlternatives = 1;
  let finalText = "", lastInterim = "";
  r.onstart = () => { onState(true); navigator.vibrate?.(12); };
  r.onresult = e => {
    let interim = "";
    for (let i = e.resultIndex; i < e.results.length; i++) {
      const res = e.results[i];
      if (res.isFinal) finalText += res[0].transcript; else interim += res[0].transcript;
    }
    lastInterim = (finalText + " " + interim).trim();
    onInterim(lastInterim);
  };
  r.onerror = e => {
    const m = { "not-allowed": "اسمح للمايك من إعدادات المتصفح", "service-not-allowed": "اسمح للمايك من إعدادات المتصفح",
      "no-speech": "ما سمعت شي، حاول مرة ثانية", network: "التعرف على الصوت يحتاج إنترنت", "language-not-supported": "هاللغة ما مدعومة بالمايك بهذا الهاتف" }[e.error];
    if (m) toast(m); else if (e.error !== "aborted") toast("خطأ بالمايك");
  };
  r.onend = () => {
    if (rec === r) { rec = null; recOwner = null; }
    onState(false);
    const t = (finalText || lastInterim).trim();
    if (t) onFinal(t);
  };
  try { r.start(); } catch { rec = null; onState(false); }
}

/* ---------- navigation ---------- */
function go(name) {
  $$(".screen").forEach(s => (s.hidden = s.dataset.screen !== name));
  $$(".tabbar button").forEach(b => b.dataset.go === name ? b.setAttribute("aria-current", "page") : b.removeAttribute("aria-current"));
  if (rec) rec.abort?.();
  if (name === "history") renderHistory();
  if (name === "photo") warmOcr();
  store.set("tab", name);
}
$$(".tabbar button").forEach(b => (b.onclick = () => go(b.dataset.go)));

/* ---------- translate screen ---------- */
const dir = Object.assign({ src: "ar", tgt: "fa" }, store.get("dir", {}));
const srcBox = $("#src"), outBox = $("#out");
let current = { src: "", out: "", sl: "ar", tl: "fa" };
let tCtl = null, tTimer = null, hTimer = null, tSeq = 0;

function renderDir() {
  $("#langSrc").textContent = LANGS[dir.src].name;
  $("#langTgt").textContent = LANGS[dir.tgt].name;
  $("#outLang").textContent = LANGS[dir.tgt].name;
  $("#fabLabel").textContent = LANGS[dir.src].mic;
  srcBox.placeholder = dir.src === "ar" ? "اكتب أو اضغط المايك واحچي…" : "بنویسید یا میکروفون را بزنید…";
  srcBox.lang = dir.src; outBox.lang = dir.tgt;
  store.set("dir", dir);
}
function setDir(src) { dir.src = src; dir.tgt = src === "ar" ? "fa" : "ar"; renderDir(); }
$("#btnSwap").onclick = () => {
  const b = $("#btnSwap"); b.classList.toggle("turn");
  const oldOut = current.out;
  setDir(dir.tgt);
  if (oldOut) { srcBox.value = oldOut; runTranslate(); }
};
$("#langSrc").onclick = $("#langTgt").onclick = $("#btnSwap").onclick;

function showOut(text, { provisional = false, engine = "", error = "" } = {}) {
  outBox.classList.toggle("provisional", provisional);
  outBox.classList.toggle("err", !!error);
  outBox.textContent = "";
  if (error) outBox.textContent = error;
  else if (text) outBox.textContent = text;
  else outBox.append(el("span", "placeholder", "الترجمة تظهر هنا فوراً"));
  $("#engine").textContent = engine;
  const has = !!text && !error && !provisional;
  ["#actSpeak", "#actShow", "#actCopy", "#actFav"].forEach(s => ($(s).disabled = !has));
  $("#actFav").classList.toggle("on", has && isFav(current.src, text));
}
function setBusy(b) { $("#busy").hidden = !b; }

async function runTranslate({ commit = false, speakAfter = false, provisional = false } = {}) {
  const text = srcBox.value;
  $("#btnClear").hidden = !text;
  const sl = detect(text, dir.src);
  if (sl !== dir.src) { setDir(sl); $("#srcHint").textContent = "تم اكتشاف " + LANGS[sl].name; }
  tCtl?.abort(); tCtl = new AbortController(); const seq = ++tSeq;
  clearTimeout(hTimer);
  if (!text.trim()) { setBusy(false); current = { src: "", out: "", sl: dir.src, tl: dir.tgt }; showOut(""); return; }
  setBusy(true);
  try {
    const r = await translate(text, dir.src, dir.tgt, tCtl.signal);
    if (seq !== tSeq) return;
    current = { src: text.trim(), out: r.text, sl: dir.src, tl: dir.tgt };
    showOut(r.text, { engine: r.engine, provisional });
    if (provisional) return;
    if (commit) addHistory(current); else hTimer = setTimeout(() => addHistory(current), 2500);
    if (speakAfter && settings.autoSpeak) speak(r.text, dir.tgt, $("#actSpeak"));
  } catch (e) {
    if (e.name === "AbortError" || seq !== tSeq) return;
    showOut("", { error: e.offline ? "ماكو إنترنت. العبارات الجاهزة والترجمات السابقة تشتغل بدون نت." : "ما گدرت أترجم هسه، حاول مرة ثانية." });
  } finally { if (seq === tSeq) setBusy(false); }
}
srcBox.addEventListener("input", () => {
  $("#srcHint").textContent = "";
  autoGrow();
  if (!settings.live) { $("#btnClear").hidden = !srcBox.value; return; }
  clearTimeout(tTimer); tTimer = setTimeout(runTranslate, 300);
});
srcBox.addEventListener("keydown", e => { if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); clearTimeout(tTimer); runTranslate({ commit: true }); } });
function autoGrow() { srcBox.style.height = "auto"; srcBox.style.height = Math.min(srcBox.scrollHeight, innerHeight * 0.4) + "px"; }
$("#btnClear").onclick = () => { srcBox.value = ""; autoGrow(); runTranslate(); srcBox.focus(); };

$("#actSpeak").onclick = () => speak(current.out, current.tl, $("#actSpeak"));
$("#actShow").onclick = () => openShow(current.out, current.tl, current.src);
$("#actCopy").onclick = () => navigator.clipboard.writeText(current.out).then(() => toast("تم النسخ"), () => toast("ما گدرت أنسخ"));
$("#actFav").onclick = () => { addHistory(current, true); toggleFav(current.src, current.out); showOut(current.out, { engine: $("#engine").textContent }); };

// Mic FAB: instant translation while speaking
let interimTimer;
$("#fab").onclick = () => listen(dir.src, "fab", {
  onState: on => { $("#fab").classList.toggle("on", on); $("#fabLabel").textContent = on ? "يسمع… احچي هسه" : LANGS[dir.src].mic; $("#srcHint").textContent = on ? "● يسمع" : ""; $("#srcHint").classList.toggle("live", on); },
  onInterim: t => { srcBox.value = t; autoGrow(); clearTimeout(interimTimer); interimTimer = setTimeout(() => runTranslate({ provisional: true }), 220); },
  onFinal: t => { clearTimeout(interimTimer); srcBox.value = t; autoGrow(); runTranslate({ commit: true, speakAfter: true }); },
});

// quick phrases
for (const q of QUICK) { const b = el("button", "", q); b.type = "button"; b.onclick = () => { setDir("ar"); srcBox.value = q; autoGrow(); runTranslate({ commit: true }); }; $("#quickRow").append(b); }

/* ---------- conversation ---------- */
const conv = { last: { ar: "", fa: "" } };
function convHandle(lang, text, provisional) {
  const other = lang === "ar" ? "fa" : "ar";
  const H = { ar: { o: $("#meOrig"), t: $("#meTrans") }, fa: { o: $("#themOrig"), t: $("#themTrans") } };
  // speaker's own half: their words, in their language
  H[lang].o.textContent = lang === "ar" ? "أنت حچيت:" : "شما گفتید:";
  H[lang].t.textContent = text; H[lang].t.classList.toggle("provisional", provisional);
  const c = new AbortController(); conv.ctl?.abort(); conv.ctl = c;
  translate(text, lang, other, c.signal).then(r => {
    if (c.signal.aborted) return;
    // listener's half: the translation, big
    H[other].o.textContent = other === "fa" ? "طرف مقابل می‌گوید:" : "الطرف الثاني يگول:";
    H[other].t.textContent = r.text; H[other].t.classList.toggle("provisional", provisional);
    if (!provisional) {
      conv.last[other] = r.text;
      addHistory({ src: text, out: r.text, sl: lang, tl: other });
      if (settings.autoSpeak) speak(r.text, other);
    }
  }).catch(e => { if (e.name !== "AbortError") H[other].t.textContent = e.offline ? "ماكو إنترنت / اینترنت نیست" : "خطأ بالترجمة"; });
}
let convTimer;
$$("[data-conv]").forEach(b => (b.onclick = () => {
  const lang = b.dataset.conv;
  listen(lang, "conv-" + lang, {
    onState: on => { b.classList.toggle("on", on); b.querySelector("span").textContent = on ? (lang === "fa" ? "گوش می‌دهم…" : "يسمع…") : (lang === "fa" ? "صحبت کنید" : "احچي"); },
    onInterim: t => { clearTimeout(convTimer); convTimer = setTimeout(() => convHandle(lang, t, true), 250); },
    onFinal: t => { clearTimeout(convTimer); convHandle(lang, t, false); },
  });
}));
$$("[data-replay]").forEach(b => (b.onclick = () => { const l = b.dataset.replay; if (conv.last[l]) speak(conv.last[l], l); }));
$$("[data-kb]").forEach(b => (b.onclick = () => { const f = $(`[data-kbform="${b.dataset.kb}"]`); f.hidden = !f.hidden; if (!f.hidden) f.querySelector("input").focus(); }));
$$("[data-kbform]").forEach(f => (f.onsubmit = e => { e.preventDefault(); const i = f.querySelector("input"); if (i.value.trim()) { convHandle(f.dataset.kbform, i.value.trim(), false); i.value = ""; } }));

/* ---------- phrases ---------- */
let cat = 0;
function renderCats() {
  const c = $("#cats"); c.textContent = "";
  PHRASES.forEach((p, i) => { const b = el("button", "", p.cat); b.type = "button"; b.setAttribute("aria-pressed", String(i === cat && !$("#phraseSearch").value)); b.onclick = () => { cat = i; $("#phraseSearch").value = ""; renderCats(); renderPhrases(); }; c.append(b); });
}
function phraseItem(ar, fa) {
  const b = el("button", "item"); b.type = "button";
  const t = el("span", "txt"); t.append(el("span", "a", ar)); const f = el("span", "f", fa); f.lang = "fa"; t.append(f);
  const s = el("span", "ic"); s.append(icon(IC_SPEAK));
  s.onclick = e => { e.stopPropagation(); speak(fa, "fa", s); };
  b.append(t, s); b.onclick = () => openShow(fa, "fa", ar);
  return b;
}
function renderPhrases() {
  const list = $("#phraseList"); list.textContent = "";
  const q = norm($("#phraseSearch").value);
  const items = q ? PHRASES.flatMap(c => c.items).filter(p => norm(p.ar).includes(q) || norm(p.fa).includes(q)) : PHRASES[cat].items;
  items.forEach(p => list.append(phraseItem(p.ar, p.fa)));
  if (!items.length) list.append(el("div", "empty", "ما لگيت عبارة. جرّب تكتبها بشاشة الترجمة."));
}
$("#phraseSearch").addEventListener("input", () => { renderCats(); renderPhrases(); });

/* ---------- photo translation (on-device OCR with Tesseract) ---------- */
const TESS_URL = "https://cdn.jsdelivr.net/npm/tesseract.js@5.1.1/dist/tesseract.min.js";
const OCR = { lang: store.get("ocrLang", "fas"), worker: null, workerLang: null, chain: Promise.resolve(), job: 0, lines: [], full: null };
let tessP = null;
function loadTess() {
  return tessP ||= new Promise((res, rej) => {
    const s = document.createElement("script"); s.src = TESS_URL; s.async = true;
    s.onload = () => res(window.Tesseract); s.onerror = () => { tessP = null; s.remove(); rej(new Error("load")); };
    document.head.append(s);
  });
}
const OCR_MSG = {
  "loading tesseract core": "يحمّل محرك القراءة…", "initializing tesseract": "يجهّز المحرك…",
  "loading language traineddata": "يحمّل ملف اللغة…", "initializing api": "يجهّز…", "recognizing text": "يقرا النص…",
};
function ocrProgress(m) {
  if (!m?.status) return;
  $("#scanMsg").textContent = OCR_MSG[m.status] || "يشتغل…";
  $("#scanBar").style.width = Math.round((m.progress || 0) * 100) + "%";
}
function getWorker(lang) {
  // serialize so two calls never create two workers
  const p = OCR.chain.then(async () => {
    const T = await loadTess();
    if (!OCR.worker) { OCR.worker = await T.createWorker(lang, 1, { logger: ocrProgress }); OCR.workerLang = lang; }
    else if (OCR.workerLang !== lang) { await OCR.worker.reinitialize(lang); OCR.workerLang = lang; }
    return OCR.worker;
  });
  OCR.chain = p.catch(() => {});
  return p;
}
function warmOcr() { if (navigator.onLine || OCR.worker) getWorker(OCR.lang).then(() => ($("#ocrReady").textContent = "قراءة النص جاهزة ✓ وتشتغل بدون إنترنت")).catch(() => {}); }

$$("#ocrLang button").forEach(b => {
  b.setAttribute("aria-pressed", String(b.dataset.v === OCR.lang));
  b.onclick = () => {
    OCR.lang = b.dataset.v; store.set("ocrLang", OCR.lang);
    $$("#ocrLang button").forEach(x => x.setAttribute("aria-pressed", String(x === b)));
    if (OCR.file) runOcr(OCR.file);
  };
});
["#camIn", "#galIn"].forEach(id => $(id).addEventListener("change", e => { const f = e.target.files?.[0]; e.target.value = ""; if (f) runOcr(f); }));
$("#photoNew").onclick = () => { OCR.job++; OCR.file = null; $("#photoView").hidden = true; $("#photoPick").hidden = false; };
$("#photoOverlay").onclick = () => {
  const off = $("#boxes").classList.toggle("off");
  $("#photoOverlay").textContent = off ? "اعرض الترجمة على الصورة" : "إخفاء الترجمة عن الصورة";
};

async function decodeImage(file) {
  try { return await createImageBitmap(file, { imageOrientation: "from-image" }); }
  catch {
    return await new Promise((res, rej) => { const i = new Image(); i.onload = () => res(i); i.onerror = rej; i.src = URL.createObjectURL(file); });
  }
}
async function pool(items, n, fn) {
  const out = new Array(items.length); let i = 0;
  await Promise.all(Array.from({ length: Math.min(n, items.length) }, async () => { while (i < items.length) { const k = i++; out[k] = await fn(items[k], k); } }));
  return out;
}
function fitBoxes() {
  const c = $("#photoCanvas"); if (!c.width) return;
  const k = c.clientWidth / c.width;
  $$("#boxes .ocr-box").forEach(b => b.style.setProperty("--h", Math.max(9, Number(b.dataset.h) * k) + "px"));
}
new ResizeObserver(fitBoxes).observe($("#stage"));

async function runOcr(file) {
  const job = ++OCR.job; OCR.file = file;
  const sl = OCR.lang === "fas" ? "fa" : "ar", tl = sl === "fa" ? "ar" : "fa";
  $("#photoPick").hidden = true; $("#photoView").hidden = false;
  $("#boxes").textContent = ""; $("#ocrList").textContent = ""; $("#ocrFull").hidden = true; $("#ocrNote").textContent = "";
  $("#scan").hidden = false; ocrProgress({ status: "initializing api", progress: 0 });

  // draw (max 1800px) so the photo shows at once
  let img;
  try { img = await decodeImage(file); } catch { $("#scan").hidden = true; toast("ما گدرت أفتح الصورة"); return; }
  const scale = Math.min(1, 1800 / Math.max(img.width, img.height));
  const c = $("#photoCanvas"); c.width = Math.round(img.width * scale); c.height = Math.round(img.height * scale);
  const ctx = c.getContext("2d"); ctx.drawImage(img, 0, 0, c.width, c.height);
  // grayscale copy for OCR
  const g = document.createElement("canvas"); g.width = c.width; g.height = c.height;
  const gx = g.getContext("2d"); gx.filter = "grayscale(1) contrast(1.35)"; gx.drawImage(c, 0, 0);

  let data;
  try {
    const w = await getWorker(OCR.lang);
    if (job !== OCR.job) return;
    ({ data } = await w.recognize(g));
  } catch {
    if (job !== OCR.job) return;
    $("#scan").hidden = true;
    $("#ocrNote").textContent = navigator.onLine ? "صار خطأ بقراءة النص، جرّب صورة ثانية." : "أول مرة لازم إنترنت حتى ينزل ملف قراءة النص.";
    return;
  }
  if (job !== OCR.job) return;
  $("#scan").hidden = true;

  const lines = (data.lines || []).map(l => ({ text: l.text.replace(/\s+/g, " ").trim(), b: l.bbox, conf: l.confidence }))
    .filter(l => l.text.replace(/[^\p{L}\p{N}]/gu, "").length >= 2 && l.conf > 35);
  if (!lines.length) { $("#ocrNote").textContent = "ما لگيت نص واضح. قرّب الكاميرا، خلّي الضوي زين، وتأكد من لغة النص فوق."; return; }

  // boxes over the photo (pending until translated)
  const boxes = lines.map(l => {
    const d = el("div", "ocr-box pending");
    d.style.left = (l.b.x0 / c.width * 100) + "%"; d.style.top = (l.b.y0 / c.height * 100) + "%";
    d.style.width = ((l.b.x1 - l.b.x0) / c.width * 100) + "%"; d.style.height = ((l.b.y1 - l.b.y0) / c.height * 100) + "%";
    d.dataset.h = l.b.y1 - l.b.y0; d.lang = tl;
    $("#boxes").append(d); return d;
  });
  fitBoxes();

  // full text translation (keeps context) + per-line for the overlay
  const fullSrc = lines.map(l => l.text).join("\n");
  $("#ocrFull").hidden = false; $("#ocrFullLang").textContent = "الترجمة الكاملة · " + LANGS[tl].name;
  $("#ocrFullText").textContent = ""; $("#ocrBusy").hidden = false;
  OCR.full = { src: fullSrc, out: "", sl, tl };
  translate(fullSrc, sl, tl).then(r => {
    if (job !== OCR.job) return;
    OCR.full.out = r.text; $("#ocrFullText").textContent = r.text; $("#ocrFullText").lang = tl;
    addHistory({ src: fullSrc, out: r.text, sl, tl });
  }).catch(e => { if (job === OCR.job) $("#ocrFullText").textContent = e.offline ? "ماكو إنترنت للترجمة. النص المقروء موجود تحت." : "ما گدرت أترجم هسه."; })
    .finally(() => { if (job === OCR.job) $("#ocrBusy").hidden = true; });

  const list = $("#ocrList");
  const rows = lines.map(l => {
    const b = el("button", "item"); b.type = "button";
    const t = el("span", "txt"); const a = el("span", "a", l.text); a.lang = sl; const f = el("span", "f", "…"); f.lang = tl; t.append(a, f);
    const s = el("span", "ic"); s.append(icon(IC_SPEAK));
    b.append(t, s); list.append(b); return { b, f, s };
  });
  await pool(lines, 4, async (l, i) => {
    let out = "";
    try { out = (await translate(l.text, sl, tl)).text; } catch { out = ""; }
    if (job !== OCR.job) return;
    const box = boxes[i];
    box.classList.remove("pending"); box.textContent = out || l.text;
    rows[i].f.textContent = out || "—";
    const show = () => openShow(out || l.text, out ? tl : sl, l.text);
    box.onclick = show; rows[i].b.onclick = show;
    rows[i].s.onclick = e => { e.stopPropagation(); speak(out || l.text, out ? tl : sl, rows[i].s); };
  });
  fitBoxes();
}
$("#ocrSpeak").onclick = () => OCR.full?.out && speak(OCR.full.out, OCR.full.tl, $("#ocrSpeak"));
$("#ocrShow").onclick = () => OCR.full?.out && openShow(OCR.full.out, OCR.full.tl, "");
$("#ocrCopy").onclick = () => OCR.full?.out && navigator.clipboard.writeText(OCR.full.out).then(() => toast("تم النسخ"), () => toast("ما گدرت أنسخ"));
$("#ocrEdit").onclick = () => {
  if (!OCR.full) return;
  go("translate"); setDir(OCR.full.sl); srcBox.value = OCR.full.src; autoGrow(); runTranslate({ commit: true });
  toast("صحّح النص إذا بيه غلط، والترجمة تتحدّث فوراً");
};

/* ---------- history ---------- */
let histFilter = "all";
const isFav = (src, out) => history.some(h => h.src === src && h.out === out && h.fav);
function addHistory(c, quiet) {
  if (!c.src || !c.out) return;
  const i = history.findIndex(h => h.src === c.src && h.sl === c.sl);
  const fav = i >= 0 ? history[i].fav : false;
  if (i >= 0) history.splice(i, 1);
  history.unshift({ src: c.src, out: c.out, sl: c.sl, tl: c.tl, ts: Date.now(), fav });
  history = history.slice(0, 300); store.set("history", history);
}
function toggleFav(src, out) {
  const h = history.find(h => h.src === src && h.out === out); if (!h) return;
  h.fav = !h.fav; store.set("history", history); toast(h.fav ? "انحفظت بالمحفوظات" : "انشالت من المحفوظات");
}
function renderHistory() {
  const list = $("#histList"); list.textContent = "";
  const items = history.filter(h => histFilter === "all" || h.fav);
  for (const h of items) {
    const b = el("button", "item"); b.type = "button";
    const t = el("span", "txt"); t.append(el("span", "a", h.src)); const f = el("span", "f", h.out); f.lang = h.tl; t.append(f);
    t.append(el("span", "meta", LANGS[h.sl].name + " ← " + LANGS[h.tl].name + " · " + new Date(h.ts).toLocaleString("ar-IQ", { hour: "numeric", minute: "2-digit", day: "numeric", month: "short" })));
    const s = el("span", "ic" + (h.fav ? " star" : "")); s.append(icon(IC_STAR)); s.style.opacity = h.fav ? 1 : 0.35;
    s.onclick = e => { e.stopPropagation(); h.fav = !h.fav; store.set("history", history); renderHistory(); };
    b.append(t, s); b.onclick = () => openShow(h.out, h.tl, h.src);
    list.append(b);
  }
  $("#histEmpty").hidden = items.length > 0;
  $("#histEmpty p").textContent = histFilter === "fav" ? "ما حفظت شي بعد. اضغط النجمة على أي ترجمة." : "ماكو ترجمات بعد. كل شي تترجمه ينحفظ هنا ويشتغل حتى بدون إنترنت.";
  $("#histClearRow").hidden = !history.length || histFilter === "fav";
}
$$("#histTabs button").forEach(b => (b.onclick = () => { histFilter = b.dataset.h; $$("#histTabs button").forEach(x => x.setAttribute("aria-pressed", String(x === b))); renderHistory(); }));
$("#histClear").onclick = () => { $("#histConfirm").hidden = false; $("#histClear").hidden = true; };
$("#histNo").onclick = () => { $("#histConfirm").hidden = true; $("#histClear").hidden = false; };
$("#histYes").onclick = () => { history = history.filter(h => h.fav); store.set("history", history); $("#histNo").onclick(); renderHistory(); toast("انمسح السجل (المحفوظات بقت)"); };

/* ---------- fullscreen show ---------- */
let showData = null, wake = null;
function openShow(text, lang, orig) {
  if (!text) return;
  showData = { text, lang };
  $("#showText").textContent = text; $("#showText").lang = lang;
  $("#showLang").textContent = LANGS[lang].name;
  $("#showOrig").textContent = orig || "";
  $("#dlgShow").classList.remove("flip");
  $("#dlgShow").showModal();
  navigator.wakeLock?.request("screen").then(w => (wake = w)).catch(() => {});
}
$("#showSpeak").onclick = () => showData && speak(showData.text, showData.lang, $("#showSpeak"));
$("#showFlip").onclick = () => $("#dlgShow").classList.toggle("flip");
$("#dlgShow").addEventListener("close", () => { wake?.release().catch(() => {}); wake = null; });

/* ---------- dialogs ---------- */
$$("dialog [data-close]").forEach(b => (b.onclick = () => b.closest("dialog").close()));
$$("dialog.sheet").forEach(d => d.addEventListener("click", e => { if (e.target === d) d.close(); }));

/* ---------- settings ---------- */
function syncSettingsUI() {
  $("#setAutoSpeak").checked = settings.autoSpeak;
  $("#setLive").checked = settings.live;
  $$("#setSize button").forEach(b => b.setAttribute("aria-pressed", String(Number(b.dataset.v) === Number(settings.size))));
  $$("#setTheme button").forEach(b => b.setAttribute("aria-pressed", String(b.dataset.v === settings.theme)));
}
$("#btnSettings").onclick = () => { syncSettingsUI(); $("#dlgSettings").showModal(); };
$("#setAutoSpeak").onchange = e => { settings.autoSpeak = e.target.checked; saveSettings(); };
$("#setLive").onchange = e => { settings.live = e.target.checked; saveSettings(); };
$$("#setSize button").forEach(b => (b.onclick = () => { settings.size = Number(b.dataset.v); saveSettings(); }));
$$("#setTheme button").forEach(b => (b.onclick = () => { settings.theme = b.dataset.v; saveSettings(); }));
$("#setCheck").onclick = () => checkUpdate(true);
$("#setNews").onclick = () => { $("#dlgSettings").close(); showNews(); };

// install prompt
let installEvt = null;
addEventListener("beforeinstallprompt", e => { e.preventDefault(); installEvt = e; $("#btnInstall").hidden = false; $("#installHint").textContent = "ثبّته مثل أي تطبيق"; });
$("#btnInstall").onclick = async () => { if (!installEvt) return; installEvt.prompt(); await installEvt.userChoice.catch(() => {}); installEvt = null; $("#btnInstall").hidden = true; };
if (matchMedia("(display-mode: standalone)").matches) $("#installHint").textContent = "التطبيق مثبّت ✓";

/* ---------- version, updates, what's new ---------- */
$("#verText").textContent = APP_VERSION;
$("#setVer").textContent = "الإصدار الحالي " + APP_VERSION;
const cmpVer = (a, b) => { const x = a.split(".").map(Number), y = b.split(".").map(Number); for (let i = 0; i < 3; i++) { if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) - (y[i] || 0); } return 0; };
let remote = null, swReg = null;

async function fetchVersion() {
  const r = await fetch("version.json?t=" + Date.now(), { cache: "no-store" });
  if (!r.ok) throw new Error("version");
  return r.json();
}
async function checkUpdate(manual) {
  const btn = $("#btnUpdate"); btn.classList.add("spin");
  try {
    remote = await fetchVersion();
    if (cmpVer(remote.version, APP_VERSION) > 0) {
      showSnack(remote);
    } else if (manual) toast("عندك آخر إصدار (" + APP_VERSION + ") ✓");
    swReg?.update().catch(() => {});
  } catch { if (manual) toast(navigator.onLine ? "ما گدرت أتحقق، حاول بعدين" : "ماكو إنترنت حتى أتحقق من التحديث"); }
  finally { setTimeout(() => btn.classList.remove("spin"), 400); }
}
function showSnack(r) {
  $("#updDot").hidden = false;
  $("#snackTitle").textContent = "تحديث جديد " + r.version;
  const rel = r.changelog?.find(c => c.version === r.version);
  $("#snackSub").textContent = rel?.notes?.[0] || "اضغط حتى تحدّث";
  $("#snack").hidden = false;
}
$("#snackClose").onclick = () => ($("#snack").hidden = true);
$("#btnUpdate").onclick = () => (remote && cmpVer(remote.version, APP_VERSION) > 0 ? applyUpdate() : checkUpdate(true));
$("#snackAction").onclick = applyUpdate;

async function applyUpdate() {
  $("#snackAction").textContent = "يحدّث…"; $("#snackAction").disabled = true;
  store.set("pendingNews", true);
  try {
    if (!swReg) throw 0;
    await swReg.update();
    const waiting = swReg.waiting || await new Promise(res => {
      const inst = swReg.installing; if (!inst) return res(null);
      inst.addEventListener("statechange", () => { if (inst.state === "installed") res(swReg.waiting); if (inst.state === "redundant") res(null); });
      setTimeout(() => res(swReg.waiting), 15000);
    });
    if (waiting) { waiting.postMessage("skipWaiting"); return; } // controllerchange reloads
    throw 0;
  } catch {
    // fallback: clear caches and hard reload
    try { const ks = await caches.keys(); await Promise.all(ks.filter(k => k.startsWith("tarjoman-") && k !== "tarjoman-fonts" && k !== "tarjoman-ocr").map(k => caches.delete(k))); } catch {}
    location.reload();
  }
}

async function showNews() {
  let data = remote;
  try { data = data || await fetchVersion(); } catch {}
  const list = $("#newsList"); list.textContent = "";
  $("#newsVer").textContent = "الإصدار " + APP_VERSION;
  const rels = (data?.changelog || []).filter(c => cmpVer(c.version, APP_VERSION) <= 0);
  if (!rels.length) list.append(el("p", "muted", "ما گدرت أحمّل قائمة التغييرات هسه."));
  for (const c of rels) {
    const box = el("div", "rel" + (c.version === APP_VERSION ? " current" : ""));
    const head = el("div", "rel-head"); head.append(el("b", "", "v" + c.version));
    if (c.version === APP_VERSION) head.append(el("span", "tag", "الحالي"));
    const t = el("time", "", c.date); head.append(t); box.append(head);
    const ul = el("ul"); (c.notes || []).forEach(n => ul.append(el("li", "", n))); box.append(ul);
    list.append(box);
  }
  $("#dlgNews").showModal();
}
$("#verChip").onclick = showNews;

/* ---------- service worker ---------- */
if ("serviceWorker" in navigator && location.protocol !== "file:") {
  let reloading = false;
  navigator.serviceWorker.addEventListener("controllerchange", () => { if (!reloading && store.get("pendingNews", false)) { reloading = true; location.reload(); } });
  navigator.serviceWorker.register("sw.js").then(reg => {
    swReg = reg;
    if (reg.waiting && navigator.serviceWorker.controller) fetchVersion().then(r => { remote = r; if (cmpVer(r.version, APP_VERSION) > 0) showSnack(r); }).catch(() => {});
    reg.addEventListener("updatefound", () => {
      const n = reg.installing;
      n?.addEventListener("statechange", () => { if (n.state === "installed" && navigator.serviceWorker.controller) checkUpdate(false); });
    });
  }).catch(() => {});
}

/* ---------- network badge ---------- */
const net = () => ($("#net").hidden = navigator.onLine);
addEventListener("online", net); addEventListener("offline", net); net();

/* ---------- boot ---------- */
applySettings(); renderDir(); renderCats(); renderPhrases(); showOut("");
go(store.get("tab", "translate"));
const lastSeen = store.get("lastSeenVersion", null);
if (lastSeen !== APP_VERSION) { store.set("lastSeenVersion", APP_VERSION); store.set("pendingNews", false); setTimeout(showNews, 600); }
setTimeout(() => checkUpdate(false), 1500);
document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") checkUpdate(false); });
})();
