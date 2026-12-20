import 'package:flutter/widgets.dart';
import '../models/ide_models.dart';
import '../services/storage_service.dart';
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
  String _error = '';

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
      setState(() => _error = 'Format package tidak valid (contoh: com.example.app).');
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
    return ColoredBox(
      color: p.bg,
      child: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(20),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 440),
              child: Container(
                padding: const EdgeInsets.all(20),
                decoration: BoxDecoration(
                  color: p.surface,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: p.border),
                  boxShadow: [
                    BoxShadow(
                      color: Color(widget.darkMode ? 0x59000000 : 0x120F172A),
                      blurRadius: 24,
                      offset: const Offset(0, 10),
                    ),
                  ],
                ),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    _buildHeader(p),
                    const SizedBox(height: 16),
                    if (_step == _StartStep.home) _buildHome(p),
                    if (_step == _StartStep.open) _buildOpen(p),
                    if (_step == _StartStep.templates) _buildTemplates(p),
                    if (_step == _StartStep.config) _buildConfig(p),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildHeader(IdePalette p) {
    return Row(
      children: [
        Container(
          width: 36,
          height: 36,
          decoration: BoxDecoration(
            color: p.accentSoft,
            borderRadius: BorderRadius.circular(11),
            border: Border.all(color: p.accent.withOpacity(0.3)),
          ),
          alignment: Alignment.center,
          child: IdeIcon('code', size: 19, color: p.accent),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('CloudIDE', style: TextStyle(fontSize: 15, fontWeight: FontWeight.w800, color: p.textStrong, decoration: TextDecoration.none)),
              Text('Custom UI • Native Flutter', style: TextStyle(fontSize: 10.5, color: p.muted, decoration: TextDecoration.none)),
            ],
          ),
        ),
        CustomIconBtn(
          icon: widget.darkMode ? 'sun' : 'moon',
          color: p.muted,
          bg: p.bg,
          borderColor: p.border,
          size: 32,
          iconSize: 15,
          onTap: widget.onToggleDark,
        ),
      ],
    );
  }

  Widget _buildHome(IdePalette p) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        GestureDetector(
          onTap: () => setState(() => _step = _StartStep.templates),
          child: Container(
            padding: const EdgeInsets.all(14),
            decoration: BoxDecoration(
              color: p.accent,
              borderRadius: BorderRadius.circular(14),
            ),
            child: const Row(
              children: [
                IdeIcon('plus', size: 20, color: Color(0xFFFFFFFF)),
                SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text('Proyek Baru', style: TextStyle(color: Color(0xFFFFFFFF), fontWeight: FontWeight.w700, fontSize: 13.5, decoration: TextDecoration.none)),
                      SizedBox(height: 1),
                      Text('Pilih template Kotlin, Flutter, Rust, atau Web', style: TextStyle(color: Color(0xCCFFFFFF), fontSize: 10.5, decoration: TextDecoration.none)),
                    ],
                  ),
                ),
                IdeIcon('chevron_right', size: 18, color: Color(0xFFFFFFFF)),
              ],
            ),
          ),
        ),
        const SizedBox(height: 10),
        GestureDetector(
          onTap: () async {
            await _loadProjects();
            if (mounted) setState(() => _step = _StartStep.open);
          },
          child: Container(
            padding: const EdgeInsets.all(14),
            decoration: BoxDecoration(
              color: p.bg,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: p.border),
            ),
            child: Row(
              children: [
                IdeIcon('folder', size: 20, color: p.textStrong),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text('Buka Proyek', style: TextStyle(color: p.textStrong, fontWeight: FontWeight.w700, fontSize: 13.5, decoration: TextDecoration.none)),
                      const SizedBox(height: 1),
                      Text('Lanjutkan proyek tersimpan', style: TextStyle(color: p.muted, fontSize: 10.5, decoration: TextDecoration.none)),
                    ],
                  ),
                ),
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                  decoration: BoxDecoration(
                    color: p.surfaceAlt,
                    borderRadius: BorderRadius.circular(999),
                  ),
                  child: Text('${_projects.length}', style: TextStyle(fontSize: 11, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none)),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }

  Widget _buildOpen(IdePalette p) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _stepHeader(p, 'Proyek Tersimpan', () => setState(() => _step = _StartStep.home)),
        const SizedBox(height: 12),
        if (_projects.isEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 22),
            child: Text('Belum ada proyek tersimpan.', textAlign: TextAlign.center, style: TextStyle(color: p.muted, fontSize: 12, decoration: TextDecoration.none)),
          )
        else
          ..._projects.map((proj) {
            final tpl = findTemplate(proj.type);
            return Container(
              margin: const EdgeInsets.only(bottom: 8),
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
              decoration: BoxDecoration(
                color: p.bg,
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
                          Container(
                            width: 34,
                            height: 34,
                            decoration: BoxDecoration(
                              color: tpl.accent.withOpacity(0.14),
                              borderRadius: BorderRadius.circular(10),
                            ),
                            alignment: Alignment.center,
                            child: IdeIcon(tpl.iconKey, size: 17, color: tpl.accent),
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(proj.appName, style: TextStyle(fontWeight: FontWeight.w700, fontSize: 12.5, color: p.textStrong, decoration: TextDecoration.none)),
                                Text('${proj.packageName} • ${proj.branch}', overflow: TextOverflow.ellipsis, style: TextStyle(fontSize: 10.5, color: p.muted, decoration: TextDecoration.none)),
                              ],
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  CustomIconBtn(
                    icon: 'trash',
                    color: p.danger,
                    size: 30,
                    iconSize: 15,
                    onTap: () => _deleteProject(proj),
                  ),
                ],
              ),
            );
          }),
      ],
    );
  }

  Widget _buildTemplates(IdePalette p) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _stepHeader(p, 'Pilih Template', () => setState(() => _step = _StartStep.home)),
        const SizedBox(height: 12),
        GridView.count(
          shrinkWrap: true,
          physics: const NeverScrollableScrollPhysics(),
          crossAxisCount: 2,
          mainAxisSpacing: 8,
          crossAxisSpacing: 8,
          childAspectRatio: 1.4,
          children: kTemplates.map((tpl) {
            return GestureDetector(
              onTap: () => _openConfig(tpl),
              child: Container(
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: p.bg,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: p.border),
                ),
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    IdeIcon(tpl.iconKey, size: 28, color: tpl.accent),
                    const SizedBox(height: 6),
                    Text(tpl.label, style: TextStyle(fontWeight: FontWeight.w700, fontSize: 12.5, color: p.textStrong, decoration: TextDecoration.none)),
                    Text(tpl.subtitle, style: TextStyle(fontSize: 10, color: p.muted, decoration: TextDecoration.none)),
                  ],
                ),
              ),
            );
          }).toList(),
        ),
      ],
    );
  }

  Widget _buildConfig(IdePalette p) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _stepHeader(p, 'Konfigurasi ${_selected.label}', () => setState(() => _step = _StartStep.templates)),
        const SizedBox(height: 12),
        CustomInput(label: 'Nama Aplikasi', controller: _appNameCtrl, palette: p),
        const SizedBox(height: 8),
        CustomInput(label: 'Package Name', controller: _packageCtrl, palette: p, monospace: true),
        const SizedBox(height: 8),
        CustomInput(label: 'Lokasi Proyek', controller: _locationCtrl, palette: p, monospace: true),
        const SizedBox(height: 8),
        CustomInput(label: 'Branch GitHub', controller: _branchCtrl, palette: p, monospace: true),
        const SizedBox(height: 10),
        CustomChipSelector<int>(
          label: 'Minimum SDK',
          items: const [24, 26, 28, 30, 31, 33, 34],
          selected: _minSdk,
          format: (v) => 'API $v',
          palette: p,
          onSelect: (v) => setState(() => _minSdk = v),
        ),
        if (_error.isNotEmpty) ...[
          const SizedBox(height: 10),
          Container(
            padding: const EdgeInsets.all(8),
            decoration: BoxDecoration(
              color: p.danger.withOpacity(0.12),
              borderRadius: BorderRadius.circular(8),
              border: Border.all(color: p.danger.withOpacity(0.35)),
            ),
            child: Text(_error, style: TextStyle(color: p.danger, fontSize: 11, fontWeight: FontWeight.w600, decoration: TextDecoration.none)),
          ),
        ],
        const SizedBox(height: 14),
        CustomButton(
          label: 'Buat & Buka Proyek',
          icon: 'play',
          bg: p.accent,
          fg: const Color(0xFFFFFFFF),
          expand: true,
          padding: const EdgeInsets.symmetric(vertical: 12),
          onTap: _createProject,
        ),
      ],
    );
  }

  Widget _stepHeader(IdePalette p, String title, VoidCallback onBack) {
    return Row(
      children: [
        CustomIconBtn(
          icon: 'back',
          color: p.textStrong,
          bg: p.bg,
          borderColor: p.border,
          size: 30,
          iconSize: 15,
          onTap: onBack,
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Text(title, style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: p.textStrong, decoration: TextDecoration.none)),
        ),
      ],
    );
  }
}
