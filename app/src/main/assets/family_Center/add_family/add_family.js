// ---------------------------------------------------------------
// Add Family — Android WebView bridge ("Android") দিয়ে profiles.info.familyMembers লোড/সেভ
// ---------------------------------------------------------------

// Gender (Android থেকে আসে): 'female' -> Husband (একজন), 'male'/অন্য -> Spouse (একাধিক), 'other' -> সারি লুকানো
let userGender = "";

const isSingleSpouse = () => userGender === "female";
const isSpouseHidden = () => userGender === "other";

// Privacy cycle: Only me -> Followers -> Public
const PRIVACY_LEVELS = [
  {
    key: "only_me",
    label: "Only me",
    svg: `<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="#666666" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
            <rect x="5" y="11" width="14" height="10" rx="2"></rect>
            <path d="M8 11V7a4 4 0 0 1 8 0v4"></path>
            <circle cx="12" cy="16" r="1" fill="#666666"></circle>
          </svg>`
  },
  {
    key: "followers",
    label: "Followers",
    svg: `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="#666666" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
            <path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"></path>
            <circle cx="9" cy="7" r="4"></circle>
            <path d="M23 21v-2a4 4 0 0 0-3-3.87"></path>
            <path d="M16 3.13a4 4 0 0 1 0 7.75"></path>
          </svg>`
  },
  {
    key: "public",
    label: "Public",
    svg: `<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="#666666" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
            <circle cx="12" cy="12" r="9"></circle>
            <line x1="3" y1="12" x2="21" y2="12"></line>
            <path d="M12 3a14.5 14.5 0 0 1 0 18 14.5 14.5 0 0 1 0-18"></path>
          </svg>`
  }
];

// HTML field -> DB key (privacy)
const DB_KEY = { father: "father", mother: "mother", sisters: "sister", brother: "brother", spouse: "spouse", child: "son" };

// Stored chip names per multi-member relation
const chipLists = { sisters: [], brother: [], spouse: [], child: [] };

let toastTimer = null;
let saving = false;
let dirty = false;   // ইউজার কিছু বদলালে সার্ভারের ডাটা দিয়ে ওভাররাইট করা হবে না

// ---------------- Native bridge ----------------

const pendingCalls = {};
let callSeq = 0;

window.__nativeResult = function (id, code, body) {
  const cb = pendingCalls[id];
  if (!cb) return;
  delete pendingCalls[id];
  let data = {};
  try { data = body ? JSON.parse(body) : {}; } catch (_) { data = {}; }
  cb({ code: code, data: data });
};

function nativeCall(method, arg) {
  return new Promise((resolve) => {
    if (!window.Android || typeof window.Android[method] !== "function") {
      // ব্রাউজারে টেস্টের জন্য ফাঁকা রেসপন্স
      resolve({ code: 200, data: method === "init" ? { gender: "male", family: {} } : { ok: true } });
      return;
    }
    const id = "c" + (++callSeq);
    pendingCalls[id] = resolve;
    try {
      if (arg === undefined) window.Android[method](id);
      else window.Android[method](id, arg);
    } catch (e) {
      delete pendingCalls[id];
      resolve({ code: 500, data: { error: "Something went wrong" } });
    }
  });
}

// ---------------- UI helpers ----------------

function showToast(msg) {
  const toast = document.getElementById("toast");
  if (!toast) return;
  toast.textContent = msg;
  toast.classList.add("visible");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove("visible"), 1800);
}

function applyGenderLayout() {
  const spouseBlock = document.getElementById("spouseBlock");
  const spouseLabel = document.getElementById("spouseLabel");
  const spouseGroup = document.getElementById("spouseInputGroup");
  const spouseCount = document.getElementById("spouseCount");
  const spouseInput = document.getElementById("spouseInput");
  const spouseChips = document.getElementById("chips-spouse");

  spouseBlock.style.display = isSpouseHidden() ? "none" : "";

  if (isSingleSpouse()) {
    spouseLabel.textContent = "Husband";
    spouseGroup.classList.remove("dual-group");
    spouseGroup.classList.add("single-group");
    spouseCount.style.display = "none";
    spouseInput.classList.remove("name-input");
    spouseInput.classList.add("single-input");
    spouseChips.style.display = "none";
  } else {
    spouseLabel.textContent = "Spouse";
    spouseGroup.classList.remove("single-group");
    spouseGroup.classList.add("dual-group");
    spouseCount.style.display = "block";
    spouseInput.classList.remove("single-input");
    spouseInput.classList.add("name-input");
    spouseChips.style.display = "";
  }
}

