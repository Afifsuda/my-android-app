import 'package:flutter/material.dart';

class SyntaxTextController extends TextEditingController {
  bool darkMode;
  String extension;

  SyntaxTextController({
    super.text,
    this.darkMode = false,
    this.extension = 'dart',
  });

  static final RegExp _tokenRegex = RegExp(
    r'(//[^\n]*|/\*[\s\S]*?\*/|#[^\n]*|<!--[^\n]*-->)'
    r'|(r?"(?:\\.|[^"\\])*"|'
    r"'(?:\\.|[^'\\])*')"
    r'|\b(import|export|package|class|struct|enum|fun|fn|def|function|const|final|var|let|val|return|if|else|for|while|switch|case|break|continue|void|async|await|try|catch|extends|implements|override|pub|use|mod|impl|true|false|null|this|super|static|new|required|late|Future|Widget|State|BuildContext|String|int|double|bool|List|Map|Set)\b'
    r'|\b(\d+(?:\.\d+)?)\b',
  );

  @override
  TextSpan buildTextSpan({
    required BuildContext context,
    TextStyle? style,
    required bool withComposing,
  }) {
    final baseStyle = style ?? const TextStyle();
    final commentColor = darkMode ? const Color(0xFF768390) : const Color(0xFF94A3B8);
    final stringColor = darkMode ? const Color(0xFF96D0FF) : const Color(0xFF059669);
    final keywordColor = darkMode ? const Color(0xFFF47067) : const Color(0xFF7C3AED);
    final numberColor = darkMode ? const Color(0xFF6CB6FF) : const Color(0xFFD97706);

    final children = <InlineSpan>[];
    int lastEnd = 0;

    for (final match in _tokenRegex.allMatches(text)) {
      if (match.start > lastEnd) {
        children.add(TextSpan(text: text.substring(lastEnd, match.start), style: baseStyle));
      }
      final token = match.group(0)!;
      Color? color;
      FontWeight? weight;
      if (match.group(1) != null) {
        color = commentColor;
      } else if (match.group(2) != null) {
        color = stringColor;
      } else if (match.group(3) != null) {
        color = keywordColor;
        weight = FontWeight.w600;
      } else if (match.group(4) != null) {
        color = numberColor;
      }
      children.add(TextSpan(
        text: token,
        style: baseStyle.copyWith(color: color, fontWeight: weight),
      ));
      lastEnd = match.end;
    }

    if (lastEnd < text.length) {
      children.add(TextSpan(text: text.substring(lastEnd), style: baseStyle));
    }

    return TextSpan(style: baseStyle, children: children);
  }
}
