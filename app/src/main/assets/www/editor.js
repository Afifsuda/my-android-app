const editor = document.getElementById('editor');
const highlightLayer = document.getElementById('highlight-layer');
const lineNumbers = document.getElementById('line-numbers');
const tabList = document.getElementById('tab-list');
const fileTree = document.getElementById('file-tree');
const newRootFileBtn = document.getElementById('new-root-file-btn');
const newRootFolderBtn = document.getElementById('new-root-folder-btn');
const menuBtn = document.getElementById('menu-btn');
const fileExplorer = document.getElementById('file-explorer');
const searchBtn = document.getElementById('search-btn');
const searchCapsule = document.getElementById('search-capsule');
const searchInput = document.getElementById('search-input');
const searchCount = document.getElementById('search-count');
const searchPrevBtn = document.getElementById('search-prev-btn');
const searchNextBtn = document.getElementById('search-next-btn');
const searchCloseBtn = document.getElementById('search-close-btn');
const moveLeftBtn = document.getElementById('move-left-btn');
const moveRightBtn = document.getElementById('move-right-btn');
const pasteBtn = document.getElementById('paste-btn');
const undoBtn = document.getElementById('undo-btn');
const redoBtn = document.getElementById('redo-btn');
const saveBtn = document.getElementById('save-btn');
const runBtn = document.getElementById('run-btn');
const closeTabToolbarBtn = document.getElementById('close-tab-btn');
const githubSettingsBtn = document.getElementById('github-settings-btn');
const githubModal = document.getElementById('github-modal');
const githubModalCloseBtn = document.getElementById('github-modal-close-btn');
const ghOwnerInput = document.getElementById('gh-owner-input');
const ghRepoInput = document.getElementById('gh-repo-input');
const ghBranchInput = document.getElementById('gh-branch-input');
const ghTokenInput = document.getElementById('gh-token-input');
const ghSaveConfigBtn = document.getElementById('gh-save-config-btn');
const buildPanel = document.getElementById('build-panel');
const buildStatusDot = document.getElementById('build-status-dot');
const buildTitle = document.getElementById('build-title');
const buildLog = document.getElementById('build-log');
const buildArtifactLink = document.getElementById('build-artifact-link');
const buildCopyErrorBtn = document.getElementById('build-copy-error-btn');
const buildPanelCloseBtn = document.getElementById('build-panel-close-btn');

// Auto-Save / Load Project State per template ke localStorage
function getCurrentTemplate() {
  return PROJECT_TEMPLATES[activeProjectType] || PROJECT_TEMPLATES.kotlin;
}

let activeProjectMeta = null;
let activeProjectId = null;
const PROJECTS_LIST_KEY = 'ide_projects_v1';

function loadProjectsList() {
  try {
    const raw = localStorage.getItem(PROJECTS_LIST_KEY);
    const list = raw ? JSON.parse(raw) : [];
    return Array.isArray(list) ? list : [];
  } catch {
    return [];
  }
}

function saveProjectsList(list) {
  try {
    localStorage.setItem(PROJECTS_LIST_KEY, JSON.stringify(list));
  } catch (err) {
    console.error('Gagal menyimpan daftar projek:', err);
  }
}

function saveProjectState() {
  try {
    const tpl = getCurrentTemplate();
    const snapshot = {
      files: { ...projectFiles },
      folders: Array.from(projectFolders),
      meta: activeProjectMeta || undefined,
    };
    localStorage.setItem(tpl.storageKey, JSON.stringify(snapshot));

    if (activeProjectId) {
      const list = loadProjectsList();
      const idx = list.findIndex((p) => p.id === activeProjectId);
      if (idx !== -1) {
        list[idx] = {
          ...list[idx],
          appName: (activeProjectMeta && activeProjectMeta.appName) || list[idx].appName || tpl.label,
          packageName: (activeProjectMeta && activeProjectMeta.packageName) || list[idx].packageName || '',
          location: (activeProjectMeta && activeProjectMeta.location) || list[idx].location || '',
          minSdk: (activeProjectMeta && activeProjectMeta.minSdk) || list[idx].minSdk || '30',
          updatedAt: Date.now(),
          files: snapshot.files,
          folders: snapshot.folders,
        };
        saveProjectsList(list);
      }
    }
  } catch (err) {
    console.error('Gagal menyimpan project state:', err);
  }
}

function loadProjectState() {
  try {
    const tpl = getCurrentTemplate();
    let raw = localStorage.getItem(tpl.storageKey);
    if (!raw && tpl.legacyStorageKey) {
      raw = localStorage.getItem(tpl.legacyStorageKey);
    }
    if (!raw) {
      activeProjectMeta = null;
      return;
    }
    const parsed = JSON.parse(raw);
    if (parsed && parsed.files && typeof parsed.files === 'object') {
      Object.keys(projectFiles).forEach((k) => delete projectFiles[k]);
      Object.assign(projectFiles, parsed.files);
    }
    if (parsed && Array.isArray(parsed.folders)) {
      projectFolders.clear();
      parsed.folders.forEach((f) => projectFolders.add(f));
    }
    activeProjectMeta = (parsed && parsed.meta && typeof parsed.meta === 'object') ? parsed.meta : null;
  } catch (err) {
    console.error('Gagal memuat project state:', err);
  }
}

// Muat data tersimpan sebelum tab default diinisialisasi
loadProjectState();
const initialPath = projectFiles[defaultPath] !== undefined ? defaultPath : (Object.keys(projectFiles)[0] || defaultPath);
const initialContent = projectFiles[initialPath] ?? '';

let isExplorerOpen = false;
let isSearchOpen = false;
let searchMatches = [];
let currentMatchIndex = -1;
let tabCounter = 1;
let tabs = [
  {
    id: 1,
    name: initialPath.split('/').pop(),
    path: initialPath,
    content: initialContent,
    savedContent: initialContent,
    history: [initialContent],
    historyIndex: 0,
  },
];
let activeTabId = 1;
let editingTabId = null;
let isApplyingHistory = false;

/**
 * Menyesuaikan tinggi & lebar textarea agar scroll vertikal & horizontal mulus di #scroll-container
 */
function autoResize() {
  try {
    editor.style.height = 'auto';
    editor.style.height = Math.max(editor.scrollHeight, window.innerHeight - 160) + 'px';

    const lines = editor.value.split('\n');
    let maxLen = 0;
    for (let i = 0; i < lines.length; i++) {
      if (lines[i].length > maxLen) maxLen = lines[i].length;
    }
    const minW = Math.max(window.innerWidth - 70, 320);
    const contentW = Math.ceil(maxLen * 8.6) + 80;
    editor.style.width = Math.max(minW, contentW) + 'px';
  } catch (err) {
    console.error('Gagal autoResize:', err);
  }
}

/**
 * Riwayat Undo/Redo per tab
 */
function pushHistory(tab, value) {
  if (!tab || isApplyingHistory) return;
  if (tab.history[tab.historyIndex] === value) return;
  tab.history = tab.history.slice(0, tab.historyIndex + 1);
  tab.history.push(value);
  if (tab.history.length > 100) {
    tab.history.shift();
  } else {
    tab.historyIndex++;
  }
  updateHistoryButtons();
}

function updateHistoryButtons() {
  const tab = tabs.find((t) => t.id === activeTabId);
  const canUndo = !!(tab && tab.historyIndex > 0);
  const canRedo = !!(tab && tab.historyIndex < tab.history.length - 1);

  undoBtn.classList.toggle('text-slate-700', canUndo);
  undoBtn.classList.toggle('dark:text-[#adbac7]', canUndo);
  undoBtn.classList.toggle('text-slate-400', !canUndo);
  undoBtn.classList.toggle('dark:text-[#636e7b]', !canUndo);
  redoBtn.classList.toggle('text-slate-700', canRedo);
  redoBtn.classList.toggle('dark:text-[#adbac7]', canRedo);
  redoBtn.classList.toggle('text-slate-400', !canRedo);
  redoBtn.classList.toggle('dark:text-[#636e7b]', !canRedo);
}

/**
 * Menyimpan tab aktif ke savedContent & projectFiles
 */