// Asterisk: red when empty, green when filled
function updateAsterisk(fieldKey) {
  const star = document.getElementById(`star-${fieldKey}`);
  if (!star) return;

  let isFilled = false;
  if (fieldKey === "father" || fieldKey === "mother") {
    const input = document.getElementById(`${fieldKey}Input`);
    isFilled = Boolean(input && input.value.trim().length > 0);
  } else if (fieldKey === "spouse" && isSingleSpouse()) {
    const input = document.getElementById("spouseInput");
    isFilled = Boolean(input && input.value.trim().length > 0);
  } else {
    isFilled = Array.isArray(chipLists[fieldKey]) && chipLists[fieldKey].length > 0;
  }
  star.classList.toggle("filled", isFilled);
}

// Add a name from a multi-member input box into its chip list
function commitChipFromInput(fieldKey) {
  if (fieldKey === "spouse" && isSingleSpouse()) {
    updateAsterisk("spouse");
    return;
  }
  const input = document.getElementById(`${fieldKey}Input`);
  if (!input) return;

  const rawValue = input.value.trim();
  if (!rawValue) return;

  if (chipLists[fieldKey].some((n) => n.toLowerCase() === rawValue.toLowerCase())) {
    showToast("Already added: " + rawValue);
    return;
  }

  chipLists[fieldKey].push(rawValue);
  dirty = true;
  input.value = "";
  renderChips(fieldKey);
  input.focus();
}

// Render chips with 500ms long-press remove support
function renderChips(fieldKey) {
  const container = document.getElementById(`chips-${fieldKey}`);
  const countBox = document.getElementById(`${fieldKey}Count`);
  const list = chipLists[fieldKey] || [];

  if (countBox) countBox.value = list.length > 0 ? String(list.length) : "";

  if (!container) return;
  container.innerHTML = "";

  list.forEach((name, idx) => {
    const chip = document.createElement("div");
    chip.className = "member-chip";
    chip.setAttribute("role", "button");
    chip.setAttribute("tabindex", "0");

    const textSpan = document.createElement("span");
    textSpan.textContent = name;

    const removeBtn = document.createElement("button");
    removeBtn.type = "button";
    removeBtn.className = "chip-remove-btn";
    removeBtn.setAttribute("aria-label", `Remove ${name}`);
    removeBtn.textContent = "×";

    removeBtn.addEventListener("click", (e) => {
      e.stopPropagation();
      chipLists[fieldKey].splice(idx, 1);
      dirty = true;
      renderChips(fieldKey);
    });

    let pressTimer = null;
    let longPressTriggered = false;

    const startPress = () => {
      longPressTriggered = false;
      clearTimeout(pressTimer);
      pressTimer = setTimeout(() => {
        longPressTriggered = true;
        document.querySelectorAll(".member-chip.show-remove").forEach((el) => {
          if (el !== chip) el.classList.remove("show-remove");
        });
        chip.classList.add("show-remove");
        if (navigator.vibrate) {
          try { navigator.vibrate(25); } catch (_) { /* ignore */ }
        }
      }, 500);
    };
    const cancelPress = () => clearTimeout(pressTimer);

    chip.addEventListener("touchstart", startPress, { passive: true });
    chip.addEventListener("touchend", cancelPress);
    chip.addEventListener("touchcancel", cancelPress);
    chip.addEventListener("touchmove", cancelPress, { passive: true });
    chip.addEventListener("mousedown", startPress);
    chip.addEventListener("mouseup", cancelPress);
    chip.addEventListener("mouseleave", cancelPress);
    chip.addEventListener("contextmenu", (e) => e.preventDefault());

    chip.addEventListener("click", (e) => {
      e.stopPropagation();
      if (longPressTriggered) { longPressTriggered = false; return; }
      if (chip.classList.contains("show-remove")) chip.classList.remove("show-remove");
    });

    chip.appendChild(textSpan);
    chip.appendChild(removeBtn);
    container.appendChild(chip);
  });

  updateAsterisk(fieldKey);
}

