import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../models/ide_models.dart';
import '../services/github_service.dart';
import '../services/storage_service.dart';
import '../services/syntax_highlighter.dart';

class EditorScreen extends StatefulWidget {
  final ProjectEntry project;
  final bool darkMode;
  final VoidCallback onToggleDark;
  final StorageService storage;
  final VoidCallback onBackToPicker;

  const EditorScreen({
    super.key,
    required this.project,
    required this.darkMode,
    required this.onToggleDark,
    required this.storage,
    required this.onBackToPicker,
  });

  @override
  State<EditorScreen> createState() => _EditorScreenState();
}

class _EditorScreenState extends State<EditorScreen> {
  final _scaffoldKey = GlobalKey<ScaffoldState>();
  final _gh = GitHubService();

  late Map<String, String> _files;
  late Set<String> _folders;
  late Set<String> _expanded;
  late List<String> _tabs;
  late String _activeFile;

  late SyntaxTextController _codeCtrl;
  final _searchCtrl = TextEditingController();
  final _editorScroll = ScrollController();

  final List<String> _undoStack = [];
  final List<String> _redoStack = [];
  bool _suppressHistory = false;

  bool _searchOpen = false;
  List<int> _searchMatches = [];
  int _searchIdx = 0;

  bool _buildPanelOpen = false;
  bool _buildRunning = false;
  String _buildTitle = 'Build Console';
  String _buildLog = 'Siap menjalankan build via GitHub Actions.';
  String? _buildApkUrl;

  GitHubConfig _ghConfig = const GitHubConfig();
  String? _pendingDeletePath;
  Timer? _deleteTimer;

  @override
  void initState() {
    super.initState();
    _files = Map<String, String>.from(widget.project.files);
    _folders = Set<String>.from(widget.project.folders);
    _expanded = Set<String>.from(widget.project.expandedFolders);
    _tabs = List<String>.from(widget.project.openTabs);
    _activeFile = widget.project.activeFile.isNotEmpty
        ? widget.project.activeFile
        : (_files.keys.isNotEmpty ? _files.keys.first : '');
    if (_activeFile.isNotEmpty && !_tabs.contains(_activeFile)) {
      _tabs.add(_activeFile);
    }

    _codeCtrl = SyntaxTextController(
      text: _files[_activeFile] ?? '',
      darkMode: widget.darkMode,
      extension: _ext(_activeFile),
    );
    _codeCtrl.addListener(_onCodeChanged);
    _loadGh();
  }

