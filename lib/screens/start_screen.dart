import 'dart:async';
import 'package:flutter/material.dart';
import '../models.dart';
import '../widgets/template_icon.dart';

enum _StartStep { home, templates, open, config }

class StartScreen extends StatefulWidget {
  final bool isDark;
  final List<ProjectRecord> projects;
  final VoidCallback onToggleTheme;
  final Future<void> Function(ProjectRecord) onCreateProject;
  final Future<void> Function(ProjectRecord) onOpenProject;
  final Future<void> Function(ProjectRecord) onDeleteProject;

  const StartScreen({
    super.key,
    required this.isDark,
    required this.projects,
    required this.onToggleTheme,
    required this.onCreateProject,
    required this.onOpenProject,
    required this.onDeleteProject,
  });

  @override
  State<StartScreen> createState() => _StartScreenState();
}

class _StartScreenState extends State<StartScreen> {
  _StartStep _step = _StartStep.home;
  TemplateDef _selectedTpl = kTemplates.first;
  final _appNameCtrl = TextEditingController();
  final _pkgCtrl = TextEditingController();
  final _locCtrl = TextEditingController();
  final _branchCtrl = TextEditingController();
  String _minSdk = '30';
  String _cfgError = '';
  String? _armedDelId;
  Timer? _armedTimer;

  @override
  void dispose() {
    _armedTimer?.cancel();
    _appNameCtrl.dispose();
    _pkgCtrl.dispose();
    _locCtrl.dispose();
    _branchCtrl.dispose();
    super.dispose();
  }

  void _selectTemplate(TemplateDef tpl) {
    setState(() {
      _selectedTpl = tpl;
      _appNameCtrl.text = tpl.appName;
      _pkgCtrl.text = tpl.packageName;
      _locCtrl.text = tpl.location;
      _branchCtrl.text = tpl.branch;
      _minSdk = '30';
      _cfgError = '';
      _step = _StartStep.config;
    });
  }

  Future<void> _submitConfig() async {
    final appName = _appNameCtrl.text.trim();
    final pkg = _pkgCtrl.text.trim();
    if (appName.isEmpty) {
      setState(() => _cfgError = 'Nama aplikasi wajib diisi.');
      return;
    }
    final pkgOk = RegExp(r'^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$').hasMatch(pkg);
    if (!pkgOk) {
      setState(() => _cfgError = 'Nama paket tidak valid (contoh: com.example.myapp).');
      return;
    }
    setState(() => _cfgError = '');
    final rec = ProjectRecord(
      id: 'p_${DateTime.now().millisecondsSinceEpoch}',
      type: _selectedTpl.key,
      appName: appName,
      packageName: pkg,
      location: _locCtrl.text.trim().isEmpty ? _selectedTpl.location : _locCtrl.text.trim(),
      branch: _branchCtrl.text.trim().isEmpty ? _selectedTpl.branch : _branchCtrl.text.trim(),
      minSdk: _minSdk,
      updatedAt: DateTime.now().millisecondsSinceEpoch,
    );
    await widget.onCreateProject(rec);
  }

  void _handleDeleteTap(ProjectRecord proj) {
    if (_armedDelId == proj.id) {
      _armedTimer?.cancel();
      setState(() => _armedDelId = null);
      widget.onDeleteProject(proj);
      return;
    }
    _armedTimer?.cancel();
    setState(() => _armedDelId = proj.id);
    _armedTimer = Timer(const Duration(seconds: 3), () {
      if (mounted) setState(() => _armedDelId = null);
    });
  }

  String _fmtDate(int ts) {
    final d = DateTime.fromMillisecondsSinceEpoch(ts);
    String p2(int n) => n.toString().padLeft(2, '0');
    return '${p2(d.day)}/${p2(d.month)} ${p2(d.hour)}:${p2(d.minute)}';
  }