function saveActiveTab() {
  const current = tabs.find((t) => t.id === activeTabId);
  if (!current) return;

  current.content = editor.value;
  current.savedContent = editor.value;
  if (current.path) {
    projectFiles[current.path] = editor.value;
    saveProjectState();
  }
  renderTabs();

  saveBtn.classList.add('bg-emerald-50', 'text-emerald-600');
  setTimeout(() => {
    saveBtn.classList.remove('bg-emerald-50', 'text-emerald-600');
  }, 350);
}

/**
 * Berpindah tab aktif
 */
function switchTab(id) {
  if (id === activeTabId) return;
  const current = tabs.find((t) => t.id === activeTabId);
  if (current) {
    current.content = editor.value;
  }
  const target = tabs.find((t) => t.id === id);
  if (!target) return;

  activeTabId = id;
  isApplyingHistory = true;
  editor.value = target.content;
  isApplyingHistory = false;

  renderTabs();
  renderFileTree();
  updateLineNumbers();
  updateHistoryButtons();
}

/**
 * Menutup tab
 */
function closeTab(id) {
  if (tabs.length <= 1) return;
  const idx = tabs.findIndex((t) => t.id === id);
  if (idx === -1) return;

  tabs.splice(idx, 1);
  if (activeTabId === id) {
    const nextTab = tabs[Math.max(0, idx - 1)];
    activeTabId = nextTab.id;
    isApplyingHistory = true;
    editor.value = nextTab.content;
    isApplyingHistory = false;
  }

  renderTabs();
  renderFileTree();
  updateLineNumbers();
  updateHistoryButtons();
}

/**
 * Membuka file dari File Explorer ke dalam tab
 */
function openFileInTab(path) {
  const existing = tabs.find((t) => t.path === path);
  if (existing) {
    switchTab(existing.id);
    return;
  }

  const current = tabs.find((t) => t.id === activeTabId);
  if (current) {
    current.content = editor.value;
  }

  const name = path.split('/').pop();
  const content = projectFiles[path] ?? '';
  tabCounter++;
  const newTab = {
    id: tabCounter,
    name,
    path,
    content,
    savedContent: content,
    history: [content],
    historyIndex: 0,
  };
  tabs.push(newTab);
  activeTabId = newTab.id;

  isApplyingHistory = true;
  editor.value = content;
  isApplyingHistory = false;

  renderTabs();
  renderFileTree();
  updateLineNumbers();
  updateHistoryButtons();
}

/**
 * Render daftar floating tab di atas
 */
function renderTabs() {
  tabList.innerHTML = '';
  tabs.forEach((tab) => {
    const isActive = tab.id === activeTabId;
    const isDirty = tab.content !== tab.savedContent;

    const tabEl = document.createElement('div');
    tabEl.className = `flex-none flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-sans cursor-pointer transition select-none ${
      isActive
        ? 'bg-blue-50 dark:bg-blue-500/20 text-blue-700 dark:text-blue-300 font-semibold border border-blue-200/80 dark:border-blue-500/40'
        : 'text-slate-600 dark:text-[#909dab] font-medium hover:bg-slate-100 dark:hover:bg-[#373e47] border border-transparent'
    }`;

    const nameSpan = document.createElement('span');
    nameSpan.textContent = isDirty ? `${tab.name} *` : tab.name;
    nameSpan.addEventListener('click', () => switchTab(tab.id));

    const closeBtn = document.createElement('button');
    closeBtn.type = 'button';
    closeBtn.innerHTML = '&times;';
    closeBtn.className = `w-4 h-4 rounded-full flex items-center justify-center text-sm leading-none hover:bg-slate-200/70 ${
      isActive ? 'text-blue-600 dark:text-blue-300' : 'text-slate-400 dark:text-[#636e7b]'
    }`;
    closeBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      closeTab(tab.id);
    });

    tabEl.appendChild(nameSpan);
    if (tabs.length > 1) {
      tabEl.appendChild(closeBtn);
    }
    tabList.appendChild(tabEl);
  });
}

/**
 * Pemetaan ekstensi file ke nama bahasa Highlight.js
 */
function escapeHtml(str) {
  return str
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

function getHighlightLanguage(filePath) {
  if (!filePath) return 'plaintext';
  const name = filePath.split('/').pop().toLowerCase();
  const idx = name.lastIndexOf('.');
  const ext = idx >= 0 ? name.slice(idx + 1) : name;
  const map = {
    kt: 'kotlin',
    kts: 'kotlin',
    gradle: 'kotlin',
    java: 'java',
    dart: 'dart',
    xml: 'xml',
    html: 'xml',
    htm: 'xml',
    svg: 'xml',
    yml: 'yaml',
    yaml: 'yaml',
    toml: 'ini',
    properties: 'ini',
    ini: 'ini',
    pro: 'ini',
    gitignore: 'ini',
    json: 'json',
    rs: 'rust',
    js: 'javascript',
    mjs: 'javascript',
    ts: 'typescript',
    css: 'css',
    md: 'markdown',
    sh: 'bash',
    gradlew: 'bash',
    sql: 'sql',
    py: 'python',
  };
  return map[ext] || 'plaintext';
}

function updateSyntaxHighlight() {
  if (!highlightLayer) return;
  const current = tabs.find((t) => t.id === activeTabId);
  const path = current ? current.path : '';
  const raw = editor.value;
  let rendered;

  if (window.hljs && typeof window.hljs.highlight === 'function') {
    const lang = getHighlightLanguage(path);
    try {
      if (lang !== 'plaintext' && window.hljs.getLanguage(lang)) {
        rendered = window.hljs.highlight(raw, { language: lang, ignoreIllegals: true }).value;
      } else {
        rendered = escapeHtml(raw);
      }
    } catch (_) {
      rendered = escapeHtml(raw);
    }
  } else {
    rendered = escapeHtml(raw);
  }

  // Pastikan baris kosong paling akhir ikut terhitung tingginya di <pre>
  if (raw.endsWith('\n') || raw.length === 0) {
    rendered += ' ';
  }
  highlightLayer.innerHTML = rendered;
}

/**
 * Memperbarui nomor baris dan ukuran textarea
 */
function updateLineNumbers() {
  try {
    const current = tabs.find((t) => t.id === activeTabId);
    if (current) {
      const wasDirty = current.content !== current.savedContent;
      current.content = editor.value;
      pushHistory(current, editor.value);
      const isDirty = current.content !== current.savedContent;
      if (wasDirty !== isDirty) {
        renderTabs();
      }
    }

    const linesCount = editor.value.split('\n').length;
    const numbers = [];
    for (let i = 1; i <= linesCount; i++) {
      numbers.push(i);
    }
    lineNumbers.textContent = numbers.join('\n');
    updateSyntaxHighlight();
    autoResize();
  } catch (err) {
    console.error('Gagal memperbarui nomor baris:', err);
  }
}

/**
 * Menangani tombol Tab (sisipkan 2 spasi), Shift+Tab, dan Ctrl/Cmd+S (simpan)
 */
function handleKeyDown(e) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
    e.preventDefault();
    saveActiveTab();
    return;
  }

  if (e.key === 'Tab') {
    e.preventDefault();

    const start = editor.selectionStart;
    const end = editor.selectionEnd;
    const value = editor.value;

    if (!e.shiftKey) {
      editor.value = value.substring(0, start) + '  ' + value.substring(end);
      editor.selectionStart = editor.selectionEnd = start + 2;
    } else {
      const lineStart = value.lastIndexOf('\n', start - 1) + 1;
      const linePrefix = value.substring(lineStart, start);

      if (linePrefix.startsWith('  ')) {
        editor.value = value.substring(0, lineStart) + value.substring(lineStart + 2);
        editor.selectionStart = editor.selectionEnd = Math.max(lineStart, start - 2);
      } else if (linePrefix.startsWith(' ')) {
        editor.value = value.substring(0, lineStart) + value.substring(lineStart + 1);
        editor.selectionStart = editor.selectionEnd = Math.max(lineStart, start - 1);
      }
    }

    updateLineNumbers();
  }
}

