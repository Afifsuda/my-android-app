import 'package:flutter/widgets.dart';
import '../models/ide_models.dart';
import '../services/storage_service.dart';
import '../widgets/asset_icons.dart';
import '../widgets/custom_ui.dart';
import '../widgets/ide_icons.dart';

enum _StartStep { home, open, templates, config }

class StartScreen extends StatefulWidget {
  final bool darkMode;
  final VoidCallback onToggleDark;
  final StorageService storage;
  final ValueChanged<ProjectEntry> onOpenProject;

  const StartScreen({
    super.key,
    required this.darkMode,
    required this.onToggleDark,
    required this.storage,
    required this.onOpenProject,
  });

  @override
  State<StartScreen> createState() => _StartScreenState();
}

class _StartScreenState extends State<StartScreen> {
  _StartStep _step = _StartStep.home;
  List<ProjectEntry> _projects = [];
  TemplateDef _selected = kTemplates.first;

  final _appNameCtrl = TextEditingController();
  final _packageCtrl = TextEditingController();
  final _locationCtrl = TextEditingController();
  final _branchCtrl = TextEditingController();
  int _minSdk = 30;
  bool _sdkExpanded = false;
  String _error = '';

  static const _sdkLabels = <int, String>{
    24: 'Android 7.0 (API 24)',
    26: 'Android 8.0 (API 26)',
    28: 'Android 9.0 (API 28)',
    29: 'Android 10 (API 29)',
    30: 'Android 11 (API 30) — Default',
    31: 'Android 12 (API 31)',
    33: 'Android 13 (API 33)',
    34: 'Android 14 (API 34)',
  };

  @override
  void initState() {
    super.initState();
    _loadProjects();
  }

