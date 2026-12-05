let toastTimer = null;

function showToast(message) {
  const toast = document.getElementById("toast");
  if (!toast) return;
  toast.textContent = message;
  toast.classList.add("visible");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    toast.classList.remove("visible");
  }, 1800);
}

document.addEventListener("DOMContentLoaded", () => {
  const backBtn = document.getElementById("backBtn");
  const continueBtn = document.getElementById("continueBtn");

  // Back button navigation (returns to previous page e.g. add_family.html)
  if (backBtn) {
    backBtn.addEventListener("click", () => {
      if (window.history.length > 1) {
        window.history.back();
      } else {
        if (window.Android && window.Android.close) window.Android.close();
      }
    });
  }

  // Continue button action -> navigates to teen_supervise.html
  if (continueBtn) {
    continueBtn.addEventListener("click", () => {
      window.location.href = "teen_supervise.html";
    });
  }
});