editor.addEventListener('input', updateLineNumbers);
editor.addEventListener('keydown', handleKeyDown);
newRootFileBtn.addEventListener('click', () => startCreateItem('', 'file'));
newRootFolderBtn.addEventListener('click', () => startCreateItem('', 'folder'));
saveBtn.addEventListener('click', saveActiveTab);

// Logika Floating Capsule Search
function toggleSearchCapsule(forceOpen) {
  isSearchOpen = typeof forceOpen === 'boolean' ? forceOpen : !isSearchOpen;
  if (isSearchOpen) {
    searchCapsule.classList.remove('opacity-0', 'translate-y-2', 'pointer-events-none');
    searchCapsule.classList.add('opacity-100', 'translate-y-0', 'pointer-events-auto');
    searchBtn.classList.add('bg-blue-50', 'text-blue-600');
    setTimeout(() => {
      searchInput.focus();
      searchInput.select();
    }, 50);
    runSearch(false);
  } else {
    searchCapsule.classList.add('opacity-0', 'translate-y-2', 'pointer-events-none');
    searchCapsule.classList.remove('opacity-100', 'translate-y-0', 'pointer-events-auto');
    searchBtn.classList.remove('bg-blue-50', 'text-blue-600');
  }
}

function runSearch(selectMatch = true) {
  const query = searchInput.value;
  searchMatches = [];
  currentMatchIndex = -1;

  if (!query) {
    searchCount.textContent = '';
    return;
  }

  const textLower = editor.value.toLowerCase();
  const queryLower = query.toLowerCase();
  let idx = 0;
  while ((idx = textLower.indexOf(queryLower, idx)) !== -1) {
    searchMatches.push(idx);
    idx += queryLower.length;
  }

  if (searchMatches.length === 0) {
    searchCount.textContent = '0/0';
    return;
  }

  currentMatchIndex = 0;
  searchCount.textContent = `${currentMatchIndex + 1}/${searchMatches.length}`;
  if (selectMatch) jumpToMatch(currentMatchIndex);
}

function jumpToMatch(index) {
  if (searchMatches.length === 0) return;
  const start = searchMatches[index];
  const end = start + searchInput.value.length;
  searchCount.textContent = `${index + 1}/${searchMatches.length}`;
  editor.focus();
  editor.setSelectionRange(start, end);
}

searchBtn.addEventListener('click', () => toggleSearchCapsule());
searchCloseBtn.addEventListener('click', () => toggleSearchCapsule(false));
searchInput.addEventListener('input', () => runSearch(false));
searchInput.addEventListener('keydown', (e) => {
  if (e.key === 'Enter') {
    e.preventDefault();
    if (e.shiftKey) {
      searchPrevBtn.click();
    } else {
      searchNextBtn.click();
    }
  } else if (e.key === 'Escape') {
    e.preventDefault();
    toggleSearchCapsule(false);
  }
});

searchPrevBtn.addEventListener('click', () => {
  if (searchMatches.length === 0) return;
  currentMatchIndex = (currentMatchIndex - 1 + searchMatches.length) % searchMatches.length;
  jumpToMatch(currentMatchIndex);
});

searchNextBtn.addEventListener('click', () => {
  if (searchMatches.length === 0) return;
  currentMatchIndex = (currentMatchIndex + 1) % searchMatches.length;
  jumpToMatch(currentMatchIndex);
});

// Logika tombol panah kiri (←) dan kanan (→) untuk menggeser kursor
function moveCursor(direction) {
  const start = editor.selectionStart;
  const end = editor.selectionEnd;
  const len = editor.value.length;

  let nextPos;
  if (start !== end) {
    nextPos = direction < 0 ? start : end;
  } else {
    nextPos = Math.max(0, Math.min(len, start + direction));
  }

  editor.focus();
  editor.setSelectionRange(nextPos, nextPos);
}

moveLeftBtn.addEventListener('click', () => moveCursor(-1));
moveRightBtn.addEventListener('click', () => moveCursor(1));

// Logika tombol Paste: sekali ketuk otomatis Select All lalu langsung ganti dengan isi clipboard
pasteBtn.addEventListener('click', async () => {
  editor.focus();
  editor.select();

  let replaced = false;

  if (navigator.clipboard && typeof navigator.clipboard.readText === 'function') {
    try {
      const text = await navigator.clipboard.readText();
      if (typeof text === 'string' && text.length > 0) {
        editor.value = text;
        editor.setSelectionRange(text.length, text.length);
        updateLineNumbers();
        replaced = true;
      }
    } catch (err) {
      console.warn('Clipboard API diblokir atau gagal, mencoba fallback:', err);
    }
  }

  if (!replaced) {
    try {
      const ok = document.execCommand('paste');
      if (ok) {
        updateLineNumbers();
        replaced = true;
      }
    } catch (err) {
      console.warn('Fallback execCommand paste gagal:', err);
    }
  }

  if (replaced) {
    pasteBtn.classList.add('bg-emerald-50', 'text-emerald-600');
    setTimeout(() => {
      pasteBtn.classList.remove('bg-emerald-50', 'text-emerald-600');
    }, 350);
  } else {
    pasteBtn.classList.add('bg-amber-50', 'text-amber-600');
    setTimeout(() => {
      pasteBtn.classList.remove('bg-amber-50', 'text-amber-600');
    }, 350);
  }
});

// Logika tombol Undo
undoBtn.addEventListener('click', () => {
  const tab = tabs.find((t) => t.id === activeTabId);
  if (!tab || tab.historyIndex <= 0) return;
  isApplyingHistory = true;
  tab.historyIndex--;
  editor.value = tab.history[tab.historyIndex];
  updateLineNumbers();
  updateHistoryButtons();
  isApplyingHistory = false;
});

// Logika tombol Redo
redoBtn.addEventListener('click', () => {
  const tab = tabs.find((t) => t.id === activeTabId);
  if (!tab || tab.historyIndex >= tab.history.length - 1) return;
  isApplyingHistory = true;
  tab.historyIndex++;
  editor.value = tab.history[tab.historyIndex];
  updateLineNumbers();
  updateHistoryButtons();
  isApplyingHistory = false;
});

// Logika tombol Close (×) pada toolbar bawah
closeTabToolbarBtn.addEventListener('click', () => {
  closeTab(activeTabId);
});

menuBtn.addEventListener('click', () => {
  isExplorerOpen = !isExplorerOpen;
  if (isExplorerOpen) {
    fileExplorer.classList.remove('-translate-x-[calc(100%+1.5rem)]', 'opacity-0', 'pointer-events-none');
    fileExplorer.classList.add('translate-x-0', 'opacity-100', 'pointer-events-auto');
    menuBtn.classList.add('bg-slate-100', 'text-blue-600');
    menuBtn.textContent = '×';
  } else {
    fileExplorer.classList.add('-translate-x-[calc(100%+1.5rem)]', 'opacity-0', 'pointer-events-none');
    fileExplorer.classList.remove('translate-x-0', 'opacity-100', 'pointer-events-auto');
    menuBtn.classList.remove('bg-slate-100', 'text-blue-600');
    menuBtn.textContent = '=';
  }
});
window.addEventListener('resize', autoResize);

window.addEventListener('load', () => {
  editor.value = initialContent;
  renderTabs();
  renderFileTree();
  updateLineNumbers();
  updateHistoryButtons();
});

// Dark Mode Toggle + Sinkronisasi Tema Highlight.js
const THEME_STORAGE_KEY = 'ide_theme_v1';
const themeToggleBtn = document.getElementById('theme-toggle-btn');
const themeIconMoon = document.getElementById('theme-icon-moon');
const themeIconSun = document.getElementById('theme-icon-sun');
const hljsThemeLink = document.getElementById('hljs-theme');

function applyTheme(isDark) {
  document.documentElement.classList.toggle('dark', isDark);
  if (hljsThemeLink) {
    hljsThemeLink.href = isDark
      ? 'https://cdnjs.cloudflare.com/ajax/libs/highlight.js/11.11.1/styles/github-dark-dimmed.min.css'
      : 'https://cdnjs.cloudflare.com/ajax/libs/highlight.js/11.11.1/styles/github.min.css';
  }
  if (themeIconMoon && themeIconSun) {
    themeIconMoon.classList.toggle('hidden', isDark);
    themeIconSun.classList.toggle('hidden', !isDark);
  }
  localStorage.setItem(THEME_STORAGE_KEY, isDark ? 'dark' : 'light');
}

