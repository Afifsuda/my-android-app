import 'package:flutter/widgets.dart';

class IdePalette {
  final bool dark;
  const IdePalette(this.dark);

  Color get bg => dark ? const Color(0xFF22272E) : const Color(0xFFFFFFFF);
  Color get surface => dark ? const Color(0xFF2D333B) : const Color(0xFFF8FAFC);
  Color get surfaceAlt => dark ? const Color(0xFF373E47) : const Color(0xFFF1F5F9);
  Color get border => dark ? const Color(0xFF444C56) : const Color(0xFFE2E8F0);
  Color get text => dark ? const Color(0xFFADBAC7) : const Color(0xFF1E293B);
  Color get textStrong => dark ? const Color(0xFFCDD9E5) : const Color(0xFF0F172A);
  Color get muted => dark ? const Color(0xFF768390) : const Color(0xFF64748B);
  Color get subtle => dark ? const Color(0xFF909DAB) : const Color(0xFF94A3B8);
  Color get accent => dark ? const Color(0xFF539BF5) : const Color(0xFF2563EB);
  Color get accentSoft => dark ? const Color(0x24539BF5) : const Color(0x182563EB);
  Color get success => const Color(0xFF10B981);
  Color get danger => const Color(0xFFEF4444);
  Color get warn => const Color(0xFFF59E0B);
  Color get overlay => dark ? const Color(0xAA000000) : const Color(0x520F172A);
  Color get selection => dark ? const Color(0x4760A5FA) : const Color(0x383B82F6);
}

class TemplateDef {
  final String id;
  final String label;
  final String subtitle;
  final String badge;
  final String defaultAppName;
  final String defaultPackage;
  final String defaultLocation;
  final String defaultBranch;
  final String defaultPath;
  final Color accent;
  final String iconKey;
  final Map<String, String> files;
  final List<String> folders;
  final List<String> expandedFolders;

  const TemplateDef({
    required this.id,
    required this.label,
    required this.subtitle,
    required this.badge,
    required this.defaultAppName,
    required this.defaultPackage,
    required this.defaultLocation,
    required this.defaultBranch,
    required this.defaultPath,
    required this.accent,
    required this.iconKey,
    required this.files,
    required this.folders,
    required this.expandedFolders,
  });
}

class ProjectEntry {
  final String id;
  final String type;
  final String appName;
  final String packageName;
  final String location;
  final String branch;
  final int minSdk;
  final String activeFile;
  final List<String> openTabs;
  final Map<String, String> files;
  final List<String> folders;
  final List<String> expandedFolders;
  final int updatedAt;

  ProjectEntry({
    required this.id,
    required this.type,
    required this.appName,
    required this.packageName,
    required this.location,
    required this.branch,
    required this.minSdk,
    required this.activeFile,
    required this.openTabs,
    required this.files,
    required this.folders,
    required this.expandedFolders,
    required this.updatedAt,
  });

  ProjectEntry copyWith({
    String? appName,
    String? packageName,
    String? location,
    String? branch,
    int? minSdk,
    String? activeFile,
    List<String>? openTabs,
    Map<String, String>? files,
    List<String>? folders,
    List<String>? expandedFolders,
    int? updatedAt,
  }) {
    return ProjectEntry(
      id: id,
      type: type,
      appName: appName ?? this.appName,
      packageName: packageName ?? this.packageName,
      location: location ?? this.location,
      branch: branch ?? this.branch,
      minSdk: minSdk ?? this.minSdk,
      activeFile: activeFile ?? this.activeFile,
      openTabs: openTabs ?? this.openTabs,
      files: files ?? this.files,
      folders: folders ?? this.folders,
      expandedFolders: expandedFolders ?? this.expandedFolders,
      updatedAt: updatedAt ?? this.updatedAt,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'type': type,
        'appName': appName,
        'packageName': packageName,
        'location': location,
        'branch': branch,
        'minSdk': minSdk,
        'activeFile': activeFile,
        'openTabs': openTabs,
        'files': files,
        'folders': folders,
        'expandedFolders': expandedFolders,
        'updatedAt': updatedAt,
      };

  factory ProjectEntry.fromJson(Map<String, dynamic> json) {
    final rawFiles = (json['files'] as Map?) ?? {};
    return ProjectEntry(
      id: (json['id'] ?? '').toString(),
      type: (json['type'] ?? 'kotlin').toString(),
      appName: (json['appName'] ?? 'MyProject').toString(),
      packageName: (json['packageName'] ?? 'com.example.app').toString(),
      location: (json['location'] ?? 'projects/app').toString(),
      branch: (json['branch'] ?? 'main').toString(),
      minSdk: (json['minSdk'] is int) ? json['minSdk'] as int : int.tryParse('${json['minSdk']}') ?? 30,
      activeFile: (json['activeFile'] ?? '').toString(),
      openTabs: ((json['openTabs'] as List?) ?? []).map((e) => e.toString()).toList(),
      files: rawFiles.map((k, v) => MapEntry(k.toString(), v.toString())),
      folders: ((json['folders'] as List?) ?? []).map((e) => e.toString()).toList(),
      expandedFolders: ((json['expandedFolders'] as List?) ?? []).map((e) => e.toString()).toList(),
      updatedAt: (json['updatedAt'] is int) ? json['updatedAt'] as int : 0,
    );
  }
}

class GitHubConfig {
  final String owner;
  final String repo;
  final String branch;
  final String token;

