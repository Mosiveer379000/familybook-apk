// ClayStore — GitHub Release থেকে অ্যাপ, Android অ্যাপের (window.ClayApp) ব্রিজ থেকে ইউজার/ইনস্টল তথ্য
const OWNER = "Mosiveer379000";
const ADMIN_EMAIL = "masudd16@gmail.com";
const SB_URL = "https://fnrixuetjyhsacukahna.supabase.co";   // FamilyBook-এর Supabase URL (SupabaseRest.BASE)
const SB_KEY = "sb_publishable_P7lNqs7iNFe_GzxBxaqwDg_qxVl4mXb";   // publishable key (SupabaseRest.KEY)
// APK ফাইলের নাম -> Android package (নতুন অ্যাপ যোগ করতে এখানে একটা লাইন বাড়ালেই হয়)
const PKG_BY_APK = { "FamilyBook.apk": "com.familybook.app" };
// রিপোর নাম -> package (জানা অ্যাপ)। নতুন অ্যাপ এখানে না লিখলেও চলবে: রিপোর build.gradle থেকে applicationId নিজে নিজে খুঁজে নেওয়া হয়
const PKG_BY_REPO = { "FamilyChat": "com.familychat.app" };
const NAME_BY_REPO = { "familybook-apk": "Family Book" };
const FAMILYCHAT_PKG = "com.familychat.app";
const pkgCache = {};
const apkName = a => String((a && a.apk_url) || "").split("/").pop();
const isFamilyBook = a => apkName(a) === "FamilyBook.apk";
const REFRESH_MS = 5 * 60 * 1000;
const SELF_REPO = "familybook-apk";   // ClayStoreActivity.SELF_REPO-র সাথে একই
const DEFAULT_DESC = "You're a beta tester for this app. Future updates will include beta versions.";

const $ = id => document.getElementById(id);
const B = window.ClayApp || {};
const call = (f, ...a) => { try { return B[f] ? B[f](...a) : ""; } catch (e) { return ""; } };
let me = {}; try { me = JSON.parse(call("user") || "{}"); } catch (e) { }
let isAdmin = (me.email || "").toLowerCase() === ADMIN_EMAIL;

let apps = [], meta = {}, counts = {}, chip = "", cat = "", term = "", cur = null, dev = null, myStars = 0, state = {}, prog = {};
let loadFailed = false, editFrom = "you", tab = "apps", prevView = "home", inForm = false, youTab = null, edShots = [];
const cap = s => s.charAt(0).toUpperCase() + s.slice(1);
const pretty = s => s.replace(/[-_]+apk$/i, "").replace(/([a-z0-9])([A-Z])/g, "$1 $2").replace(/[-_]+/g, " ").split(" ").map(cap).join(" ");
const safeUrl = u => (typeof u === "string" && u.startsWith("https://github.com/")) ? u : "#";
const safeIcon = u => (typeof u === "string" && u.startsWith("https://raw.githubusercontent.com/")) ? u : "";
const safeShot = u => typeof u === "string" && u.startsWith(SB_URL + "/storage/");
const pkgOf = a => PKG_BY_APK[apkName(a)] || PKG_BY_REPO[a.slug] || pkgCache[a.repo] || "";
const devName = () => (dev && dev.dev_name) || "FamilyLAB";
const mt = a => meta[a.slug] || {};
const visible = () => apps.filter(a => !mt(a).hidden && !mt(a).deleted);
const ls = { get: k => { try { return localStorage.getItem(k); } catch (e) { return null; } }, set: (k, v) => { try { localStorage.setItem(k, v); } catch (e) { } } };

// ---- GitHub (ETag ক্যাশ) ----
async function gh(url) {
  const key = "clay:" + url; let c = null;
  try { c = JSON.parse(localStorage.getItem(key) || "null"); } catch (e) { }
  const r = await fetch(url, { headers: c ? { "If-None-Match": c.etag } : {} });
  if (r.status === 304) return c.data;
  if (!r.ok) { if (c) return c.data; throw new Error(r.status); }
  const data = await r.json(), etag = r.headers.get("ETag");
  if (etag) try { localStorage.setItem(key, JSON.stringify({ etag, data })); } catch (e) { }
  return data;
}
// ---- Supabase REST (ইউজারের টোকেনসহ) ----
async function sb(path, method = "GET", body, count) {
  const h = { apikey: SB_KEY, Authorization: "Bearer " + (call("token") || SB_KEY), "Content-Type": "application/json" };
  if (method !== "GET") h.Prefer = "return=representation,resolution=merge-duplicates";
  if (count) h.Prefer = "count=exact";
  const r = await fetch(SB_URL + "/rest/v1/" + path, { method, headers: h, body: body ? JSON.stringify(body) : undefined });
  if (!r.ok) throw new Error(r.status);
  if (count) return +(r.headers.get("content-range") || "0/0").split("/")[1] || 0;
  return r.status === 204 ? null : r.json();
}

const iconCache = {};
function iconNode(a) {
  const d = document.createElement("div"); d.className = "ic";
  const p = pkgOf(a); if (p && iconCache[p] === undefined) iconCache[p] = call("installedIcon", p) || "";
  const local = p ? iconCache[p] : "";   // ফোনে ইনস্টল থাকা অ্যাপের নিজের আইকন আগে; নইলে GitHub-এর icon.png
  const src = local || safeIcon(a.icon), letter = () => d.textContent = (a.name || "?")[0].toUpperCase();
  if (!src) { letter(); return d; }
  const im = new Image(); im.onerror = letter; im.src = src; d.append(im); return d;
}
function toast(t) {
  let e = $("toast");
  if (!e) { e = document.createElement("div"); e.id = "toast"; document.body.append(e); }
  e.textContent = t; e.hidden = false; clearTimeout(e._t); e._t = setTimeout(() => e.hidden = true, 2000);
}

// ---- মেনু / শিট ----
const menu = $("menu"), sheet = $("sheet");
document.addEventListener("click", e => { if (!menu.hidden && !menu.contains(e.target)) menu.hidden = true; }, true);
function showMenu(anchor, items) {
  menu.replaceChildren(...items.map(([t, f]) => { const b = document.createElement("button"); b.textContent = t; b.onclick = () => { menu.hidden = true; f(); }; return b; }));
  menu.hidden = false;
  const r = anchor.getBoundingClientRect(), w = menu.offsetWidth;
  menu.style.top = Math.min(r.bottom, innerHeight - menu.offsetHeight - 10) + "px";
  menu.style.left = Math.max(8, Math.min(r.right - w, innerWidth - w - 8)) + "px";
}
function showSheet(build) {
  const c = sheet.firstElementChild; c.replaceChildren();
  const top = document.createElement("div"); top.className = "sheet-top";
  const sp = document.createElement("span");
  const cls = document.createElement("button"); cls.type = "button"; cls.className = "sheet-close"; cls.textContent = "✕"; cls.setAttribute("aria-label", "Close");
  cls.onclick = () => { if (!hlBusy) sheet.hidden = true; };
  top.append(sp, cls);
  const body = document.createElement("div"); body.className = "sheet-body";
  c.append(top, body);
  build(body);
  sheet.hidden = false;
}
sheet.onclick = e => { if (e.target === sheet && !hlBusy) sheet.hidden = true; };
function confirmSheet(msg, okText, fn) {
  showSheet(c => {
    const h = document.createElement("h4"); h.textContent = msg; c.append(h);
    const r = document.createElement("div"); r.className = "hl-acts";
    const ok = document.createElement("button"); ok.type = "button"; ok.className = "btn-save"; ok.textContent = okText; ok.onclick = () => { sheet.hidden = true; fn(); };
    const no = document.createElement("button"); no.type = "button"; no.className = "btn-rm"; no.textContent = "Cancel"; no.onclick = () => sheet.hidden = true;
    r.append(ok, no); c.append(r);
  });
}