if (themeToggleBtn) {
  themeToggleBtn.addEventListener('click', () => {
    const isDarkNow = document.documentElement.classList.contains('dark');
    applyTheme(!isDarkNow);
  });
}

applyTheme(localStorage.getItem(THEME_STORAGE_KEY) === 'dark');

// Floating Project Picker (2 Langkah: Pilih Template -> Konfigurasi Project)
const projectPicker = document.getElementById('project-picker');
const pickerStepHome = document.getElementById('picker-step-home');
const pickerStepOpen = document.getElementById('picker-step-open');
const pickerStepTemplates = document.getElementById('picker-step-templates');
const pickerStepConfig = document.getElementById('picker-step-config');
const homeNewProjectBtn = document.getElementById('home-new-project-btn');
const homeOpenProjectBtn = document.getElementById('home-open-project-btn');
const homeProjectCount = document.getElementById('home-project-count');
const openBackBtn = document.getElementById('open-back-btn');
const openProjectList = document.getElementById('open-project-list');
const tplBackBtn = document.getElementById('tpl-back-btn');
const pickKotlinBtn = document.getElementById('pick-kotlin-btn');
const pickFlutterBtn = document.getElementById('pick-flutter-btn');
const pickRustBtn = document.getElementById('pick-rust-btn');
const pickWebBtn = document.getElementById('pick-web-btn');
const pickWebviewIdeBtn = document.getElementById('pick-webviewide-btn');
const cfgBackBtn = document.getElementById('cfg-back-btn');
const cfgTitle = document.getElementById('cfg-title');
const cfgAppNameInput = document.getElementById('cfg-app-name');
const cfgPackageInput = document.getElementById('cfg-package-name');
const cfgLocationInput = document.getElementById('cfg-project-location');
const cfgPickLocationBtn = document.getElementById('cfg-pick-location-btn');
const cfgLocationFallbackInput = document.getElementById('cfg-location-fallback-input');
const cfgBranchInput = document.getElementById('cfg-branch-name');
const cfgMinSdkSelect = document.getElementById('cfg-min-sdk');
const cfgError = document.getElementById('cfg-error');
const cfgOpenSavedBtn = document.getElementById('cfg-open-saved-btn');
const cfgApplyBtn = document.getElementById('cfg-apply-btn');
const projectNameLabel = document.getElementById('project-name-label');
const projectBadgeBtn = document.getElementById('project-badge-btn');

const TEMPLATE_DEFAULTS = {
  kotlin: { appName: 'MyAndroidApp', packageName: 'com.example.app', location: 'projects/umum', branch: 'main' },
  flutter: { appName: 'MyFlutterApp', packageName: 'com.example.my_flutter_app', location: 'projects/flutter', branch: 'flutter' },
  rust: { appName: 'MyRustApp', packageName: 'com.example.rustapp', location: 'projects/rust', branch: 'rust' },
  web: { appName: 'MyWebApp', packageName: 'com.example.webapp', location: 'projects/web', branch: 'web' },
  webviewide: { appName: 'CloudIDE', packageName: 'com.afif.cloudide', location: 'projects/webviewide', branch: 'webviewide' },
};

let pendingTemplateType = null;

const TEMPLATE_ICONS = {
  kotlin: { src: 'icons/kotlin.png', cls: 'w-7 h-7 object-contain' },
  flutter: { src: 'icons/flutter.svg', cls: 'w-7 h-7 object-contain' },
  rust: { src: 'icons/rust.svg', cls: 'w-7 h-7 object-contain dark:invert' },
  web: { src: 'icons/html5.png', cls: 'w-7 h-7 object-contain' },
  webviewide: { src: 'icons/html5.png', cls: 'w-7 h-7 object-contain' },
};

function migrateLegacyProjectsIfNeeded() {
  if (localStorage.getItem(PROJECTS_LIST_KEY) !== null) {
    return loadProjectsList();
  }
  const migrated = [];
  for (const type of ['kotlin', 'flutter', 'rust', 'web', 'webviewide']) {
    const tpl = PROJECT_TEMPLATES[type];
    if (!tpl) continue;
    try {
      let raw = localStorage.getItem(tpl.storageKey);
      if (!raw && tpl.legacyStorageKey) raw = localStorage.getItem(tpl.legacyStorageKey);
      if (!raw) continue;
      const parsed = JSON.parse(raw);
      if (!parsed || !parsed.files || typeof parsed.files !== 'object') continue;
      const def = TEMPLATE_DEFAULTS[type];
      const meta = (parsed.meta && typeof parsed.meta === 'object') ? parsed.meta : {};
      migrated.push({
        id: `migrated_${type}`,
        type,
        appName: meta.appName || def.appName,
        packageName: meta.packageName || def.packageName,
        location: meta.location || def.location,
        minSdk: String(meta.minSdk || '30'),
        branch: tpl.branch,
        updatedAt: Date.now(),
        files: parsed.files,
        folders: Array.isArray(parsed.folders) ? parsed.folders : Array.from(tpl.folders),
      });
    } catch {
      // Lewati entry lama yang rusak
    }
  }
  saveProjectsList(migrated);
  return migrated;
}

function updateHomeProjectCount() {
  const list = migrateLegacyProjectsIfNeeded();
  if (homeProjectCount) homeProjectCount.textContent = String(list.length);
}

