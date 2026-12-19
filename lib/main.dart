import 'dart:async';
import 'dart:ui';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

final ValueNotifier<String?> globalCrashLog = ValueNotifier<String?>(null);

void reportError(Object error, StackTrace? stack) {
  final text = 'ERROR: $error\n\n${stack ?? ''}';
  globalCrashLog.value = text;
  Clipboard.setData(ClipboardData(text: text));
}

void main() {
  WidgetsFlutterBinding.ensureInitialized();

  FlutterError.onError = (FlutterErrorDetails details) {
    reportError(details.exception, details.stack);
  };

  PlatformDispatcher.instance.onError = (error, stack) {
    reportError(error, stack);
    return true;
  };

  ErrorWidget.builder = (FlutterErrorDetails details) {
    final text = 'WIDGET ERROR: ${details.exception}\n\n${details.stack ?? ''}';
    Clipboard.setData(ClipboardData(text: text));
    return CrashLogScreen(log: text);
  };

  runZonedGuarded(
    () => runApp(const MyFlutterApp()),
    (error, stack) => reportError(error, stack),
  );
}

class MyFlutterApp extends StatelessWidget {
  const MyFlutterApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'MyFlutterApp',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF2563EB)),
        useMaterial3: true,
      ),
      home: ValueListenableBuilder<String?>(
        valueListenable: globalCrashLog,
        builder: (context, log, _) {
          if (log != null) return CrashLogScreen(log: log);
          return const HomePage();
        },
      ),
    );
  }
}

class CrashLogScreen extends StatelessWidget {
  final String log;
  const CrashLogScreen({super.key, required this.log});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFF22272E),
      appBar: AppBar(
        backgroundColor: const Color(0xFF2D333B),
        foregroundColor: const Color(0xFFCDd9E5),
        title: const Text('Error Log (Otomatis Disalin)', style: TextStyle(fontSize: 15)),
        actions: [
          TextButton(
            onPressed: () => Clipboard.setData(ClipboardData(text: log)),
            child: const Text('Salin'),
          ),
        ],
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(14),
        child: SelectableText(
          log,
          style: const TextStyle(
            color: Color(0xFFF47067),
            fontFamily: 'monospace',
            fontSize: 12,
            height: 1.5,
          ),
        ),
      ),
    );
  }
}

class HomePage extends StatelessWidget {
  const HomePage({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('MyFlutterApp')),
      body: const Center(
        child: Text(
          'Halo dari Flutter!',
          style: TextStyle(fontSize: 18),
        ),
      ),
    );
  }
}
