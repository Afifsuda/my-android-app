import 'dart:async';
import 'package:flutter/material.dart';
import 'models/ide_models.dart';
import 'screens/editor_screen.dart';
import 'screens/start_screen.dart';
import 'services/storage_service.dart';

void main() {
  runZonedGuarded(() {
    WidgetsFlutterBinding.ensureInitialized();
    runApp(const CloudIdeApp());
  }, (error, stack) {
    runApp(CrashLogScreen(log: '$error\n\n$stack'));
  });
}

class CloudIdeApp extends StatefulWidget {
  const CloudIdeApp({super.key});

  @override
  State<CloudIdeApp> createState() => _CloudIdeAppState();
}

class _CloudIdeAppState extends State<CloudIdeApp> {
  final _storage = StorageService();
  bool _darkMode = false;
  ProjectEntry? _activeProject;

  @override
  void initState() {
    super.initState();
    _initPrefs();
  }

  Future<void> _initPrefs() async {
    final dark = await _storage.loadDarkMode();
    if (mounted) setState(() => _darkMode = dark);
  }

  Future<void> _toggleDark() async {
    final next = !_darkMode;
    setState(() => _darkMode = next);
    await _storage.saveDarkMode(next);
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'CloudIDE',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        brightness: _darkMode ? Brightness.dark : Brightness.light,
        useMaterial3: true,
        colorSchemeSeed: const Color(0xFF2563EB),
      ),
      home: _activeProject == null
          ? StartScreen(
              darkMode: _darkMode,
              onToggleDark: _toggleDark,
              storage: _storage,
              onOpenProject: (proj) => setState(() => _activeProject = proj),
            )
          : EditorScreen(
              project: _activeProject!,
              darkMode: _darkMode,
              onToggleDark: _toggleDark,
              storage: _storage,
              onBackToPicker: () => setState(() => _activeProject = null),
            ),
    );
  }
}

class CrashLogScreen extends StatelessWidget {
  final String log;
  const CrashLogScreen({super.key, required this.log});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      home: Scaffold(
        backgroundColor: const Color(0xFF1F2428),
        appBar: AppBar(title: const Text('CloudIDE Crash Log')),
        body: SingleChildScrollView(
          padding: const EdgeInsets.all(16),
          child: SelectableText(
            log,
            style: const TextStyle(color: Colors.redAccent, fontFamily: 'monospace', fontSize: 12),
          ),
        ),
      ),
    );
  }
}