function formatShortDate(ts) {
  if (!ts) return '';
  const d = new Date(ts);
  const pad = (n) => String(n).padStart(2, '0');
  return `${pad(d.getDate())}/${pad(d.getMonth() + 1)} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function openSavedProjectById(projectId) {
  const list = loadProjectsList();
  const entry = list.find((p) => p.id === projectId);
  if (!entry) return;
  const tpl = PROJECT_TEMPLATES[entry.type];
  if (!tpl) return;

  activeProjectId = entry.id;
  activeProjectType = entry.type;
  activeProjectMeta = {
    appName: entry.appName || tpl.label,
    packageName: entry.packageName || '',
    location: entry.location || '',
    branch: entry.branch || tpl.branch,
    minSdk: String(entry.minSdk || '30'),
  };

  Object.keys(projectFiles).forEach((k) => delete projectFiles[k]);
  Object.assign(projectFiles, entry.files || tpl.files);

  projectFolders.clear();
  (Array.isArray(entry.folders) ? entry.folders : Array.from(tpl.folders)).forEach((f) => projectFolders.add(f));

  expandedFolders.clear();
  tpl.expandedFolders.forEach((f) => {
    if (projectFolders.has(f)) expandedFolders.add(f);
  });
  if (expandedFolders.size === 0) {
    Array.from(projectFolders).slice(0, 4).forEach((f) => expandedFolders.add(f));
  }

  saveProjectState();
  finalizeProjectOpen(entry.type, activeProjectMeta);
  fsLoadDirHandle(entry.id).then((h) => { activeDirHandle = h; });
}

function renderSavedProjectsList() {
  if (!openProjectList) return;
  const list = migrateLegacyProjectsIfNeeded().slice().sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
  openProjectList.innerHTML = '';

  if (list.length === 0) {
    openProjectList.innerHTML = '<div class="text-center py-6 px-3 text-xs text-slate-500 dark:text-[#768390]">Belum ada projek tersimpan. Pilih <b>Buat Projek</b> dulu.</div>';
    return;
  }

  for (const proj of list) {
    const tpl = PROJECT_TEMPLATES[proj.type] || PROJECT_TEMPLATES.kotlin;
    const icon = TEMPLATE_ICONS[proj.type] || TEMPLATE_ICONS.kotlin;
    const row = document.createElement('div');
    row.className = 'flex items-center gap-2 px-2.5 py-1.5 rounded-xl border border-slate-200 dark:border-[#444c56] bg-slate-50 dark:bg-[#22272e] hover:border-blue-400 dark:hover:border-blue-500/60 transition-colors';

    const openBtn = document.createElement('button');
    openBtn.type = 'button';
    openBtn.className = 'flex items-center gap-2.5 flex-1 min-w-0 text-left';
    openBtn.innerHTML = `
      <img src="${icon.src}" alt="${tpl.badge}" class="${icon.cls} flex-none" />
      <span class="min-w-0 flex-1">
        <span class="block text-xs font-bold text-slate-800 dark:text-[#cdd9e5] truncate"></span>
        <span class="block text-[10px] font-mono text-slate-500 dark:text-[#909dab] truncate"></span>
        <span class="block text-[10px] text-slate-400 dark:text-[#768390] truncate"></span>
      </span>
    `;
    const spans = openBtn.querySelectorAll('span span');
    spans[0].textContent = proj.appName || tpl.label;
    spans[1].textContent = proj.packageName || '-';
    spans[2].textContent = `${tpl.badge} · API ${proj.minSdk || '30'} · ${formatShortDate(proj.updatedAt)}`;
    openBtn.addEventListener('click', () => openSavedProjectById(proj.id));

    const delBtn = document.createElement('button');
    delBtn.type = 'button';
    delBtn.title = 'Hapus Projek';
    delBtn.textContent = 'Hapus';
    delBtn.className = 'flex-none px-2 py-1 rounded-lg text-[10px] font-medium text-rose-600 dark:text-rose-400 hover:bg-rose-50 dark:hover:bg-rose-500/15 transition-colors';
    let armTimer = null;
    delBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      if (delBtn.dataset.armed === '1') {
        clearTimeout(armTimer);
        const next = loadProjectsList().filter((item) => item.id !== proj.id);
        saveProjectsList(next);
        if (activeProjectId === proj.id) activeProjectId = null;
        updateHomeProjectCount();
        renderSavedProjectsList();
        return;
      }
      delBtn.dataset.armed = '1';
      delBtn.textContent = 'Yakin?';
      delBtn.classList.add('font-semibold');
      armTimer = setTimeout(() => {
        delBtn.dataset.armed = '0';
        delBtn.textContent = 'Hapus';
        delBtn.classList.remove('font-semibold');
      }, 3000);
    });

    row.appendChild(openBtn);
    row.appendChild(delBtn);
    openProjectList.appendChild(row);
  }
}

function showPickerStep(step) {
  if (pickerStepHome) pickerStepHome.classList.toggle('hidden', step !== 'home');
  if (pickerStepOpen) pickerStepOpen.classList.toggle('hidden', step !== 'open');
  if (pickerStepTemplates) pickerStepTemplates.classList.toggle('hidden', step !== 'templates');
  if (pickerStepConfig) pickerStepConfig.classList.toggle('hidden', step !== 'config');
  if (step === 'home') updateHomeProjectCount();
  if (step === 'open') renderSavedProjectsList();
  if (step !== 'config' && cfgError) {
    cfgError.textContent = '';
    cfgError.classList.add('hidden');
  }
}

function openProjectPicker() {
  showPickerStep('home');
  if (projectPicker) projectPicker.classList.remove('hidden');
}

function closeProjectPicker() {
  if (projectPicker) projectPicker.classList.add('hidden');
}

function hasSavedTemplate(type) {
  const tpl = PROJECT_TEMPLATES[type];
  if (!tpl) return null;
  try {
    let raw = localStorage.getItem(tpl.storageKey);
    if (!raw && tpl.legacyStorageKey) raw = localStorage.getItem(tpl.legacyStorageKey);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

function openTemplateConfig(type) {
  const tpl = PROJECT_TEMPLATES[type];
  if (!tpl) return;
  pendingTemplateType = type;

  const def = TEMPLATE_DEFAULTS[type] || { appName: tpl.label, packageName: 'com.example.app', location: 'projects/app' };
  const saved = hasSavedTemplate(type);
  const meta = (saved && saved.meta) ? saved.meta : {};

  if (cfgTitle) cfgTitle.textContent = `Konfigurasi ${tpl.badge}`;
  if (cfgAppNameInput) cfgAppNameInput.value = meta.appName || def.appName;
  if (cfgPackageInput) cfgPackageInput.value = meta.packageName || def.packageName;
  if (cfgLocationInput) {
    cfgLocationInput.value = meta.location || def.location;
  }
  if (cfgBranchInput) cfgBranchInput.value = meta.branch || def.branch || tpl.branch;
  if (cfgMinSdkSelect) cfgMinSdkSelect.value = String(meta.minSdk || '30');
  if (cfgError) {
    cfgError.textContent = '';
    cfgError.classList.add('hidden');
  }
  if (cfgOpenSavedBtn && cfgApplyBtn) {
    cfgOpenSavedBtn.classList.add('hidden');
    cfgApplyBtn.textContent = 'Buat Project';
  }
  showPickerStep('config');
}

function toJniPackageSegment(pkg) {
  return pkg.replace(/_/g, '_1').replace(/\./g, '_');
}

function buildCustomizedTemplate(type, config) {
  const tpl = PROJECT_TEMPLATES[type];
  const def = TEMPLATE_DEFAULTS[type];
  const oldPkg = def.packageName;
  const oldPkgPath = oldPkg.replace(/\./g, '/');
  const newPkg = config.packageName;
  const newPkgPath = newPkg.replace(/\./g, '/');
  const oldName = def.appName;
  const newName = config.appName;
  const minSdk = String(config.minSdk || '30');

  const nextFiles = {};
  for (const [rawPath, rawContent] of Object.entries(tpl.files)) {
    let nextPath = rawPath;
    if (oldPkg !== newPkg && nextPath.includes(`/kotlin/${oldPkgPath}`)) {
      nextPath = nextPath.replace(`/kotlin/${oldPkgPath}`, `/kotlin/${newPkgPath}`);
    }

    let content = rawContent;
    if (oldPkg !== newPkg) {
      content = content.split(oldPkg).join(newPkg);
      if (type === 'rust' && nextPath === 'src/lib.rs') {
        content = content.replace(
          `Java_${toJniPackageSegment(oldPkg)}_MainActivity_greetingFromRust`,
          `Java_${toJniPackageSegment(newPkg)}_MainActivity_greetingFromRust`
        );
      }
    }

    if (oldName !== newName) {
      if (nextPath.endsWith('strings.xml')) {
        content = content.replace(`<string name="app_name">${oldName}</string>`, `<string name="app_name">${newName}</string>`);
      } else if (nextPath.endsWith('AndroidManifest.xml')) {
        content = content.replace(`android:label="${oldName}"`, `android:label="${newName}"`);
      } else if (nextPath.endsWith('settings.gradle.kts')) {
        content = content.replace(`rootProject.name = "${oldName}"`, `rootProject.name = "${newName}"`);
      } else if (nextPath.endsWith('index.html')) {
        content = content.replace(`<title>${oldName}</title>`, `<title>${newName}</title>`);
      } else if (nextPath.endsWith('main.dart')) {
        content = content.replace(`title: '${oldName}'`, `title: '${newName}'`).replace(`Text('${oldName}')`, `Text('${newName}')`);
      } else if (type === 'rust' && nextPath.endsWith('MainActivity.kt')) {
        content = content.replace(`text = "${oldName}"`, `text = "${newName}"`);
      }
    }

    if (nextPath.endsWith('build.gradle.kts') || nextPath.endsWith('build.gradle')) {
      content = content.replace(/minSdk\s*=\s*\d+/, `minSdk = ${minSdk}`);
    }

    nextFiles[nextPath] = content;
  }

  const nextFolders = new Set();
  const nextExpanded = new Set();
  for (const f of tpl.folders) {
    let nf = f;
    if (oldPkg !== newPkg && nf.includes(`/kotlin/${oldPkgPath}`)) {
      nf = nf.replace(`/kotlin/${oldPkgPath}`, `/kotlin/${newPkgPath}`);
    } else if (oldPkg !== newPkg && oldPkgPath.startsWith(nf.split('/kotlin/')[1] || '__none__')) {
      continue;
    }
    nextFolders.add(nf);
  }
  for (const p of Object.keys(nextFiles)) {
    const parts = p.split('/');
    parts.pop();
    let acc = '';
    for (const part of parts) {
      acc = acc ? `${acc}/${part}` : part;
      nextFolders.add(acc);
    }
  }
  for (const f of tpl.expandedFolders) {
    const nf = (oldPkg !== newPkg && f.includes(`/kotlin/${oldPkgPath}`))
      ? f.replace(`/kotlin/${oldPkgPath}`, `/kotlin/${newPkgPath}`)
      : f;
    if (nextFolders.has(nf)) nextExpanded.add(nf);
  }

  return { files: nextFiles, folders: nextFolders, expandedFolders: nextExpanded };
}

function finalizeProjectOpen(type, customMeta) {
  const tpl = PROJECT_TEMPLATES[type];
  if (!tpl) return;

  if (projectNameLabel) {
    projectNameLabel.textContent = (customMeta && customMeta.appName) ? customMeta.appName : tpl.label;
    projectNameLabel.title = (customMeta && customMeta.location)
      ? `Lokasi: ${customMeta.location} | Paket: ${customMeta.packageName || ''} | Min SDK: API ${customMeta.minSdk || '30'}`
      : '';
  }
  if (projectBadgeBtn) projectBadgeBtn.textContent = tpl.badge;
  if (typeof syncWebPreviewButton === 'function') syncWebPreviewButton();

  const activeBranch = (customMeta && customMeta.branch) ? customMeta.branch : tpl.branch;
  if (typeof loadGhConfig === 'function' && typeof saveGhConfig === 'function') {
    const cfg = loadGhConfig();
    saveGhConfig({ ...cfg, branch: activeBranch });
    if (typeof ghBranchInput !== 'undefined' && ghBranchInput) {
      ghBranchInput.value = activeBranch;
    }
  }

  const entryPath = projectFiles[tpl.defaultPath] !== undefined
    ? tpl.defaultPath
    : (Object.keys(projectFiles).find((p) => p.endsWith('MainActivity.kt')) || Object.keys(projectFiles)[0] || tpl.defaultPath);
  const entryContent = projectFiles[entryPath] ?? '';

  tabCounter++;
  tabs = [
    {
      id: tabCounter,
      name: entryPath.split('/').pop(),
      path: entryPath,
      content: entryContent,
      savedContent: entryContent,
      history: [entryContent],
      historyIndex: 0,
    },
  ];
  activeTabId = tabCounter;

  isApplyingHistory = true;
  editor.value = entryContent;
  isApplyingHistory = false;

  renderTabs();
  renderFileTree();
  updateLineNumbers();
  updateHistoryButtons();
  closeProjectPicker();
}

function selectProjectType(type) {
  const tpl = PROJECT_TEMPLATES[type];
  if (!tpl) return;
  activeProjectType = type;

  Object.keys(projectFiles).forEach((k) => delete projectFiles[k]);
  Object.assign(projectFiles, tpl.files);

  projectFolders.clear();
  tpl.folders.forEach((f) => projectFolders.add(f));

  expandedFolders.clear();
  tpl.expandedFolders.forEach((f) => expandedFolders.add(f));

  loadProjectState();
  finalizeProjectOpen(type, activeProjectMeta);

}

async function applyNewProjectConfig() {
  const type = pendingTemplateType;
  const tpl = PROJECT_TEMPLATES[type];
  if (!tpl) return;

  const appName = (cfgAppNameInput ? cfgAppNameInput.value : '').trim();
  const packageName = (cfgPackageInput ? cfgPackageInput.value : '').trim();
  const location = (cfgLocationInput ? cfgLocationInput.value : '').trim() || TEMPLATE_DEFAULTS[type].location;
  const branch = (cfgBranchInput ? cfgBranchInput.value : '').trim() || TEMPLATE_DEFAULTS[type].branch || tpl.branch;
  const minSdk = (cfgMinSdkSelect ? cfgMinSdkSelect.value : '30').trim() || '30';

  if (!appName) {
    if (cfgError) {
      cfgError.textContent = 'Nama aplikasi tidak boleh kosong.';
      cfgError.classList.remove('hidden');
    }
    if (cfgAppNameInput) cfgAppNameInput.focus();
    return;
  }

  if (!/^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$/.test(packageName)) {
    if (cfgError) {
      cfgError.textContent = 'Nama paket tidak valid. Gunakan huruf kecil & titik, contoh: com.example.myapp';
      cfgError.classList.remove('hidden');
    }
    if (cfgPackageInput) cfgPackageInput.focus();
    return;
  }

  activeProjectType = type;
  const built = buildCustomizedTemplate(type, { appName, packageName, location, minSdk });

  Object.keys(projectFiles).forEach((k) => delete projectFiles[k]);
  Object.assign(projectFiles, built.files);

  projectFolders.clear();
  built.folders.forEach((f) => projectFolders.add(f));

  expandedFolders.clear();
  built.expandedFolders.forEach((f) => expandedFolders.add(f));

  activeProjectId = `proj_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
  activeProjectMeta = { appName, packageName, location, branch, minSdk };
  const list = migrateLegacyProjectsIfNeeded();
  list.push({
    id: activeProjectId,
    type,
    appName,
    packageName,
    location,
    minSdk,
    branch,
    updatedAt: Date.now(),
    files: { ...built.files },
    folders: Array.from(built.folders),
  });
  saveProjectsList(list);
  saveProjectState();

  try {
    if (typeof loadSyncCache === 'function' && typeof saveSyncCache === 'function' && typeof loadGhConfig === 'function') {
      const cfg = loadGhConfig();
      const cache = loadSyncCache();
      const repoKey = `${cfg.owner}/${cfg.repo}@${branch}`;
      if (cache && cache[repoKey]) {
        delete cache[repoKey];
        saveSyncCache(cache);
      }
    }
  } catch (err) {
    console.error('Gagal mereset sync cache:', err);
  }

  finalizeProjectOpen(type, activeProjectMeta);
  // Jika user memilih folder asli lewat Chrome showDirectoryPicker, langsung tulis semua file ke disk
  if (selectedDirHandle) {
    const targetHandle = selectedDirHandle;
    activeDirHandle = targetHandle;
    selectedDirHandle = null;
    try {
      const ok = await ensureDirPermission(targetHandle);
      if (ok) {
        const count = await writeAllFilesToDirHandle(targetHandle, built.files);
        await fsSaveDirHandle(activeProjectId, targetHandle);
        if (typeof showBuildPanel === 'function' && typeof setBuildStatus === 'function' && typeof appendBuildLog === 'function') {
          if (typeof buildLog !== 'undefined' && buildLog) buildLog.textContent = '';
          if (typeof buildArtifactLink !== 'undefined' && buildArtifactLink) buildArtifactLink.classList.add('hidden');
          if (typeof buildCopyErrorBtn !== 'undefined' && buildCopyErrorBtn) buildCopyErrorBtn.classList.add('hidden');
          showBuildPanel();
          setBuildStatus('success', `${count} file ditulis ke "${targetHandle.name}"`);
          appendBuildLog(`✓ Semua file & folder project "${appName}" langsung tersimpan di folder "${targetHandle.name}".`);
        }
      }
    } catch (err) {
      if (typeof showBuildPanel === 'function' && typeof setBuildStatus === 'function' && typeof appendBuildLog === 'function') {
        showBuildPanel();
        setBuildStatus('error', 'Gagal menulis ke folder');
        appendBuildLog(`✗ ${err.message}`);
      }
    }
  }
}

