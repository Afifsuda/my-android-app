const statusEl = document.getElementById('status');
const helloBtn = document.getElementById('hello-btn');
let count = 0;

helloBtn.addEventListener('click', () => {
  count++;
  statusEl.textContent = `Tombol sudah diklik ${count}x.`;
});
