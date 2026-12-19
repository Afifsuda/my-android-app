// State pembuatan file/folder baru inline: { parentPath: '', type: 'file' | 'folder' }
let creatingItem = null;
// State rename & hapus inline (2x klik)
let renamingItem = null; // { path, type: 'file' | 'folder' }
let pendingDeletePath = null;
let pendingDeleteTimer = null;

/**
 * Memulai pembuatan file/folder baru inline di dalam folder tertentu
 */
function startCreateItem(parentPath, type) {
  if (parentPath) {
    expandedFolders.add(parentPath);
  }
  creatingItem = { parentPath, type };
  renderFileTree();
  setTimeout(() => {
    const input = document.getElementById('new-item-input');
    if (input) input.focus();
  }, 20);
}

/**
 * Membangun pohon folder & file dari projectFolders & projectFiles
 */
function buildTree() {
  const root = { name: '', path: '', type: 'folder', children: new Map() };

  function ensureFolder(folderPath) {
    if (!folderPath) return root;
    const parts = folderPath.split('/');
    let current = root;
    let acc = '';
    for (const part of parts) {
      acc = acc ? `${acc}/${part}` : part;
      if (!current.children.has(part)) {
        current.children.set(part, {
          name: part,
          path: acc,
          type: 'folder',
          children: new Map(),
        });
      }
      current = current.children.get(part);
    }
    return current;
  }

  projectFolders.forEach((f) => ensureFolder(f));
  Object.keys(projectFiles).forEach((filePath) => {
    const parts = filePath.split('/');
    const fileName = parts.pop();
    const folderPath = parts.join('/');
    const parent = ensureFolder(folderPath);
    parent.children.set(fileName, {
      name: fileName,
      path: filePath,
      type: 'file',
    });
  });

  return root;
}

/**
 * Render inline input untuk membuat file atau folder baru
 */
function createInlineInputRow(parentPath, depth) {
  const row = document.createElement('div');
  row.className = 'flex items-center gap-1.5 pr-1 py-0.5';
  row.style.paddingLeft = `${depth * 12 + 4}px`;

  const input = document.createElement('input');
  input.id = 'new-item-input';
  input.type = 'text';
  input.placeholder = creatingItem.type === 'folder' ? 'nama-folder' : 'NamaFile.kt';
  input.className = 'w-full min-w-0 px-1.5 py-0.5 text-xs font-sans text-slate-800 dark:text-[#cdd9e5] bg-white dark:bg-[#22272e] border border-blue-400 rounded outline-none';

  const commit = () => {
    const val = input.value.trim().replace(/^\/+|\/+$/g, '');
    const itemType = creatingItem ? creatingItem.type : 'file';
    creatingItem = null;
    if (!val) {
      renderFileTree();
      return;
    }
    const fullPath = parentPath ? `${parentPath}/${val}` : val;
    if (itemType === 'folder') {
      projectFolders.add(fullPath);
      expandedFolders.add(fullPath);
      saveProjectState();
      renderFileTree();
    } else {
      if (!(fullPath in projectFiles)) {
        projectFiles[fullPath] = '';
        saveProjectState();
      }
      renderFileTree();
      openFileInTab(fullPath);
    }
  };

  input.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      e.preventDefault();
      commit();
    } else if (e.key === 'Escape') {
      e.preventDefault();
      creatingItem = null;
      renderFileTree();
    }
  });
  input.addEventListener('blur', commit);

  row.appendChild(input);
  return row;
}

/**
 * Rename file atau folder beserta seluruh isinya & perbarui tab terbuka
 */
