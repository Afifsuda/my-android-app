const statusEl = document.getElementById('status');
const toastBtn = document.getElementById('toast-btn');
const infoBtn = document.getElementById('info-btn');
const infoEl = document.getElementById('device-info');

const bridge = window.AndroidBridge;

toastBtn.addEventListener('click', () => {
  if (bridge) {
    bridge.vibrate(40);
    bridge.toast('Halo dari JavaScript lewat Kotlin Bridge!');
    statusEl.textContent = 'Bridge aktif (Toast + Getar terkirim).';
  } else {
    statusEl.textContent = 'Sedang dibuka di browser biasa (tanpa AndroidBridge).';
  }
});

infoBtn.addEventListener('click', () => {
  if (bridge) {
    infoEl.textContent = bridge.getDeviceInfo();
  } else {
    infoEl.textContent = JSON.stringify({ browser: navigator.userAgent }, null, 2);
  }
});