// ---- ভিউ নেভিগেশন ----
const VIEWS = ["home", "games", "search", "you", "page", "edit", "notif", "settings"];
function show(v) { VIEWS.forEach(n => $(n).hidden = n !== v); scrollTo(0, 0); }
const tabView = t => ({ apps: "home", games: "games", search: "search", you: "you" })[t];
function setTab(t) {
  tab = t; cur = null; menu.hidden = true;
  document.querySelectorAll(".tabs button").forEach(x => x.classList.toggle("on", x.dataset.tab === t));
  show(tabView(t));
  if (t === "you") renderYou(); else if (t === "search") { $("q").focus(); render(); } else render();
}
document.querySelectorAll(".tabs button").forEach(b => b.onclick = () => setTab(b.dataset.tab));

// ---- ইনস্টল অবস্থা ----
function vcmp(a, b) {   // "v1.2.3" বনাম "1.2": সংখ্যা ধরে মেলায়; a > b হলে ধনাত্মক
  const n = s => String(s || "").replace(/[^0-9.]/g, "").split(".").filter(x => x !== "").map(Number);
  const x = n(a), y = n(b), m = Math.max(x.length, y.length);
  for (let i = 0; i < m; i++) { const p = x[i] || 0, q = y[i] || 0; if (p !== q) return p > q ? 1 : -1; }
  return 0;
}
function status(a) {
  const st = state[pkgOf(a)];
  if (st === "installing" || st === "updating") return st;
  const v = pkgOf(a) ? call("installedVersion", pkgOf(a)) : "";
  if (!v) return "none";
  if (a.sbVersion) return v === a.sbVersion ? "installed" : "update";   // Supabase app_updates-এর সর্বশেষ versionName
  if (/^v?\d+(\.\d+)*$/i.test(a.version_name || "")) return vcmp(a.version_name, v) > 0 ? "update" : "installed";   // GitHub tag (v1.2) বনাম ফোনের versionName (1.1) — Family Chat-এর UpdateChecker-এর মতোই
  const t = Number(call("installedTime", pkgOf(a))) || 0, rel = Date.parse(a.updated_at) || 0;
  return rel - t > 5 * 60 * 1000 ? "update" : "installed";
}
// নাম/ছবি নেট থেকে একটু পরে আসে (পেজ আগেই খুলে যায়) — এলে You পেজ নতুন করে আঁকে
window.onClayUser = u => { try { me = Object.assign(me, u || {}); isAdmin = (me.email || "").toLowerCase() === ADMIN_EMAIL; if (tab === "you" && !$("you").hidden && !inForm) renderYou(); } catch (e) { } };
window.onClayState = (pkg, s) => { state[pkg] = s; if (s === "done") { delete state[pkg]; delete prog[pkg]; } render(); if (cur && !$("page").hidden) fillPage(cur); if (tab === "you" && !$("you").hidden && !inForm) renderYou(); };
// ডাউনলোড/ইনস্টল প্রোগ্রেস (নেটিভ থেকে): pct = 0-100, -1 হলে মোট সাইজ অজানা; phase = download | install
window.onClayProgress = (pkg, pct, phase) => { prog[pkg] = { pct, phase }; if (cur && pkgOf(cur) === pkg) showProg(); };
function showProg() {
  const s = cur ? status(cur) : "none", busy = s === "installing" || s === "updating";
  $("pProg").hidden = !busy; if (!busy) return;
  const p = prog[pkgOf(cur)] || { pct: 0, phase: "download" };
  const ind = p.phase === "install" || p.pct < 0;
  $("pTr").classList.toggle("ind", ind);
  $("pBar").style.width = ind ? "" : p.pct + "%";
  $("pPct").textContent = p.phase === "install" ? t("installing") : p.pct < 0 ? t("downloading") : p.pct + "%";
}

// ---- অ্যাপ সারি (হোম / সার্চ / You) ----
function pill(a, s) {
  const b = document.createElement("button");
  b.className = "pill-s" + (s === "update" ? " up" : s === "none" ? " ins" : "");
  b.innerHTML = s === "installed" ? '<svg viewBox="0 0 24 24"><path d="M4 12.5l5 5L20 6.5"/></svg><span></span>' : "<span></span>";
  b.lastChild.textContent = s === "installed" ? t("installed") : s === "update" ? t("update") : s === "none" ? t("install") : t("installing");
  b.onclick = e => { e.stopPropagation(); if (s === "installed") act(a, "open"); else if (s === "update" || s === "none") act(a, "install"); };
  return b;
}
function rowFor(a, extra) {
  const row = document.createElement("div"); row.className = "app";
  const info = document.createElement("div"); info.className = "info";
  info.innerHTML = '<b></b><span class="tag"></span>';
  info.firstChild.textContent = a.name; info.lastChild.textContent = a.tags || "";
  info.append(pill(a, status(a)));
  row.append(iconNode(a), info); if (extra) row.append(extra);
  row.onclick = () => openPage(a); return row;
}
const dlOf = a => counts[a.slug] || 0;
async function ensureCounts() {
  await Promise.all(visible().map(async a => { if (counts[a.slug] === undefined) { try { counts[a.slug] = await sb(`clay_installs?app=in.(${[a.repo, a.slug].map(encodeURIComponent).join(",")})`, "GET", null, true); } catch (e) { counts[a.slug] = 0; } } }));
}

// ---- ফোনে জমানো স্ন্যাপশট: পরেরবার খুলতেই লোডিং ছাড়া অ্যাপ/হাইলাইট দেখায়, নেট থেকে নতুনটা এলে বদলে যায় ----
let metaLoaded = false;
function saveSnap() {
  try { localStorage.setItem("clay:snap", JSON.stringify({ apps, meta, pkgCache, t: Date.now() })); } catch (e) { }
}
function restoreSnap() {
  try {
    const sn = JSON.parse(localStorage.getItem("clay:snap") || "null");
    if (!sn || !Array.isArray(sn.apps) || !sn.apps.length) return false;
    apps = sn.apps; meta = sn.meta || {}; Object.assign(pkgCache, sn.pkgCache || {});
    metaLoaded = true;
    return true;
  } catch (e) { return false; }
}