  @override
  void dispose() {
    _appNameCtrl.dispose();
    _packageCtrl.dispose();
    _locationCtrl.dispose();
    _branchCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadProjects() async {
    final list = await widget.storage.loadProjects();
    if (mounted) setState(() => _projects = list);
  }

  void _openConfig(TemplateDef tpl) {
    setState(() {
      _selected = tpl;
      _appNameCtrl.text = tpl.defaultAppName;
      _packageCtrl.text = tpl.defaultPackage;
      _locationCtrl.text = tpl.defaultLocation;
      _branchCtrl.text = tpl.defaultBranch;
      _minSdk = 30;
      _sdkExpanded = false;
      _error = '';
      _step = _StartStep.config;
    });
  }

  Future<void> _createProject() async {
    final appName = _appNameCtrl.text.trim();
    final pkg = _packageCtrl.text.trim();
    final loc = _locationCtrl.text.trim();
    final branch = _branchCtrl.text.trim();

    if (appName.isEmpty) {
      setState(() => _error = 'Nama aplikasi wajib diisi.');
      return;
    }
    if (!RegExp(r'^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$').hasMatch(pkg)) {
      setState(() => _error = 'Format nama paket tidak valid (contoh: com.example.myapp).');
      return;
    }

    final now = DateTime.now().millisecondsSinceEpoch;
    final entry = ProjectEntry(
      id: 'proj_${_selected.id}_$now',
      type: _selected.id,
      appName: appName,
      packageName: pkg,
      location: loc.isEmpty ? _selected.defaultLocation : loc,
      branch: branch.isEmpty ? _selected.defaultBranch : branch,
      minSdk: _minSdk,
      activeFile: _selected.defaultPath,
      openTabs: [_selected.defaultPath],
      files: Map<String, String>.from(_selected.files),
      folders: List<String>.from(_selected.folders),
      expandedFolders: List<String>.from(_selected.expandedFolders),
      updatedAt: now,
    );

    await widget.storage.upsertProject(entry);
    widget.onOpenProject(entry);
  }

  Future<void> _deleteProject(ProjectEntry entry) async {
    await widget.storage.deleteProject(entry.id);
    await _loadProjects();
  }

  @override
  Widget build(BuildContext context) {
    final p = IdePalette(widget.darkMode);
    final dark = widget.darkMode;

    // Exact gradient from index.html L385:
    // light: from-slate-50 (#f8fafc) via-blue-50 (#eff6ff) to-indigo-100 (#e0e7ff)
    // dark:  from-[#1c2128] via-[#22272e] to-[#182232]
    return DecoratedBox(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: dark
              ? const [Color(0xFF1C2128), Color(0xFF22272E), Color(0xFF182232)]
              : const [Color(0xFFF8FAFC), Color(0xFFEFF6FF), Color(0xFFE0E7FF)],
        ),
      ),
      child: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(16),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 448), // max-w-md
              child: Container(
                padding: const EdgeInsets.all(16), // p-4
                decoration: BoxDecoration(
                  color: dark ? const Color(0xFF2D333B) : const Color(0xFFFFFFFF),
                  borderRadius: BorderRadius.circular(16), // rounded-2xl
                  border: Border.all(
                    color: dark ? const Color(0xFF444C56) : const Color(0xE6E2E8F0),
                  ),
                  boxShadow: [
                    BoxShadow(
                      color: Color(dark ? 0x4D000000 : 0x1A0F172A),
                      blurRadius: 12,
                      offset: const Offset(0, 4),
                    ),
                  ],
                ),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    if (_step == _StartStep.home) _buildHome(p, dark),
                    if (_step == _StartStep.open) _buildOpen(p, dark),
                    if (_step == _StartStep.templates) _buildTemplates(p, dark),
                    if (_step == _StartStep.config) _buildConfig(p, dark),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  // Step 0: Home (exact match index.html L388-416)
  Widget _buildHome(IdePalette p, bool dark) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const SizedBox(height: 2),
        Text(
          'Mulai',
          textAlign: TextAlign.center,
          style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none),
        ),
        const SizedBox(height: 2),
        Text(
          'Pilih buat baru atau lanjutkan projek tersimpan',
          textAlign: TextAlign.center,
          style: TextStyle(fontSize: 11, color: p.muted, decoration: TextDecoration.none),
        ),
        const SizedBox(height: 12),
        LayoutBuilder(
          builder: (ctx, cons) {
            final isWide = cons.maxWidth >= 360;
            final newBtn = GestureDetector(
              onTap: () => setState(() => _step = _StartStep.templates),
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
                decoration: BoxDecoration(
                  color: dark ? const Color(0x263B82F6) : const Color(0xB3EFF6FF),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(
                    color: dark ? const Color(0x593B82F6) : const Color(0xFFBFDBFE),
                  ),
                ),
                child: Row(
                  children: [
                    Container(
                      width: 36,
                      height: 36,
                      decoration: const BoxDecoration(
                        color: Color(0xFF2563EB),
                        shape: BoxShape.circle,
                      ),
                      alignment: Alignment.center,
                      child: const IdeIcon('plus', size: 16, color: Color(0xFFFFFFFF), strokeWidth: 2.5),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text('Buat Projek', style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none)),
                          Text('Kotlin, Flutter, Rust, atau Web', style: TextStyle(fontSize: 10, color: dark ? const Color(0xFF909DAB) : const Color(0xFF64748B), decoration: TextDecoration.none)),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            );
            final openBtn = GestureDetector(
              onTap: () async {
                await _loadProjects();
                if (mounted) setState(() => _step = _StartStep.open);
              },
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
                decoration: BoxDecoration(
                  color: dark ? const Color(0xFF22272E) : const Color(0xFFF8FAFC),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: p.border),
                ),
                child: Row(
                  children: [
                    Container(
                      width: 36,
                      height: 36,
                      decoration: BoxDecoration(
                        color: dark ? const Color(0xFF373E47) : const Color(0xFFE2E8F0),
                        shape: BoxShape.circle,
                      ),
                      alignment: Alignment.center,
                      child: IdeIcon('folder', size: 16, color: dark ? const Color(0xFFCDD9E5) : const Color(0xFF334155)),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text('Buka Projek', style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none)),
                          Text('Lanjutkan projek tersimpan', style: TextStyle(fontSize: 10, color: dark ? const Color(0xFF909DAB) : const Color(0xFF64748B), decoration: TextDecoration.none)),
                        ],
                      ),
                    ),
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                      decoration: BoxDecoration(
                        color: dark ? const Color(0xFF373E47) : const Color(0xFFE2E8F0),
                        borderRadius: BorderRadius.circular(999),
                      ),
                      child: Text(
                        '${_projects.length}',
                        style: TextStyle(fontSize: 10, fontWeight: FontWeight.w600, color: dark ? const Color(0xFFADBAC7) : const Color(0xFF475569), decoration: TextDecoration.none),
                      ),
                    ),
                  ],
                ),
              ),
            );

            if (isWide) {
              return Row(children: [Expanded(child: newBtn), const SizedBox(width: 8), Expanded(child: openBtn)]);
            }
            return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [newBtn, const SizedBox(height: 8), openBtn]);
          },
        ),
      ],
    );
  }

  // Step Open: Daftar Projek Tersimpan
  Widget _buildOpen(IdePalette p, bool dark) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _stepHeader(p, 'Buka Projek', null, () => setState(() => _step = _StartStep.home)),
        const SizedBox(height: 10),
        if (_projects.isEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 20),
            child: Text('Belum ada projek tersimpan.', textAlign: TextAlign.center, style: TextStyle(color: p.muted, fontSize: 11.5, decoration: TextDecoration.none)),
          )
        else
          ConstrainedBox(
            constraints: const BoxConstraints(maxHeight: 224),
            child: ListView.separated(
              shrinkWrap: true,
              itemCount: _projects.length,
              separatorBuilder: (_, __) => const SizedBox(height: 6),
              itemBuilder: (ctx, i) {
                final proj = _projects[i];
                final tpl = findTemplate(proj.type);
                return Container(
                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
                  decoration: BoxDecoration(
                    color: dark ? const Color(0xFF22272E) : const Color(0xFFF8FAFC),
                    borderRadius: BorderRadius.circular(12),
                    border: Border.all(color: p.border),
                  ),
                  child: Row(
                    children: [
                      Expanded(
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: () => widget.onOpenProject(proj),
                          child: Row(
                            children: [
                              buildTemplateAssetIcon(tpl.iconKey, 28, darkMode: dark),
                              const SizedBox(width: 10),
                              Expanded(
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    Text(proj.appName, style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none)),
                                    Text('${proj.packageName} • ${proj.branch}', overflow: TextOverflow.ellipsis, style: TextStyle(fontSize: 10, color: p.muted, decoration: TextDecoration.none)),
                                  ],
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                      CustomIconBtn(icon: 'trash', color: p.danger, size: 28, iconSize: 14, onTap: () => _deleteProject(proj)),
                    ],
                  ),
                );
              },
            ),
          ),
      ],
    );
  }

  // Step 1: Pilih Template (exact match index.html L430-460 with REAL Kotlin/HTML5 PNG & Flutter/Rust SVG)
  Widget _buildTemplates(IdePalette p, bool dark) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _stepHeader(
          p,
          'Pilih Template',
          'Lanjut isi nama aplikasi, paket & minimum SDK',
          () => setState(() => _step = _StartStep.home),
        ),
        const SizedBox(height: 12),
        LayoutBuilder(
          builder: (ctx, cons) {
            final cols = cons.maxWidth >= 340 ? 4 : 2;
            return GridView.count(
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              crossAxisCount: cols,
              mainAxisSpacing: 8,
              crossAxisSpacing: 8,
              childAspectRatio: cols == 4 ? 0.92 : 1.35,
              children: kTemplates.map((tpl) {
                return GestureDetector(
                  onTap: () => _openConfig(tpl),
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 10),
                    decoration: BoxDecoration(
                      color: dark ? const Color(0xFF22272E) : const Color(0xFFF8FAFC),
                      borderRadius: BorderRadius.circular(12),
                      border: Border.all(color: p.border),
                    ),
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        buildTemplateAssetIcon(tpl.iconKey, 34, darkMode: dark),
                        const SizedBox(height: 6),
                        Text(tpl.label, style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600, color: p.textStrong, decoration: TextDecoration.none)),
                        Text(tpl.subtitle, style: TextStyle(fontSize: 10, color: p.muted, decoration: TextDecoration.none)),
                      ],
                    ),
                  ),
                );
              }).toList(),
            );
          },
        ),
      ],
    );
  }

  // Step 2: Konfigurasi Project (exact match index.html L480-534)
  Widget _buildConfig(IdePalette p, bool dark) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _stepHeader(p, 'Konfigurasi ${_selected.label}', null, () => setState(() => _step = _StartStep.templates)),
        const SizedBox(height: 10),
        Row(
          children: [
            Expanded(child: CustomInput(label: 'Nama Aplikasi', hint: 'MyAndroidApp', controller: _appNameCtrl, palette: p, fontSize: 12, padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7))),
            const SizedBox(width: 8),
            Expanded(child: CustomInput(label: 'Nama Paket', hint: 'com.example.myapp', controller: _packageCtrl, palette: p, monospace: true, fontSize: 12, padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7))),
          ],
        ),
        const SizedBox(height: 8),
        Row(
          children: [
            Expanded(child: CustomInput(label: 'Lokasi Project', hint: 'projects/umum', controller: _locationCtrl, palette: p, monospace: true, fontSize: 12, padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7))),
            const SizedBox(width: 8),
            Expanded(child: CustomInput(label: 'Branch GitHub', hint: 'main', controller: _branchCtrl, palette: p, monospace: true, fontSize: 12, padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7))),
          ],
        ),
        const SizedBox(height: 8),
        Text('Minimum SDK', style: TextStyle(fontSize: 11, fontWeight: FontWeight.w500, color: dark ? const Color(0xFF909DAB) : const Color(0xFF475569), decoration: TextDecoration.none)),
        const SizedBox(height: 4),
        GestureDetector(
          onTap: () => setState(() => _sdkExpanded = !_sdkExpanded),
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
            decoration: BoxDecoration(
              color: dark ? const Color(0xFF22272E) : const Color(0xFFFFFFFF),
              borderRadius: BorderRadius.circular(8),
              border: Border.all(color: p.border),
            ),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    _sdkLabels[_minSdk] ?? 'API $_minSdk',
                    style: TextStyle(fontSize: 12, color: p.textStrong, decoration: TextDecoration.none),
                  ),
                ),
                IdeIcon(_sdkExpanded ? 'arrow_up' : 'chevron_down', size: 14, color: p.muted),
              ],
            ),
          ),
        ),
        if (_sdkExpanded)
          Container(
            margin: const EdgeInsets.only(top: 4),
            decoration: BoxDecoration(
              color: dark ? const Color(0xFF22272E) : const Color(0xFFFFFFFF),
              borderRadius: BorderRadius.circular(8),
              border: Border.all(color: p.border),
            ),
            child: Column(
              children: _sdkLabels.entries.map((e) {
                final active = e.key == _minSdk;
                return GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onTap: () => setState(() {
                    _minSdk = e.key;
                    _sdkExpanded = false;
                  }),
                  child: Container(
                    width: double.infinity,
                    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7),
                    color: active ? p.accentSoft : const Color(0x00000000),
                    child: Text(
                      e.value,
                      style: TextStyle(
                        fontSize: 12,
                        fontWeight: active ? FontWeight.w700 : FontWeight.w400,
                        color: active ? p.accent : p.text,
                        decoration: TextDecoration.none,
                      ),
                    ),
                  ),
                );
              }).toList(),
            ),
          ),
        if (_error.isNotEmpty) ...[
          const SizedBox(height: 8),
          Text(_error, style: TextStyle(color: p.danger, fontSize: 11, decoration: TextDecoration.none)),
        ],
        const SizedBox(height: 10),
        Row(
          mainAxisAlignment: MainAxisAlignment.end,
          children: [
            CustomButton(
              label: 'Buat Project',
              bg: const Color(0xFF2563EB),
              fg: const Color(0xFFFFFFFF),
              radius: 999,
              fontSize: 12,
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 7),
              onTap: _createProject,
            ),
          ],
        ),
      ],
    );
  }

  Widget _stepHeader(IdePalette p, String title, String? subtitle, VoidCallback onBack) {
    return Row(
      children: [
        CustomIconBtn(icon: 'arrow_left', color: p.muted, size: 28, iconSize: 16, onTap: onBack),
        const SizedBox(width: 8),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(title, overflow: TextOverflow.ellipsis, style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none)),
              if (subtitle != null)
                Text(subtitle, overflow: TextOverflow.ellipsis, style: TextStyle(fontSize: 10, color: p.muted, decoration: TextDecoration.none)),
            ],
          ),
        ),
      ],
    );
  }
}
