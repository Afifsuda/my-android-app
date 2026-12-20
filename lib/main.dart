import 'dart:async';
import 'package:flutter/widgets.dart';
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
    final p = IdePalette(_darkMode);
    return WidgetsApp(
      title: 'CloudIDE',
      debugShowCheckedModeBanner: false,
      color: p.accent,
      pageRouteBuilder: <T>(RouteSettings settings, WidgetBuilder builder) {
        return PageRouteBuilder<T>(
          settings: settings,
          pageBuilder: (ctx, a1, a2) => builder(ctx),
        );
      },
      builder: (context, child) {
        return Directionality(
          textDirection: TextDirection.ltr,
          child: DefaultTextStyle(
            style: TextStyle(color: p.text, fontSize: 13, decoration: TextDecoration.none),
            child: child ?? const SizedBox.shrink(),
          ),
        );
      },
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
    return Directionality(
      textDirection: TextDirection.ltr,
      child: ColoredBox(
        color: const Color(0xFF1F2428),
        child: SafeArea(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(16),
            child: Text(
              'CloudIDE Crash Log\n\n$log',
              style: const TextStyle(color: Color(0xFFFF6B6B), fontFamily: 'monospace', fontSize: 12, decoration: TextDecoration.none),
            ),
          ),
        ),
      ),
    );
  }
}
