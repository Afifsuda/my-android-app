import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../models.dart';

class SyntaxCodeController extends TextEditingController {
  bool isDark;
  SyntaxCodeController({super.text, required this.isDark});

  static final _tokenRe = RegExp(
    r'(//.*|"(?:[^"\\]|\\.)*"|\x27(?:[^\x27\\]|\\.)*\x27|\b(package|import|class|override|fun|val|var|return|void|const|extends|pub|fn|use|loop|if|else|console|log|android|plugins|defaultConfig)\b|\b\d+\b)',
    multiLine: true,
  );

  @override
  TextSpan buildTextSpan({required BuildContext context, TextStyle? style, required bool withComposing}) {
    final base = style ?? const TextStyle();
    final kwCol = isDark ? const Color(0xFFF47067) : const Color(0xFFCF222E);
    final strCol = isDark ? const Color(0xFF96D0FF) : const Color(0xFF0A3069);
    final cmtCol = isDark ? const Color(0xFF768390) : const Color(0xFF64748B);
    final numCol = isDark ? const Color(0xFF6CB6FF) : const Color(0xFF0550AE);

    final spans = <InlineSpan>[];
    int last = 0;
    for (final m in _tokenRe.allMatches(text)) {
      if (m.start > last) {
        spans.add(TextSpan(text: text.substring(last, m.start), style: base));
      }
      final tok = m.group(0)!;
      Color c = kwCol;
      if (tok.startsWith('//')) {
        c = cmtCol;
      } else if (tok.startsWith('"') || tok.startsWith("'")) {
        c = strCol;
      } else if (RegExp(r'^\d+$').hasMatch(tok)) {
        c = numCol;
      }
      spans.add(TextSpan(text: tok, style: base.copyWith(color: c)));
      last = m.end;
    }
    if (last < text.length) {
      spans.add(TextSpan(text: text.substring(last), style: base));
    }
    return TextSpan(style: base, children: spans);
  }
}

class EditorScreen extends StatefulWidget {
  final ProjectRecord project;
  final bool isDark;
  final GitHubConfig ghConfig;
  final VoidCallback onToggleTheme;
  final Future<void> Function(GitHubConfig) onSaveGhConfig;
  final VoidCallback onExitToStart;

  const EditorScreen({
    super.key,
    required this.project,
    required this.isDark,
    required this.ghConfig,
    required this.onToggleTheme,
    required this.onSaveGhConfig,
    required this.onExitToStart,
  });

  @override
  State<EditorScreen> createState() => _EditorScreenState();
}

class _EditorScreenState extends State<EditorScreen> {
  late List<ProjectFile> _files;
  int _activeIdx = 0;
  bool _explorerOpen = false;
  bool _searchOpen = false;
  bool _buildPanelOpen = false;
  String _buildLog = '';

  late SyntaxCodeController _codeCtrl;
  final _searchCtrl = TextEditingController();
  final _scrollCtrl = ScrollController();
  final _undoHistory = <String>[];
  final _redoHistory = <String>[];
  String _lastSnapshot = '';
  int _lineCount = 1;
  List<int> _searchMatches = [];
  int _searchCursor = 0;

  String get _filesKey => 'ide_flutter_files_${widget.project.id}';

  @override
  void initState() {
    super.initState();
    _files = defaultFilesFor(widget.project);
    _codeCtrl = SyntaxCodeController(text: _files.first.content, isDark: widget.isDark);
    _lastSnapshot = _codeCtrl.text;
    _lineCount = _countLines(_codeCtrl.text);
    _codeCtrl.addListener(_onCodeChanged);
    _searchCtrl.addListener(_recomputeSearch);
    _loadFiles();
  }

