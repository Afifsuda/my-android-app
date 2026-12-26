const statusEl = document.getElementById("status");
const statusPill = document.getElementById("status-pill");
const infoEl = document.getElementById("device-info");

function setStatus(message, label = "Aktif") {
  statusEl.textContent = message;
  statusPill.textContent = label;
}

document.getElementById("check-btn").addEventListener("click", () => {
  const nativeHost = Boolean(window.CctvHost?.isNative);
  const webkit = /AppleWebKit/i.test(navigator.userAgent);

  setStatus(
    nativeHost && webkit
      ? "Host native Linux terdeteksi dan WebKit aktif."
      : "Halaman berjalan di browser web; host GTK belum terdeteksi.",
    nativeHost && webkit ? "Linux native" : "Browser"
  );
});

document.getElementById("info-btn").addEventListener("click", () => {
  const details = window.CctvHost?.getDeviceInfo
    ? JSON.parse(window.CctvHost.getDeviceInfo())
    : {
        platform: navigator.platform,
        userAgent: navigator.userAgent,
        language: navigator.language
      };

  infoEl.hidden = false;
  infoEl.textContent = JSON.stringify({
    runtime: window.CctvHost?.name || "Browser",
    engine: window.CctvHost?.engine || "Browser engine",
    ...details
  }, null, 2);
  setStatus("Informasi runtime berhasil dibaca.");
});

console.info("[Cctvrumah] UI initialized");