function applyRename(oldPath, newName, type) {
  const cleanName = newName.trim().replace(/^\/+|\/+$/g, '');
  if (!cleanName) return;
  const parts = oldPath.split('/');
  parts.pop();
  const newPath = parts.length ? `${parts.join('/')}/${cleanName}` : cleanName;
  if (newPath === oldPath) return;

  if (type === 'file') {
    if (newPath in projectFiles) return;
    projectFiles[newPath] = projectFiles[oldPath];
    delete projectFiles[oldPath];
    tabs.forEach((t) => {
      if (t.path === oldPath) {
        t.path = newPath;
        t.name = cleanName;
      }
    });
  } else {
    const oldPrefix = oldPath + '/';
    const newPrefix = newPath + '/';
    projectFolders.delete(oldPath);
    projectFolders.add(newPath);
    Array.from(projectFolders).forEach((f) => {
      if (f.startsWith(oldPrefix)) {
        projectFolders.delete(f);
        projectFolders.add(newPrefix + f.slice(oldPrefix.length));
      }
    });
    if (expandedFolders.has(oldPath)) {
      expandedFolders.delete(oldPath);
      expandedFolders.add(newPath);
    }
    Object.keys(projectFiles).forEach((fp) => {
      if (fp.startsWith(oldPrefix)) {
        const target = newPrefix + fp.slice(oldPrefix.length);
        projectFiles[target] = projectFiles[fp];
        delete projectFiles[fp];
      }
    });
    tabs.forEach((t) => {
      if (t.path && t.path.startsWith(oldPrefix)) {
        t.path = newPrefix + t.path.slice(oldPrefix.length);
      }
    });
  }

  saveProjectState();
  renderTabs();
  renderFileTree();
}

/**
 * Hapus file atau folder (2x klik inline)
 */
function deleteItemWithConfirm(path, type) {
  if (pendingDeletePath !== path) {
    pendingDeletePath = path;
    if (pendingDeleteTimer) clearTimeout(pendingDeleteTimer);
    pendingDeleteTimer = setTimeout(() => {
      pendingDeletePath = null;
      renderFileTree();
    }, 2500);
    renderFileTree();
    return;
  }

  pendingDeletePath = null;
  if (pendingDeleteTimer) clearTimeout(pendingDeleteTimer);

  if (type === 'file') {
    delete projectFiles[path];
    const openTab = tabs.find((t) => t.path === path);
    if (openTab && tabs.length > 1) closeTab(openTab.id);
  } else {
    const prefix = path + '/';
    projectFolders.delete(path);
    Array.from(projectFolders).forEach((f) => {
      if (f.startsWith(prefix)) projectFolders.delete(f);
    });
    Object.keys(projectFiles).forEach((fp) => {
      if (fp.startsWith(prefix)) delete projectFiles[fp];
    });
    tabs = tabs.filter((t) => !(t.path && t.path.startsWith(prefix)));
    if (tabs.length === 0) {
      const fallbackPath = Object.keys(projectFiles)[0] || 'Main.kt';
      const fallbackContent = projectFiles[fallbackPath] ?? '';
      tabCounter++;
      tabs.push({
        id: tabCounter,
        name: fallbackPath.split('/').pop(),
        path: fallbackPath,
        content: fallbackContent,
        savedContent: fallbackContent,
        history: [fallbackContent],
        historyIndex: 0,
      });
      activeTabId = tabCounter;
      editor.value = fallbackContent;
    } else if (!tabs.some((t) => t.id === activeTabId)) {
      activeTabId = tabs[0].id;
      editor.value = tabs[0].content;
    }
  }

  saveProjectState();
  renderTabs();
  renderFileTree();
  updateLineNumbers();
}

/**
 * Render struktur file & folder secara rekursif ke #file-tree
 */