  @override
  void didUpdateWidget(covariant EditorScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.isDark != widget.isDark) {
      _codeCtrl.isDark = widget.isDark;
    }
  }

  @override
  void dispose() {
    _codeCtrl.removeListener(_onCodeChanged);
    _codeCtrl.dispose();
    _searchCtrl.dispose();
    _scrollCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadFiles() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_filesKey);
    if (raw == null || raw.isEmpty) return;
    try {
      final list = jsonDecode(raw) as List<dynamic>;
      final loaded = list.whereType<Map<String, dynamic>>().map(ProjectFile.fromJson).toList();
      if (loaded.isNotEmpty && mounted) {
        setState(() {
          _files = loaded;
          _activeIdx = 0;
          _codeCtrl.text = _files.first.content;
          _lastSnapshot = _codeCtrl.text;
          _lineCount = _countLines(_codeCtrl.text);
        });
      }
    } catch (_) {}
  }

  Future<void> _saveAllFiles() async {
    _files[_activeIdx].content = _codeCtrl.text;
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_filesKey, jsonEncode(_files.map((f) => f.toJson()).toList()));
    _toast('Tersimpan!');
  }

  int _countLines(String s) => '\n'.allMatches(s).length + 1;

  void _onCodeChanged() {
    if (_codeCtrl.text != _lastSnapshot) {
      _undoHistory.add(_lastSnapshot);
      if (_undoHistory.length > 40) _undoHistory.removeAt(0);
      _redoHistory.clear();
      _lastSnapshot = _codeCtrl.text;
      _files[_activeIdx].content = _codeCtrl.text;
    }
    final c = _countLines(_codeCtrl.text);
    if (c != _lineCount) setState(() => _lineCount = c);
    if (_searchOpen) _recomputeSearch();
  }

  void _switchTab(int idx) {
    if (idx < 0 || idx >= _files.length || idx == _activeIdx) return;
    _files[_activeIdx].content = _codeCtrl.text;
    setState(() {
      _activeIdx = idx;
      _explorerOpen = false;
      _undoHistory.clear();
      _redoHistory.clear();
      _lastSnapshot = _files[idx].content;
      _codeCtrl.text = _files[idx].content;
      _lineCount = _countLines(_codeCtrl.text);
    });
    if (_searchOpen) _recomputeSearch();
  }

  void _undo() {
    if (_undoHistory.isEmpty) {
      _toast('Tidak ada Undo');
      return;
    }
    _redoHistory.add(_codeCtrl.text);
    final prev = _undoHistory.removeLast();
    _lastSnapshot = prev;
    _codeCtrl.value = TextEditingValue(text: prev, selection: TextSelection.collapsed(offset: prev.length));
  }

  void _redo() {
    if (_redoHistory.isEmpty) {
      _toast('Tidak ada Redo');
      return;
    }
    _undoHistory.add(_codeCtrl.text);
    final nxt = _redoHistory.removeLast();
    _lastSnapshot = nxt;
    _codeCtrl.value = TextEditingValue(text: nxt, selection: TextSelection.collapsed(offset: nxt.length));
  }

  void _moveCursor(int delta) {
    final pos = _codeCtrl.selection.baseOffset;
    if (pos < 0) return;
    final next = (pos + delta).clamp(0, _codeCtrl.text.length);
    _codeCtrl.selection = TextSelection.collapsed(offset: next);
  }

  Future<void> _paste() async {
    final data = await Clipboard.getData(Clipboard.kTextPlain);
    final txt = data?.text;
    if (txt == null || txt.isEmpty) {
      _toast('Clipboard kosong');
      return;
    }
    final sel = _codeCtrl.selection;
    final start = sel.isValid ? sel.start : _codeCtrl.text.length;
    final end = sel.isValid ? sel.end : _codeCtrl.text.length;
    final updated = _codeCtrl.text.replaceRange(start, end, txt);
    _codeCtrl.value = TextEditingValue(text: updated, selection: TextSelection.collapsed(offset: start + txt.length));
  }

  void _recomputeSearch() {
    final q = _searchCtrl.text.toLowerCase();
    final hits = <int>[];
    if (q.isNotEmpty) {
      final t = _codeCtrl.text.toLowerCase();
      int i = 0;
      while (true) {
        final f = t.indexOf(q, i);
        if (f == -1) break;
        hits.add(f);
        i = f + q.length;
      }
    }
    setState(() {
      _searchMatches = hits;
      _searchCursor = 0;
    });
  }

  void _jumpSearch(int delta) {
    if (_searchMatches.isEmpty) return;
    setState(() {
      _searchCursor = (_searchCursor + delta + _searchMatches.length) % _searchMatches.length;
    });
    final pos = _searchMatches[_searchCursor];
    _codeCtrl.selection = TextSelection(baseOffset: pos, extentOffset: pos + _searchCtrl.text.length);
  }

  void _toast(String msg) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(msg, style: const TextStyle(fontSize: 12)),
          duration: const Duration(milliseconds: 1200),
          behavior: SnackBarBehavior.floating,
          shape: const StadiumBorder(),
        ),
      );
  }

  void _showGitHubModal() {
    final ownerCtrl = TextEditingController(text: widget.ghConfig.owner);
    final repoCtrl = TextEditingController(text: widget.ghConfig.repo);
    final tokenCtrl = TextEditingController(text: widget.ghConfig.token);
    bool obscure = true;
    showDialog(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setModalState) {
          final dark = widget.isDark;
          final titleCol = dark ? const Color(0xFFCDD9E5) : const Color(0xFF1E293B);
          return AlertDialog(
            backgroundColor: dark ? const Color(0xFF2D333B) : Colors.white,
            shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
            title: Text('Pengaturan GitHub Actions', style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: titleCol)),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  TextField(controller: ownerCtrl, decoration: const InputDecoration(labelText: 'Username', isDense: true)),
                  const SizedBox(height: 8),
                  TextField(controller: repoCtrl, decoration: const InputDecoration(labelText: 'Nama Repo', isDense: true)),
                  const SizedBox(height: 8),
                  TextField(
                    controller: tokenCtrl,
                    obscureText: obscure,
                    decoration: InputDecoration(
                      labelText: 'Personal Access Token (PAT)',
                      hintText: 'ghp_xxxxxxxxxxxx',
                      isDense: true,
                      suffixIcon: IconButton(
                        icon: Icon(obscure ? Icons.visibility_outlined : Icons.visibility_off_outlined, size: 18),
                        onPressed: () => setModalState(() => obscure = !obscure),
                      ),
                    ),
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Tutup')),
              ElevatedButton(
                style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF2563EB), foregroundColor: Colors.white),
                onPressed: () {
                  widget.onSaveGhConfig(GitHubConfig(
                    owner: ownerCtrl.text.trim().isEmpty ? 'Afifsuda' : ownerCtrl.text.trim(),
                    repo: repoCtrl.text.trim().isEmpty ? 'my-android-app' : repoCtrl.text.trim(),
                    token: tokenCtrl.text.trim(),
                  ));
                  Navigator.pop(ctx);
                  _toast('Konfigurasi GitHub disimpan');
                },
                child: const Text('Simpan'),
              ),
            ],
          );
        },
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final dark = widget.isDark;
    final bg = dark ? const Color(0xFF22272E) : Colors.white;
    final card = dark ? const Color(0xFF2D333B) : Colors.white;
    final border = dark ? const Color(0xFF444C56) : const Color(0xFFE2E8F0);
    final subtleBorder = dark ? const Color(0xFF373E47) : const Color(0xFFF1F5F9);
    final textCol = dark ? const Color(0xFFADBAC7) : const Color(0xFF1E293B);
    final mutedCol = dark ? const Color(0xFF636E7B) : const Color(0xFF94A3B8);
    final tpl = templateByKey(widget.project.type);

    return Scaffold(
      backgroundColor: bg,
      body: SafeArea(
        child: Stack(
          children: [
            SingleChildScrollView(
              controller: _scrollCtrl,
              padding: const EdgeInsets.only(top: 64, bottom: 92),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Container(
                    width: 44,
                    padding: const EdgeInsets.only(right: 8, left: 4, top: 8, bottom: 80),
                    decoration: BoxDecoration(
                      border: Border(right: BorderSide(color: subtleBorder)),
                    ),
                    child: Text(
                      List.generate(_lineCount, (i) => '${i + 1}').join('\n'),
                      textAlign: TextAlign.right,
                      style: TextStyle(fontFamily: 'monospace', fontSize: 12.5, height: 1.55, color: mutedCol),
                    ),
                  ),
                  Expanded(
                    child: SingleChildScrollView(
                      scrollDirection: Axis.horizontal,
                      child: SizedBox(
                        width: 900,
                        child: TextField(
                          controller: _codeCtrl,
                          maxLines: null,
                          keyboardType: TextInputType.multiline,
                          autocorrect: false,
                          enableSuggestions: false,
                          style: TextStyle(fontFamily: 'monospace', fontSize: 12.5, height: 1.55, color: textCol),
                          decoration: const InputDecoration(
                            border: InputBorder.none,
                            contentPadding: EdgeInsets.fromLTRB(12, 8, 24, 80),
                            isDense: true,
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),

            Positioned(
              top: 12,
              left: 12,
              right: 12,
              child: Row(
                children: [
                  Material(
                    color: card,
                    elevation: 4,
                    shadowColor: dark ? Colors.black54 : const Color(0x5594A3B8),
                    shape: CircleBorder(side: BorderSide(color: border)),
                    child: InkWell(
                      customBorder: const CircleBorder(),
                      onTap: () => setState(() => _explorerOpen = !_explorerOpen),
                      child: SizedBox(
                        width: 40,
                        height: 40,
                        child: Center(
                          child: Text('=', style: TextStyle(fontFamily: 'monospace', fontSize: 18, color: textCol)),
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Flexible(
                    child: Material(
                      color: card,
                      elevation: 4,
                      shadowColor: dark ? Colors.black54 : const Color(0x5594A3B8),
                      shape: StadiumBorder(side: BorderSide(color: border)),
                      child: SingleChildScrollView(
                        scrollDirection: Axis.horizontal,
                        padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: List.generate(_files.length, (i) {
                            final act = i == _activeIdx;
                            return Padding(
                              padding: const EdgeInsets.symmetric(horizontal: 2),
                              child: InkWell(
                                borderRadius: BorderRadius.circular(999),
                                onTap: () => _switchTab(i),
                                child: Container(
                                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                                  decoration: BoxDecoration(
                                    color: act ? (dark ? const Color(0x2E3B82F6) : const Color(0xFFEFF6FF)) : Colors.transparent,
                                    borderRadius: BorderRadius.circular(999),
                                    border: act ? Border.all(color: dark ? const Color(0x553B82F6) : const Color(0xFFBFDBFE)) : null,
                                  ),
                                  child: Text(
                                    _files[i].name,
                                    style: TextStyle(
                                      fontSize: 11.5,
                                      fontWeight: FontWeight.w600,
                                      color: act ? (dark ? const Color(0xFF60A5FA) : const Color(0xFF2563EB)) : (dark ? const Color(0xFF909DAB) : const Color(0xFF64748B)),
                                    ),
                                  ),
                                ),
                              ),
                            );
                          }),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),

            if (_explorerOpen)
              Positioned(
                top: 64,
                left: 12,
                bottom: 76,
                width: 256,
                child: Material(
                  color: card,
                  elevation: 8,
                  shadowColor: dark ? Colors.black54 : const Color(0x6694A3B8),
                  borderRadius: BorderRadius.circular(16),
                  child: Container(
                    decoration: BoxDecoration(
                      borderRadius: BorderRadius.circular(16),
                      border: Border.all(color: border),
                    ),
                    child: Column(
                      children: [
                        Container(
                          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                          decoration: BoxDecoration(border: Border(bottom: BorderSide(color: subtleBorder))),
                          child: Row(
                            children: [
                              Expanded(
                                child: Text(
                                  widget.project.appName.toUpperCase(),
                                  style: TextStyle(fontSize: 11.5, fontWeight: FontWeight.w700, color: dark ? const Color(0xFFCDD9E5) : const Color(0xFF1E293B)),
                                  overflow: TextOverflow.ellipsis,
                                ),
                              ),
                              InkWell(
                                borderRadius: BorderRadius.circular(999),
                                onTap: widget.onExitToStart,
                                child: Container(
                                  padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                                  decoration: BoxDecoration(
                                    color: dark ? const Color(0x263B82F6) : const Color(0xFFEFF6FF),
                                    borderRadius: BorderRadius.circular(999),
                                    border: Border.all(color: dark ? const Color(0x4D3B82F6) : const Color(0xFFBFDBFE)),
                                  ),
                                  child: Text(tpl.badge, style: TextStyle(fontSize: 9, fontWeight: FontWeight.w600, color: dark ? const Color(0xFF60A5FA) : const Color(0xFF2563EB))),
                                ),
                              ),
                              IconButton(
                                visualDensity: VisualDensity.compact,
                                padding: EdgeInsets.zero,
                                constraints: const BoxConstraints(minWidth: 26, minHeight: 26),
                                icon: Icon(dark ? Icons.wb_sunny_outlined : Icons.dark_mode_outlined, size: 15, color: mutedCol),
                                onPressed: widget.onToggleTheme,
                              ),
                              IconButton(
                                visualDensity: VisualDensity.compact,
                                padding: EdgeInsets.zero,
                                constraints: const BoxConstraints(minWidth: 26, minHeight: 26),
                                icon: Icon(Icons.settings_outlined, size: 15, color: mutedCol),
                                onPressed: _showGitHubModal,
                              ),
                            ],
                          ),
                        ),
                        Expanded(
                          child: ListView.builder(
                            padding: const EdgeInsets.all(8),
                            itemCount: _files.length,
                            itemBuilder: (context, i) {
                              final f = _files[i];
                              final act = i == _activeIdx;
                              return InkWell(
                                borderRadius: BorderRadius.circular(8),
                                onTap: () => _switchTab(i),
                                child: Container(
                                  padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
                                  margin: const EdgeInsets.only(bottom: 2),
                                  decoration: BoxDecoration(
                                    color: act ? (dark ? const Color(0x263B82F6) : const Color(0xFFEFF6FF)) : null,
                                    borderRadius: BorderRadius.circular(8),
                                  ),
                                  child: Row(
                                    children: [
                                      Icon(Icons.description_outlined, size: 14, color: act ? const Color(0xFF3B82F6) : mutedCol),
                                      const SizedBox(width: 8),
                                      Expanded(
                                        child: Text(
                                          f.path,
                                          style: TextStyle(fontSize: 12, fontWeight: act ? FontWeight.w600 : FontWeight.w400, color: act ? (dark ? const Color(0xFF60A5FA) : const Color(0xFF2563EB)) : textCol),
                                          overflow: TextOverflow.ellipsis,
                                        ),
                                      ),
                                    ],
                                  ),
                                ),
                              );
                            },
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),

            if (_searchOpen)
              Positioned(
                bottom: 72,
                left: 16,
                right: 16,
                child: Center(
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 352),
                    child: Material(
                      color: card,
                      elevation: 6,
                      shape: StadiumBorder(side: BorderSide(color: border)),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 2),
                        child: Row(
                          children: [
                            Icon(Icons.search_rounded, size: 16, color: mutedCol),
                            const SizedBox(width: 6),
                            Expanded(
                              child: TextField(
                                controller: _searchCtrl,
                                autofocus: true,
                                style: TextStyle(fontSize: 12, color: textCol),
                                decoration: const InputDecoration(hintText: 'Cari...', border: InputBorder.none, isDense: true),
                              ),
                            ),
                            if (_searchCtrl.text.isNotEmpty)
                              Text(
                                _searchMatches.isEmpty ? '0' : '${_searchCursor + 1}/${_searchMatches.length}',
                                style: TextStyle(fontSize: 11, color: mutedCol),
                              ),
                            IconButton(visualDensity: VisualDensity.compact, icon: const Icon(Icons.arrow_upward_rounded, size: 16), onPressed: () => _jumpSearch(-1)),
                            IconButton(visualDensity: VisualDensity.compact, icon: const Icon(Icons.arrow_downward_rounded, size: 16), onPressed: () => _jumpSearch(1)),
                            IconButton(visualDensity: VisualDensity.compact, icon: const Icon(Icons.close_rounded, size: 16), onPressed: () => setState(() => _searchOpen = false)),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ),

            if (_buildPanelOpen)
              Positioned(
                bottom: 72,
                left: 16,
                right: 16,
                child: Center(
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 416),
                    child: Material(
                      color: card,
                      elevation: 8,
                      borderRadius: BorderRadius.circular(16),
                      child: Container(
                        decoration: BoxDecoration(borderRadius: BorderRadius.circular(16), border: Border.all(color: border)),
                        padding: const EdgeInsets.all(12),
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Row(
                              children: [
                                Container(width: 8, height: 8, decoration: const BoxDecoration(color: Color(0xFF10B981), shape: BoxShape.circle)),
                                const SizedBox(width: 8),
                                Expanded(child: Text('GitHub Actions Build', style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: textCol))),
                                IconButton(visualDensity: VisualDensity.compact, icon: const Icon(Icons.close_rounded, size: 16), onPressed: () => setState(() => _buildPanelOpen = false)),
                              ],
                            ),
                            const SizedBox(height: 6),
                            Text(_buildLog, style: TextStyle(fontFamily: 'monospace', fontSize: 11, color: mutedCol)),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ),

            Positioned(
              bottom: 16,
              left: 12,
              right: 12,
              child: Center(
                child: Material(
                  color: card,
                  elevation: 6,
                  shadowColor: dark ? Colors.black54 : const Color(0x6694A3B8),
                  shape: StadiumBorder(side: BorderSide(color: border)),
                  child: SingleChildScrollView(
                    scrollDirection: Axis.horizontal,
                    padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 3),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        _tbBtn(Icons.content_paste_rounded, 'Paste', textCol, _paste),
                        _tbBtn(Icons.undo_rounded, 'Undo', _undoHistory.isNotEmpty ? textCol : mutedCol, _undo),
                        _tbBtn(Icons.redo_rounded, 'Redo', _redoHistory.isNotEmpty ? textCol : mutedCol, _redo),
                        _tbBtn(Icons.search_rounded, 'Search', textCol, () => setState(() { _searchOpen = !_searchOpen; _buildPanelOpen = false; })),
                        _tbBtn(Icons.arrow_back_rounded, 'Left', textCol, () => _moveCursor(-1)),
                        _tbBtn(Icons.arrow_forward_rounded, 'Right', textCol, () => _moveCursor(1)),
                        _tbBtn(Icons.save_outlined, 'Save', textCol, _saveAllFiles),
                        _tbBtn(Icons.play_arrow_rounded, 'Run', const Color(0xFF059669), () {
                          setState(() {
                            _searchOpen = false;
                            _buildPanelOpen = true;
                            _buildLog = widget.ghConfig.token.isEmpty
                                ? 'PAT GitHub belum diisi. Buka Explorer -> Settings untuk mengisi PAT sebelum trigger Build APK.'
                                : 'Siap push ke ${widget.ghConfig.owner}/${widget.ghConfig.repo}@${widget.project.branch}.';
                          });
                        }),
                        _tbBtn(Icons.close_rounded, 'Close', textCol, widget.onExitToStart),
                      ],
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

  Widget _tbBtn(IconData icon, String tip, Color color, VoidCallback onTap) {
    return IconButton(
      tooltip: tip,
      visualDensity: VisualDensity.compact,
      constraints: const BoxConstraints(minWidth: 34, minHeight: 34),
      icon: Icon(icon, size: 18, color: color),
      onPressed: onTap,
    );
  }
}
