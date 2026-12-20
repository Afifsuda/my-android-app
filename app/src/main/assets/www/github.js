// Konfigurasi GitHub Actions (default langsung ke Afifsuda/my-android-app)
const GH_CONFIG_KEY = 'ide_github_config_v1';
const GH_SYNC_CACHE_KEY = 'ide_github_sync_cache_v1';
let lastBuildErrorText = '';
let buildPollTimer = null;
const buildDownloadApkBtn = document.getElementById('build-download-apk-btn');
let lastReleaseApk = null;
const RELEASE_FOLDER_MAP = { kotlin: 'Kotlin', flutter: 'Flutter', rust: 'Rust', web: 'Web', webviewide: 'Web' };

function loadSyncCache() {
  try {
    return JSON.parse(localStorage.getItem(GH_SYNC_CACHE_KEY) || '{}');
  } catch (_) {
    return {};
  }
}

function saveSyncCache(cache) {
  localStorage.setItem(GH_SYNC_CACHE_KEY, JSON.stringify(cache));
}

function simpleHash(str) {
  let h = 5381;
  for (let i = 0; i < str.length; i++) {
    h = ((h << 5) + h) ^ str.charCodeAt(i);
  }
  return (h >>> 0).toString(36) + ':' + str.length;
}

function loadGhConfig() {
  try {
    const saved = JSON.parse(localStorage.getItem(GH_CONFIG_KEY) || '{}');
    return {
      owner: saved.owner || 'Afifsuda',
      repo: saved.repo || 'my-android-app',
      branch: saved.branch || 'flutter',
      token: saved.token || '',
    };
  } catch (err) {
    return { owner: 'Afifsuda', repo: 'my-android-app', branch: 'flutter', token: '' };
  }
}

function saveGhConfig(cfg) {
  localStorage.setItem(GH_CONFIG_KEY, JSON.stringify(cfg));
}

function openGhModal() {
  const cfg = loadGhConfig();
  ghOwnerInput.value = cfg.owner;
  ghRepoInput.value = cfg.repo;
  ghBranchInput.value = cfg.branch;
  ghTokenInput.value = cfg.token;
  githubModal.classList.remove('hidden');
}

function closeGhModal() {
  githubModal.classList.add('hidden');
}

function showBuildPanel() {
  buildPanel.classList.remove('opacity-0', 'translate-y-3', 'pointer-events-none');
  buildPanel.classList.add('opacity-100', 'translate-y-0', 'pointer-events-auto');
}

function hideBuildPanel() {
  buildPanel.classList.add('opacity-0', 'translate-y-3', 'pointer-events-none');
  buildPanel.classList.remove('opacity-100', 'translate-y-0', 'pointer-events-auto');
}

function setBuildStatus(state, titleText) {
  buildTitle.textContent = titleText;
  buildStatusDot.className = 'w-2.5 h-2.5 rounded-full flex-none ' + (
    state === 'running' ? 'bg-amber-500 animate-pulse' :
    state === 'success' ? 'bg-emerald-500' :
    state === 'error' ? 'bg-rose-500' : 'bg-slate-400'
  );
}

function appendBuildLog(line) {
  buildLog.textContent += (buildLog.textContent ? '\n' : '') + line;
  buildLog.scrollTop = buildLog.scrollHeight;
}

function toBase64Utf8(str) {
  const bytes = new TextEncoder().encode(str);
  let binary = '';
  bytes.forEach((b) => { binary += String.fromCharCode(b); });
  return btoa(binary);
}

async function ghRequest(cfg, endpoint, options = {}) {
  const res = await fetch(`https://api.github.com${endpoint}`, {
    cache: 'no-store',
    ...options,
    headers: {
      Accept: 'application/vnd.github+json',
      Authorization: `Bearer ${cfg.token}`,
      'X-GitHub-Api-Version': '2022-11-28',
      ...(options.headers || {}),
    },
  });
  if (!res.ok) {
    const errText = await res.text().catch(() => '');
    throw new Error(`GitHub API ${res.status}: ${errText.slice(0, 220)}`);
  }
  return res.status === 204 ? null : res.json();
}