// ---------------- Privacy ----------------

function setPrivacy(btn, key) {
  const idx = Math.max(0, PRIVACY_LEVELS.findIndex((p) => p.key === key));
  btn.dataset.privacy = PRIVACY_LEVELS[idx].key;
  btn.dataset.idx = String(idx);
  btn.querySelector(".privacy-icon").innerHTML = PRIVACY_LEVELS[idx].svg;
}

function initPrivacyButtons() {
  document.querySelectorAll(".privacy-btn").forEach((btn) => {
    setPrivacy(btn, "only_me");
    btn.addEventListener("click", () => {
      const next = (parseInt(btn.dataset.idx || "0", 10) + 1) % PRIVACY_LEVELS.length;
      setPrivacy(btn, PRIVACY_LEVELS[next].key);
      dirty = true;
      showToast(PRIVACY_LEVELS[next].label);
    });
  });
}

function privacyBtn(field) {
  const block = document.querySelector(`.field-block[data-field="${field}"]`);
  return block ? block.querySelector(".privacy-btn") : null;
}

// ---------------- Inputs ----------------

function initInputs() {
  ["father", "mother"].forEach((key) => {
    const input = document.getElementById(`${key}Input`);
    if (!input) return;
    input.addEventListener("input", () => updateAsterisk(key));
    input.addEventListener("change", () => updateAsterisk(key));
  });

  ["sisters", "brother", "spouse", "child"].forEach((key) => {
    const input = document.getElementById(`${key}Input`);
    if (!input) return;

    input.addEventListener("input", () => {
      if (key === "spouse" && isSingleSpouse()) updateAsterisk("spouse");
    });

    input.addEventListener("keydown", (e) => {
      const isEnter = e.key === "Enter" || e.code === "Enter" || e.code === "NumpadEnter" || e.keyCode === 13;
      if (!isEnter) return;
      e.preventDefault();
      e.stopPropagation();

      if (key === "spouse" && isSingleSpouse()) {
        updateAsterisk("spouse");
        input.blur();
        return;
      }
      commitChipFromInput(key);
    });

    input.addEventListener("beforeinput", (e) => {
      if (e.inputType === "insertParagraph" || e.inputType === "insertLineBreak") {
        e.preventDefault();
        if (!(key === "spouse" && isSingleSpouse())) commitChipFromInput(key);
      }
    });
  });
}

// ---------------- Prefill / collect ----------------

function toList(arr) {
  return Array.isArray(arr) ? arr.map((s) => String(s).trim()).filter(Boolean) : [];
}

function prefill(fam) {
  if (!fam) return;
  document.getElementById("fatherInput").value = fam.father || "";
  document.getElementById("motherInput").value = fam.mother || "";

  chipLists.sisters = toList(fam.sisterList);
  chipLists.brother = toList(fam.brotherList);
  chipLists.child = toList(fam.sonList);
  const spouses = toList(fam.spouseList);

  if (isSingleSpouse()) {
    chipLists.spouse = [];
    document.getElementById("spouseInput").value = spouses[0] || "";
  } else {
    chipLists.spouse = isSpouseHidden() ? [] : spouses;
  }

  // privacy: privLevel (3 স্তর) থাকলে সেটা, নইলে আগের priv (true = Public)
  Object.keys(DB_KEY).forEach((field) => {
    const btn = privacyBtn(field);
    if (!btn) return;
    const k = DB_KEY[field];
    let level = "only_me";
    if (fam.privLevel && typeof fam.privLevel[k] === "string") level = fam.privLevel[k];
    else if (fam.priv && fam.priv[k] === true) level = "public";
    setPrivacy(btn, level);
  });

  ["sisters", "brother", "spouse", "child"].forEach(renderChips);
  ["father", "mother", "spouse"].forEach(updateAsterisk);
}

