import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'models.dart';
import 'screens/start_screen.dart';
import 'screens/editor_screen.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const CloudIdeApp());
}

class CloudIdeApp extends StatefulWidget {
  const CloudIdeApp({super.key});

  @override
  State<CloudIdeApp> createState() => _CloudIdeAppState();
}

class _CloudIdeAppState extends State<CloudIdeApp> {
  static const _kThemeKey = 'ide_theme_v1';
  static const _kProjectsKey = 'ide_projects_v1';
  static const _kGhKey = 'ide_github_cfg_v1';

  bool _isDark = true;
  bool _loaded = false;
  List<ProjectRecord> _projects = [];
  ProjectRecord? _activeProject;
  GitHubConfig _ghConfig = const GitHubConfig();

  @override
  void initState() {
    super.initState();
    _loadState();
  }

  Future<void> _loadState() async {
    final prefs = await SharedPreferences.getInstance();
    final theme = prefs.getString(_kThemeKey);
    final rawProjects = prefs.getString(_kProjectsKey);
    final rawGh = prefs.getString(_kGhKey);

    List<ProjectRecord> parsed = [];
    if (rawProjects != null && rawProjects.isNotEmpty) {
      try {
        final list = jsonDecode(rawProjects) as List<dynamic>;
        parsed = list
            .whereType<Map<String, dynamic>>()
            .map(ProjectRecord.fromJson)
            .toList();
      } catch (_) {}
    }

    setState(() {
      _isDark = theme == null ? true : theme == 'dark';
      _projects = parsed;
      if (rawGh != null && rawGh.isNotEmpty) {
        _ghConfig = GitHubConfig.fromJson(rawGh);
      }
      _loaded = true;
    });
  }

  Future<void> _toggleTheme() async {
    setState(() => _isDark = !_isDark);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_kThemeKey, _isDark ? 'dark' : 'light');
  }

  Future<void> _saveProjects() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(
      _kProjectsKey,
      jsonEncode(_projects.map((p) => p.toJson()).toList()),
    );
  }

  Future<void> _saveGhConfig(GitHubConfig cfg) async {
    setState(() => _ghConfig = cfg);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_kGhKey, jsonEncode(cfg.toJson()));
  }

  Future<void> _createProject(ProjectRecord rec) async {
    setState(() {
      _projects = [rec, ..._projects];
      _activeProject = rec;
    });
    await _saveProjects();
  }

  Future<void> _openProject(ProjectRecord rec) async {
    final updated = rec.copyWith(updatedAt: DateTime.now().millisecondsSinceEpoch);
    setState(() {
      _projects = [
        updated,
        ..._projects.where((p) => p.id != rec.id),
      ];
      _activeProject = updated;
    });
    await _saveProjects();
  }

  Future<void> _deleteProject(ProjectRecord rec) async {
    setState(() {
      _projects = _projects.where((p) => p.id != rec.id).toList();
    });
    await _saveProjects();
  }

  void _closeEditor() {
    setState(() => _activeProject = null);
  }

  @override
  Widget build(BuildContext context) {
    final themeData = ThemeData(
      useMaterial3: true,
      brightness: _isDark ? Brightness.dark : Brightness.light,
      scaffoldBackgroundColor: _isDark ? const Color(0xFF22272E) : Colors.white,
      fontFamily: 'sans-serif',
      colorScheme: _isDark
          ? const ColorScheme.dark(
              primary: Color(0xFF2563EB),
              surface: Color(0xFF2D333B),
            )
          : const ColorScheme.light(
              primary: Color(0xFF2563EB),
              surface: Colors.white,
            ),
    );

    return MaterialApp(
      title: 'CloudIDE',
      debugShowCheckedModeBanner: false,
      theme: themeData,
      home: !_loaded
          ? const Scaffold(body: Center(child: CircularProgressIndicator()))
          : (_activeProject == null
              ? StartScreen(
                  isDark: _isDark,
                  projects: _projects,
                  onToggleTheme: _toggleTheme,
                  onCreateProject: _createProject,
                  onOpenProject: _openProject,
                  onDeleteProject: _deleteProject,
                )
              : EditorScreen(
                  key: ValueKey(_activeProject!.id),
                  project: _activeProject!,
                  isDark: _isDark,
                  ghConfig: _ghConfig,
                  onToggleTheme: _toggleTheme,
                  onSaveGhConfig: _saveGhConfig,
                  onExitToStart: _closeEditor,
                )),
    );
  }
}