function renderFileTree() {
  const activeTab = tabs.find((t) => t.id === activeTabId);
  const activePath = activeTab ? activeTab.path : null;
  const tree = buildTree();
  fileTree.innerHTML = '';

  function renderNodeChildren(node, depth) {
    const items = Array.from(node.children.values()).sort((a, b) => {
      if (a.type !== b.type) return a.type === 'folder' ? -1 : 1;
      return a.name.localeCompare(b.name);
    });

    if (creatingItem && creatingItem.parentPath === node.path) {
      fileTree.appendChild(createInlineInputRow(node.path, depth));
    }

    items.forEach((item) => {
      if (item.type === 'folder') {
        const isExpanded = expandedFolders.has(item.path);
        const row = document.createElement('div');
        row.className = 'group flex items-center justify-between gap-1 py-1 px-1.5 rounded-lg hover:bg-slate-100 dark:hover:bg-[#373e47] cursor-pointer';
        row.style.paddingLeft = `${depth * 12 + 4}px`;

        const left = document.createElement('div');
        left.className = 'flex items-center gap-1 min-w-0 flex-1';
        if (renamingItem && renamingItem.path === item.path) {
          const input = document.createElement('input');
          input.type = 'text';
          input.value = item.name;
          input.className = 'w-full min-w-0 px-1 py-0.5 text-xs bg-white dark:bg-[#22272e] text-slate-800 dark:text-[#cdd9e5] border border-blue-400 rounded outline-none';
          const commit = () => {
            const v = input.value;
            renamingItem = null;
            applyRename(item.path, v, 'folder');
          };
          input.addEventListener('keydown', (e) => {
            if (e.key === 'Enter') { e.preventDefault(); commit(); }
            else if (e.key === 'Escape') { e.preventDefault(); renamingItem = null; renderFileTree(); }
          });
          input.addEventListener('blur', commit);
          left.appendChild(input);
          setTimeout(() => { input.focus(); input.select(); }, 10);
        } else {
          left.innerHTML = `
            <svg class="w-3.5 h-3.5 flex-none text-slate-400 transition-transform ${isExpanded ? 'rotate-90' : ''}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="9 18 15 12 9 6"></polyline></svg>
            <svg class="w-3.5 h-3.5 flex-none text-amber-500" viewBox="0 0 24 24" fill="currentColor"><path d="M10 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z"/></svg>
            <span class="truncate ${depth === 0 ? 'font-semibold text-slate-800 dark:text-[#cdd9e5]' : 'font-medium text-slate-700 dark:text-[#adbac7]'}">${item.name}</span>
          `;
          left.addEventListener('click', () => {
            if (expandedFolders.has(item.path)) expandedFolders.delete(item.path);
            else expandedFolders.add(item.path);
            renderFileTree();
          });
          attachLongPressMenu(left, item.path, 'folder');
        }

        const actions = document.createElement('div');
        actions.className = 'flex-none flex items-center gap-0.5';

        const addFileBtn = document.createElement('button');
        addFileBtn.type = 'button';
        addFileBtn.title = `Tambah file di ${item.name}`;
        addFileBtn.className = 'w-5 h-5 rounded flex items-center justify-center text-slate-400 hover:bg-slate-200 hover:text-blue-600 text-xs font-bold leading-none';
        addFileBtn.textContent = '+';
        addFileBtn.addEventListener('click', (e) => { e.stopPropagation(); startCreateItem(item.path, 'file'); });

        actions.appendChild(addFileBtn);

        row.appendChild(left);
        row.appendChild(actions);
        fileTree.appendChild(row);

        if (isExpanded) renderNodeChildren(item, depth + 1);
      } else {
        const isActive = item.path === activePath;
        const row = document.createElement('div');
        row.className = `group flex items-center justify-between gap-1 py-1 px-1.5 rounded-lg cursor-pointer ${
          isActive ? 'bg-blue-50 dark:bg-blue-500/20 text-blue-700 dark:text-blue-300 font-medium' : 'text-slate-500 dark:text-[#768390] hover:bg-slate-100 dark:hover:bg-[#373e47] hover:text-slate-700 dark:hover:text-slate-200'
        }`;
        row.style.paddingLeft = `${depth * 12 + 18}px`;

        const left = document.createElement('div');
        left.className = 'flex items-center gap-1.5 min-w-0 flex-1';
        if (renamingItem && renamingItem.path === item.path) {
          const input = document.createElement('input');
          input.type = 'text';
          input.value = item.name;
          input.className = 'w-full min-w-0 px-1 py-0.5 text-xs bg-white dark:bg-[#22272e] border border-blue-400 rounded outline-none text-slate-800 dark:text-[#cdd9e5]';
          const commit = () => {
            const v = input.value;
            renamingItem = null;
            applyRename(item.path, v, 'file');
          };
          input.addEventListener('keydown', (e) => {
            if (e.key === 'Enter') { e.preventDefault(); commit(); }
            else if (e.key === 'Escape') { e.preventDefault(); renamingItem = null; renderFileTree(); }
          });
          input.addEventListener('blur', commit);
          left.appendChild(input);
          setTimeout(() => { input.focus(); input.select(); }, 10);
        } else {
          left.innerHTML = `
            <svg class="w-3.5 h-3.5 flex-none ${isActive ? 'text-blue-500' : 'text-slate-400'}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"></path><polyline points="14 2 14 8 20 8"></polyline></svg>
            <span class="truncate">${item.name}</span>
          `;
          left.addEventListener('click', () => openFileInTab(item.path));
          attachLongPressMenu(left, item.path, 'file');
        }

        row.appendChild(left);
        fileTree.appendChild(row);
      }
    });
  }

  renderNodeChildren(tree, 0);
}

