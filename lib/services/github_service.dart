import 'dart:convert';
import 'package:http/http.dart' as http;
import '../models/ide_models.dart';

class GitHubCommit {
  final String sha;
  final String message;
  final String author;
  final String date;

  GitHubCommit({
    required this.sha,
    required this.message,
    required this.author,
    required this.date,
  });
}

class GitHubBuildStatus {
  final String status;
  final String conclusion;
  final String htmlUrl;
  final String? downloadUrl;
  final int runId;

  GitHubBuildStatus({
    required this.status,
    required this.conclusion,
    required this.htmlUrl,
    this.downloadUrl,
    required this.runId,
  });
}

class GitHubService {
  Map<String, String> _headers(GitHubConfig cfg) => {
        'Accept': 'application/vnd.github+json',
        'Authorization': 'Bearer ${cfg.token.trim()}',
        'X-GitHub-Api-Version': '2022-11-28',
        'Content-Type': 'application/json',
      };

  String _base(GitHubConfig cfg) =>
      'https://api.github.com/repos/${cfg.owner.trim()}/${cfg.repo.trim()}';

  Future<List<GitHubCommit>> fetchCommits(GitHubConfig cfg) async {
    final uri = Uri.parse('${_base(cfg)}/commits?sha=${Uri.encodeComponent(cfg.branch)}&per_page=10');
    final res = await http.get(uri, headers: _headers(cfg));
    if (res.statusCode < 200 || res.statusCode >= 300) {
      throw Exception('GitHub commits error (${res.statusCode}): ${res.body}');
    }
    final list = jsonDecode(res.body) as List;
    return list.map((item) {
      final commit = item['commit'] as Map? ?? {};
      final author = commit['author'] as Map? ?? {};
      return GitHubCommit(
        sha: (item['sha'] ?? '').toString().substring(0, (item['sha'] ?? '').toString().length.clamp(0, 7)),
        message: (commit['message'] ?? '').toString().split('\n').first,
        author: (author['name'] ?? 'unknown').toString(),
        date: (author['date'] ?? '').toString(),
      );
    }).toList();
  }

  Future<Map<String, String>> pullFiles(GitHubConfig cfg) async {
    final treeUri = Uri.parse('${_base(cfg)}/git/trees/${Uri.encodeComponent(cfg.branch)}?recursive=1');
    final treeRes = await http.get(treeUri, headers: _headers(cfg));
    if (treeRes.statusCode < 200 || treeRes.statusCode >= 300) {
      throw Exception('Gagal membaca tree (${treeRes.statusCode})');
    }
    final data = jsonDecode(treeRes.body) as Map;
    final tree = (data['tree'] as List?) ?? [];
    final out = <String, String>{};
    for (final entry in tree.whereType<Map>()) {
      if (entry['type'] != 'blob') continue;
      final path = (entry['path'] ?? '').toString();
      if (path.isEmpty) continue;
      if (path.endsWith('.png') || path.endsWith('.jpg') || path.endsWith('.apk') || path.endsWith('.jar')) continue;
      final blobRes = await http.get(
        Uri.parse('${_base(cfg)}/git/blobs/${entry['sha']}'),
        headers: _headers(cfg),
      );
      if (blobRes.statusCode >= 200 && blobRes.statusCode < 300) {
        final blob = jsonDecode(blobRes.body) as Map;
        if (blob['encoding'] == 'base64') {
          final cleaned = (blob['content'] ?? '').toString().replaceAll('\n', '');
          try {
            out[path] = utf8.decode(base64Decode(cleaned));
          } catch (_) {}
        }
      }
      if (out.length >= 40) break;
    }
    return out;
  }

