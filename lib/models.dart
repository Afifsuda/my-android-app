import 'dart:convert';

class TemplateDef {
  final String key;
  final String title;
  final String badge;
  final String sub;
  final String appName;
  final String packageName;
  final String location;
  final String branch;
  final String iconPath;
  final bool isSvg;
  final bool invertInDark;
  final int hoverBorderArgb;
  final int hoverBgLightArgb;
  final int hoverBgDarkArgb;

  const TemplateDef({
    required this.key,
    required this.title,
    required this.badge,
    required this.sub,
    required this.appName,
    required this.packageName,
    required this.location,
    required this.branch,
    required this.iconPath,
    required this.isSvg,
    this.invertInDark = false,
    required this.hoverBorderArgb,
    required this.hoverBgLightArgb,
    required this.hoverBgDarkArgb,
  });
}

const List<TemplateDef> kTemplates = [
  TemplateDef(
    key: 'kotlin',
    title: 'Umum',
    badge: 'Umum',
    sub: 'main',
    appName: 'MyAndroidApp',
    packageName: 'com.example.app',
    location: 'projects/umum',
    branch: 'main',
    iconPath: 'assets/icons/kotlin.png',
    isSvg: false,
    hoverBorderArgb: 0xFF3B82F6,
    hoverBgLightArgb: 0xFFEFF6FF,
    hoverBgDarkArgb: 0x263B82F6,
  ),
  TemplateDef(
    key: 'flutter',
    title: 'Flutter',
    badge: 'Flutter',
    sub: 'flutter',
    appName: 'MyFlutterApp',
    packageName: 'com.example.my_flutter_app',
    location: 'projects/flutter',
    branch: 'flutter',
    iconPath: 'assets/icons/flutter.svg',
    isSvg: true,
    hoverBorderArgb: 0xFF0EA5E9,
    hoverBgLightArgb: 0xFFF0F9FF,
    hoverBgDarkArgb: 0x260EA5E9,
  ),
  TemplateDef(
    key: 'rust',
    title: 'Rust',
    badge: 'Rust',
    sub: 'rust',
    appName: 'MyRustApp',
    packageName: 'com.example.rustapp',
    location: 'projects/rust',
    branch: 'rust',
    iconPath: 'assets/icons/rust.svg',
    isSvg: true,
    invertInDark: true,
    hoverBorderArgb: 0xFFF97316,
    hoverBgLightArgb: 0xFFFFF7ED,
    hoverBgDarkArgb: 0x26F97316,
  ),
  TemplateDef(
    key: 'web',
    title: 'Web',
    badge: 'Web',
    sub: 'web',
    appName: 'MyWebApp',
    packageName: 'com.example.webapp',
    location: 'projects/web',
    branch: 'web',
    iconPath: 'assets/icons/html5.png',
    isSvg: false,
    hoverBorderArgb: 0xFF10B981,
    hoverBgLightArgb: 0xFFECFDF5,
    hoverBgDarkArgb: 0x2610B981,
  ),
];

TemplateDef templateByKey(String key) {
  return kTemplates.firstWhere(
    (t) => t.key == key,
    orElse: () => kTemplates.first,
  );
}

class SdkOption {
  final String value;
  final String label;
  const SdkOption(this.value, this.label);
}

const List<SdkOption> kSdkOptions = [
  SdkOption('24', 'Android 7.0 (API 24)'),
  SdkOption('26', 'Android 8.0 (API 26)'),
  SdkOption('28', 'Android 9.0 (API 28)'),
  SdkOption('29', 'Android 10 (API 29)'),
  SdkOption('30', 'Android 11 (API 30) — Default'),
  SdkOption('31', 'Android 12 (API 31)'),
  SdkOption('33', 'Android 13 (API 33)'),
  SdkOption('34', 'Android 14 (API 34)'),
];

class ProjectRecord {
  final String id;
  final String type;
  final String appName;
  final String packageName;
  final String location;
  final String branch;
  final String minSdk;
  final int updatedAt;

  const ProjectRecord({
    required this.id,
    required this.type,
    required this.appName,
    required this.packageName,
    required this.location,
    required this.branch,
    required this.minSdk,
    required this.updatedAt,
  });

  ProjectRecord copyWith({int? updatedAt}) => ProjectRecord(
        id: id,
        type: type,
        appName: appName,
        packageName: packageName,
        location: location,
        branch: branch,
        minSdk: minSdk,
        updatedAt: updatedAt ?? this.updatedAt,
      );

  Map<String, dynamic> toJson() => {
        'id': id,
        'type': type,
        'appName': appName,
        'packageName': packageName,
        'location': location,
        'branch': branch,
        'minSdk': minSdk,
        'updatedAt': updatedAt,
      };