/**
 * Menu aksi floating (long-press / klik kanan) agar tombol Hapus & Rename aman dari salah pencet
 */
let contextMenuEl = null;

function closeContextMenu() {
  if (contextMenuEl) {
    contextMenuEl.remove();
    contextMenuEl = null;
  }
}

function showContextMenu(x, y, path, type) {
  closeContextMenu();
  const menu = document.createElement('div');
  menu.className = 'fixed z-[70] bg-white dark:bg-[#2d333b] border border-slate-200 dark:border-[#444c56] rounded-xl shadow-xl shadow-slate-300/70 dark:shadow-black/35 p-1 min-w-[130px] font-sans text-xs';
  menu.style.left = Math.min(x, window.innerWidth - 150) + 'px';
  menu.style.top = Math.min(y, window.innerHeight - 100) + 'px';

  const renameBtn = document.createElement('button');
  renameBtn.type = 'button';
  renameBtn.className = 'w-full text-left px-3 py-1.5 rounded-lg text-slate-700 dark:text-[#adbac7] hover:bg-slate-100 dark:hover:bg-[#373e47] flex items-center gap-2';
  renameBtn.textContent = '✎ Rename';
  renameBtn.addEventListener('click', () => {
    closeContextMenu();
    renamingItem = { path, type };
    renderFileTree();
  });

  const delBtn = document.createElement('button');
  delBtn.type = 'button';
  delBtn.className = 'w-full text-left px-3 py-1.5 rounded-lg text-rose-600 dark:text-rose-400 hover:bg-rose-50 dark:hover:bg-rose-500/15 flex items-center gap-2';
  let armed = false;
  delBtn.textContent = 'Hapus';
  delBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    if (!armed) {
      armed = true;
      delBtn.textContent = 'Yakin Hapus?';
      delBtn.className = 'w-full text-left px-3 py-1.5 rounded-lg bg-rose-600 text-white font-semibold flex items-center gap-2';
      return;
    }
    closeContextMenu();
    pendingDeletePath = path;
    deleteItemWithConfirm(path, type);
  });

  menu.appendChild(renameBtn);
  menu.appendChild(delBtn);
  document.body.appendChild(menu);
  contextMenuEl = menu;
}

function attachLongPressMenu(el, path, type) {
  let timer = null;
  el.addEventListener('touchstart', (e) => {
    const t = e.touches[0];
    timer = setTimeout(() => showContextMenu(t.clientX, t.clientY, path, type), 480);
  }, { passive: true });
  el.addEventListener('touchend', () => { if (timer) clearTimeout(timer); });
  el.addEventListener('touchmove', () => { if (timer) clearTimeout(timer); });
  el.addEventListener('contextmenu', (e) => {
    e.preventDefault();
    showContextMenu(e.clientX, e.clientY, path, type);
  });
}

document.addEventListener('click', (e) => {
  if (contextMenuEl && !contextMenuEl.contains(e.target)) closeContextMenu();
});