  @override
  Widget build(BuildContext context) {
    final dark = widget.isDark;
    final cardFill = dark ? const Color(0xFF2D333B) : Colors.white;
    final cardBorder = dark ? const Color(0xFF444C56) : const Color(0xFFE2E8F0);
    final titleCol = dark ? const Color(0xFFCDD9E5) : const Color(0xFF1E293B);
    final subCol = dark ? const Color(0xFF768390) : const Color(0xFF64748B);

    return Scaffold(
      body: Container(
        width: double.infinity,
        height: double.infinity,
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
          child: Stack(
            children: [
              Positioned(
                top: 10,
                right: 12,
                child: Material(
                  color: cardFill,
                  shape: StadiumBorder(
                    side: BorderSide(color: dark ? const Color(0xFF444C56) : const Color(0xFFCBD5E1)),
                  ),
                  child: InkWell(
                    customBorder: const StadiumBorder(),
                    onTap: widget.onToggleTheme,
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                      child: Text(
                        dark ? 'Light' : 'Dark',
                        style: TextStyle(
                          fontSize: 11,
                          fontWeight: FontWeight.w600,
                          color: dark ? const Color(0xFFCDD9E5) : const Color(0xFF334155),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
              Center(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.all(16),
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 448),
                    child: Container(
                      width: double.infinity,
                      padding: const EdgeInsets.all(16),
                      decoration: BoxDecoration(
                        color: cardFill,
                        borderRadius: BorderRadius.circular(16),
                        border: Border.all(color: cardBorder),
                        boxShadow: [
                          BoxShadow(
                            color: dark ? Colors.black.withOpacity(0.35) : const Color(0xFF64748B).withOpacity(0.14),
                            blurRadius: 16,
                            offset: const Offset(0, 4),
                          ),
                        ],
                      ),
                      child: LayoutBuilder(
                        builder: (context, constraints) {
                          final wide = constraints.maxWidth >= 380;
                          switch (_step) {
                            case _StartStep.home:
                              return _buildHome(dark, titleCol, subCol, cardBorder, wide);
                            case _StartStep.templates:
                              return _buildTemplates(dark, titleCol, subCol, cardBorder, wide);
                            case _StartStep.open:
                              return _buildOpen(dark, titleCol, subCol, cardBorder);
                            case _StartStep.config:
                              return _buildConfig(dark, titleCol, subCol, cardBorder, wide);
                          }
                        },
                      ),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildHeader(String title, String? subtitle, VoidCallback onBack, Color titleCol, Color subCol) {
    return Row(
      children: [
        InkWell(
          borderRadius: BorderRadius.circular(999),
          onTap: onBack,
          child: SizedBox(
            width: 28,
            height: 28,
            child: Icon(Icons.arrow_back_rounded, size: 18, color: widget.isDark ? const Color(0xFF909DAB) : const Color(0xFF64748B)),
          ),
        ),
        const SizedBox(width: 8),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(title, style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: titleCol), overflow: TextOverflow.ellipsis),
              if (subtitle != null)
                Text(subtitle, style: TextStyle(fontSize: 10, color: subCol), overflow: TextOverflow.ellipsis),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildHome(bool dark, Color titleCol, Color subCol, Color cardBorder, bool wide) {
    final newBtn = InkWell(
      borderRadius: BorderRadius.circular(12),
      onTap: () => setState(() => _step = _StartStep.templates),
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        decoration: BoxDecoration(
          color: dark ? const Color(0x263B82F6) : const Color(0xFFEFF6FF),
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: dark ? const Color(0x593B82F6) : const Color(0xFFBFDBFE)),
        ),
        child: Row(
          children: [
            Container(
              width: 36,
              height: 36,
              decoration: const BoxDecoration(color: Color(0xFF2563EB), shape: BoxShape.circle),
              child: const Icon(Icons.add_rounded, color: Colors.white, size: 20),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Buat Projek', style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: titleCol)),
                  Text('Kotlin, Flutter, Rust, atau Web', style: TextStyle(fontSize: 10, color: dark ? const Color(0xFF909DAB) : const Color(0xFF64748B))),
                ],
              ),
            ),
          ],
        ),
      ),
    );

    final openBtn = InkWell(
      borderRadius: BorderRadius.circular(12),
      onTap: () => setState(() => _step = _StartStep.open),
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        decoration: BoxDecoration(
          color: dark ? const Color(0xFF22272E) : const Color(0xFFF8FAFC),
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: cardBorder),
        ),
        child: Row(
          children: [
            Container(
              width: 36,
              height: 36,
              decoration: BoxDecoration(color: dark ? const Color(0xFF373E47) : const Color(0xFFE2E8F0), shape: BoxShape.circle),
              child: Icon(Icons.folder_outlined, color: titleCol, size: 18),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Buka Projek', style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: titleCol)),
                  Text('Lanjutkan projek tersimpan', style: TextStyle(fontSize: 10, color: dark ? const Color(0xFF909DAB) : const Color(0xFF64748B))),
                ],
              ),
            ),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
              decoration: BoxDecoration(
                color: dark ? const Color(0xFF373E47) : const Color(0xFFE2E8F0),
                borderRadius: BorderRadius.circular(999),
              ),
              child: Text(
                '${widget.projects.length}',
                style: TextStyle(fontSize: 10, fontWeight: FontWeight.w600, color: dark ? const Color(0xFFADBAC7) : const Color(0xFF475569)),
              ),
            ),
          ],
        ),
      ),
    );

    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Text('Mulai', style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: titleCol)),
        const SizedBox(height: 2),
        Text('Pilih buat baru atau lanjutkan projek tersimpan', style: TextStyle(fontSize: 11, color: subCol), textAlign: TextAlign.center),
        const SizedBox(height: 12),
        newBtn,
        const SizedBox(height: 8),
        openBtn,
      ],
    );
  }

  Widget _buildTemplates(bool dark, Color titleCol, Color subCol, Color cardBorder, bool wide) {
    final crossAxis = wide ? 4 : 2;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        _buildHeader(
          'Pilih Template',
          'Lanjut isi nama aplikasi, paket & minimum SDK',
          () => setState(() => _step = _StartStep.home),
          titleCol,
          subCol,
        ),
        const SizedBox(height: 12),
        GridView.count(
          crossAxisCount: crossAxis,
          shrinkWrap: true,
          physics: const NeverScrollableScrollPhysics(),
          mainAxisSpacing: 8,
          crossAxisSpacing: 8,
          childAspectRatio: wide ? 0.92 : 1.35,
          children: kTemplates.map((tpl) {
            return InkWell(
              borderRadius: BorderRadius.circular(12),
              hoverColor: Color(dark ? tpl.hoverBgDarkArgb : tpl.hoverBgLightArgb),
              onTap: () => _selectTemplate(tpl),
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 10),
                decoration: BoxDecoration(
                  color: dark ? const Color(0xFF22272E) : const Color(0xFFF8FAFC),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: cardBorder),
                ),
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    TemplateIcon(template: tpl, size: 36, isDark: dark),
                    const SizedBox(height: 6),
                    Text(tpl.title, style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600, color: titleCol)),
                    Text(tpl.sub, style: TextStyle(fontSize: 10, color: subCol)),
                  ],
                ),
              ),
            );
          }).toList(),
        ),
      ],
    );
  }

  Widget _buildOpen(bool dark, Color titleCol, Color subCol, Color cardBorder) {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        _buildHeader('Buka Projek', null, () => setState(() => _step = _StartStep.home), titleCol, subCol),
        const SizedBox(height: 10),
        if (widget.projects.isEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 20),
            child: Text(
              'Belum ada projek tersimpan. Pilih Buat Projek dulu.',
              style: TextStyle(fontSize: 12, color: subCol),
              textAlign: TextAlign.center,
            ),
          )
        else
          ConstrainedBox(
            constraints: const BoxConstraints(maxHeight: 240),
            child: ListView.separated(
              shrinkWrap: true,
              itemCount: widget.projects.length,
              separatorBuilder: (_, __) => const SizedBox(height: 6),
              itemBuilder: (context, i) {
                final proj = widget.projects[i];
                final tpl = templateByKey(proj.type);
                final armed = _armedDelId == proj.id;
                return InkWell(
                  borderRadius: BorderRadius.circular(12),
                  onTap: () => widget.onOpenProject(proj),
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
                    decoration: BoxDecoration(
                      color: dark ? const Color(0xFF22272E) : const Color(0xFFF8FAFC),
                      borderRadius: BorderRadius.circular(12),
                      border: Border.all(color: cardBorder),
                    ),
                    child: Row(
                      children: [
                        TemplateIcon(template: tpl, size: 28, isDark: dark),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(proj.appName, style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700, color: titleCol), overflow: TextOverflow.ellipsis),
                              Text(proj.packageName, style: TextStyle(fontSize: 10, fontFamily: 'monospace', color: dark ? const Color(0xFF909DAB) : const Color(0xFF64748B)), overflow: TextOverflow.ellipsis),
                              Text('${tpl.badge} · API ${proj.minSdk} · ${_fmtDate(proj.updatedAt)}', style: TextStyle(fontSize: 10, color: subCol)),
                            ],
                          ),
                        ),
                        TextButton(
                          style: TextButton.styleFrom(
                            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                            minimumSize: Size.zero,
                            backgroundColor: armed ? (dark ? const Color(0x55E11D48) : const Color(0xFFFFE4E6)) : null,
                          ),
                          onPressed: () => _handleDeleteTap(proj),
                          child: Text(
                            armed ? 'Yakin?' : 'Hapus',
                            style: TextStyle(
                              fontSize: 10,
                              fontWeight: armed ? FontWeight.w700 : FontWeight.w500,
                              color: dark ? const Color(0xFFFB7185) : const Color(0xFFE11D48),
                            ),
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
    );
  }

  InputDecoration _inputDeco(String hint, bool dark, Color cardBorder) {
    return InputDecoration(
      isDense: true,
      hintText: hint,
      hintStyle: TextStyle(fontSize: 12, color: dark ? const Color(0xFF636E7B) : const Color(0xFF94A3B8)),
      contentPadding: const EdgeInsets.symmetric(horizontal: 10, vertical: 9),
      filled: true,
      fillColor: dark ? const Color(0xFF22272E) : Colors.white,
      enabledBorder: OutlineInputBorder(borderRadius: BorderRadius.circular(8), borderSide: BorderSide(color: cardBorder)),
      focusedBorder: OutlineInputBorder(borderRadius: BorderRadius.circular(8), borderSide: const BorderSide(color: Color(0xFF3B82F6))),
    );
  }

  Widget _labeledField(String label, Widget child, bool dark) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(label, style: TextStyle(fontSize: 11, fontWeight: FontWeight.w500, color: dark ? const Color(0xFF909DAB) : const Color(0xFF475569))),
        const SizedBox(height: 4),
        child,
      ],
    );
  }

  Widget _buildConfig(bool dark, Color titleCol, Color subCol, Color cardBorder, bool wide) {
    final textStyle = TextStyle(fontSize: 12, color: titleCol);
    final monoStyle = TextStyle(fontSize: 11.5, fontFamily: 'monospace', color: titleCol);

    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _buildHeader(
          'Konfigurasi ${_selectedTpl.badge}',
          null,
          () => setState(() => _step = _StartStep.templates),
          titleCol,
          subCol,
        ),
        const SizedBox(height: 10),
        if (wide)
          Row(
            children: [
              Expanded(child: _labeledField('Nama Aplikasi', TextField(controller: _appNameCtrl, style: textStyle, decoration: _inputDeco('MyAndroidApp', dark, cardBorder)), dark)),
              const SizedBox(width: 8),
              Expanded(child: _labeledField('Nama Paket', TextField(controller: _pkgCtrl, style: monoStyle, decoration: _inputDeco('com.example.myapp', dark, cardBorder)), dark)),
            ],
          )
        else ...[
          _labeledField('Nama Aplikasi', TextField(controller: _appNameCtrl, style: textStyle, decoration: _inputDeco('MyAndroidApp', dark, cardBorder)), dark),
          const SizedBox(height: 8),
          _labeledField('Nama Paket', TextField(controller: _pkgCtrl, style: monoStyle, decoration: _inputDeco('com.example.myapp', dark, cardBorder)), dark),
        ],
        const SizedBox(height: 10),
        Row(
          children: [
            Expanded(
              child: _labeledField(
                'Lokasi Project',
                Row(
                  children: [
                    Expanded(child: TextField(controller: _locCtrl, style: monoStyle, decoration: _inputDeco('Pilih folder', dark, cardBorder))),
                    const SizedBox(width: 4),
                    InkWell(
                      borderRadius: BorderRadius.circular(8),
                      onTap: () {
                        setState(() => _locCtrl.text = _selectedTpl.location);
                      },
                      child: Container(
                        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 9),
                        decoration: BoxDecoration(
                          color: dark ? const Color(0xFF373E47) : const Color(0xFFF1F5F9),
                          borderRadius: BorderRadius.circular(8),
                          border: Border.all(color: cardBorder),
                        ),
                        child: Text('Pilih', style: TextStyle(fontSize: 11, fontWeight: FontWeight.w600, color: titleCol)),
                      ),
                    ),
                  ],
                ),
                dark,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(child: _labeledField('Branch GitHub', TextField(controller: _branchCtrl, style: monoStyle, decoration: _inputDeco('main', dark, cardBorder)), dark)),
          ],
        ),
        const SizedBox(height: 10),
        _labeledField(
          'Minimum SDK',
          DropdownButtonFormField<String>(
            value: _minSdk,
            dropdownColor: dark ? const Color(0xFF2D333B) : Colors.white,
            style: textStyle,
            decoration: _inputDeco('', dark, cardBorder),
            items: kSdkOptions.map((o) => DropdownMenuItem(value: o.value, child: Text(o.label, overflow: TextOverflow.ellipsis))).toList(),
            onChanged: (v) => setState(() => _minSdk = v ?? '30'),
          ),
          dark,
        ),
        if (_cfgError.isNotEmpty) ...[
          const SizedBox(height: 6),
          Text(_cfgError, style: TextStyle(fontSize: 11, color: dark ? const Color(0xFFFB7185) : const Color(0xFFE11D48))),
        ],
        const SizedBox(height: 12),
        Align(
          alignment: Alignment.centerRight,
          child: ElevatedButton(
            style: ElevatedButton.styleFrom(
              backgroundColor: const Color(0xFF2563EB),
              foregroundColor: Colors.white,
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 9),
              shape: const StadiumBorder(),
              elevation: 0,
            ),
            onPressed: _submitConfig,
            child: const Text('Buat Project', style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600)),
          ),
        ),
      ],
    );
  }
}