// ---- হোম ----
function render() {
  let list = visible().filter(a => (a.name + " " + a.description + " " + (a.tags || "")).toLowerCase().includes(term));
  if (chip === "kids") list = list.filter(a => /kid/i.test(a.category + " " + a.tags));
  if (chip === "cat" && cat) list = list.filter(a => a.category === cat);
  if (chip === "top") list = [...list].sort((x, y) => dlOf(y) - dlOf(x));
  document.querySelectorAll(".chip").forEach(c => c.classList.toggle("on", c.dataset.c === chip));
  $("msg").textContent = list.length ? "" : (apps.length ? t("noapps") : (loadFailed ? t("cantload") : t("loading")));
  $("list").replaceChildren(...list.map(a => rowFor(a)));
  $("sList").replaceChildren(...(term ? list : []).map(a => rowFor(a)));
  renderHighlights(); renderBadge();
}
let hlTarget = null, hlEditMode = false, hlBusy = false;

function renderHighlights() {
  const hs = visible().filter(a => mt(a).highlight), box = $("hl");
  box.classList.toggle("has", hs.length > 0);
  const hide = (!isAdmin || !metaLoaded) && !hs.length;   // সাধারণ ইউজার: হাইলাইট না থাকলে পুরো অংশই লুকানো
  box.hidden = hide; $("hlGap").hidden = hide;
  if (hide) return;
  if (!hs.length) {
    box.innerHTML = '<div class="none"><b></b><span>No highlighted apps</span></div>';
    box.querySelector("b").textContent = "Add";
    box.firstChild.style.cursor = "pointer";
    box.firstChild.onclick = () => openHlPicker();
    return;
  }
  const cards = hs.map(a => {
    const c = document.createElement("div"); c.className = "hcard";
    const u = mt(a).banner;
    if (safeShot(u)) { const im = new Image(); im.src = u; c.append(im); }
    else { c.classList.add("nb"); c.textContent = a.name; }
    if (isAdmin) {
      const ed = document.createElement("button");
      ed.type = "button";
      ed.className = "hed";
      ed.textContent = "Edit";
      ed.onclick = e => { e.stopPropagation(); openHlEditor(a, true); };
      c.append(ed);
    }
    c.onclick = () => openPage(a);
    return c;
  });
  if (isAdmin) {
    const p = document.createElement("div");
    p.className = "hcard add";
    p.textContent = "+ Add";
    p.onclick = () => openHlPicker();
    cards.push(p);
  }
  box.replaceChildren(...cards);
}

// ধাপ ১: কোন অ্যাপ হাইলাইট বা এডিট করবেন তা বাছাই (পুরো কার্ডেই ট্যাপ কাজ করবে)
function openHlPicker() {
  showSheet(c => {
    const h = document.createElement("h4"); h.textContent = "Select app for highlight"; c.append(h);
    const list = visible();
    if (!list.length) {
      const p = document.createElement("p"); p.className = "msg"; p.textContent = "No apps found"; c.append(p); return;
    }
    list.forEach(a => {
      const isHi = !!mt(a).highlight;
      const r = document.createElement("div"); r.className = "row"; r.append(iconNode(a));
      const s = document.createElement("span"); s.textContent = a.name; r.append(s);
      const t = document.createElement("button");
      t.type = "button";
      t.className = "tg" + (isHi ? " on" : "");
      t.textContent = isHi ? "Edit" : "Select";
      r.onclick = () => openHlEditor(a, isHi);
      r.append(t); c.append(r);
    });
  });
}

// ধাপ ২: ফুল-স্ক্রিন সেন্টারড মেনু — ছবি আপলোড বাটন, স্পিনার লোডিং ও এডিট/রিমুভ অপশন
function openHlEditor(a, isEdit) {
  hlTarget = a;
  hlEditMode = !!isEdit;
  let draftBanner = safeShot(mt(a).banner) ? mt(a).banner : "";

  showSheet(c => {
    const h = document.createElement("h4");
    h.textContent = (isEdit ? "Edit Highlight: " : "Add Highlight: ") + a.name;
    c.append(h);

    const wrap = document.createElement("div");
    wrap.className = "hl-box";

    const prev = document.createElement("div");
    prev.className = "hl-prev";
    const statusTxt = document.createElement("div");
    statusTxt.className = "hl-st";

    const paintPreview = () => {
      prev.replaceChildren();
      if (safeShot(draftBanner)) {
        const im = new Image();
        im.src = draftBanner;
        prev.append(im);
      } else {
        prev.textContent = "16:9 Banner image not uploaded yet";
      }
    };
    paintPreview();

    // <label for="hlFile"> ব্যবহার করলে Android WebView-তে এক চাপে সরাসরি গ্যালারি ওপেন হয়
    const upBtn = document.createElement("label");
    upBtn.setAttribute("for", "hlFile");
    upBtn.className = "btn-up";
    upBtn.textContent = draftBanner ? "Change Banner (16:9)" : "Upload Banner (16:9)";

    const rmImgBtn = document.createElement("button");
    rmImgBtn.type = "button";
    rmImgBtn.className = "btn-rm";
    rmImgBtn.textContent = "Remove Image";
    rmImgBtn.style.display = draftBanner ? "" : "none";

    const saveBtn = document.createElement("button");
    saveBtn.type = "button";
    saveBtn.className = "btn-save";
    saveBtn.textContent = "Save";

    const unHiBtn = document.createElement("button");
    unHiBtn.type = "button";
    unHiBtn.className = "btn-del";
    unHiBtn.textContent = "Remove Highlight";

    const setBusy = (busy, msg, spin) => {
      hlBusy = busy;
      upBtn.classList.toggle("dis", busy);
      rmImgBtn.disabled = busy;
      saveBtn.disabled = busy;
      unHiBtn.disabled = busy;
      statusTxt.replaceChildren();
      if (spin) {
        const sp = document.createElement("i"); sp.className = "spin"; statusTxt.append(sp);
      }
      if (msg) statusTxt.append(document.createTextNode(msg));
    };

    $("hlFile")._onPicked = async file => {
      if (hlBusy) return;
      setBusy(true, "Uploading & saving banner…", true);
      try {
        const url = await upload(file, a.slug, 0, "banners");
        draftBanner = url;
        rmImgBtn.style.display = "";
        upBtn.textContent = "Change Banner (16:9)";
        paintPreview();
        setBusy(false, "Image uploaded! Save চাপুন।", false);
      } catch (err) {
        setBusy(false, "Upload failed: " + err.message, false);
      }
    };

    rmImgBtn.onclick = () => {
      if (hlBusy) return;
      draftBanner = "";
      rmImgBtn.style.display = "none";
      upBtn.textContent = "Upload Banner (16:9)";
      paintPreview();
      setBusy(false, "Image removed. Save চাপুন।", false);
    };

    saveBtn.onclick = async () => {
      if (hlBusy) return;
      if (!draftBanner) {
        setBusy(false, "আগে একটি ব্যানার ছবি আপলোড করুন।", false);
        return;
      }
      setBusy(true, "Saving highlight…", true);
      try {
        await setMeta(a, { highlight: true, banner: draftBanner });
        hlBusy = false;
        sheet.hidden = true;
        toast(isEdit ? "Highlight updated" : "Highlight saved");
        render();
      } catch (err) {
        setBusy(false, "Save failed: " + err.message, false);
      }
    };

    unHiBtn.onclick = async () => {
      if (hlBusy) return;
      setBusy(true, "Removing highlight…", true);
      try {
        await setMeta(a, { highlight: false, banner: "" });
        hlBusy = false;
        sheet.hidden = true;
        toast("Removed from highlights");
        render();
      } catch (err) {
        setBusy(false, "Failed: " + err.message, false);
      }
    };

    const acts = document.createElement("div");
    acts.className = "hl-acts";
    acts.append(upBtn, rmImgBtn, saveBtn);
    if (isEdit || mt(a).highlight) acts.append(unHiBtn);

    wrap.append(prev, statusTxt, acts);
    c.append(wrap);
  });
}

