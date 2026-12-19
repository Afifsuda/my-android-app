let count = 0;
const btn = document.getElementById('count-btn');
btn.addEventListener('click', () => {
  count++;
  btn.textContent = `Klik: ${count}`;
});