async function ensureBranchExists(cfg) {
  try {
    await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/${encodeURIComponent(cfg.branch)}`);
    return;
  } catch (err) {
    if (!String(err.message).includes('404')) throw err;
  }

  appendBuildLog(`Branch "${cfg.branch}" belum ada, membuat dari main...`);
  const baseRef = await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/git/ref/heads/main`);
  const baseSha = baseRef && baseRef.object ? baseRef.object.sha : null;
  if (!baseSha) {
    throw new Error('Gagal membaca SHA branch main untuk membuat branch baru.');
  }

  await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/git/refs`, {
    method: 'POST',
    body: JSON.stringify({
      ref: `refs/heads/${cfg.branch}`,
      sha: baseSha,
    }),
  });
  appendBuildLog(`✓ Branch "${cfg.branch}" berhasil dibuat dari main`);
}


const SKIP_DIR_NAMES = new Set(['.git', 'build', 'node_modules', 'target', '.dart_tool', '.gradle', '__pycache__', '.idea']);

async function readAllFilesFromDirHandle(dirHandle, prefix = '', outFiles = {}, outFolders = new Set()) {
  for await (const [name, handle] of dirHandle.entries()) {
    const relPath = prefix ? `${prefix}/${name}` : name;
    if (handle.kind === 'directory') {
      if (SKIP_DIR_NAMES.has(name)) continue;
      outFolders.add(relPath);
      await readAllFilesFromDirHandle(handle, relPath, outFiles, outFolders);
    } else if (handle.kind === 'file') {
      try {
        const file = await handle.getFile();
        if (file.size > 200000) continue;
        // Skip binary umum
        if (/\.(png|jpg|jpeg|gif|webp|ico|apk|aab|zip|tar|gz|so|jar|class|dex|ttf|otf|woff2?)$/i.test(name)) continue;
        outFiles[relPath] = await file.text();
      } catch (err) {
        console.warn('Lewati file tidak terbaca:', relPath, err);
      }
    }
  }
  return { files: outFiles, folders: outFolders };
}

async function pushAllFilesToGithub(cfg) {
  const entries = Object.entries(projectFiles);
  const cache = loadSyncCache();
  const repoKey = `${cfg.owner}/${cfg.repo}@${cfg.branch}`;
  const repoCache = cache[repoKey] || {};
  let uploadedCount = 0;
  let skippedCount = 0;

  for (const [filePath, content] of entries) {
    const contentHash = simpleHash(content);
    const cached = repoCache[filePath];

    // Lewati upload jika isi file belum berubah sejak sync terakhir
    if (cached && cached.hash === contentHash) {
      skippedCount++;
      continue;
    }

    let sha = cached && cached.sha;
    if (!sha) {
      try {
        const existing = await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/contents/${filePath}?ref=${encodeURIComponent(cfg.branch)}`);
        sha = existing && existing.sha;
      } catch (_) {
        sha = undefined;
      }
    }

    const res = await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/contents/${filePath}`, {
      method: 'PUT',
      body: JSON.stringify({
        message: `chore: sync ${filePath} from IDE`,
        content: toBase64Utf8(content),
        branch: cfg.branch,
        ...(sha ? { sha } : {}),
      }),
    });

    repoCache[filePath] = {
      hash: contentHash,
      sha: res && res.content ? res.content.sha : undefined,
    };
    uploadedCount++;
    appendBuildLog(`✓ Push: ${filePath}`);
  }

  cache[repoKey] = repoCache;
  saveSyncCache(cache);
  appendBuildLog(`📦 Sync selesai: ${uploadedCount} diubah, ${skippedCount} di-skip (cache)`);
}


function triggerApkDownload(apkInfo) {
  if (!apkInfo || !apkInfo.url) return;
  const subFolder = apkInfo.folder || 'Web';
  const fileName = apkInfo.fileName || 'app-release.apk';
  if (window.AndroidBridge && typeof window.AndroidBridge.downloadApkToFolder === 'function') {
    const ok = window.AndroidBridge.downloadApkToFolder(apkInfo.url, subFolder, fileName);
    if (ok) {
      appendBuildLog(`📥 Mengunduh otomatis ke Download/${subFolder}/${fileName}`);
      return;
    }
  }
  window.open(apkInfo.url, '_blank', 'noopener');
}

if (buildDownloadApkBtn) {
  buildDownloadApkBtn.addEventListener('click', () => {
    if (lastReleaseApk) triggerApkDownload(lastReleaseApk);
  });
}

async function fetchLatestReleaseApk(cfg, runNumber) {
  try {
    const rel = await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/releases/latest?_t=${Date.now()}`);
    const assets = Array.isArray(rel && rel.assets) ? rel.assets : [];
    const apk = assets.find((a) => a && typeof a.name === 'string' && a.name.toLowerCase().endsWith('.apk'));
    if (!apk || !apk.browser_download_url) return null;
    const type = (typeof activeProjectType === 'string' && activeProjectType) ? activeProjectType : 'web';
    const folder = RELEASE_FOLDER_MAP[type] || 'Web';
    const appBase = (typeof activeProjectMeta === 'object' && activeProjectMeta && activeProjectMeta.appName)
      ? activeProjectMeta.appName.replace(/[^a-zA-Z0-9_-]/g, '')
      : folder;
    const fileName = `${appBase || folder}-r${runNumber || rel.tag_name || 'latest'}.apk`;
    return { url: apk.browser_download_url, fileName, folder, tag: rel.tag_name || '' };
  } catch {
    return null;
  }
}