$("hlFile").onchange = async e => {
  const f = e.target.files[0];
  e.target.value = "";
  const cb = $("hlFile")._onPicked;
  if (f && cb) await cb(f);
};
document.querySelectorAll(".chip").forEach(c => c.onclick = async () => {
  const k = c.dataset.c;
  if (k === "cat") {
    const cats = [...new Set(apps.map(a => a.category))];
    return showSheet(s => {
      const h = document.createElement("h4"); h.textContent = t("cats"); s.append(h);
      [[t("all"), ""], ...cats.map(x => [x, x])].forEach(([t, v]) => { const r = document.createElement("div"); r.className = "row"; r.innerHTML = "<span></span>"; r.firstChild.textContent = t; r.onclick = () => { sheet.hidden = true; chip = v ? "cat" : ""; cat = v; render(); }; s.append(r); });
    });
  }
  chip = chip === k ? "" : k; if (chip === "top") await ensureCounts(); render();
});
$("dots").onclick = e => showMenu(e.currentTarget, [[t("refresh"), () => { toast(t("refreshing")); load(true); }]]);
$("q").oninput = e => { term = e.target.value.trim().toLowerCase(); render(); };
$("gear").onclick = () => openSettings();

// ---- নোটিফিকেশন ----
const nKey = a => "clay:seen:" + a.slug, nVal = a => String(a.version_name || "");
const isNew = a => ls.get(nKey(a)) !== nVal(a);
function renderBadge() {
  const n = visible().filter(isNew).length, b = $("badge");
  b.hidden = !n; b.textContent = n > 9 ? "+9" : String(n);
}
function ago(ts) {
  const m = Math.max(0, (Date.now() - (Date.parse(ts) || Date.now())) / 60000);
  return m < 60 ? t("minAgo", { n: Math.round(m) }) : m < 1440 ? t("hAgo", { n: Math.round(m / 60) }) : t("dAgo", { n: Math.round(m / 1440) });
}
$("bell").onclick = () => {
  const list = [...visible()].sort((x, y) => new Date(y.updated_at) - new Date(x.updated_at));
  $("nList").replaceChildren(...(list.length ? list.map(a => {
    const d = document.createElement("div"); d.className = "nt" + (isNew(a) ? " new" : "");
    const s = status(a);
    d.append(iconNode(a));
    const x = document.createElement("div"); x.innerHTML = '<b></b><span class="v"></span><p></p><small></small>';
    x.querySelector("b").textContent = a.name; x.querySelector(".v").textContent = a.version_name || "";
    x.querySelector("p").textContent = (s === "update" ? t("newupd") + "\n" : "") + (a.notes || t("latest") + " " + (a.version_name || ""));
    x.querySelector("small").textContent = ago(a.updated_at);
    d.append(x); d.onclick = () => openPage(a); return d;
  }) : [Object.assign(document.createElement("p"), { className: "empty", textContent: t("nonotif") })]));
  visible().forEach(a => ls.set(nKey(a), nVal(a)));
  renderBadge(); prevView = tabView(tab); show("notif");
};
$("nBack").onclick = () => show(prevView);

// ---- স্ক্রিনশট ফুল ভিউ (ডানে-বামে স্ক্রোল) ----
function openLb(urls, k) {
  const tr = $("lbTrack");
  tr.replaceChildren(...urls.map(u => { const i = new Image(); i.src = u; return i; }));
  $("lb").hidden = false; $("lbN").textContent = (k + 1) + " / " + urls.length;
  tr.scrollLeft = k * tr.clientWidth;
  tr.onscroll = () => { const n = Math.round(tr.scrollLeft / (tr.clientWidth || 1)); $("lbN").textContent = (n + 1) + " / " + urls.length; };
}
$("lbX").onclick = () => { $("lb").hidden = true; $("lbTrack").replaceChildren(); };

// ---- অ্যাপ পেজ ----
function act(a, what) {
  const p = pkgOf(a);
  if (what === "open") return call("open", p);
  if (what === "uninstall") { if (isFamilyBook(a)) return; return call("uninstall", p); }   // FamilyBook আনইনস্টল হবে না
  if (!p) { location.href = safeUrl(a.apk_url); return; }
  state[p] = status(a) === "update" ? "updating" : "installing"; render(); cur && !$("page").hidden && fillPage(cur);
  call("install", a.apk_url, p, a.repo);
}
function openPage(a) {
  if ($("page").hidden && $("edit").hidden) prevView = VIEWS.find(n => !$(n).hidden && n !== "page") || "home";
  cur = a; show("page"); fillPage(a); loadStats(a);
}
function fillPage(a) {
  const s = status(a), busy = s === "installing" || s === "updating";
  const ic = iconNode(a); $("pIcon").replaceChildren(ic.firstChild || ic.textContent); $("pIcon").className = "ic big";
  $("pName").textContent = a.name; $("pDev").textContent = devName();
  $("pDesc").textContent = mt(a).description || t("beta");
  const mk = (t, c, f) => { const b = document.createElement("button"); b.className = "pb " + c; b.textContent = t; b.onclick = f; return b; };
  const btns = [];
  if (busy) btns.push(mk(s === "updating" ? t("updating") : t("installing"), "dis", () => { }));
  else if (s === "none") btns.push(mk(t("install"), "", () => act(a, "install")));
  else if (s === "update") btns.push(mk(t("update"), "", () => act(a, "install")));
  else if (s === "installed") { if (!isFamilyBook(a)) btns.push(mk(t("uninstall"), "un", () => act(a, "uninstall"))); btns.push(mk(t("open"), "open", () => act(a, "open"))); }   // ইনস্টল/আপডেটের পরে: Uninstall + Open
  $("pBtns").classList.toggle("two", btns.length > 1);
  $("pBtns").replaceChildren(...btns);
  renderPageShots(a);
  showProg(); loadWhatsNew(a);
  // FamilyBook পেজে Family Chat সাজেশন (ডেমো)
  $("sugg").replaceChildren();
  if (isFamilyBook(a)) {
    const box = document.createElement("div"); box.className = "sg";
    box.innerHTML = `<h4></h4>`; box.firstChild.textContent = t("fchat");
    const row = document.createElement("div"); row.className = "app";
    const fc = apps.find(x => pkgOf(x) === FAMILYCHAT_PKG);   // GitHub থেকে Family Chat পাওয়া গেলে আসল অ্যাপ; নইলে আগের ডেমো
    const i = document.createElement("div"); i.className = "info"; i.innerHTML = "<b></b>"; i.firstChild.textContent = "Family Chat";
    if (fc) i.append(pill(fc, status(fc)));
    row.append(iconNode(fc || { name: "Family Chat" }), i); row.onclick = () => fc ? openPage(fc) : toast(t("soon"));
    box.append(row); $("sugg").append(box);
  }
}