if (homeNewProjectBtn) homeNewProjectBtn.addEventListener('click', () => showPickerStep('templates'));
if (homeOpenProjectBtn) homeOpenProjectBtn.addEventListener('click', () => showPickerStep('open'));
if (openBackBtn) openBackBtn.addEventListener('click', () => showPickerStep('home'));
if (tplBackBtn) tplBackBtn.addEventListener('click', () => showPickerStep('home'));
if (pickKotlinBtn) pickKotlinBtn.addEventListener('click', () => openTemplateConfig('kotlin'));
if (pickFlutterBtn) pickFlutterBtn.addEventListener('click', () => openTemplateConfig('flutter'));
if (pickRustBtn) pickRustBtn.addEventListener('click', () => openTemplateConfig('rust'));
if (pickWebBtn) pickWebBtn.addEventListener('click', () => openTemplateConfig('web'));
if (pickWebviewIdeBtn) pickWebviewIdeBtn.addEventListener('click', () => openTemplateConfig('webviewide'));
if (cfgBackBtn) cfgBackBtn.addEventListener('click', () => showPickerStep('templates'));
updateHomeProjectCount();
if (cfgOpenSavedBtn) cfgOpenSavedBtn.addEventListener('click', () => {
  if (pendingTemplateType) selectProjectType(pendingTemplateType);
});
if (cfgApplyBtn) cfgApplyBtn.addEventListener('click', applyNewProjectConfig);
if (projectBadgeBtn) projectBadgeBtn.addEventListener('click', openProjectPicker);