async function pollLatestWorkflowRun(cfg, previousRunId = null) {
  if (buildPollTimer) clearTimeout(buildPollTimer);
  let attempts = 0;

  const tick = async () => {
    attempts++;
    try {
      const data = await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=${encodeURIComponent(cfg.branch)}&per_page=1&_t=${Date.now()}`);
      const run = data.workflow_runs && data.workflow_runs[0];
      if (!run || (previousRunId && run.id === previousRunId)) {
        setBuildStatus('running', 'Menunggu run baru mulai...');
        if (attempts < 40) buildPollTimer = setTimeout(tick, 3500);
        return;
      }

      buildArtifactLink.href = `https://github.com/${cfg.owner}/${cfg.repo}/releases`;
      buildArtifactLink.classList.remove('hidden');

      const jobsData = await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/actions/runs/${run.id}/jobs`);
      const job = jobsData.jobs && jobsData.jobs[0];
      if (job && Array.isArray(job.steps)) {
        const stepLines = job.steps.map((s) => {
          const icon = s.conclusion === 'success' ? '✓' : s.conclusion === 'failure' ? '✗' : s.status === 'in_progress' ? '…' : '·';
          return `${icon} ${s.name} (${s.conclusion || s.status})`;
        });
        buildLog.textContent = `Run #${run.run_number} — ${cfg.owner}/${cfg.repo} (${cfg.branch})\n` + stepLines.join('\n');
      }

      if (run.status === 'completed') {
        if (run.conclusion === 'success') {
          setBuildStatus('success', 'Build APK Selesai!');
          appendBuildLog('\n🎉 Build sukses! Mencari file APK di Releases...');
          const apkInfo = await fetchLatestReleaseApk(cfg, run.run_number);
          if (apkInfo) {
            lastReleaseApk = apkInfo;
            if (buildDownloadApkBtn) buildDownloadApkBtn.classList.remove('hidden');
            triggerApkDownload(apkInfo);
          } else {
            appendBuildLog('ℹ️ Klik "Releases" untuk mengunduh APK manual.');
          }
        } else {
          setBuildStatus('error', `Build Gagal (${run.conclusion})`);
          lastBuildErrorText = `GitHub Actions ${cfg.owner}/${cfg.repo} Run #${run.run_number} gagal (${run.conclusion}):\n${buildLog.textContent}\nLink: ${run.html_url}`;
          buildCopyErrorBtn.classList.remove('hidden');
        }
        return;
      }

      setBuildStatus('running', `Build berjalan (${run.status})...`);
      if (attempts < 90) buildPollTimer = setTimeout(tick, 4000);
    } catch (err) {
      setBuildStatus('error', 'Gagal memantau build');
      lastBuildErrorText = err.message;
      appendBuildLog(`\n✗ ${err.message}`);
      buildCopyErrorBtn.classList.remove('hidden');
    }
  };

  tick();
}