// ---- অ্যাপ ইনস্টল পেজে স্ক্রিনশট/ফটো দেখা ও Admin (masudd16@gmail.com)-এর ফটো এড অপশন ----
let pgDraftShots = [];
let pgShotBusy = false;

function renderPageShots(a) {
  const shots = (mt(a).shots || []).filter(safeShot);
  $("shots").hidden = !shots.length;
  $("shots").replaceChildren(...shots.map((u, k) => {
    const i = new Image();
    i.src = u;
    i.onclick = () => openLb(shots, k);
    return i;
  }));

  const box = $("pageShotBox");
  if (!box) return;
  if (!isAdmin) {
    box.hidden = true;
    return;
  }

  box.hidden = false;
  pgDraftShots = [...shots];
  $("pgSaveShot").hidden = true;
  $("pgShotMsg").textContent = "";
  drawPgEdShots();
}

function drawPgEdShots() {
  const wrap = $("pgEdShots");
  if (!wrap) return;
  wrap.hidden = !pgDraftShots.length;
  wrap.replaceChildren(...pgDraftShots.map((u, idx) => {
    const d = document.createElement("div");
    d.className = "th";
    const im = new Image();
    im.src = u;
    const x = document.createElement("button");
    x.type = "button";
    x.textContent = "✕";
    x.onclick = () => {
      if (pgShotBusy) return;
      pgDraftShots.splice(idx, 1);
      drawPgEdShots();
      $("pgSaveShot").hidden = false;
      $("pgShotMsg").textContent = "পরিবর্তন সেভ করতে Save photos চাপুন।";
    };
    d.append(im, x);
    return d;
  }));
}

async function handlePgShotFiles(fileList) {
  const files = [...(fileList || [])];
  if (!files.length || !cur || !isAdmin || pgShotBusy) return;

  pgShotBusy = true;
  $("pgAddShot").classList.add("dis");
  $("pgSaveShot").disabled = true;

  for (let i = 0; i < files.length; i++) {
    $("pgShotMsg").textContent = `Uploading ${i + 1}/${files.length}…`;
    try {
      const url = await upload(files[i], cur.slug, Date.now() + i, "shots");
      pgDraftShots.push(url);
      drawPgEdShots();
    } catch (err) {
      $("pgShotMsg").textContent = "Upload failed: " + (err && err.message ? err.message : err);
      pgShotBusy = false;
      $("pgAddShot").classList.remove("dis");
      $("pgSaveShot").disabled = false;
      return;
    }
  }

  pgShotBusy = false;
  $("pgAddShot").classList.remove("dis");
  $("pgSaveShot").disabled = false;
  $("pgSaveShot").hidden = false;
  $("pgShotMsg").textContent = "ছবি আপলোড হয়েছে। Save photos চাপুন।";
}

$("pgShotFile").addEventListener("change", async e => {
  const files = e.target.files ? [...e.target.files] : [];
  e.target.value = "";
  await handlePgShotFiles(files);
});

$("pgSaveShot").onclick = async () => {
  if (!cur || !isAdmin || pgShotBusy) return;
  pgShotBusy = true;
  $("pgAddShot").classList.add("dis");
  $("pgSaveShot").disabled = true;
  $("pgShotMsg").textContent = "Saving…";
  try {
    await setMeta(cur, { shots: pgDraftShots });
    toast("Photos saved");
    $("pgSaveShot").hidden = true;
    $("pgShotMsg").textContent = "";
    renderPageShots(cur);
    render();
  } catch (err) {
    $("pgShotMsg").textContent = "Save failed: " + (err && err.message ? err.message : err);
  } finally {
    pgShotBusy = false;
    $("pgAddShot").classList.remove("dis");
    $("pgSaveShot").disabled = false;
  }
};

$("pMore").onclick = e => {
  const items = [];
  if (cur && !isFamilyBook(cur) && status(cur) !== "none") items.push([t("uninstall"), () => act(cur, "uninstall")]);   // FamilyBook-এ Uninstall নেই
  if (isAdmin && cur) items.push(["Edit", () => openEdit(cur)]);
  if (items.length) showMenu(e.currentTarget, items);
};
$("back").onclick = () => { cur = null; show(prevView === "page" ? "home" : prevView); };

// What's New: assets/whatsnew.txt (শুধু FamilyBook-এর পেজে); ফাঁকা হলে কার্ড দেখায় না
function loadWhatsNew(a) {
  const box = document.querySelector(".wn"); box.hidden = true; $("pNewTxt").textContent = "";
  if (!isFamilyBook(a)) return;
  const t = String(call("whatsNew") || "").trim();
  if (!t) return;
  $("pNewTxt").textContent = t; box.hidden = false;
}
const fmtDl = n => n >= 1000 ? Math.floor(n / 1000) + "K+" : n >= 100 ? Math.floor(n / 100) * 100 + "+" : n >= 10 ? Math.floor(n / 10) * 10 + "+" : String(n);
async function loadStats(a) {
  const k = encodeURIComponent(a.slug);
  $("stDl").textContent = "…"; $("stRv").textContent = t("reviewsw"); $("stRt").textContent = "–";
  try {
    const [dl, rv] = await Promise.all([
      sb(`clay_installs?app=in.(${[a.repo, a.slug].map(encodeURIComponent).join(",")})`, "GET", null, true),
      sb(`clay_reviews?app=eq.${k}&select=user_id,name,avatar,stars,body,created_at&order=created_at.desc&limit=50`)
    ]);
    if (!cur || cur.slug !== a.slug) return;
    counts[a.slug] = dl;
    const mine = rv.find(r => r.user_id === me.uid);
    myStars = mine && mine.stars ? mine.stars : 0; drawStars(); $("rvText").value = mine && mine.body ? mine.body : "";
    try {   // FamilyBook-এর বর্তমান নাম (profiles.name)
      const ids = [...new Set(rv.map(r => r.user_id))];
      if (ids.length) (await sb(`profiles?id=in.(${ids.join(",")})&select=id,name`)).forEach(p => { rv.forEach(r => { if (r.user_id === p.id && p.name) r.name = p.name; }); });
    } catch (e) { }
    const rated = rv.filter(r => r.stars), avg = rated.length ? (rated.reduce((s, r) => s + r.stars, 0) / rated.length).toFixed(1) : "–";
    $("stDl").textContent = fmtDl(dl);
    $("stRv").textContent = t("nReviews", { n: rv.filter(r => r.body).length }); $("stRt").textContent = avg === "–" ? "–" : avg + " ★";
    $("reviews").replaceChildren(...rv.filter(r => r.body).map(r => {
      const d = document.createElement("div"); d.className = "rv";
      d.innerHTML = `<div class="h"><i></i><b></b><em></em></div><p></p>`;
      if (r.avatar) d.querySelector("i").style.backgroundImage = `url("${r.avatar}")`;
      d.querySelector("b").textContent = r.name || "User"; d.querySelector("em").textContent = "★".repeat(r.stars || 0);
      d.querySelector("p").textContent = r.body; return d;
    }));
  } catch (e) { $("stDl").textContent = "0"; $("stRv").textContent = t("nReviews", { n: 0 }); $("stRt").textContent = "–"; }
}
function drawStars() {
  $("stars").replaceChildren(...[1, 2, 3, 4, 5].map(n => {
    const s = document.createElement("span"); s.textContent = "★"; s.className = n <= myStars ? "on" : "";
    s.onclick = async () => {
      myStars = n; drawStars();
      if (!cur || !me.uid) return;
      try { await sb("clay_reviews?on_conflict=app,user_id", "POST", { app: cur.slug, user_id: me.uid, name: me.name, avatar: me.avatarSmall || null, stars: n }); loadStats(cur); }
      catch (e) { toast(t("nosave")); }
    }; return s;
  }));
}
$("rvSend").onclick = async () => {
  const body = $("rvText").value.trim();
  if (!cur || !body) return;
  try {
    const row = { app: cur.slug, user_id: me.uid, name: me.name, avatar: me.avatarSmall || null, body };
    if (myStars) row.stars = myStars;
    await sb("clay_reviews?on_conflict=app,user_id", "POST", row);
    $("rvText").value = ""; loadStats(cur);
  } catch (e) { toast(t("nopost")); }
};