  @override
  void didUpdateWidget(covariant EditorScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.darkMode != widget.darkMode) {
      _codeCtrl.darkMode = widget.darkMode;
    }
  }

  @override
  void dispose() {
    _deleteTimer?.cancel();
    _codeCtrl.removeListener(_onCodeChanged);
    _codeCtrl.dispose();
    _searchCtrl.dispose();
    _editorScroll.dispose();
    super.dispose();
  }

  Future<void> _loadGh() async {
    final cfg = await widget.storage.loadGitHubConfig();
    if (mounted) {
      setState(() {
        _ghConfig = cfg.branch.isEmpty
            ? GitHubConfig(owner: cfg.owner, repo: cfg.repo, branch: widget.project.branch, token: cfg.token)
            : cfg;
      });
    }
  }

  String _ext(String path) {
    final dot = path.lastIndexOf('.');
    return dot >= 0 ? path.substring(dot + 1) : '';
  }

  String _fileName(String path) => path.split('/').last;

  void _onCodeChanged() {
    if (_activeFile.isEmpty) return;
    final prev = _files[_activeFile] ?? '';
    final curr = _codeCtrl.text;
    if (prev != curr) {
      if (!_suppressHistory) {
        _undoStack.add(prev);
        if (_undoStack.length > 60) _undoStack.removeAt(0);
        _redoStack.clear();
      }
      _files[_activeFile] = curr;
      setState(() {});
    }
  }

  Future<void> _saveProject() async {
    final updated = widget.project.copyWith(
      activeFile: _activeFile,
      openTabs: _tabs,
      files: _files,
      folders: _folders.toList(),
      expandedFolders: _expanded.toList(),
      updatedAt: DateTime.now().millisecondsSinceEpoch,
    );
    await widget.storage.upsertProject(updated);
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Perubahan disimpan'), duration: Duration(milliseconds: 1100)),
      );
    }
  }

  void _openFile(String path) {
    if (!_files.containsKey(path)) return;
    _suppressHistory = true;
    setState(() {
      _activeFile = path;
      if (!_tabs.contains(path)) _tabs.add(path);
      _codeCtrl.extension = _ext(path);
      _codeCtrl.text = _files[path] ?? '';
      _undoStack.clear();
      _redoStack.clear();
    });
    _suppressHistory = false;
  }

  void _closeTab(String path) {
    setState(() {
      _tabs.remove(path);
      if (_activeFile == path) {
        _activeFile = _tabs.isNotEmpty ? _tabs.last : '';
        _suppressHistory = true;
        _codeCtrl.text = _activeFile.isNotEmpty ? (_files[_activeFile] ?? '') : '';
        _suppressHistory = false;
      }
    });
  }

  void _undo() {
    if (_undoStack.isEmpty) return;
    _suppressHistory = true;
    _redoStack.add(_codeCtrl.text);
    final prev = _undoStack.removeLast();
    _files[_activeFile] = prev;
    _codeCtrl.text = prev;
    _suppressHistory = false;
    setState(() {});
  }

  void _redo() {
    if (_redoStack.isEmpty) return;
    _suppressHistory = true;
    _undoStack.add(_codeCtrl.text);
    final next = _redoStack.removeLast();
    _files[_activeFile] = next;
    _codeCtrl.text = next;
    _suppressHistory = false;
    setState(() {});
  }

  void _moveCursor(int delta) {
    final pos = (_codeCtrl.selection.baseOffset + delta).clamp(0, _codeCtrl.text.length);
    _codeCtrl.selection = TextSelection.collapsed(offset: pos);
  }

  Future<void> _pasteFromClipboard() async {
    final data = await Clipboard.getData(Clipboard.kTextPlain);
    final txt = data?.text ?? '';
    if (txt.isEmpty || _activeFile.isEmpty) return;
    final sel = _codeCtrl.selection;
    final start = sel.start >= 0 ? sel.start : _codeCtrl.text.length;
    final end = sel.end >= 0 ? sel.end : _codeCtrl.text.length;
    final newText = _codeCtrl.text.replaceRange(start, end, txt);
    _codeCtrl.value = TextEditingValue(
      text: newText,
      selection: TextSelection.collapsed(offset: start + txt.length),
    );
  }

  void _updateSearch(String query) {
    final matches = <int>[];
    if (query.isNotEmpty) {
      final hay = _codeCtrl.text.toLowerCase();
      final needle = query.toLowerCase();
      int idx = 0;
      while ((idx = hay.indexOf(needle, idx)) != -1) {
        matches.add(idx);
        idx += needle.length;
      }
    }
    setState(() {
      _searchMatches = matches;
      _searchIdx = 0;
    });
    if (matches.isNotEmpty) _jumpToMatch(0);
  }

  void _jumpToMatch(int i) {
    if (_searchMatches.isEmpty) return;
    final idx = i % _searchMatches.length;
    final start = _searchMatches[idx < 0 ? idx + _searchMatches.length : idx];
    final end = start + _searchCtrl.text.length;
    setState(() => _searchIdx = idx < 0 ? idx + _searchMatches.length : idx);
    _codeCtrl.selection = TextSelection(baseOffset: start, extentOffset: end);
  }

  Future<void> _createItem({required bool isFolder, String parent = ''}) async {
    final ctrl = TextEditingController();
    final name = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(isFolder ? 'Folder Baru' : 'File Baru'),
        content: TextField(
          controller: ctrl,
          autofocus: true,
          decoration: InputDecoration(
            hintText: isFolder ? 'nama_folder' : 'nama_file.dart',
          ),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Batal')),
          ElevatedButton(onPressed: () => Navigator.pop(ctx, ctrl.text.trim()), child: const Text('Buat')),
        ],
      ),
    );
    if (name == null || name.isEmpty) return;
    final path = parent.isEmpty ? name : '$parent/$name';
    setState(() {
      if (isFolder) {
        _folders.add(path);
        _expanded.add(path);
      } else {
        _files[path] = '';
        _openFile(path);
      }
    });
    await _saveProject();
  }

  void _confirmDeletePath(String path, {required bool isFolder}) {
    if (_pendingDeletePath == path) {
      _deleteTimer?.cancel();
      setState(() {
        if (isFolder) {
          _folders.removeWhere((f) => f == path || f.startsWith('$path/'));
          _files.removeWhere((k, _) => k.startsWith('$path/'));
          _tabs.removeWhere((t) => t.startsWith('$path/'));
        } else {
          _files.remove(path);
          _tabs.remove(path);
        }
        if (!_files.containsKey(_activeFile)) {
          _activeFile = _tabs.isNotEmpty ? _tabs.last : (_files.keys.isNotEmpty ? _files.keys.first : '');
          _suppressHistory = true;
          _codeCtrl.text = _activeFile.isNotEmpty ? (_files[_activeFile] ?? '') : '';
          _suppressHistory = false;
        }
        _pendingDeletePath = null;
      });
      _saveProject();
    } else {
      _deleteTimer?.cancel();
      setState(() => _pendingDeletePath = path);
      _deleteTimer = Timer(const Duration(seconds: 3), () {
        if (mounted) setState(() => _pendingDeletePath = null);
      });
    }
  }

  Future<void> _openGitHubModal() async {
    final p = IdePalette(widget.darkMode);
    final ownerCtrl = TextEditingController(text: _ghConfig.owner);
    final repoCtrl = TextEditingController(text: _ghConfig.repo);
    final branchCtrl = TextEditingController(text: _ghConfig.branch.isEmpty ? widget.project.branch : _ghConfig.branch);
    final tokenCtrl = TextEditingController(text: _ghConfig.token);
    bool obscure = true;
    bool confirmReset = false;

    await showDialog(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setS) => AlertDialog(
          backgroundColor: p.surface,
          title: Text('Pengaturan GitHub', style: TextStyle(color: p.textStrong, fontSize: 16, fontWeight: FontWeight.w700)),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextField(controller: ownerCtrl, style: TextStyle(color: p.textStrong), decoration: InputDecoration(labelText: 'Owner', labelStyle: TextStyle(color: p.muted))),
                TextField(controller: repoCtrl, style: TextStyle(color: p.textStrong), decoration: InputDecoration(labelText: 'Repository', labelStyle: TextStyle(color: p.muted))),
                TextField(controller: branchCtrl, style: TextStyle(color: p.textStrong), decoration: InputDecoration(labelText: 'Branch', labelStyle: TextStyle(color: p.muted))),
                TextField(
                  controller: tokenCtrl,
                  obscureText: obscure,
                  style: TextStyle(color: p.textStrong),
                  decoration: InputDecoration(
                    labelText: 'Personal Access Token',
                    labelStyle: TextStyle(color: p.muted),
                    suffixIcon: IconButton(
                      icon: Icon(obscure ? Icons.visibility_off : Icons.visibility, size: 18, color: p.muted),
                      onPressed: () => setS(() => obscure = !obscure),
                    ),
                  ),
                ),
                const SizedBox(height: 12),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    OutlinedButton.icon(
                      onPressed: () async {
                        final cfg = GitHubConfig(owner: ownerCtrl.text, repo: repoCtrl.text, branch: branchCtrl.text, token: tokenCtrl.text);
                        if (!cfg.isValid) return;
                        try {
                          final pulled = await _gh.pullFiles(cfg);
                          setState(() {
                            _files = pulled;
                            if (_files.isNotEmpty) _openFile(_files.keys.first);
                          });
                          if (mounted) {
                            ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Pull berhasil (${pulled.length} file)')));
                          }
                        } catch (e) {
                          if (mounted) {
                            ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Pull gagal: $e')));
                          }
                        }
                      },
                      icon: const Icon(Icons.download_rounded, size: 16),
                      label: const Text('Pull'),
                    ),
                    OutlinedButton.icon(
                      onPressed: () async {
                        final cfg = GitHubConfig(owner: ownerCtrl.text, repo: repoCtrl.text, branch: branchCtrl.text, token: tokenCtrl.text);
                        if (!cfg.isValid) return;
                        try {
                          final commits = await _gh.fetchCommits(cfg);
                          final summary = commits.map((c) => '${c.sha} • ${c.message} (${c.author})').join('\n');
                          setState(() {
                            _buildPanelOpen = true;
                            _buildTitle = 'Commits (${cfg.branch})';
                            _buildLog = summary.isEmpty ? 'Tidak ada commit.' : summary;
                          });
                          Navigator.pop(ctx);
                        } catch (e) {
                          if (mounted) {
                            ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Gagal: $e')));
                          }
                        }
                      },
                      icon: const Icon(Icons.history_rounded, size: 16),
                      label: const Text('Commits'),
                    ),
                    TextButton(
                      onPressed: () {
                        if (!confirmReset) {
                          setS(() => confirmReset = true);
                          return;
                        }
                        final tpl = findTemplate(widget.project.type);
                        setState(() {
                          _files = Map<String, String>.from(tpl.files);
                          _folders = Set<String>.from(tpl.folders);
                          _expanded = Set<String>.from(tpl.expandedFolders);
                          _tabs = [tpl.defaultPath];
                          _openFile(tpl.defaultPath);
                        });
                        _saveProject();
                        Navigator.pop(ctx);
                      },
                      child: Text(confirmReset ? 'Tap lagi: Reset!' : 'Reset Template', style: TextStyle(color: p.danger)),
                    ),
                  ],
                ),
              ],
            ),
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Tutup')),
            ElevatedButton(
              onPressed: () async {
                final cfg = GitHubConfig(
                  owner: ownerCtrl.text.trim(),
                  repo: repoCtrl.text.trim(),
                  branch: branchCtrl.text.trim(),
                  token: tokenCtrl.text.trim(),
                );
                await widget.storage.saveGitHubConfig(cfg);
                setState(() => _ghConfig = cfg);
                Navigator.pop(ctx);
              },
              child: const Text('Simpan'),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _runBuild() async {
    await _saveProject();
    if (!_ghConfig.isValid) {
      setState(() {
        _buildPanelOpen = true;
        _buildTitle = 'Konfigurasi Belum Lengkap';
        _buildLog = 'Isi Owner, Repository, dan Token di Pengaturan GitHub terlebih dahulu.';
      });
      return;
    }

    setState(() {
      _buildPanelOpen = true;
      _buildRunning = true;
      _buildApkUrl = null;
      _buildTitle = 'Memulai Build...';
      _buildLog = '1/3 Mengirim perubahan file ke branch ${_ghConfig.branch}...\n';
    });

    try {
      await _gh.pushFiles(_ghConfig, _files, 'Update from CloudIDE Native Flutter');
      setState(() => _buildLog += '2/3 Memicu workflow build-apk.yml...\n');
      await _gh.triggerWorkflow(_ghConfig);
      setState(() => _buildLog += '3/3 Menunggu status build GitHub Actions...\n');

      for (int i = 0; i < 6; i++) {
        await Future.delayed(const Duration(seconds: 4));
        final status = await _gh.fetchLatestRun(_ghConfig);
        if (status != null) {
          setState(() {
            _buildTitle = 'Build: ${status.status} ${status.conclusion}'.trim();
            _buildApkUrl = status.downloadUrl;
            _buildLog += '• Run #${status.runId}: ${status.status} ${status.conclusion}\n';
          });
          if (status.status == 'completed') break;
        }
      }
    } catch (e) {
      setState(() {
        _buildTitle = 'Build Gagal';
        _buildLog += '\nERROR: $e';
      });
    } finally {
      if (mounted) setState(() => _buildRunning = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final p = IdePalette(widget.darkMode);
    final lines = _codeCtrl.text.isEmpty ? 1 : '\n'.allMatches(_codeCtrl.text).length + 1;

    return Scaffold(
      key: _scaffoldKey,
      backgroundColor: p.bg,
      drawer: _buildDrawer(p),
      appBar: PreferredSize(
        preferredSize: const Size.fromHeight(48),
        child: Container(
          color: p.surface,
          child: SafeArea(
            bottom: false,
            child: Row(
              children: [
                IconButton(
                  icon: Icon(Icons.menu_rounded, color: p.textStrong, size: 22),
                  onPressed: () => _scaffoldKey.currentState?.openDrawer(),
                ),
                Expanded(
                  child: SingleChildScrollView(
                    scrollDirection: Axis.horizontal,
                    child: Row(
                      children: _tabs.map((path) {
                        final active = path == _activeFile;
                        return GestureDetector(
                          onTap: () => _openFile(path),
                          child: Container(
                            margin: const EdgeInsets.symmetric(horizontal: 3, vertical: 6),
                            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                            decoration: BoxDecoration(
                              color: active ? p.bg : Colors.transparent,
                              borderRadius: BorderRadius.circular(10),
                              border: active ? Border.all(color: p.border) : null,
                            ),
                            child: Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                Text(
                                  _fileName(path),
                                  style: TextStyle(
                                    fontSize: 12,
                                    fontWeight: active ? FontWeight.w700 : FontWeight.w500,
                                    color: active ? p.textStrong : p.muted,
                                  ),
                                ),
                                const SizedBox(width: 6),
                                GestureDetector(
                                  onTap: () => _closeTab(path),
                                  child: Icon(Icons.close_rounded, size: 14, color: p.muted),
                                ),
                              ],
                            ),
                          ),
                        );
                      }).toList(),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
      body: Column(
        children: [
          Divider(height: 1, color: p.border),
          if (_searchOpen) _buildSearchBar(p),
          Expanded(
            child: _activeFile.isEmpty
                ? Center(
                    child: Text('Pilih file dari File Explorer untuk mulai mengedit.', style: TextStyle(color: p.muted, fontSize: 13)),
                  )
                : SingleChildScrollView(
                    controller: _editorScroll,
                    padding: const EdgeInsets.symmetric(vertical: 8),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Container(
                          width: 44,
                          padding: const EdgeInsets.only(right: 8, top: 8),
                          color: p.bg,
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.end,
                            children: List.generate(
                              lines,
                              (i) => SizedBox(
                                height: 22,
                                child: Text(
                                  '${i + 1}',
                                  style: TextStyle(
                                    fontFamily: 'monospace',
                                    fontSize: 12,
                                    height: 22 / 12,
                                    color: p.muted.withOpacity(0.7),
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                        Expanded(
                          child: SingleChildScrollView(
                            scrollDirection: Axis.horizontal,
                            child: SizedBox(
                              width: 1200,
                              child: TextField(
                                controller: _codeCtrl,
                                maxLines: null,
                                keyboardType: TextInputType.multiline,
                                style: TextStyle(
                                  fontFamily: 'monospace',
                                  fontSize: 13.5,
                                  height: 22 / 13.5,
                                  color: p.text,
                                ),
                                decoration: const InputDecoration(
                                  border: InputBorder.none,
                                  contentPadding: EdgeInsets.fromLTRB(8, 8, 24, 80),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
          ),
          if (_buildPanelOpen) _buildConsolePanel(p),
          _buildToolbar(p),
        ],
      ),
    );
  }

  Widget _buildDrawer(IdePalette p) {
    final paths = _files.keys.toList()..sort();
    return Drawer(
      backgroundColor: p.surface,
      child: SafeArea(
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(14, 12, 8, 8),
              child: Row(
                children: [
                  Expanded(
                    child: InkWell(
                      onTap: () {
                        Navigator.pop(context);
                        widget.onBackToPicker();
                      },
                      borderRadius: BorderRadius.circular(8),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 4),
                        child: Row(
                          children: [
                            Icon(Icons.swap_horiz_rounded, color: p.accent, size: 18),
                            const SizedBox(width: 6),
                            Expanded(
                              child: Text(
                                widget.project.appName,
                                overflow: TextOverflow.ellipsis,
                                style: TextStyle(fontWeight: FontWeight.w700, fontSize: 14, color: p.textStrong),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                  IconButton(
                    icon: Icon(widget.darkMode ? Icons.light_mode_rounded : Icons.dark_mode_rounded, size: 18, color: p.muted),
                    onPressed: widget.onToggleDark,
                  ),
                  IconButton(
                    icon: Icon(Icons.settings_rounded, size: 18, color: p.muted),
                    onPressed: () {
                      Navigator.pop(context);
                      _openGitHubModal();
                    },
                  ),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 10),
              child: Row(
                children: [
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: () => _createItem(isFolder: false),
                      icon: const Icon(Icons.note_add_outlined, size: 15),
                      label: const Text('File', style: TextStyle(fontSize: 12)),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: () => _createItem(isFolder: true),
                      icon: const Icon(Icons.create_new_folder_outlined, size: 15),
                      label: const Text('Folder', style: TextStyle(fontSize: 12)),
                    ),
                  ),
                ],
              ),
            ),
            Divider(color: p.border, height: 16),
            Expanded(
              child: ListView(
                padding: const EdgeInsets.symmetric(horizontal: 6),
                children: [
                  ...paths.map((path) {
                    final active = path == _activeFile;
                    final pendingDel = _pendingDeletePath == path;
                    return ListTile(
                      dense: true,
                      selected: active,
                      selectedTileColor: p.accent.withOpacity(0.12),
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
                      leading: Icon(Icons.description_outlined, size: 16, color: active ? p.accent : p.muted),
                      title: Text(
                        path,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(fontSize: 12, color: active ? p.textStrong : p.text),
                      ),
                      onTap: () {
                        _openFile(path);
                        Navigator.pop(context);
                      },
                      trailing: IconButton(
                        icon: Icon(
                          pendingDel ? Icons.warning_amber_rounded : Icons.delete_outline_rounded,
                          size: 16,
                          color: pendingDel ? p.danger : p.muted,
                        ),
                        onPressed: () => _confirmDeletePath(path, isFolder: false),
                      ),
                    );
                  }),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildSearchBar(IdePalette p) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      color: p.surfaceAlt,
      child: Row(
        children: [
          Expanded(
            child: TextField(
              controller: _searchCtrl,
              autofocus: true,
              style: TextStyle(fontSize: 13, color: p.textStrong),
              decoration: InputDecoration(
                hintText: 'Cari di file aktif...',
                hintStyle: TextStyle(color: p.muted, fontSize: 12),
                isDense: true,
                border: InputBorder.none,
              ),
              onChanged: _updateSearch,
            ),
          ),
          Text(
            _searchMatches.isEmpty ? '0/0' : '${_searchIdx + 1}/${_searchMatches.length}',
            style: TextStyle(fontSize: 11, color: p.muted),
          ),
          IconButton(icon: const Icon(Icons.keyboard_arrow_up, size: 18), onPressed: () => _jumpToMatch(_searchIdx - 1)),
          IconButton(icon: const Icon(Icons.keyboard_arrow_down, size: 18), onPressed: () => _jumpToMatch(_searchIdx + 1)),
          IconButton(
            icon: const Icon(Icons.close, size: 18),
            onPressed: () => setState(() => _searchOpen = false),
          ),
        ],
      ),
    );
  }

  Widget _buildConsolePanel(IdePalette p) {
    return Container(
      height: 170,
      width: double.infinity,
      decoration: BoxDecoration(
        color: p.surface,
        border: Border(top: BorderSide(color: p.border)),
      ),
      child: Column(
        children: [
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
            child: Row(
              children: [
                Container(
                  width: 8,
                  height: 8,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    color: _buildRunning ? p.warn : p.success,
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(child: Text(_buildTitle, style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: p.textStrong))),
                if (_buildApkUrl != null)
                  IconButton(
                    icon: Icon(Icons.download_rounded, size: 18, color: p.accent),
                    tooltip: 'Salin Link APK',
                    onPressed: () {
                      Clipboard.setData(ClipboardData(text: _buildApkUrl!));
                      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Link APK disalin')));
                    },
                  ),
                IconButton(
                  icon: Icon(Icons.copy_rounded, size: 16, color: p.muted),
                  onPressed: () {
                    Clipboard.setData(ClipboardData(text: _buildLog));
                    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Log disalin')));
                  },
                ),
                IconButton(
                  icon: Icon(Icons.close_rounded, size: 18, color: p.muted),
                  onPressed: () => setState(() => _buildPanelOpen = false),
                ),
              ],
            ),
          ),
          Divider(height: 1, color: p.border),
          Expanded(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(10),
              child: SelectableText(
                _buildLog,
                style: TextStyle(fontFamily: 'monospace', fontSize: 11.5, color: p.text),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildToolbar(IdePalette p) {
    return Container(
      decoration: BoxDecoration(
        color: p.surface,
        border: Border(top: BorderSide(color: p.border)),
      ),
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
      child: SafeArea(
        top: false,
        child: SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          child: Row(
            children: [
              _toolBtn(p, Icons.content_paste_rounded, 'Paste', _pasteFromClipboard),
              _toolBtn(p, Icons.undo_rounded, 'Undo', _undo),
              _toolBtn(p, Icons.redo_rounded, 'Redo', _redo),
              _toolBtn(p, Icons.search_rounded, 'Cari', () => setState(() => _searchOpen = !_searchOpen)),
              _toolBtn(p, Icons.chevron_left_rounded, 'Kiri', () => _moveCursor(-1)),
              _toolBtn(p, Icons.chevron_right_rounded, 'Kanan', () => _moveCursor(1)),
              _toolBtn(p, Icons.save_rounded, 'Simpan', _saveProject),
              _toolBtn(p, Icons.play_arrow_rounded, 'Run Build', _runBuild, color: p.success),
              _toolBtn(p, Icons.close_rounded, 'Tutup Tab', () {
                if (_activeFile.isNotEmpty) _closeTab(_activeFile);
              }, color: p.danger),
            ],
          ),
        ),
      ),
    );
  }

  Widget _toolBtn(IdePalette p, IconData icon, String tip, VoidCallback onTap, {Color? color}) {
    return IconButton(
      onPressed: onTap,
      tooltip: tip,
      icon: Icon(icon, size: 20, color: color ?? p.textStrong),
      visualDensity: VisualDensity.compact,
    );
  }
}