// Reset template aktif ke file bawaan (2-tap konfirmasi inline, tanpa confirm())
const resetTemplateBtn = document.getElementById('reset-template-btn');
let resetConfirmTimer = null;

function restoreResetButtonLabel() {
  if (!resetTemplateBtn) return;
  resetTemplateBtn.textContent = 'Reset ke Template Bawaan';
  resetTemplateBtn.classList.remove('font-semibold');
  resetTemplateBtn.dataset.armed = '0';
  if (resetConfirmTimer) {
    clearTimeout(resetConfirmTimer);
    resetConfirmTimer = null;
  }
}

function resetCurrentTemplateToDefault() {
  const tpl = getCurrentTemplate();
  try {
    localStorage.removeItem(tpl.storageKey);
    if (tpl.legacyStorageKey) {
      localStorage.removeItem(tpl.legacyStorageKey);
    }
    if (typeof loadSyncCache === 'function' && typeof saveSyncCache === 'function' && typeof loadGhConfig === 'function') {
      const cfg = loadGhConfig();
      const cache = loadSyncCache();
      const repoKey = `${cfg.owner}/${cfg.repo}@${cfg.branch}`;
      if (cache && cache[repoKey]) {
        delete cache[repoKey];
        saveSyncCache(cache);
      }
    }
  } catch (err) {
    console.error('Gagal menghapus state lokal:', err);
  }

  Object.keys(projectFiles).forEach((k) => delete projectFiles[k]);
  Object.assign(projectFiles, tpl.files);

  projectFolders.clear();
  tpl.folders.forEach((f) => projectFolders.add(f));

  expandedFolders.clear();
  tpl.expandedFolders.forEach((f) => expandedFolders.add(f));

  saveProjectState();

  const entryPath = projectFiles[tpl.defaultPath] !== undefined
    ? tpl.defaultPath
    : (Object.keys(projectFiles)[0] || tpl.defaultPath);
  const entryContent = projectFiles[entryPath] ?? '';

  tabCounter++;
  tabs = [
    {
      id: tabCounter,
      name: entryPath.split('/').pop(),
      path: entryPath,
      content: entryContent,
      savedContent: entryContent,
      history: [entryContent],
      historyIndex: 0,
    },
  ];
  activeTabId = tabCounter;

  isApplyingHistory = true;
  editor.value = entryContent;
  isApplyingHistory = false;

  renderTabs();
  renderFileTree();
  updateLineNumbers();
  updateHistoryButtons();
  restoreResetButtonLabel();

  if (typeof closeGhModal === 'function') closeGhModal();
  if (typeof showBuildPanel === 'function' && typeof setBuildStatus === 'function' && typeof appendBuildLog === 'function') {
    if (typeof buildLog !== 'undefined' && buildLog) buildLog.textContent = '';
    if (typeof buildArtifactLink !== 'undefined' && buildArtifactLink) buildArtifactLink.classList.add('hidden');
    if (typeof buildCopyErrorBtn !== 'undefined' && buildCopyErrorBtn) buildCopyErrorBtn.classList.add('hidden');
    showBuildPanel();
    setBuildStatus('success', `Template ${tpl.badge} direset`);
    appendBuildLog(`✓ Semua file & folder "${tpl.badge}" sudah dikembalikan ke template bawaan.`);
  }
}

if (resetTemplateBtn) {
  resetTemplateBtn.addEventListener('click', () => {
    if (resetTemplateBtn.dataset.armed === '1') {
      resetCurrentTemplateToDefault();
      return;
    }
    resetTemplateBtn.dataset.armed = '1';
    resetTemplateBtn.textContent = 'Tap lagi untuk reset';
    resetTemplateBtn.classList.add('font-semibold');
    resetConfirmTimer = setTimeout(restoreResetButtonLabel, 3500);
  });
}

// Live Preview khusus template Web (inline HTML/CSS/JS ke iframe srcdoc)
const webPreviewBtn = document.getElementById('web-preview-btn');
const webPreviewModal = document.getElementById('web-preview-modal');
const webPreviewIframe = document.getElementById('web-preview-iframe');
const webPreviewRefreshBtn = document.getElementById('web-preview-refresh-btn');
const webPreviewCloseBtn = document.getElementById('web-preview-close-btn');

function syncWebPreviewButton() {
  if (!webPreviewBtn) return;
  if (activeProjectType === 'web' || activeProjectType === 'webviewide') {
    webPreviewBtn.classList.remove('hidden');
    webPreviewBtn.classList.add('flex');
  } else {
    webPreviewBtn.classList.add('hidden');
    webPreviewBtn.classList.remove('flex');
    if (webPreviewModal) webPreviewModal.classList.add('hidden');
  }
}

