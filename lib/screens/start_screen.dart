import 'package:flutter/material.dart';
import '../models/ide_models.dart';
import '../services/storage_service.dart';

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

    final files = Map<String, String>.from(_selected.files);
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
      files: files,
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
    return Scaffold(
      backgroundColor: p.bg,
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(20),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 460),
              child: Container(
                padding: const EdgeInsets.all(20),
                decoration: BoxDecoration(
                  color: p.surface,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: p.border),
                  boxShadow: [
                    BoxShadow(
                      color: Colors.black.withOpacity(widget.darkMode ? 0.35 : 0.06),
                      blurRadius: 20,
                      offset: const Offset(0, 8),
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
            color: p.accent.withOpacity(0.14),
            borderRadius: BorderRadius.circular(10),
          ),
          child: Icon(Icons.code_rounded, color: p.accent, size: 22),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('CloudIDE', style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700, color: p.textStrong)),
              Text('Flutter Native IDE (tanpa WebView)', style: TextStyle(fontSize: 11, color: p.muted)),
            ],
          ),
        ),
        IconButton(
          onPressed: widget.onToggleDark,
          icon: Icon(widget.darkMode ? Icons.light_mode_rounded : Icons.dark_mode_rounded, color: p.muted, size: 20),
          tooltip: 'Ganti Tema',
        ),
      ],
    );
  }

  Widget _buildHome(IdePalette p) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        InkWell(
          borderRadius: BorderRadius.circular(14),
          onTap: () => setState(() => _step = _StartStep.templates),
          child: Container(
            padding: const EdgeInsets.all(14),
            decoration: BoxDecoration(
              color: p.accent,
              borderRadius: BorderRadius.circular(14),
            ),
            child: const Row(
              children: [
                Icon(Icons.add_circle_outline_rounded, color: Colors.white, size: 22),
                SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text('Proyek Baru', style: TextStyle(color: Colors.white, fontWeight: FontWeight.w700, fontSize: 14)),
                      Text('Pilih template Kotlin, Flutter, Rust, atau Web', style: TextStyle(color: Colors.white70, fontSize: 11)),
                    ],
                  ),
                ),
                Icon(Icons.chevron_right_rounded, color: Colors.white),
              ],
            ),
          ),
        ),
        const SizedBox(height: 10),
        InkWell(
          borderRadius: BorderRadius.circular(14),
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
                Icon(Icons.folder_open_rounded, color: p.textStrong, size: 22),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text('Buka Proyek', style: TextStyle(color: p.textStrong, fontWeight: FontWeight.w700, fontSize: 14)),
                      Text('Lanjutkan proyek yang tersimpan', style: TextStyle(color: p.muted, fontSize: 11)),
                    ],
                  ),
                ),
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                  decoration: BoxDecoration(
                    color: p.surfaceAlt,
                    borderRadius: BorderRadius.circular(999),
                  ),
                  child: Text('${_projects.length}', style: TextStyle(fontSize: 11, fontWeight: FontWeight.w700, color: p.textStrong)),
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
        _stepBar(p, 'Buka Proyek Tersimpan', () => setState(() => _step = _StartStep.home)),
        const SizedBox(height: 10),
        if (_projects.isEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 24),
            child: Text('Belum ada proyek tersimpan.', textAlign: TextAlign.center, style: TextStyle(color: p.muted, fontSize: 12)),
          )
        else
          ..._projects.map((proj) {
            final tpl = findTemplate(proj.type);
            return Container(
              margin: const EdgeInsets.only(bottom: 8),
              decoration: BoxDecoration(
                color: p.bg,
                borderRadius: BorderRadius.circular(12),
                border: Border.all(color: p.border),
              ),
              child: ListTile(
                dense: true,
                leading: Icon(tpl.icon, color: tpl.accent),
                title: Text(proj.appName, style: TextStyle(fontWeight: FontWeight.w600, fontSize: 13, color: p.textStrong)),
                subtitle: Text('${proj.packageName} • ${proj.branch}', style: TextStyle(fontSize: 11, color: p.muted)),
                onTap: () => widget.onOpenProject(proj),
                trailing: IconButton(
                  icon: Icon(Icons.delete_outline_rounded, size: 18, color: p.danger),
                  onPressed: () => _deleteProject(proj),
                ),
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
        _stepBar(p, 'Pilih Template', () => setState(() => _step = _StartStep.home)),
        const SizedBox(height: 12),
        GridView.count(
          shrinkWrap: true,
          physics: const NeverScrollableScrollPhysics(),
          crossAxisCount: 2,
          mainAxisSpacing: 10,
          crossAxisSpacing: 10,
          childAspectRatio: 1.35,
          children: kTemplates.map((tpl) {
            return InkWell(
              borderRadius: BorderRadius.circular(14),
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
                    Icon(tpl.icon, color: tpl.accent, size: 30),
                    const SizedBox(height: 6),
                    Text(tpl.label, style: TextStyle(fontWeight: FontWeight.w700, fontSize: 13, color: p.textStrong)),
                    Text(tpl.subtitle, style: TextStyle(fontSize: 10, color: p.muted)),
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
        _stepBar(p, 'Konfigurasi ${_selected.label}', () => setState(() => _step = _StartStep.templates)),
        const SizedBox(height: 12),
        _field(p, 'Nama Aplikasi', _appNameCtrl),
        const SizedBox(height: 8),
        _field(p, 'Package Name', _packageCtrl),
        const SizedBox(height: 8),
        _field(p, 'Lokasi Proyek', _locationCtrl),
        const SizedBox(height: 8),
        _field(p, 'Branch GitHub', _branchCtrl),
        const SizedBox(height: 8),
        DropdownButtonFormField<int>(
          value: _minSdk,
          dropdownColor: p.surface,
          style: TextStyle(color: p.textStrong, fontSize: 13),
          decoration: InputDecoration(
            labelText: 'Minimum SDK',
            labelStyle: TextStyle(color: p.muted, fontSize: 12),
            filled: true,
            fillColor: p.bg,
            border: OutlineInputBorder(borderRadius: BorderRadius.circular(10), borderSide: BorderSide(color: p.border)),
            enabledBorder: OutlineInputBorder(borderRadius: BorderRadius.circular(10), borderSide: BorderSide(color: p.border)),
            isDense: true,
          ),
          items: const [24, 26, 28, 30, 31, 33, 34]
              .map((sdk) => DropdownMenuItem(value: sdk, child: Text('API $sdk')))
              .toList(),
          onChanged: (v) {
            if (v != null) setState(() => _minSdk = v);
          },
        ),
        if (_error.isNotEmpty) ...[
          const SizedBox(height: 8),
          Text(_error, style: TextStyle(color: p.danger, fontSize: 11, fontWeight: FontWeight.w600)),
        ],
        const SizedBox(height: 14),
        ElevatedButton.icon(
          style: ElevatedButton.styleFrom(
            backgroundColor: p.accent,
            foregroundColor: Colors.white,
            padding: const EdgeInsets.symmetric(vertical: 12),
            shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
          ),
          onPressed: _createProject,
          icon: const Icon(Icons.rocket_launch_rounded, size: 18),
          label: const Text('Buat & Buka Proyek', style: TextStyle(fontWeight: FontWeight.w700)),
        ),
      ],
    );
  }

  Widget _stepBar(IdePalette p, String title, VoidCallback onBack) {
    return Row(
      children: [
        IconButton(
          onPressed: onBack,
          icon: Icon(Icons.arrow_back_rounded, color: p.textStrong, size: 20),
          visualDensity: VisualDensity.compact,
        ),
        Expanded(
          child: Text(title, style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: p.textStrong)),
        ),
      ],
    );
  }

  Widget _field(IdePalette p, String label, TextEditingController ctrl) {
    return TextField(
      controller: ctrl,
      style: TextStyle(color: p.textStrong, fontSize: 13),
      decoration: InputDecoration(
        labelText: label,
        labelStyle: TextStyle(color: p.muted, fontSize: 12),
        filled: true,
        fillColor: p.bg,
        border: OutlineInputBorder(borderRadius: BorderRadius.circular(10), borderSide: BorderSide(color: p.border)),
        enabledBorder: OutlineInputBorder(borderRadius: BorderRadius.circular(10), borderSide: BorderSide(color: p.border)),
        isDense: true,
      ),
    );
  }
}