function collectFamilyPayload() {
  const priv = {};
  Object.keys(DB_KEY).forEach((field) => {
    const btn = privacyBtn(field);
    priv[DB_KEY[field]] = btn ? btn.dataset.privacy : "only_me";
  });

  const spouseMembers = isSpouseHidden()
    ? []
    : isSingleSpouse()
      ? [document.getElementById("spouseInput").value.trim()].filter(Boolean)
      : [...chipLists.spouse];

  return {
    father: document.getElementById("fatherInput").value.trim(),
    mother: document.getElementById("motherInput").value.trim(),
    sisters: [...chipLists.sisters],
    brother: [...chipLists.brother],
    spouse: spouseMembers,
    child: [...chipLists.child],
    priv: priv
  };
}

function isPayloadBlank(p) {
  return !p.father && !p.mother && !p.sisters.length && !p.brother.length && !p.spouse.length && !p.child.length;
}

// ---------------- Boot ----------------

document.addEventListener("DOMContentLoaded", () => {
  applyGenderLayout();
  initPrivacyButtons();
  initInputs();

  // Dismiss active chip delete badge when tapping outside any chip
  document.addEventListener("click", (e) => {
    if (!e.target.closest(".member-chip")) {
      document.querySelectorAll(".member-chip.show-remove").forEach((el) => el.classList.remove("show-remove"));
    }
  });

  document.getElementById("familyForm").addEventListener("input", () => { dirty = true; });

  // ১) ফোনে জমানো কপি থেকে সাথে সাথে ফর্ম ভরি (নেটের অপেক্ষা নেই, অফলাইনেও চলে)
  try {
    if (window.Android && typeof window.Android.cached === "function") {
      const c = window.Android.cached();
      if (c) {
        const d = JSON.parse(c);
        userGender = String(d.gender || "").toLowerCase();
        applyGenderLayout();
        prefill(d.family);
      }
    }
  } catch (_) { /* ক্যাশ নষ্ট থাকলে উপেক্ষা */ }

  // ২) সার্ভার থেকে নতুন ডাটা; ইউজার ইতিমধ্যে কিছু বদলালে ফর্মে হাত দিই না
  nativeCall("init").then((res) => {
    if (res.code !== 200) {
      showToast((res.data && res.data.error) || "Could not load");
      return;
    }
    userGender = String((res.data && res.data.gender) || "").toLowerCase();
    applyGenderLayout();
    if (!dirty) prefill(res.data && res.data.family);
  });

  // Submit
  document.getElementById("familyForm").addEventListener("submit", (e) => {
    e.preventDefault();
    if (saving) return;

    ["sisters", "brother", "spouse", "child"].forEach((key) => {
      if (key === "spouse" && (isSingleSpouse() || isSpouseHidden())) return;
      const input = document.getElementById(`${key}Input`);
      if (input && input.value.trim()) commitChipFromInput(key);
    });

    const payload = collectFamilyPayload();
    if (isPayloadBlank(payload)) {
      showToast("Form is empty.");
      return;
    }

    saving = true;
    const btn = document.querySelector(".submit-btn");
    if (btn) btn.disabled = true;

    nativeCall("save", JSON.stringify(payload)).then((res) => {
      saving = false;
      if (btn) btn.disabled = false;
      if (res.code === 200) {
        if (window.Android && typeof window.Android.done === "function") window.Android.done("Saved Successfully!");
        else showToast("Saved Successfully!");
      } else {
        showToast((res.data && res.data.error) || "Save failed");
      }
    });
  });

  // Family Center (Step-2 এ family_center.html বসলে চালু হবে)
  document.getElementById("familyCenterBtn").addEventListener("click", () => {
    window.location.href = "../family_center.html";
  });

  // Back
  document.getElementById("backBtn").addEventListener("click", () => {
    if (window.history.length > 1) window.history.back();
    else if (window.Android && typeof window.Android.close === "function") window.Android.close();
  });
});