  factory ProjectRecord.fromJson(Map<String, dynamic> j) => ProjectRecord(
        id: j['id']?.toString() ?? 'p_${DateTime.now().millisecondsSinceEpoch}',
        type: j['type']?.toString() ?? 'kotlin',
        appName: j['appName']?.toString() ?? 'MyAndroidApp',
        packageName: j['packageName']?.toString() ?? 'com.example.app',
        location: j['location']?.toString() ?? 'projects/umum',
        branch: j['branch']?.toString() ?? 'main',
        minSdk: j['minSdk']?.toString() ?? '30',
        updatedAt: (j['updatedAt'] is int)
            ? j['updatedAt'] as int
            : DateTime.now().millisecondsSinceEpoch,
      );
}

class ProjectFile {
  final String path;
  String content;
  ProjectFile({required this.path, required this.content});

  String get name => path.split('/').last;

  Map<String, dynamic> toJson() => {'path': path, 'content': content};
  factory ProjectFile.fromJson(Map<String, dynamic> j) => ProjectFile(
        path: j['path']?.toString() ?? 'main.txt',
        content: j['content']?.toString() ?? '',
      );
}

class GitHubConfig {
  final String owner;
  final String repo;
  final String token;
  const GitHubConfig({
    this.owner = 'Afifsuda',
    this.repo = 'my-android-app',
    this.token = '',
  });

  Map<String, dynamic> toJson() => {'owner': owner, 'repo': repo, 'token': token};
  factory GitHubConfig.fromJson(String raw) {
    try {
      final j = jsonDecode(raw) as Map<String, dynamic>;
      return GitHubConfig(
        owner: (j['owner']?.toString().trim().isNotEmpty ?? false)
            ? j['owner'].toString().trim()
            : 'Afifsuda',
        repo: (j['repo']?.toString().trim().isNotEmpty ?? false)
            ? j['repo'].toString().trim()
            : 'my-android-app',
        token: j['token']?.toString() ?? '',
      );
    } catch (_) {
      return const GitHubConfig();
    }
  }
}

List<ProjectFile> defaultFilesFor(ProjectRecord p) {
  switch (p.type) {
    case 'flutter':
      return [
        ProjectFile(
          path: 'lib/main.dart',
          content: """import 'package:flutter/material.dart';

void main() => runApp(const MyApp());

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: '${p.appName}',
      home: const Scaffold(
        body: Center(
          child: Text('Hello ${p.appName}!'),
        ),
      ),
    );
  }
}
""",
        ),
        ProjectFile(
          path: 'pubspec.yaml',
          content: """name: my_flutter_app
version: 1.0.0+1

environment:
  sdk: '>=3.4.0 <4.0.0'

dependencies:
  flutter:
    sdk: flutter
""",
        ),
        ProjectFile(
          path: '.github/workflows/build-apk.yml',
          content: """name: Build Flutter APK
on:
  workflow_dispatch:
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
""",
        ),
      ];
    case 'rust':
      return [
        ProjectFile(
          path: 'src/lib.rs',
          content: """use android_activity::AndroidApp;

#[no_mangle]
pub fn android_main(_app: AndroidApp) {
    println!("Running ${p.appName}");
    loop {
        // Android loop
    }
}
""",
        ),
        ProjectFile(
          path: 'Cargo.toml',
          content: """[package]
name = "my_rust_app"
version = "0.1.0"
edition = "2021"

[lib]
crate-type = ["cdylib"]
""",
        ),
        ProjectFile(
          path: '.github/workflows/build-apk.yml',
          content: """name: Build Rust APK
on:
  workflow_dispatch:
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
""",
        ),
      ];
    case 'web':
      return [
        ProjectFile(
          path: 'www/index.html',
          content: """<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8" />
  <title>${p.appName}</title>
  <link rel="stylesheet" href="style.css" />
</head>
<body>
  <h1>Hello ${p.appName}!</h1>
  <script src="app.js"></script>
</body>
</html>
""",
        ),
        ProjectFile(
          path: 'www/app.js',
          content: """console.log('Running ${p.appName}');
const appVersion = '1.0.0';
""",
        ),
        ProjectFile(
          path: 'www/style.css',
          content: """body {
  margin: 0;
  font-family: system-ui, sans-serif;
  background: #1c2128;
  color: #cdd9e5;
}
""",
        ),
      ];
    default:
      return [
        ProjectFile(
          path: 'app/src/main/MainActivity.kt',
          content: """package ${p.packageName}

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this)
        tv.text = "Hello ${p.appName}!"
        setContentView(tv)
    }
}
""",
        ),
        ProjectFile(
          path: 'app/build.gradle.kts',
          content: """plugins {
    id("com.android.application")
}

android {
    namespace = "${p.packageName}"
    compileSdk = 37

    defaultConfig {
        applicationId = "${p.packageName}"
        minSdk = ${p.minSdk}
        targetSdk = 37
    }
}
""",
        ),
        ProjectFile(
          path: 'app/src/main/AndroidManifest.xml',
          content: """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="${p.appName}">
        <activity
            android:name=".MainActivity"
            android:exported="true" />
    </application>
</manifest>
""",
        ),
      ];
  }
}
