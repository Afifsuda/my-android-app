import 'dart:async';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import '../models/ide_models.dart';
import '../services/github_service.dart';
import '../services/storage_service.dart';
import '../services/syntax_highlighter.dart';
import '../widgets/custom_ui.dart';
import '../widgets/ide_icons.dart';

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
  final _gh = GitHubService();
  final _editorFocus = FocusNode();
  final _editorScroll = ScrollController();
  final _searchCtrl = TextEditingController();
  final _searchFocus = FocusNode();

  late Map<String, String> _files;
  late Set<String> _folders;
  late Set<String> _expanded;
  late List<String> _tabs;
  late String _activeFile;
  late SyntaxTextController _codeCtrl;

  final List<String> _undoStack = [];
  final List<String> _redoStack = [];
  bool _suppressHistory = false;

  bool _drawerOpen = false;
  bool _searchOpen = false;
  bool _buildPanelOpen = false;
  bool _buildRunning = false;
  bool _ghModalOpen = false;
  bool _createModalOpen = false;
  bool _createIsFolder = false;
  final _createNameCtrl = TextEditingController();

  String _buildTitle = 'Build Console';
  String _buildLog = 'Siap menjalankan build via GitHub Actions.';
  String? _buildApkUrl;

  String? _toastText;
  Timer? _toastTimer;

  List<int> _searchMatches = [];
  int _searchIdx = 0;

  GitHubConfig _ghConfig = const GitHubConfig();
  final _ghOwnerCtrl = TextEditingController();
  final _ghRepoCtrl = TextEditingController();
  final _ghBranchCtrl = TextEditingController();
  final _ghTokenCtrl = TextEditingController();
  bool _ghObscure = true;
  bool _confirmReset = false;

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
    _toastTimer?.cancel();
    _deleteTimer?.cancel();
    _codeCtrl.removeListener(_onCodeChanged);
    _codeCtrl.dispose();
    _editorFocus.dispose();
    _editorScroll.dispose();
    _searchCtrl.dispose();
    _searchFocus.dispose();
    _createNameCtrl.dispose();
    _ghOwnerCtrl.dispose();
    _ghRepoCtrl.dispose();
    _ghBranchCtrl.dispose();
    _ghTokenCtrl.dispose();
    super.dispose();
  }

  void _showToast(String text) {
    _toastTimer?.cancel();
    setState(() => _toastText = text);
    _toastTimer = Timer(const Duration(milliseconds: 1600), () {
      if (mounted) setState(() => _toastText = null);
    });
  }

  Future<void> _loadGh() async {
    final cfg = await widget.storage.loadGitHubConfig();
    final effective = cfg.branch.isEmpty
        ? GitHubConfig(owner: cfg.owner, repo: cfg.repo, branch: widget.project.branch, token: cfg.token)
        : cfg;
    if (mounted) {
      setState(() {
        _ghConfig = effective;
        _ghOwnerCtrl.text = effective.owner;
        _ghRepoCtrl.text = effective.repo;
        _ghBranchCtrl.text = effective.branch;
        _ghTokenCtrl.text = effective.token;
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
    _showToast('Perubahan disimpan');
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
    _editorFocus.requestFocus();
  }

  Future<void> _pasteClipboard() async {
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
    var idx = i % _searchMatches.length;
    if (idx < 0) idx += _searchMatches.length;
    final start = _searchMatches[idx];
    final end = start + _searchCtrl.text.length;
    setState(() => _searchIdx = idx);
    _codeCtrl.selection = TextSelection(baseOffset: start, extentOffset: end);
  }

  void _openCreateModal(bool isFolder) {
    _createNameCtrl.clear();
    setState(() {
      _createIsFolder = isFolder;
      _createModalOpen = true;
    });
  }

  Future<void> _submitCreateItem() async {
    final name = _createNameCtrl.text.trim();
    if (name.isEmpty) return;
    setState(() {
      if (_createIsFolder) {
        _folders.add(name);
        _expanded.add(name);
      } else {
        _files[name] = '';
        _openFile(name);
      }
      _createModalOpen = false;
    });
    await _saveProject();
  }

  void _confirmDeletePath(String path) {
    if (_pendingDeletePath == path) {
      _deleteTimer?.cancel();
      setState(() {
        _files.remove(path);
        _tabs.remove(path);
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

  Future<void> _runBuild() async {
    await _saveProject();
    if (!_ghConfig.isValid) {
      setState(() {
        _buildPanelOpen = true;
        _buildTitle = 'Konfigurasi Belum Lengkap';
        _buildLog = 'Isi Owner, Repository, dan Token di pengaturan GitHub terlebih dahulu.';
      });
      return;
    }

    setState(() {
      _buildPanelOpen = true;
      _buildRunning = true;
      _buildApkUrl = null;
      _buildTitle = 'Memulai Build...';
      _buildLog = '1/3 Push file ke branch ${_ghConfig.branch}...\n';
    });

    try {
      await _gh.pushFiles(_ghConfig, _files, 'Update from CloudIDE Native Flutter');
      setState(() => _buildLog += '2/3 Memicu build-apk.yml...\n');
      await _gh.triggerWorkflow(_ghConfig);
      setState(() => _buildLog += '3/3 Memantau status build...\n');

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
    final lineCount = _codeCtrl.text.isEmpty ? 1 : '\n'.allMatches(_codeCtrl.text).length + 1;

    return ColoredBox(
      color: p.bg,
      child: Stack(
        children: [
          // Main layout column
          SafeArea(
            child: Column(
              children: [
                _buildTopBar(p),
                Container(height: 1, color: p.border),
                Expanded(
                  child: Stack(
                    children: [
                      _buildEditorBody(p, lineCount),
                      if (_searchOpen)
                        Positioned(
                          top: 10,
                          left: 12,
                          right: 12,
                          child: _buildSearchCapsule(p),
                        ),
                    ],
                  ),
                ),
                if (_buildPanelOpen) _buildConsolePanel(p),
                _buildBottomDock(p),
              ],
            ),
          ),

          // Custom slide-over File Explorer drawer
          if (_drawerOpen)
            Positioned.fill(
              child: GestureDetector(
                onTap: () => setState(() => _drawerOpen = false),
                child: ColoredBox(color: p.overlay),
              ),
            ),
          AnimatedPositioned(
            duration: const Duration(milliseconds: 210),
            curve: Curves.easeOutCubic,
            top: 0,
            bottom: 0,
            left: _drawerOpen ? 0 : -280,
            width: 272,
            child: _buildExplorerDrawer(p),
          ),

          // Custom GitHub Settings Modal Overlay
          if (_ghModalOpen) _buildGitHubModal(p),

          // Custom Create File/Folder Modal Overlay
          if (_createModalOpen) _buildCreateModal(p),

          // Custom Floating Toast Pill
          if (_toastText != null)
            Positioned(
              bottom: 72,
              left: 0,
              right: 0,
              child: Center(
                child: Container(
                  padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
                  decoration: BoxDecoration(
                    color: p.textStrong,
                    borderRadius: BorderRadius.circular(999),
                  ),
                  child: Text(
                    _toastText!,
                    style: TextStyle(color: p.bg, fontSize: 12, fontWeight: FontWeight.w600, decoration: TextDecoration.none),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }

  Widget _buildTopBar(IdePalette p) {
    return Container(
      height: 46,
      color: p.surface,
      padding: const EdgeInsets.symmetric(horizontal: 6),
      child: Row(
        children: [
          CustomIconBtn(
            icon: 'menu',
            color: p.textStrong,
            size: 34,
            iconSize: 18,
            onTap: () => setState(() => _drawerOpen = !_drawerOpen),
          ),
          const SizedBox(width: 4),
          Expanded(
            child: SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: Row(
                children: _tabs.map((path) {
                  final active = path == _activeFile;
                  return GestureDetector(
                    onTap: () => _openFile(path),
                    child: Container(
                      margin: const EdgeInsets.only(right: 5),
                      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
                      decoration: BoxDecoration(
                        color: active ? p.bg : const Color(0x00000000),
                        borderRadius: BorderRadius.circular(9),
                        border: active ? Border.all(color: p.border) : null,
                      ),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(
                            _fileName(path),
                            style: TextStyle(
                              fontSize: 11.5,
                              fontWeight: active ? FontWeight.w700 : FontWeight.w500,
                              color: active ? p.textStrong : p.muted,
                              decoration: TextDecoration.none,
                            ),
                          ),
                          const SizedBox(width: 6),
                          GestureDetector(
                            onTap: () => _closeTab(path),
                            child: IdeIcon('close', size: 12, color: p.muted),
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
    );
  }

  Widget _buildEditorBody(IdePalette p, int lineCount) {
    if (_activeFile.isEmpty) {
      return Center(
        child: Text(
          'Pilih file dari File Explorer untuk mulai mengedit.',
          style: TextStyle(color: p.muted, fontSize: 12.5, decoration: TextDecoration.none),
        ),
      );
    }

    return GestureDetector(
      onTap: () => _editorFocus.requestFocus(),
      child: SingleChildScrollView(
        controller: _editorScroll,
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Container(
              width: 44,
              padding: const EdgeInsets.only(right: 8),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: List.generate(
                  lineCount,
                  (i) => SizedBox(
                    height: 22,
                    child: Text(
                      '${i + 1}',
                      style: TextStyle(
                        fontFamily: 'monospace',
                        fontSize: 12,
                        height: 22 / 12,
                        color: p.subtle,
                        decoration: TextDecoration.none,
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
                  width: 1400,
                  child: Padding(
                    padding: const EdgeInsets.only(left: 6, right: 28, bottom: 96),
                    child: EditableText(
                      controller: _codeCtrl,
                      focusNode: _editorFocus,
                      maxLines: null,
                      keyboardType: TextInputType.multiline,
                      style: TextStyle(
                        fontFamily: 'monospace',
                        fontSize: 13.5,
                        height: 22 / 13.5,
                        color: p.text,
                        decoration: TextDecoration.none,
                      ),
                      cursorColor: p.textStrong,
                      backgroundCursorColor: p.accentSoft,
                      selectionColor: p.selection,
                    ),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildSearchCapsule(IdePalette p) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      decoration: BoxDecoration(
        color: p.surface,
        borderRadius: BorderRadius.circular(999),
        border: Border.all(color: p.border),
        boxShadow: [
          BoxShadow(
            color: Color(widget.darkMode ? 0x55000000 : 0x180F172A),
            blurRadius: 14,
            offset: const Offset(0, 4),
          ),
        ],
      ),
      child: Row(
        children: [
          IdeIcon('search', size: 15, color: p.muted),
          const SizedBox(width: 8),
          Expanded(
            child: EditableText(
              controller: _searchCtrl,
              focusNode: _searchFocus,
              autofocus: true,
              maxLines: 1,
              style: TextStyle(fontSize: 12.5, color: p.textStrong, decoration: TextDecoration.none),
              cursorColor: p.accent,
              backgroundCursorColor: p.accentSoft,
              selectionColor: p.selection,
              onChanged: _updateSearch,
            ),
          ),
          Text(
            _searchMatches.isEmpty ? '0/0' : '${_searchIdx + 1}/${_searchMatches.length}',
            style: TextStyle(fontSize: 10.5, fontWeight: FontWeight.w600, color: p.muted, decoration: TextDecoration.none),
          ),
          const SizedBox(width: 4),
          CustomIconBtn(icon: 'chevron_up', color: p.textStrong, size: 26, iconSize: 14, onTap: () => _jumpToMatch(_searchIdx - 1)),
          CustomIconBtn(icon: 'chevron_down', color: p.textStrong, size: 26, iconSize: 14, onTap: () => _jumpToMatch(_searchIdx + 1)),
          CustomIconBtn(icon: 'close', color: p.muted, size: 26, iconSize: 14, onTap: () => setState(() => _searchOpen = false)),
        ],
      ),
    );
  }

  Widget _buildExplorerDrawer(IdePalette p) {
    final paths = _files.keys.toList()..sort();
    return Container(
      decoration: BoxDecoration(
        color: p.surface,
        border: Border(right: BorderSide(color: p.border)),
      ),
      child: SafeArea(
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(12, 10, 8, 8),
              child: Row(
                children: [
                  Expanded(
                    child: GestureDetector(
                      onTap: () {
                        setState(() => _drawerOpen = false);
                        widget.onBackToPicker();
                      },
                      child: Row(
                        children: [
                          IdeIcon('swap', size: 16, color: p.accent),
                          const SizedBox(width: 7),
                          Expanded(
                            child: Text(
                              widget.project.appName,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(fontSize: 13.5, fontWeight: FontWeight.w800, color: p.textStrong, decoration: TextDecoration.none),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  CustomIconBtn(
                    icon: widget.darkMode ? 'sun' : 'moon',
                    color: p.muted,
                    size: 30,
                    iconSize: 15,
                    onTap: widget.onToggleDark,
                  ),
                  CustomIconBtn(
                    icon: 'settings',
                    color: p.muted,
                    size: 30,
                    iconSize: 15,
                    onTap: () {
                      setState(() {
                        _drawerOpen = false;
                        _confirmReset = false;
                        _ghModalOpen = true;
                      });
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
                    child: CustomButton(
                      label: 'File',
                      icon: 'file_plus',
                      bg: p.bg,
                      fg: p.textStrong,
                      borderColor: p.border,
                      fontSize: 11.5,
                      padding: const EdgeInsets.symmetric(vertical: 7),
                      radius: 9,
                      expand: true,
                      onTap: () => _openCreateModal(false),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: CustomButton(
                      label: 'Folder',
                      icon: 'folder',
                      bg: p.bg,
                      fg: p.textStrong,
                      borderColor: p.border,
                      fontSize: 11.5,
                      padding: const EdgeInsets.symmetric(vertical: 7),
                      radius: 9,
                      expand: true,
                      onTap: () => _openCreateModal(true),
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 10),
            Container(height: 1, color: p.border),
            Expanded(
              child: ListView(
                padding: const EdgeInsets.all(8),
                children: paths.map((path) {
                  final active = path == _activeFile;
                  final pending = _pendingDeletePath == path;
                  return Container(
                    margin: const EdgeInsets.only(bottom: 3),
                    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
                    decoration: BoxDecoration(
                      color: active ? p.accentSoft : const Color(0x00000000),
                      borderRadius: BorderRadius.circular(8),
                    ),
                    child: Row(
                      children: [
                        Expanded(
                          child: GestureDetector(
                            behavior: HitTestBehavior.opaque,
                            onTap: () {
                              _openFile(path);
                              setState(() => _drawerOpen = false);
                            },
                            child: Row(
                              children: [
                                IdeIcon('file', size: 14, color: active ? p.accent : p.muted),
                                const SizedBox(width: 7),
                                Expanded(
                                  child: Text(
                                    path,
                                    overflow: TextOverflow.ellipsis,
                                    style: TextStyle(
                                      fontSize: 11.5,
                                      fontWeight: active ? FontWeight.w700 : FontWeight.w400,
                                      color: active ? p.textStrong : p.text,
                                      decoration: TextDecoration.none,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                        CustomIconBtn(
                          icon: 'trash',
                          color: pending ? p.danger : p.subtle,
                          size: 26,
                          iconSize: 13,
                          onTap: () => _confirmDeletePath(path),
                        ),
                      ],
                    ),
                  );
                }).toList(),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildConsolePanel(IdePalette p) {
    return Container(
      height: 165,
      decoration: BoxDecoration(
        color: p.surface,
        border: Border(top: BorderSide(color: p.border)),
      ),
      child: Column(
        children: [
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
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
                Expanded(
                  child: Text(_buildTitle, style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none)),
                ),
                if (_buildApkUrl != null)
                  CustomIconBtn(
                    icon: 'download',
                    color: p.accent,
                    size: 28,
                    iconSize: 15,
                    onTap: () {
                      Clipboard.setData(ClipboardData(text: _buildApkUrl!));
                      _showToast('Link APK disalin');
                    },
                  ),
                CustomIconBtn(
                  icon: 'copy',
                  color: p.muted,
                  size: 28,
                  iconSize: 14,
                  onTap: () {
                    Clipboard.setData(ClipboardData(text: _buildLog));
                    _showToast('Log disalin');
                  },
                ),
                CustomIconBtn(
                  icon: 'close',
                  color: p.muted,
                  size: 28,
                  iconSize: 14,
                  onTap: () => setState(() => _buildPanelOpen = false),
                ),
              ],
            ),
          ),
          Container(height: 1, color: p.border),
          Expanded(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(10),
              child: Align(
                alignment: Alignment.topLeft,
                child: Text(
                  _buildLog,
                  style: TextStyle(fontFamily: 'monospace', fontSize: 11, color: p.text, decoration: TextDecoration.none),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildBottomDock(IdePalette p) {
    return Container(
      decoration: BoxDecoration(
        color: p.surface,
        border: Border(top: BorderSide(color: p.border)),
      ),
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 6),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Row(
          children: [
            CustomIconBtn(icon: 'paste', color: p.textStrong, onTap: _pasteClipboard),
            CustomIconBtn(icon: 'undo', color: p.textStrong, onTap: _undo),
            CustomIconBtn(icon: 'redo', color: p.textStrong, onTap: _redo),
            CustomIconBtn(icon: 'search', color: _searchOpen ? p.accent : p.textStrong, onTap: () => setState(() => _searchOpen = !_searchOpen)),
            CustomIconBtn(icon: 'chevron_left', color: p.textStrong, onTap: () => _moveCursor(-1)),
            CustomIconBtn(icon: 'chevron_right', color: p.textStrong, onTap: () => _moveCursor(1)),
            CustomIconBtn(icon: 'save', color: p.accent, onTap: _saveProject),
            CustomIconBtn(icon: 'play', color: p.success, bg: p.success.withOpacity(0.12), onTap: _runBuild),
            CustomIconBtn(
              icon: 'close',
              color: p.danger,
              onTap: () {
                if (_activeFile.isNotEmpty) _closeTab(_activeFile);
              },
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildGitHubModal(IdePalette p) {
    return Positioned.fill(
      child: Stack(
        children: [
          GestureDetector(
            onTap: () => setState(() => _ghModalOpen = false),
            child: ColoredBox(color: p.overlay),
          ),
          Center(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(18),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 400),
                child: Container(
                  padding: const EdgeInsets.all(18),
                  decoration: BoxDecoration(
                    color: p.surface,
                    borderRadius: BorderRadius.circular(18),
                    border: Border.all(color: p.border),
                  ),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Row(
                        children: [
                          Expanded(
                            child: Text('Pengaturan GitHub', style: TextStyle(fontSize: 15, fontWeight: FontWeight.w800, color: p.textStrong, decoration: TextDecoration.none)),
                          ),
                          CustomIconBtn(
                            icon: 'close',
                            color: p.muted,
                            size: 28,
                            iconSize: 15,
                            onTap: () => setState(() => _ghModalOpen = false),
                          ),
                        ],
                      ),
                      const SizedBox(height: 12),
                      CustomInput(label: 'Owner', controller: _ghOwnerCtrl, palette: p, monospace: true),
                      const SizedBox(height: 8),
                      CustomInput(label: 'Repository', controller: _ghRepoCtrl, palette: p, monospace: true),
                      const SizedBox(height: 8),
                      CustomInput(label: 'Branch', controller: _ghBranchCtrl, palette: p, monospace: true),
                      const SizedBox(height: 8),
                      CustomInput(
                        label: 'Personal Access Token',
                        controller: _ghTokenCtrl,
                        palette: p,
                        obscureText: _ghObscure,
                        monospace: true,
                        trailing: CustomIconBtn(
                          icon: 'eye',
                          color: _ghObscure ? p.muted : p.accent,
                          size: 24,
                          iconSize: 14,
                          onTap: () => setState(() => _ghObscure = !_ghObscure),
                        ),
                      ),
                      const SizedBox(height: 12),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: [
                          CustomButton(
                            label: 'Pull',
                            icon: 'download',
                            bg: p.bg,
                            fg: p.textStrong,
                            borderColor: p.border,
                            fontSize: 11.5,
                            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7),
                            onTap: () async {
                              final cfg = GitHubConfig(owner: _ghOwnerCtrl.text, repo: _ghRepoCtrl.text, branch: _ghBranchCtrl.text, token: _ghTokenCtrl.text);
                              if (!cfg.isValid) return;
                              try {
                                final pulled = await _gh.pullFiles(cfg);
                                setState(() {
                                  _files = pulled;
                                  if (_files.isNotEmpty) _openFile(_files.keys.first);
                                });
                                _showToast('Pull berhasil (${pulled.length} file)');
                              } catch (e) {
                                _showToast('Pull gagal');
                              }
                            },
                          ),
                          CustomButton(
                            label: 'Commits',
                            icon: 'history',
                            bg: p.bg,
                            fg: p.textStrong,
                            borderColor: p.border,
                            fontSize: 11.5,
                            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7),
                            onTap: () async {
                              final cfg = GitHubConfig(owner: _ghOwnerCtrl.text, repo: _ghRepoCtrl.text, branch: _ghBranchCtrl.text, token: _ghTokenCtrl.text);
                              if (!cfg.isValid) return;
                              try {
                                final commits = await _gh.fetchCommits(cfg);
                                setState(() {
                                  _ghModalOpen = false;
                                  _buildPanelOpen = true;
                                  _buildTitle = 'Commits (${cfg.branch})';
                                  _buildLog = commits.map((c) => '${c.sha} • ${c.message} (${c.author})').join('\n');
                                });
                              } catch (_) {
                                _showToast('Gagal memuat commit');
                              }
                            },
                          ),
                          CustomButton(
                            label: _confirmReset ? 'Tap lagi: Reset!' : 'Reset',
                            bg: p.danger.withOpacity(0.12),
                            fg: p.danger,
                            fontSize: 11.5,
                            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7),
                            onTap: () {
                              if (!_confirmReset) {
                                setState(() => _confirmReset = true);
                                return;
                              }
                              final tpl = findTemplate(widget.project.type);
                              setState(() {
                                _files = Map<String, String>.from(tpl.files);
                                _folders = Set<String>.from(tpl.folders);
                                _expanded = Set<String>.from(tpl.expandedFolders);
                                _tabs = [tpl.defaultPath];
                                _openFile(tpl.defaultPath);
                                _ghModalOpen = false;
                                _confirmReset = false;
                              });
                              _saveProject();
                            },
                          ),
                        ],
                      ),
                      const SizedBox(height: 14),
                      CustomButton(
                        label: 'Simpan Konfigurasi',
                        bg: p.accent,
                        fg: const Color(0xFFFFFFFF),
                        expand: true,
                        onTap: () async {
                          final cfg = GitHubConfig(
                            owner: _ghOwnerCtrl.text.trim(),
                            repo: _ghRepoCtrl.text.trim(),
                            branch: _ghBranchCtrl.text.trim(),
                            token: _ghTokenCtrl.text.trim(),
                          );
                          await widget.storage.saveGitHubConfig(cfg);
                          setState(() {
                            _ghConfig = cfg;
                            _ghModalOpen = false;
                          });
                          _showToast('Konfigurasi GitHub disimpan');
                        },
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildCreateModal(IdePalette p) {
    return Positioned.fill(
      child: Stack(
        children: [
          GestureDetector(
            onTap: () => setState(() => _createModalOpen = false),
            child: ColoredBox(color: p.overlay),
          ),
          Center(
            child: Padding(
              padding: const EdgeInsets.all(20),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 340),
                child: Container(
                  padding: const EdgeInsets.all(16),
                  decoration: BoxDecoration(
                    color: p.surface,
                    borderRadius: BorderRadius.circular(16),
                    border: Border.all(color: p.border),
                  ),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text(
                        _createIsFolder ? 'Folder Baru' : 'File Baru',
                        style: TextStyle(fontSize: 14, fontWeight: FontWeight.w800, color: p.textStrong, decoration: TextDecoration.none),
                      ),
                      const SizedBox(height: 10),
                      CustomInput(
                        controller: _createNameCtrl,
                        palette: p,
                        autofocus: true,
                        hint: _createIsFolder ? 'nama_folder' : 'lib/screen_baru.dart',
                        monospace: true,
                      ),
                      const SizedBox(height: 12),
                      Row(
                        children: [
                          Expanded(
                            child: CustomButton(
                              label: 'Batal',
                              bg: p.bg,
                              fg: p.muted,
                              borderColor: p.border,
                              expand: true,
                              onTap: () => setState(() => _createModalOpen = false),
                            ),
                          ),
                          const SizedBox(width: 8),
                          Expanded(
                            child: CustomButton(
                              label: 'Buat',
                              bg: p.accent,
                              fg: const Color(0xFFFFFFFF),
                              expand: true,
                              onTap: _submitCreateItem,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