  const GitHubConfig({
    this.owner = '',
    this.repo = '',
    this.branch = 'main',
    this.token = '',
  });

  bool get isValid => owner.trim().isNotEmpty && repo.trim().isNotEmpty && token.trim().isNotEmpty;

  Map<String, dynamic> toJson() => {
        'owner': owner,
        'repo': repo,
        'branch': branch,
        'token': token,
      };

  factory GitHubConfig.fromJson(Map<String, dynamic> json) => GitHubConfig(
        owner: (json['owner'] ?? '').toString(),
        repo: (json['repo'] ?? '').toString(),
        branch: (json['branch'] ?? 'main').toString(),
        token: (json['token'] ?? '').toString(),
      );
}

final List<TemplateDef> kTemplates = [
  TemplateDef(
    id: 'kotlin',
    label: 'Umum',
    subtitle: 'main',
    badge: 'Kotlin',
    defaultAppName: 'MyAndroidApp',
    defaultPackage: 'com.example.app',
    defaultLocation: 'projects/umum',
    defaultBranch: 'main',
    defaultPath: 'app/src/main/kotlin/MainActivity.kt',
    accent: const Color(0xFF3B82F6),
    iconKey: 'kotlin',
    files: {
      'app/src/main/kotlin/MainActivity.kt': '''package com.example.app

import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this).apply {
            text = "Halo dari Kotlin!"
            textSize = 22f
            setPadding(48, 96, 48, 48)
        }
        setContentView(tv)
    }
}
''',
      'app/build.gradle.kts': '''plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.app"
        minSdk = 30
        targetSdk = 36
    }
}
''',
      'README.md': '# MyAndroidApp\n\nProyek Kotlin dibuat dengan CloudIDE Native.\n',
    },
    folders: ['app', 'app/src', 'app/src/main', 'app/src/main/kotlin'],
    expandedFolders: ['app', 'app/src', 'app/src/main', 'app/src/main/kotlin'],
  ),
  TemplateDef(
    id: 'flutter',
    label: 'Flutter',
    subtitle: 'flutter',
    badge: 'Flutter',
    defaultAppName: 'MyFlutterApp',
    defaultPackage: 'com.example.my_flutter_app',
    defaultLocation: 'projects/flutter',
    defaultBranch: 'flutter',
    defaultPath: 'lib/main.dart',
    accent: const Color(0xFF0EA5E9),
    iconKey: 'flutter',
    files: {
      'lib/main.dart': '''import 'package:flutter/widgets.dart';

void main() => runApp(const MyApp());

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    return const WidgetsApp(
      color: Color(0xFF0EA5E9),
      home: ColoredBox(
        color: Color(0xFFFFFFFF),
        child: Center(
          child: Text(
            'Halo dari Flutter Custom UI!',
            textDirection: TextDirection.ltr,
            style: TextStyle(color: Color(0xFF0F172A), fontSize: 20),
          ),
        ),
      ),
    );
  }
}
''',
      'pubspec.yaml': '''name: my_flutter_app
description: Flutter custom UI project created in CloudIDE.
version: 1.0.0+1

environment:
  sdk: '>=3.4.0 <4.0.0'

dependencies:
  flutter:
    sdk: flutter
''',
    },
    folders: ['lib'],
    expandedFolders: ['lib'],
  ),
  TemplateDef(
    id: 'rust',
    label: 'Rust',
    subtitle: 'rust',
    badge: 'Rust',
    defaultAppName: 'MyRustApp',
    defaultPackage: 'com.example.rustapp',
    defaultLocation: 'projects/rust',
    defaultBranch: 'rust',
    defaultPath: 'src/lib.rs',
    accent: const Color(0xFFF97316),
    iconKey: 'rust',
    files: {
      'src/lib.rs': '''#[no_mangle]
pub extern "C" fn greet() -> &'static str {
    "Halo dari Rust Native!"
}
''',
      'Cargo.toml': '''[package]
name = "my_rust_app"
version = "0.1.0"
edition = "2021"

[lib]
crate-type = ["cdylib"]
''',
    },
    folders: ['src'],
    expandedFolders: ['src'],
  ),
  TemplateDef(
    id: 'web',
    label: 'Web',
    subtitle: 'web',
    badge: 'Web',
    defaultAppName: 'MyWebApp',
    defaultPackage: 'com.example.webapp',
    defaultLocation: 'projects/web',
    defaultBranch: 'web',
    defaultPath: 'index.html',
    accent: const Color(0xFF10B981),
    iconKey: 'web',
    files: {
      'index.html': '''<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8" />
  <title>MyWebApp</title>
  <link rel="stylesheet" href="styles.css" />
</head>
<body>
  <h1>Halo dari Web App!</h1>
  <script src="app.js"></script>
</body>
</html>
''',
      'styles.css': '''body {
  font-family: system-ui, sans-serif;
  margin: 0;
  padding: 24px;
}
''',
      'app.js': '''console.log('MyWebApp siap dijalankan!');
''',
    },
    folders: [],
    expandedFolders: [],
  ),
];

TemplateDef findTemplate(String id) {
  return kTemplates.firstWhere(
    (t) => t.id == id,
    orElse: () => kTemplates.first,
  );
}
