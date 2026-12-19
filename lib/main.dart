import 'package:flutter/material.dart';

void main() {
  runApp(const MyLinuxFlutterApp());
}

class MyLinuxFlutterApp extends StatelessWidget {
  const MyLinuxFlutterApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'MyLinuxFlutter',
      debugShowCheckedModeBanner: false,
      theme: ThemeData.dark(useMaterial3: true).copyWith(
        scaffoldBackgroundColor: const Color(0xFF22272E),
      ),
      home: const HomePage(),
    );
  }
}

class HomePage extends StatefulWidget {
  const HomePage({super.key});

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> {
  int count = 0;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('MyLinuxFlutter'),
        backgroundColor: const Color(0xFF2D333B),
      ),
      body: Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Text('Halo dari Flutter Linux GUI!', style: TextStyle(fontSize: 20)),
            const SizedBox(height: 12),
            Text('Hitungan: $count', style: const TextStyle(fontSize: 16, color: Color(0xFF909DAB))),
            const SizedBox(height: 16),
            FilledButton(
              onPressed: () => setState(() => count++),
              child: const Text('Tambah'),
            ),
          ],
        ),
      ),
    );
  }
}