async function startGithubBuild() {
  const cfg = loadGhConfig();
  if (!cfg.token) {
    openGhModal();
    return;
  }

  saveActiveTab();
  buildLog.textContent = '';
  lastBuildErrorText = '';
  buildArtifactLink.classList.add('hidden');
  if (buildDownloadApkBtn) buildDownloadApkBtn.classList.add('hidden');
  lastReleaseApk = null;
  buildCopyErrorBtn.classList.add('hidden');
  showBuildPanel();
  setBuildStatus('running', `Push ke ${cfg.owner}/${cfg.repo}...`);

  try {
    // Simpan state projek aktif (bukan template mentah) ke localStorage & folder asli sebelum push
    if (typeof saveProjectState === 'function') saveProjectState();
    if (typeof activeDirHandle !== 'undefined' && activeDirHandle && typeof ensureDirPermission === 'function') {
      const hasPerm = await ensureDirPermission(activeDirHandle);
      if (hasPerm) {
        // 1. Tulis file aktif / perubahan dari IDE ke folder asli di disk dulu agar editan terbaru tidak tertimpa
        if (typeof writeAllFilesToDirHandle === 'function') {
          const savedCount = await writeAllFilesToDirHandle(activeDirHandle, projectFiles);
          appendBuildLog(`💾 ${savedCount} file projek disimpan ke folder "${activeDirHandle.name}".`);
        }
        // 2. Baca ulang isi folder asli supaya file baru yang ditambahkan dari luar ikut tersinkron & di-push
        let disk;
        if (activeDirHandle.isAndroidBridge && window.AndroidBridge && typeof window.AndroidBridge.readFolderFiles === 'function') {
          const flatFiles = JSON.parse(window.AndroidBridge.readFolderFiles() || '{}');
          const folderSet = new Set();
          for (const relPath of Object.keys(flatFiles)) {
            const parts = relPath.split('/');
            parts.pop();
            let acc = '';
            for (const part of parts) {
              acc = acc ? `${acc}/${part}` : part;
              folderSet.add(acc);
            }
          }
          disk = { files: flatFiles, folders: Array.from(folderSet) };
        } else {
          disk = await readAllFilesFromDirHandle(activeDirHandle);
        }
        let addedFromDisk = 0;
        for (const [k, v] of Object.entries(disk.files)) {
          if (!(k in projectFiles)) {
            projectFiles[k] = v;
            addedFromDisk++;
          }
        }
        disk.folders.forEach((f) => projectFolders.add(f));
        if (addedFromDisk > 0) {
          if (typeof renderFileTree === 'function') renderFileTree();
          if (typeof saveProjectState === 'function') saveProjectState();
          appendBuildLog(`📂 ${addedFromDisk} file baru dari folder ikut disinkronkan.`);
        }
      }
    }

    await ensureBranchExists(cfg);
    await pushAllFilesToGithub(cfg);
    let previousRunId = null;
    try {
      const prevData = await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/actions/runs?branch=${encodeURIComponent(cfg.branch)}&per_page=1&_t=${Date.now()}`);
      previousRunId = prevData.workflow_runs && prevData.workflow_runs[0] ? prevData.workflow_runs[0].id : null;
    } catch (_) {
      previousRunId = null;
    }

    appendBuildLog('\n🚀 Memicu 1 workflow build (workflow_dispatch)...');
    setBuildStatus('running', 'Memicu workflow...');
    const workflowFile = 'build-apk.yml';
    const workflowPath = `.github/workflows/${workflowFile}`;

    // GitHub Actions mewajibkan file workflow ada di branch default (main) agar bisa dipicu via workflow_dispatch
    if (cfg.branch !== 'main' && projectFiles[workflowPath]) {
      try {
        await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/contents/${workflowPath}?ref=main`);
      } catch (e) {
        if (String(e.message || '').includes('404')) {
          appendBuildLog(`⚙ Mendaftarkan ${workflowPath} ke branch main agar GitHub Actions bisa memicu...`);
          await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/contents/${workflowPath}`, {
            method: 'PUT',
            body: JSON.stringify({
              message: `chore: register ${workflowFile} on main for workflow_dispatch`,
              content: toBase64Utf8(projectFiles[workflowPath]),
              branch: 'main',
            }),
          });
          await new Promise((r) => setTimeout(r, 2000));
        }
      }
    }

    await ghRequest(cfg, `/repos/${cfg.owner}/${cfg.repo}/actions/workflows/${workflowFile}/dispatches`, {
      method: 'POST',
      body: JSON.stringify({ ref: cfg.branch }),
    });
    appendBuildLog('⏳ Menunggu run baru terdaftar di GitHub Actions...');
    setBuildStatus('running', 'Menunggu run baru...');
    setTimeout(() => pollLatestWorkflowRun(cfg, previousRunId), 2500);
  } catch (err) {
    setBuildStatus('error', 'Gagal push / trigger GitHub');
    lastBuildErrorText = err.message;
    appendBuildLog(`✗ ${err.message}`);
    buildCopyErrorBtn.classList.remove('hidden');
  }
}

githubSettingsBtn.addEventListener('click', openGhModal);
githubModalCloseBtn.addEventListener('click', closeGhModal);
ghSaveConfigBtn.addEventListener('click', () => {
  saveGhConfig({
    owner: ghOwnerInput.value.trim() || 'Afifsuda',
    repo: ghRepoInput.value.trim() || 'my-android-app',
    branch: ghBranchInput.value.trim() || 'flutter',
    token: ghTokenInput.value.trim(),
  });
  closeGhModal();
});
buildPanelCloseBtn.addEventListener('click', hideBuildPanel);
buildCopyErrorBtn.addEventListener('click', () => {
  if (!lastBuildErrorText) return;
  const ta = document.createElement('textarea');
  ta.value = lastBuildErrorText;
  document.body.appendChild(ta);
  ta.select();
  document.execCommand('copy');
  document.body.removeChild(ta);
  buildCopyErrorBtn.textContent = 'Copied!';
  setTimeout(() => { buildCopyErrorBtn.textContent = 'Copy Error'; }, 1200);
});
runBtn.addEventListener('click', startGithubBuild);

// Fitur Git ringan via GitHub REST API: Pull file & riwayat commit
const ghPullBtn = document.getElementById('gh-pull-btn');
const ghCommitsBtn = document.getElementById('gh-commits-btn');

function fromBase64Utf8(b64) {
  const clean = (b64 || '').replace(/\s+/g, '');
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return new TextDecoder().decode(bytes);
}

function getActiveGhConfigFromInputs() {
  return {
    owner: ghOwnerInput.value.trim() || 'Afifsuda',
    repo: ghRepoInput.value.trim() || 'my-android-app',
    branch: ghBranchInput.value.trim() || 'flutter',
    token: ghTokenInput.value.trim(),
  };
}

async function pullFilesFromGithub() {
  const cfg = getActiveGhConfigFromInputs();
  if (!cfg.token) {
    ghTokenInput.focus();
    return;
  }
  saveGhConfig(cfg);
  closeGhModal();

  buildLog.textContent = '';
  lastBuildErrorText = '';
  buildArtifactLink.classList.add('hidden');
  if (buildDownloadApkBtn) buildDownloadApkBtn.classList.add('hidden');
  lastReleaseApk = null;
  buildCopyErrorBtn.classList.add('hidden');
  showBuildPanel();
  setBuildStatus('running', `Pull dari ${cfg.owner}/${cfg.repo} (${cfg.branch})...`);

  try {
    const treeData = await ghRequest(
      cfg,
      `/repos/${cfg.owner}/${cfg.repo}/git/trees/${encodeURIComponent(cfg.branch)}?recursive=1&_t=${Date.now()}`
    );
    const items = (treeData && Array.isArray(treeData.tree)) ? treeData.tree : [];
    const textExt = /\.(kt|kts|gradle|xml|yml|yaml|toml|properties|pro|dart|rs|html|htm|css|js|mjs|ts|json|md|txt|sh|gitignore|svg)$/i;
    const blobs = items.filter(
      (it) => it.type === 'blob' && (it.size || 0) < 200000 && (textExt.test(it.path) || it.path.endsWith('gradlew'))
    );

    if (blobs.length === 0) {
      setBuildStatus('error', 'Tidak ada file teks ditemukan');
      appendBuildLog('Branch kosong atau belum memiliki file teks yang didukung.');
      return;
    }

    const nextFiles = {};
    const nextFolders = new Set();
    const cache = loadSyncCache();
    const repoKey = `${cfg.owner}/${cfg.repo}@${cfg.branch}`;
    const repoCache = {};

    let count = 0;
    for (const item of blobs) {
      const contentRes = await ghRequest(
        cfg,
        `/repos/${cfg.owner}/${cfg.repo}/contents/${item.path}?ref=${encodeURIComponent(cfg.branch)}&_t=${Date.now()}`
      );
      if (!contentRes || contentRes.encoding !== 'base64') continue;
      const decoded = fromBase64Utf8(contentRes.content);
      nextFiles[item.path] = decoded;
      repoCache[item.path] = { hash: simpleHash(decoded), sha: contentRes.sha };

      const parts = item.path.split('/');
      parts.pop();
      let acc = '';
      for (const p of parts) {
        acc = acc ? `${acc}/${p}` : p;
        nextFolders.add(acc);
      }
      count++;
      appendBuildLog(`↓ Pull: ${item.path}`);
    }

    Object.keys(projectFiles).forEach((k) => delete projectFiles[k]);
    Object.assign(projectFiles, nextFiles);

    projectFolders.clear();
    nextFolders.forEach((f) => projectFolders.add(f));
    expandedFolders.clear();
    nextFolders.forEach((f) => expandedFolders.add(f));

    cache[repoKey] = repoCache;
    saveSyncCache(cache);
    saveProjectState();

    // Perbarui isi tab yang sedang terbuka agar sinkron dengan hasil Pull
    tabs = tabs.filter((t) => t.path in projectFiles).map((t) => {
      const updated = projectFiles[t.path];
      return {
        ...t,
        content: updated,
        savedContent: updated,
        history: [updated],
        historyIndex: 0,
      };
    });
    if (tabs.length === 0) {
      const firstPath = Object.keys(projectFiles)[0];
      const firstContent = projectFiles[firstPath] || '';
      tabCounter++;
      tabs = [{
        id: tabCounter,
        name: firstPath.split('/').pop(),
        path: firstPath,
        content: firstContent,
        savedContent: firstContent,
        history: [firstContent],
        historyIndex: 0,
      }];
      activeTabId = tabCounter;
    } else if (!tabs.some((t) => t.id === activeTabId)) {
      activeTabId = tabs[0].id;
    }

    const active = tabs.find((t) => t.id === activeTabId);
    if (active) {
      isApplyingHistory = true;
      editor.value = active.content;
      isApplyingHistory = false;
    }

    renderTabs();
    renderFileTree();
    updateLineNumbers();
    updateHistoryButtons();

    setBuildStatus('success', `Pull Selesai (${count} file)`);
    appendBuildLog(`\n✓ Workspace lokal & cache sudah sinkron dengan ${cfg.branch}`);
  } catch (err) {
    setBuildStatus('error', 'Gagal Pull dari GitHub');
    lastBuildErrorText = err.message;
    appendBuildLog(`✗ ${err.message}`);
    buildCopyErrorBtn.classList.remove('hidden');
  }
}

async function loadRecentCommits() {
  const cfg = getActiveGhConfigFromInputs();
  if (!cfg.token) {
    ghTokenInput.focus();
    return;
  }
  saveGhConfig(cfg);
  closeGhModal();

  buildLog.textContent = '';
  lastBuildErrorText = '';
  buildArtifactLink.classList.add('hidden');
  if (buildDownloadApkBtn) buildDownloadApkBtn.classList.add('hidden');
  lastReleaseApk = null;
  buildCopyErrorBtn.classList.add('hidden');
  showBuildPanel();
  setBuildStatus('running', `Memuat commit (${cfg.branch})...`);

  try {
    const commits = await ghRequest(
      cfg,
      `/repos/${cfg.owner}/${cfg.repo}/commits?sha=${encodeURIComponent(cfg.branch)}&per_page=8&_t=${Date.now()}`
    );
    if (!Array.isArray(commits) || commits.length === 0) {
      setBuildStatus('success', 'Belum ada commit');
      appendBuildLog(`Branch "${cfg.branch}" belum memiliki riwayat commit.`);
      return;
    }

    const lines = commits.map((c) => {
      const sha = (c.sha || '').slice(0, 7);
      const msg = (c.commit && c.commit.message ? c.commit.message : '').split('\n')[0];
      const dateStr = c.commit && c.commit.author && c.commit.author.date
        ? c.commit.author.date.slice(0, 16).replace('T', ' ')
        : '';
      return `[${sha}] ${dateStr} — ${msg}`;
    });

    buildLog.textContent = `Riwayat ${commits.length} commit terakhir (${cfg.owner}/${cfg.repo}@${cfg.branch}):\n\n` + lines.join('\n');
    setBuildStatus('success', `Riwayat Commit (${cfg.branch})`);
  } catch (err) {
    setBuildStatus('error', 'Gagal memuat commit');
    lastBuildErrorText = err.message;
    appendBuildLog(`✗ ${err.message}`);
    buildCopyErrorBtn.classList.remove('hidden');
  }
}

if (ghPullBtn) ghPullBtn.addEventListener('click', pullFilesFromGithub);
if (ghCommitsBtn) ghCommitsBtn.addEventListener('click', loadRecentCommits);

// Tampilkan/Sembunyikan & Salin PAT (input password bawaan browser memblokir copy)
const ghTokenToggleBtn = document.getElementById('gh-token-toggle-btn');
const ghTokenCopyBtn = document.getElementById('gh-token-copy-btn');

if (ghTokenToggleBtn && ghTokenInput) {
  ghTokenToggleBtn.addEventListener('click', () => {
    const isHidden = ghTokenInput.type === 'password';
    ghTokenInput.type = isHidden ? 'text' : 'password';
    ghTokenToggleBtn.textContent = isHidden ? 'Tutup' : 'Lihat';
  });
}

if (ghTokenCopyBtn && ghTokenInput) {
  ghTokenCopyBtn.addEventListener('click', async () => {
    const val = ghTokenInput.value || '';
    if (!val) return;
    let copied = false;
    try {
      if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
        await navigator.clipboard.writeText(val);
        copied = true;
      }
    } catch (_) {
      copied = false;
    }
    if (!copied) {
      const tmp = document.createElement('textarea');
      tmp.value = val;
      tmp.style.position = 'fixed';
      tmp.style.opacity = '0';
      document.body.appendChild(tmp);
      tmp.select();
      try { copied = document.execCommand('copy'); } catch (_) {}
      document.body.removeChild(tmp);
    }
    if (copied) {
      ghTokenCopyBtn.textContent = 'Disalin';
      setTimeout(() => { ghTokenCopyBtn.textContent = 'Salin'; }, 1500);
    }
  });
}
