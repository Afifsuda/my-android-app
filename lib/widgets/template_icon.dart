import 'package:flutter/material.dart';
import 'package:flutter_svg/flutter_svg.dart';
import '../models.dart';

class TemplateIcon extends StatelessWidget {
  final TemplateDef template;
  final double size;
  final bool isDark;

  const TemplateIcon({
    super.key,
    required this.template,
    required this.size,
    required this.isDark,
  });

  @override
  Widget build(BuildContext context) {
    if (template.isSvg) {
      return SvgPicture.asset(
        template.iconPath,
        width: size,
        height: size,
        fit: BoxFit.contain,
        colorFilter: (template.invertInDark && isDark)
            ? const ColorFilter.mode(Color(0xFFCDD9E5), BlendMode.srcIn)
            : null,
      );
    }
    return Image.asset(
      template.iconPath,
      width: size,
      height: size,
      fit: BoxFit.contain,
    );
  }
}