// ---- অ্যাপের মেটা (Description / Screenshots / Hide / Delete) — Supabase clay_app_meta ----
async function loadMeta() {
  try { const rows = await sb("clay_app_meta?select=*"); meta = {}; rows.forEach(r => meta[r.app] = r); metaLoaded = true; } catch (e) { }
}
async function setMeta(a, patch) {
  if (!isAdmin) throw new Error("Admin only");
  const r = await sb("clay_app_meta?on_conflict=app", "POST", Object.assign({ app: a.slug }, patch));
  meta[a.slug] = Object.assign({}, meta[a.slug], (r && r[0]) || patch);
}

// ---- Edit পেজ (Admin) ----
function openEdit(a) {
  if (!isAdmin) return;
  cur = a; edShots = [...(mt(a).shots || [])].filter(safeShot);
  $("edTitle").textContent = a.name; $("edDesc").value = mt(a).description || DEFAULT_DESC; $("edMsg").textContent = "";
  editFrom = $("page").hidden ? "you" : "page"; drawEdShots(); show("edit");
}
function drawEdShots() {
  $("edShots").replaceChildren(...edShots.map((u, i) => {
    const d = document.createElement("div"); d.className = "th";
    const im = new Image(); im.src = u; const x = document.createElement("button"); x.textContent = "✕";
    x.onclick = () => { edShots.splice(i, 1); drawEdShots(); }; d.append(im, x); return d;
  }));
}
async function shrink(file) {
  if (window.createImageBitmap) {
    try {
      const bmp = await createImageBitmap(file);
      const s = Math.min(1, 1200 / Math.max(bmp.width, bmp.height)), c = document.createElement("canvas");
      c.width = Math.round(bmp.width * s); c.height = Math.round(bmp.height * s);
      c.getContext("2d").drawImage(bmp, 0, 0, c.width, c.height);
      if (bmp.close) bmp.close();
      return await new Promise((res, rej) => c.toBlob(b => b ? res(b) : rej(new Error("img")), "image/jpeg", .85));
    } catch (e) { }
  }
  return new Promise((res, rej) => {
    const im = new Image(), u = URL.createObjectURL(file);
    im.onload = () => {
      const s = Math.min(1, 1200 / Math.max(im.width, im.height)), c = document.createElement("canvas");
      c.width = Math.round(im.width * s); c.height = Math.round(im.height * s);
      c.getContext("2d").drawImage(im, 0, 0, c.width, c.height); URL.revokeObjectURL(u);
      c.toBlob(b => b ? res(b) : rej(new Error("img")), "image/jpeg", .85);
    };
    im.onerror = () => { URL.revokeObjectURL(u); rej(new Error("img")); }; im.src = u;
  });
}
async function upload(file, slug, i, dir = "shots") {
  if (!isAdmin) throw new Error("Admin only");
  let blob = file, ext = "gif", type = "image/gif";
  if (file.type !== "image/gif") { blob = await shrink(file); ext = "jpg"; type = "image/jpeg"; }
  else if (file.size > 8 * 1024 * 1024) throw new Error("GIF 8MB-এর বেশি");
  const path = `${dir}/${slug}/${Date.now()}-${i}.${ext}`;
  const r = await fetch(`${SB_URL}/storage/v1/object/clay/${path}`, { method: "POST", headers: { apikey: SB_KEY, Authorization: "Bearer " + (call("token") || SB_KEY), "Content-Type": type, "x-upsert": "true" }, body: blob });
  if (!r.ok) throw new Error("upload " + r.status);
  return `${SB_URL}/storage/v1/object/public/clay/${path}`;
}
$("edAdd").onclick = () => $("edFile").click();
$("edFile").onchange = async e => {
  const files = [...e.target.files]; e.target.value = ""; if (!files.length || !cur) return;
  $("edAdd").disabled = true;
  for (let i = 0; i < files.length; i++) {
    $("edMsg").textContent = `Uploading ${i + 1}/${files.length}…`;
    try { edShots.push(await upload(files[i], cur.slug, i)); drawEdShots(); }
    catch (err) { $("edMsg").textContent = "Upload failed: " + err.message; $("edAdd").disabled = false; return; }
  }
  $("edMsg").textContent = "Uploaded. Save চাপুন।"; $("edAdd").disabled = false;
};
$("edSave").onclick = async () => {
  if (!cur || !isAdmin) return;
  const d = $("edDesc").value.trim();
  try { await setMeta(cur, { description: d === DEFAULT_DESC ? "" : d, shots: edShots }); toast("Saved"); render(); leaveEdit(); }
  catch (e) { $("edMsg").textContent = "Save failed (" + e.message + "). Supabase SQL চালানো হয়েছে?"; }
};
function leaveEdit() { if (editFrom === "page" && cur) { openPage(cur); } else { cur = null; show("you"); renderYou(); } }
$("edBack").onclick = leaveEdit;