function buildWebPreviewSrcdoc() {
  const baseDir = 'app/src/main/assets/www/';
  const active = tabs.find((t) => t.id === activeTabId);
  if (active) {
    projectFiles[active.path] = editor.value;
  }

  let entryPath = baseDir + 'index.html';
  if (projectFiles[entryPath] === undefined) {
    entryPath = Object.keys(projectFiles).find((p) => p.startsWith(baseDir) && /\.html?$/i.test(p))
      || Object.keys(projectFiles).find((p) => /\.html?$/i.test(p));
  }
  if (!entryPath || projectFiles[entryPath] === undefined) {
    return '<!DOCTYPE html><html><body style="font-family:system-ui;padding:24px;color:#334155"><h3>File index.html tidak ditemukan</h3><p>Pastikan ada file HTML di <code>app/src/main/assets/www/</code>.</p></body></html>';
  }

  const folder = entryPath.includes('/') ? entryPath.slice(0, entryPath.lastIndexOf('/') + 1) : '';
  const resolveAsset = (rawPath) => {
    const clean = rawPath.split('?')[0].split('#')[0].replace(/^\.\//, '').replace(/^\//, '');
    return projectFiles[folder + clean] ?? projectFiles[baseDir + clean] ?? projectFiles[clean];
  };

  let html = projectFiles[entryPath];

  // Inline local stylesheet (mendukung urutan atribut rel/href bebas)
  html = html.replace(/<link\s+([^>]+)>/gi, (match, attrs) => {
    const relMatch = attrs.match(/\brel\s*=\s*["']([^"']+)["']/i);
    const hrefMatch = attrs.match(/\bhref\s*=\s*["']([^"']+)["']/i);
    if (!relMatch || !hrefMatch) return match;
    if (!relMatch[1].toLowerCase().includes('stylesheet')) return match;
    const href = hrefMatch[1].trim();
    if (/^(https?:)?\/\//i.test(href) || href.startsWith('data:')) return match;
    const css = resolveAsset(href);
    return css !== undefined ? `<style>\n${css}\n</style>` : match;
  });

  // Inline local script (mendukung atribut tambahan & spasi bebas)
  html = html.replace(/<script\s+([^>]*)>\s*<\/script>/gi, (match, attrs) => {
    const srcMatch = attrs.match(/\bsrc\s*=\s*["']([^"']+)["']/i);
    if (!srcMatch) return match;
    const src = srcMatch[1].trim();
    if (/^(https?:)?\/\//i.test(src) || src.startsWith('data:')) return match;
    const js = resolveAsset(src);
    if (js === undefined) return match;
    return `<script>\n${js.replace(/<\/script/gi, '<\\/script')}\n<\/script>`;
  });

  return html;
}

function openWebPreview() {
  if (!webPreviewModal || !webPreviewIframe) return;
  webPreviewIframe.srcdoc = buildWebPreviewSrcdoc();
  webPreviewModal.classList.remove('hidden');
}

function closeWebPreview() {
  if (!webPreviewModal || !webPreviewIframe) return;
  webPreviewModal.classList.add('hidden');
  webPreviewIframe.srcdoc = '';
}

if (webPreviewBtn) webPreviewBtn.addEventListener('click', openWebPreview);
if (webPreviewRefreshBtn) webPreviewRefreshBtn.addEventListener('click', () => {
  if (webPreviewIframe) webPreviewIframe.srcdoc = buildWebPreviewSrcdoc();
});
if (webPreviewCloseBtn) webPreviewCloseBtn.addEventListener('click', closeWebPreview);
if (webPreviewModal) {
  webPreviewModal.addEventListener('click', (e) => {
    if (e.target === webPreviewModal) closeWebPreview();
  });
}
syncWebPreviewButton();

// Folder Picker asli untuk Lokasi Project (showDirectoryPicker + fallback webkitdirectory)
let selectedDirHandle = null;

// File System Access API (Chrome/Edge/Brave): tulis langsung ke folder asli tanpa ZIP
let activeDirHandle = null;
const FS_IDB_NAME = 'ide_fs_handles_v1';
const FS_IDB_STORE = 'handles';

function openFsDb() {
  return new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') return reject(new Error('IndexedDB tidak tersedia'));
    const req = indexedDB.open(FS_IDB_NAME, 1);
    req.onupgradeneeded = () => {
      if (!req.result.objectStoreNames.contains(FS_IDB_STORE)) {
        req.result.createObjectStore(FS_IDB_STORE);
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

async function fsSaveDirHandle(projectId, handle) {
  if (!projectId || !handle || handle.isAndroidBridge) return;
  try {
    const db = await openFsDb();
    await new Promise((resolve, reject) => {
      const tx = db.transaction(FS_IDB_STORE, 'readwrite');
      tx.objectStore(FS_IDB_STORE).put(handle, projectId);
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error);
    });
  } catch (err) {
    console.warn('Gagal menyimpan handle folder:', err);
  }
}

async function fsLoadDirHandle(projectId) {
  if (!projectId) return null;
  try {
    const db = await openFsDb();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(FS_IDB_STORE, 'readonly');
      const req = tx.objectStore(FS_IDB_STORE).get(projectId);
      req.onsuccess = () => resolve(req.result || null);
      req.onerror = () => reject(req.error);
    });
  } catch {
    return null;
  }
}

async function ensureDirPermission(handle) {
  if (!handle) return false;
  if (handle.isAndroidBridge) {
    return Boolean(window.AndroidBridge && typeof window.AndroidBridge.hasFolderPermission === 'function' && window.AndroidBridge.hasFolderPermission());
  }
  try {
    const opts = { mode: 'readwrite' };
    if (typeof handle.queryPermission === 'function') {
      if ((await handle.queryPermission(opts)) === 'granted') return true;
    }
    if (typeof handle.requestPermission === 'function') {
      return (await handle.requestPermission(opts)) === 'granted';
    }
    return true;
  } catch {
    return false;
  }
}

async function writeSingleFileToHandle(dirHandle, relativePath, content) {
  if (dirHandle && dirHandle.isAndroidBridge) {
    if (window.AndroidBridge && typeof window.AndroidBridge.writeFile === 'function') {
      const ok = window.AndroidBridge.writeFile(relativePath, String(content ?? ''));
      if (!ok) {
        const detail = typeof window.AndroidBridge.getLastError === 'function' ? window.AndroidBridge.getLastError() : '';
        throw new Error(detail || `Gagal menulis ${relativePath}`);
      }
    }
    return;
  }
  const parts = relativePath.split('/').filter(Boolean);
  const fileName = parts.pop();
  if (!fileName) return;
  let current = dirHandle;
  for (const part of parts) {
    current = await current.getDirectoryHandle(part, { create: true });
  }
  const fileHandle = await current.getFileHandle(fileName, { create: true });
  const writable = await fileHandle.createWritable();
  await writable.write(content);
  await writable.close();
}

async function writeAllFilesToDirHandle(dirHandle, filesMap) {
  const entries = Object.entries(filesMap || {});
  let written = 0;
  for (const [relPath, content] of entries) {
    await writeSingleFileToHandle(dirHandle, relPath, content);
    written++;
  }
  return written;
}


function setPickedLocation(folderName) {
  if (!cfgLocationInput || !folderName) return;
  cfgLocationInput.value = folderName;
  cfgLocationInput.title = folderName;
  if (cfgError) {
    cfgError.textContent = '';
    cfgError.classList.add('hidden');
  }
}

window.__onAndroidFolderPicked = function(info) {
  if (!info || !info.name) {
    if (cfgError) {
      cfgError.textContent = 'Pemilihan folder dibatalkan atau gagal.';
      cfgError.classList.remove('hidden');
    }
    return;
  }
  selectedDirHandle = { isAndroidBridge: true, name: info.name, uri: info.uri || '' };
  activeDirHandle = selectedDirHandle;
  setPickedLocation(info.name);
};

// Jika berjalan di dalam WebView APK dengan bridge SAF, pulihkan info folder tersimpan
(function restoreAndroidBridgeFolder() {
  if (window.AndroidBridge && typeof window.AndroidBridge.getSavedFolderInfo === 'function') {
    try {
      const raw = window.AndroidBridge.getSavedFolderInfo();
      if (raw) {
        const info = JSON.parse(raw);
        if (info && info.name && info.uri) {
          activeDirHandle = { isAndroidBridge: true, name: info.name, uri: info.uri };
        }
      }
    } catch {}
  }
})();

if (cfgPickLocationBtn) {
  cfgPickLocationBtn.addEventListener('click', async () => {
    if (window.AndroidBridge && typeof window.AndroidBridge.pickFolder === 'function') {
      window.AndroidBridge.pickFolder();
      return;
    }
    if (typeof window.showDirectoryPicker === 'function') {
      try {
        const dirHandle = await window.showDirectoryPicker({ mode: 'readwrite' });
        if (dirHandle && dirHandle.name) {
          selectedDirHandle = dirHandle;
          setPickedLocation(dirHandle.name);
        }
        return;
      } catch (err) {
        if (err && err.name === 'AbortError') return;
        // Jika showDirectoryPicker gagal/diblokir di WebView/file://, lanjut ke fallback
      }
    }
    if (cfgLocationFallbackInput) {
      cfgLocationFallbackInput.value = '';
      cfgLocationFallbackInput.click();
    }
  });
}

if (cfgLocationFallbackInput) {
  cfgLocationFallbackInput.addEventListener('change', () => {
    const files = cfgLocationFallbackInput.files;
    if (!files || files.length === 0) {
      if (cfgError) {
        cfgError.textContent = 'Folder kosong tidak terbaca oleh browser/WebView (karena batas keamanan Android). Pilih folder yang berisi minimal 1 file atau ketik nama folder langsung.';
        cfgError.classList.remove('hidden');
      }
      return;
    }
    const rel = files[0].webkitRelativePath || '';
    const folderName = rel.includes('/') ? rel.split('/')[0] : (files[0].name || '');
    if (folderName) {
      setPickedLocation(folderName);
    } else if (cfgError) {
      cfgError.textContent = 'Nama folder tidak dikirim oleh WebView ini. Kamu bisa ketik langsung di kolom Lokasi Project.';
      cfgError.classList.remove('hidden');
    }
  });
}

// Sinkronkan file aktif ke folder asli di Chrome saat tombol Save ditekan
if (saveBtn) {
  saveBtn.addEventListener('click', async () => {
    if (!activeDirHandle) return;
    const active = tabs.find((t) => t.id === activeTabId);
    if (!active) return;
    try {
      const ok = await ensureDirPermission(activeDirHandle);
      if (!ok) return;
      await writeSingleFileToHandle(activeDirHandle, active.path, editor.value);
    } catch (err) {
      console.warn('Gagal sinkron ke folder lokal:', err);
    }
  });
}

