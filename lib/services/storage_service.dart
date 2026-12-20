import 'dart:convert';
import 'package:shared_preferences/shared_preferences.dart';
import '../models/ide_models.dart';

class StorageService {
  static const _projectsKey = 'cloudide_projects_v1';
  static const _lastProjectIdKey = 'cloudide_last_project_id_v1';
  static const _darkModeKey = 'cloudide_dark_mode_v1';
  static const _ghConfigKey = 'cloudide_github_config_v1';

  Future<List<ProjectEntry>> loadProjects() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_projectsKey);
    if (raw == null || raw.isEmpty) return [];
    try {
      final list = jsonDecode(raw) as List;
      return list
          .whereType<Map>()
          .map((e) => ProjectEntry.fromJson(Map<String, dynamic>.from(e)))
          .toList()
        ..sort((a, b) => b.updatedAt.compareTo(a.updatedAt));
    } catch (_) {
      return [];
    }
  }

  Future<void> saveProjects(List<ProjectEntry> projects) async {
    final prefs = await SharedPreferences.getInstance();
    final payload = jsonEncode(projects.map((p) => p.toJson()).toList());
    await prefs.setString(_projectsKey, payload);
  }

  Future<void> upsertProject(ProjectEntry project) async {
    final list = await loadProjects();
    final idx = list.indexWhere((p) => p.id == project.id);
    if (idx >= 0) {
      list[idx] = project;
    } else {
      list.insert(0, project);
    }
    await saveProjects(list);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_lastProjectIdKey, project.id);
  }

  Future<void> deleteProject(String id) async {
    final list = await loadProjects();
    list.removeWhere((p) => p.id == id);
    await saveProjects(list);
  }

  Future<bool> loadDarkMode() async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getBool(_darkModeKey) ?? false;
  }

  Future<void> saveDarkMode(bool dark) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(_darkModeKey, dark);
  }

  Future<GitHubConfig> loadGitHubConfig() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_ghConfigKey);
    if (raw == null || raw.isEmpty) return const GitHubConfig();
    try {
      return GitHubConfig.fromJson(Map<String, dynamic>.from(jsonDecode(raw) as Map));
    } catch (_) {
      return const GitHubConfig();
    }
  }

  Future<void> saveGitHubConfig(GitHubConfig cfg) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_ghConfigKey, jsonEncode(cfg.toJson()));
  }
}