  Future<void> pushFiles(GitHubConfig cfg, Map<String, String> files, String message) async {
    final refRes = await http.get(
      Uri.parse('${_base(cfg)}/git/ref/heads/${Uri.encodeComponent(cfg.branch)}'),
      headers: _headers(cfg),
    );
    if (refRes.statusCode < 200 || refRes.statusCode >= 300) {
      throw Exception('Branch ${cfg.branch} tidak ditemukan (${refRes.statusCode})');
    }
    final latestSha = ((jsonDecode(refRes.body) as Map)['object'] as Map)['sha'].toString();
    final commitRes = await http.get(
      Uri.parse('${_base(cfg)}/git/commits/$latestSha'),
      headers: _headers(cfg),
    );
    final baseTreeSha = ((jsonDecode(commitRes.body) as Map)['tree'] as Map)['sha'].toString();

    final treeItems = <Map<String, dynamic>>[];
    for (final entry in files.entries) {
      final blobRes = await http.post(
        Uri.parse('${_base(cfg)}/git/blobs'),
        headers: _headers(cfg),
        body: jsonEncode({'content': entry.value, 'encoding': 'utf-8'}),
      );
      if (blobRes.statusCode >= 200 && blobRes.statusCode < 300) {
        treeItems.add({
          'path': entry.key,
          'mode': '100644',
          'type': 'blob',
          'sha': (jsonDecode(blobRes.body) as Map)['sha'],
        });
      }
    }

    final newTreeRes = await http.post(
      Uri.parse('${_base(cfg)}/git/trees'),
      headers: _headers(cfg),
      body: jsonEncode({'base_tree': baseTreeSha, 'tree': treeItems}),
    );
    final newTreeSha = (jsonDecode(newTreeRes.body) as Map)['sha'].toString();

    final newCommitRes = await http.post(
      Uri.parse('${_base(cfg)}/git/commits'),
      headers: _headers(cfg),
      body: jsonEncode({
        'message': message,
        'tree': newTreeSha,
        'parents': [latestSha],
      }),
    );
    final newCommitSha = (jsonDecode(newCommitRes.body) as Map)['sha'].toString();

    final patchRes = await http.patch(
      Uri.parse('${_base(cfg)}/git/refs/heads/${Uri.encodeComponent(cfg.branch)}'),
      headers: _headers(cfg),
      body: jsonEncode({'sha': newCommitSha, 'force': false}),
    );
    if (patchRes.statusCode < 200 || patchRes.statusCode >= 300) {
      throw Exception('Gagal update branch (${patchRes.statusCode})');
    }
  }

  Future<void> triggerWorkflow(GitHubConfig cfg, {String workflowFile = 'build-apk.yml'}) async {
    final uri = Uri.parse('${_base(cfg)}/actions/workflows/$workflowFile/dispatches');
    final res = await http.post(
      uri,
      headers: _headers(cfg),
      body: jsonEncode({'ref': cfg.branch}),
    );
    if (res.statusCode < 200 || res.statusCode >= 300) {
      throw Exception('Gagal memicu build (${res.statusCode}): ${res.body}');
    }
  }

  Future<GitHubBuildStatus?> fetchLatestRun(GitHubConfig cfg) async {
    final uri = Uri.parse('${_base(cfg)}/actions/runs?branch=${Uri.encodeComponent(cfg.branch)}&per_page=1');
    final res = await http.get(uri, headers: _headers(cfg));
    if (res.statusCode < 200 || res.statusCode >= 300) return null;
    final runs = ((jsonDecode(res.body) as Map)['workflow_runs'] as List?) ?? [];
    if (runs.isEmpty) return null;
    final r = runs.first as Map;
    String? dlUrl;
    if ((r['conclusion'] ?? '') == 'success') {
      final relRes = await http.get(Uri.parse('${_base(cfg)}/releases/latest'), headers: _headers(cfg));
      if (relRes.statusCode >= 200 && relRes.statusCode < 300) {
        final assets = ((jsonDecode(relRes.body) as Map)['assets'] as List?) ?? [];
        for (final a in assets.whereType<Map>()) {
          if ((a['name'] ?? '').toString().endsWith('.apk')) {
            dlUrl = a['browser_download_url']?.toString();
            break;
          }
        }
      }
    }
    return GitHubBuildStatus(
      status: (r['status'] ?? 'unknown').toString(),
      conclusion: (r['conclusion'] ?? '').toString(),
      htmlUrl: (r['html_url'] ?? '').toString(),
      downloadUrl: dlUrl,
      runId: (r['id'] is int) ? r['id'] as int : 0,
    );
  }
}