// ---- You পেজ ----
// FamilyBook-এর আসল প্রোফাইল ছবি (me.avatar); ছবি না থাকলে নামের প্রথম অক্ষর
const picHtml = () => me.avatar
  ? `<div class="pic" style="background-image:url('${me.avatar}')"></div>`
  : `<div class="pic ltr"><span></span></div>`;
function fillPic(b) { const l = b.querySelector(".pic.ltr span"); if (l) l.textContent = String(me.name || "U").trim().charAt(0).toUpperCase(); }
const LOGOUT_SVG = '<svg viewBox="0 0 24 24"><path d="M9 4.5H6.5A2.5 2.5 0 0 0 4 7v10a2.5 2.5 0 0 0 2.5 2.5H9M15.5 8l4 4-4 4M19.5 12H9.5"/></svg>';
async function renderYou() {
  inForm = false;
  if (isAdmin && dev === null) { try { dev = (await sb(`clay_developers?user_id=eq.${me.uid}&select=*`))[0] || false; } catch (e) { dev = false; } }
  const b = $("meBody");
  b.innerHTML = picHtml() + "<h1></h1>"; fillPic(b);
  b.querySelector("h1").textContent = me.name || "User";
  // FamilyBook-এর Log out: নিচে, নেভিগেশনের একটু উপরে
  const out = `<button class="out" id="lo">${LOGOUT_SVG}<span>${t("logout")}</span></button>`;
  if (!isAdmin) {
    const ins = visible().filter(a => status(a) !== "none"), sug = visible().filter(a => status(a) === "none");
    youTab = youTab === "sug" ? "sug" : "ins";
    b.insertAdjacentHTML("beforeend", `<div class="seg"><button data-t="ins">${t("sInstalled")}</button><button data-t="sug">${t("sSuggested")}</button></div><div id="mineList"></div>` + out);
    const draw = () => {
      b.querySelectorAll(".seg button").forEach(s => s.classList.toggle("on", s.dataset.t === youTab));
      const l = youTab === "ins" ? ins : sug;
      $("mineList").replaceChildren(...(l.length ? l.map(a => rowFor(a)) : [Object.assign(document.createElement("p"), { className: "msg", textContent: youTab === "ins" ? t("noinst") : t("nosug") })]));
    };
    b.querySelectorAll(".seg button").forEach(s => s.onclick = () => { youTab = s.dataset.t; draw(); }); draw();
  } else if (!dev) {
    b.insertAdjacentHTML("beforeend", `<p class="txt">${t("devp")}</p><button class="cy" id="cr">${t("create")}</button>` + out);
    $("cr").onclick = devForm;
  } else {
    b.insertAdjacentHTML("beforeend", `<p class="devn">${t("devnamel")} <a></a></p><div class="seg"><button data-t="pub">${t("pub")}</button><button data-t="pen">${t("pen")}</button></div><div id="mineList"></div>` + out);
    b.querySelector(".devn a").textContent = dev.dev_name;
    youTab = youTab === "pen" ? "pen" : "pub";
    const draw = () => {
      b.querySelectorAll(".seg button").forEach(s => s.classList.toggle("on", s.dataset.t === youTab));
      const l = apps.filter(a => a.repo.startsWith(OWNER + "/") && !mt(a).deleted && (youTab === "pen" ? mt(a).hidden : !mt(a).hidden));
      $("mineList").replaceChildren(...(l.length ? l.map(a => {
        const d = document.createElement("button"); d.className = "dots"; d.setAttribute("aria-label", "More"); d.innerHTML = "<i></i><i></i><i></i>";
        d.onclick = e => { e.stopPropagation(); showMenu(d, [["Edit", () => openEdit(a)], [mt(a).hidden ? "Unhide" : "Hide", () => hideApp(a)], ["Delete", () => delApp(a)]]); };
        const r = rowFor(a, d); r.classList.add("mine"); return r;
      }) : [Object.assign(document.createElement("p"), { className: "msg", textContent: youTab === "pen" ? t("nopen") : t("nopub") })]));
    };
    b.querySelectorAll(".seg button").forEach(s => s.onclick = () => { youTab = s.dataset.t; draw(); }); draw();
  }
  $("lo").onclick = () => call("logout");   // FamilyBook-এর নিজের Log out (সেভ-লগইন অপশনসহ)
}
async function hideApp(a) {
  try { await setMeta(a, { hidden: !mt(a).hidden }); toast(mt(a).hidden ? "Hidden" : "Visible again"); render(); renderYou(); }
  catch (e) { toast("Failed (Supabase SQL চালানো হয়েছে?)"); }
}
function delApp(a) {
  confirmSheet(`Delete "${a.name}" from Clay Store?`, "Delete", async () => {
    try { await setMeta(a, { deleted: true }); toast("Deleted"); render(); renderYou(); }
    catch (e) { toast("Failed (Supabase SQL চালানো হয়েছে?)"); }
  });
}
function devForm() {
  inForm = true;
  const b = $("meBody"), cats = ["Educational", "Games", "Social", "Tools", "Entertainment", "Business", "Lifestyle"];
  b.innerHTML = picHtml() + `<h1></h1><div class="cap">${t("devform")}</div>
    <input class="field" id="dn" placeholder="${t("devname")}"><select class="field" id="dc"><option value="">${t("selcat")}</option>${cats.map(c => `<option>${c}</option>`).join("")}</select>
    <div class="row2"><button class="c" id="cc">${t("cancel")}</button><button class="cy" id="cs">${t("create")}</button></div>`;
  fillPic(b); b.querySelector("h1").textContent = me.name || "";
  $("cc").onclick = renderYou;
  $("cs").onclick = async () => {
    const n = $("dn").value.trim(), c = $("dc").value; if (!n || !c) return;
    try { dev = (await sb("clay_developers?on_conflict=user_id", "POST", { user_id: me.uid, dev_name: n, category: c }))[0]; renderYou(); render(); }
    catch (e) { toast(t("nocreate")); }
  };
}

// ---- GitHub থেকে অ্যাপ লোড ----
function toApp(r, rel) {
  const apks = (rel.assets || []).filter(x => x.name.endsWith(".apk"));
  const a = apks.find(x => x.name === "FamilyBook.apk") || apks[0]; if (!a) return null;
  const when = (Date.parse(a.updated_at) || 0) > (Date.parse(rel.published_at) || 0) ? a.updated_at : rel.published_at;
  const topics = (r.topics || []).map(cap);
  return { slug: r.name, name: NAME_BY_REPO[r.name] || pretty(r.name), repo: r.full_name, category: topics[0] || "Apps", tags: topics.length ? topics.join(". ") + "." : "",
    version_name: rel.tag_name, size: a.size, description: r.description || "", notes: String(rel.body || "").trim(), apk_url: a.browser_download_url,
    updated_at: when, icon: `https://raw.githubusercontent.com/${r.full_name}/HEAD/icon.png` };
}
// রিপোর build.gradle থেকে applicationId (package) বের করে ফোনে মনে রাখে — তাই নতুন অ্যাপের জন্য কোডে কিছু লিখতে হয় না
async function detectPkg(a) {
  const k = "clay:pkg:" + a.repo, c = ls.get(k); if (c) return c;
  for (const f of ["app/build.gradle", "build.gradle", "app/build.gradle.kts"]) {
    try {
      const r = await fetch(`https://raw.githubusercontent.com/${a.repo}/HEAD/${f}`); if (!r.ok) continue;
      const m = (await r.text()).match(/applicationId\s*=?\s*["']([\w.]+)["']/);
      if (m) { ls.set(k, m[1]); return m[1]; }
    } catch (e) { }
  }
  return "";
}
let deepLink = decodeURIComponent(location.hash.slice(1));   // ClayStoreActivity-এর "#রিপো-নাম" একবারই কাজ করবে
async function load(force) {
  try {
    // OWNER-এর সব রিপো (fork বাদে); যেটায় Release + .apk আছে সেটাই স্টোরে আসে। FamilyBook-এর রিপো সবসময় ধরা হয়
    let repos = [];
    try { repos = (await gh(`https://api.github.com/users/${OWNER}/repos?per_page=100&type=owner`)).filter(r => !r.fork && !r.archived); } catch (e) { }
    if (!repos.some(r => r.name === SELF_REPO)) { try { repos.push(await gh(`https://api.github.com/repos/${OWNER}/${SELF_REPO}`)); } catch (e) { } }
    if (!repos.length) throw new Error("no repos");
    const now = Date.now();
    const rows = await Promise.all(repos.map(async r => {
      const nk = "clay:norel:" + r.full_name;   // Release নেই (404) — ৩০ মিনিট আবার জিজ্ঞেস করে না (GitHub রেট-লিমিট বাঁচাতে); Refresh দিলে করবে
      if (!force && Number(ls.get(nk) || 0) > now - 30 * 60 * 1000) return null;
      try { return toApp(r, await gh(`https://api.github.com/repos/${r.full_name}/releases/latest`)); }
      catch (e) { if (String(e.message) === "404") ls.set(nk, String(now)); return null; }
    }));
    const found = rows.filter(Boolean);
    await Promise.all(found.map(async a => { if (!pkgOf(a)) { const p = await detectPkg(a); if (p) pkgCache[a.repo] = p; } }));
    apps = found.filter(a => pkgOf(a)).sort((a, b) => new Date(b.updated_at) - new Date(a.updated_at));
    await overlaySupabase(); await loadMeta(); fixNotes();
    loadFailed = false; render(); saveSnap();
    const hit = deepLink && apps.find(x => x.slug === deepLink);
    if (hit && !cur) { deepLink = ""; openPage(hit); }
  } catch (e) {
    await overlaySupabase(); await loadMeta(); fixNotes();
    if (apps.length) render(); else { loadFailed = true; $("msg").textContent = t("cantload"); }
  }
}
// FamilyBook-এর ফিচার নোট: GitHub Release-এ লেখা না থাকলে অ্যাপের ভেতরের whatsnew.txt
function fixNotes() { apps.forEach(a => { if (!a.notes && isFamilyBook(a)) a.notes = String(call("whatsNew") || "").trim(); }); }
// workflow প্রতি build-এ app_updates-এ version_name/apk_url লেখে; GitHub API-র রেট-লিমিট ছাড়াই আপডেট চেনা যায়
async function overlaySupabase() {
  try {
    const u = (await sb("app_updates?select=version_name,apk_url&order=version_code.desc&limit=1"))[0];
    if (!u || !u.version_name) return;
    let a = apps.find(isFamilyBook);
    if (!a) {
      a = { slug: SELF_REPO, name: "Family Book", repo: OWNER + "/" + SELF_REPO, category: "Social", tags: "Social. Networking.", size: 0, description: "", notes: "",
        apk_url: u.apk_url, updated_at: new Date().toISOString(), icon: "" };
      apps.push(a);
    }
    a.sbVersion = u.version_name; a.version_name = u.version_name;
    if (u.apk_url && u.apk_url.startsWith("https://github.com/")) a.apk_url = u.apk_url;
  } catch (e) { }
}
(async () => { try { const d = await sb("clay_developers?select=*&limit=1"); dev = d[0] || false; } catch (e) { } render(); })();
drawStars(); if (restoreSnap()) { fixNotes(); render(); } load(); setInterval(() => load(), REFRESH_MS);


// ---- ডার্ক মোড / লোগো ----
const DARK_LOGO = "clay_logo_dark.png";   // ডার্ক মোডের লোগো: Clay সাদা, Bd লাইম, App Store ক্রিমি, প্লে আইকন সবুজ
function applyDark(on, save) {
  document.documentElement.classList.toggle("dark", on);
  document.querySelector('meta[name="theme-color"]').content = on ? "#121212" : "#ffffff";
  document.querySelectorAll("img.logo").forEach(i => i.src = on ? DARK_LOGO : "clay_logo.png");
  if (save) { ls.set("clay:dark", on ? "1" : "0"); call("setDark", on); }
}
function setLang(l) {
  if (!LANGS.includes(l)) return;
  LANG = l; ls.set("clay:lang", l); applyStatic(); fillSettings();
  render();
  if (cur && !$("page").hidden) { fillPage(cur); loadStats(cur); }
  if (!$("you").hidden && !inForm) renderYou();
}
// ---- Settings পেজ ----
const CLAY_VERSION = "1.0";
function fillSettings() {
  $("guideTxt").textContent = guideText(); $("aboutTxt").textContent = aboutText();
  $("verNo").textContent = call("appVersion") || CLAY_VERSION;
  $("darkSw").checked = document.documentElement.classList.contains("dark");
  document.querySelectorAll('#langBox input').forEach(r => r.checked = r.value === LANG);
}
function openSettings() { fillSettings(); show("settings"); }
$("stBack").onclick = () => { show("you"); renderYou(); };
$("darkSw").onchange = e => applyDark(e.target.checked, true);
document.querySelectorAll("#langBox input").forEach(r => r.onchange = () => setLang(r.value));
function accord(btn, box) { btn.onclick = () => { const o = box.hidden; box.hidden = !o; btn.setAttribute("aria-expanded", o); }; }
accord($("accGuide"), $("guideBox")); accord($("accAbout"), $("aboutBox"));
applyStatic(); applyDark(document.documentElement.classList.contains("dark"), false); fillSettings();

// Android ব্যাক বাটন: ভেতরের পেজ থাকলে আগে সেটা বন্ধ, নইলে false (অ্যাক্টিভিটি বন্ধ হবে)
window.clayBack = () => {
  if (!$("lb").hidden) { $("lbX").onclick(); return true; }
  if (!sheet.hidden) { sheet.hidden = true; return true; }
  if (!menu.hidden) { menu.hidden = true; return true; }
  if (!$("edit").hidden) { $("edBack").onclick(); return true; }
  if (!$("page").hidden) { $("back").onclick(); return true; }
  if (!$("notif").hidden) { $("nBack").onclick(); return true; }
  if (!$("settings").hidden) { $("stBack").onclick(); return true; }
  if (tab !== "apps") { setTab("apps"); return true; }
  return false;
};
