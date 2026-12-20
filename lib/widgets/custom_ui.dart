import 'package:flutter/widgets.dart';
import '../models/ide_models.dart';
import 'ide_icons.dart';

/// Custom pill/rounded icon button with crisp press feedback (no Material ripple).
class CustomIconBtn extends StatefulWidget {
  final String icon;
  final VoidCallback onTap;
  final Color color;
  final Color? bg;
  final Color? borderColor;
  final double size;
  final double iconSize;
  final BorderRadius? radius;

  const CustomIconBtn({
    super.key,
    required this.icon,
    required this.onTap,
    required this.color,
    this.bg,
    this.borderColor,
    this.size = 34,
    this.iconSize = 17,
    this.radius,
  });

  @override
  State<CustomIconBtn> createState() => _CustomIconBtnState();
}

class _CustomIconBtnState extends State<CustomIconBtn> {
  bool _pressed = false;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTapDown: (_) => setState(() => _pressed = true),
      onTapUp: (_) => setState(() => _pressed = false),
      onTapCancel: () => setState(() => _pressed = false),
      onTap: widget.onTap,
      child: AnimatedScale(
        scale: _pressed ? 0.91 : 1.0,
        duration: const Duration(milliseconds: 90),
        child: Container(
          width: widget.size,
          height: widget.size,
          decoration: BoxDecoration(
            color: widget.bg ?? const Color(0x00000000),
            borderRadius: widget.radius ?? BorderRadius.circular(widget.size / 2),
            border: widget.borderColor != null ? Border.all(color: widget.borderColor!) : null,
          ),
          alignment: Alignment.center,
          child: IdeIcon(widget.icon, size: widget.iconSize, color: widget.color),
        ),
      ),
    );
  }
}

/// Custom flat rounded button (no Material ElevatedButton / OutlinedButton).
class CustomButton extends StatefulWidget {
  final String label;
  final String? icon;
  final VoidCallback onTap;
  final Color bg;
  final Color fg;
  final Color? borderColor;
  final EdgeInsets padding;
  final double fontSize;
  final double radius;
  final bool expand;

  const CustomButton({
    super.key,
    required this.label,
    required this.onTap,
    required this.bg,
    required this.fg,
    this.icon,
    this.borderColor,
    this.padding = const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
    this.fontSize = 12.5,
    this.radius = 12,
    this.expand = false,
  });

  @override
  State<CustomButton> createState() => _CustomButtonState();
}

class _CustomButtonState extends State<CustomButton> {
  bool _pressed = false;

  @override
  Widget build(BuildContext context) {
    final child = AnimatedScale(
      scale: _pressed ? 0.97 : 1.0,
      duration: const Duration(milliseconds: 80),
      child: Container(
        padding: widget.padding,
        decoration: BoxDecoration(
          color: _pressed ? widget.bg.withOpacity(0.85) : widget.bg,
          borderRadius: BorderRadius.circular(widget.radius),
          border: widget.borderColor != null ? Border.all(color: widget.borderColor!) : null,
        ),
        child: Row(
          mainAxisSize: widget.expand ? MainAxisSize.max : MainAxisSize.min,
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            if (widget.icon != null) ...[
              IdeIcon(widget.icon!, size: widget.fontSize + 2, color: widget.fg),
              const SizedBox(width: 6),
            ],
            Text(
              widget.label,
              style: TextStyle(
                color: widget.fg,
                fontSize: widget.fontSize,
                fontWeight: FontWeight.w700,
                decoration: TextDecoration.none,
              ),
            ),
          ],
        ),
      ),
    );

    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTapDown: (_) => setState(() => _pressed = true),
      onTapUp: (_) => setState(() => _pressed = false),
      onTapCancel: () => setState(() => _pressed = false),
      onTap: widget.onTap,
      child: widget.expand ? SizedBox(width: double.infinity, child: child) : child,
    );
  }
}

/// Custom text input built purely on EditableText (zero Material decoration).
class CustomInput extends StatefulWidget {
  final TextEditingController controller;
  final IdePalette palette;
  final String? label;
  final String? hint;
  final bool obscureText;
  final bool autofocus;
  final ValueChanged<String>? onChanged;
  final Widget? trailing;
  final EdgeInsets padding;
  final double fontSize;
  final bool monospace;

  const CustomInput({
    super.key,
    required this.controller,
    required this.palette,
    this.label,
    this.hint,
    this.obscureText = false,
    this.autofocus = false,
    this.onChanged,
    this.trailing,
    this.padding = const EdgeInsets.symmetric(horizontal: 11, vertical: 9),
    this.fontSize = 12.5,
    this.monospace = false,
  });

  @override
  State<CustomInput> createState() => _CustomInputState();
}

class _CustomInputState extends State<CustomInput> {
  final FocusNode _focusNode = FocusNode();
  bool _focused = false;

  @override
  void initState() {
    super.initState();
    _focusNode.addListener(_onFocus);
  }

  void _onFocus() {
    if (mounted) setState(() => _focused = _focusNode.hasFocus);
  }

  @override
  void dispose() {
    _focusNode.removeListener(_onFocus);
    _focusNode.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final p = widget.palette;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        if (widget.label != null) ...[
          Text(
            widget.label!,
            style: TextStyle(
              color: p.muted,
              fontSize: 10.5,
              fontWeight: FontWeight.w600,
              decoration: TextDecoration.none,
            ),
          ),
          const SizedBox(height: 4),
        ],
        GestureDetector(
          onTap: () => _focusNode.requestFocus(),
          child: Container(
            padding: widget.padding,
            decoration: BoxDecoration(
              color: p.bg,
              borderRadius: BorderRadius.circular(10),
              border: Border.all(
                color: _focused ? p.accent : p.border,
                width: _focused ? 1.4 : 1.0,
              ),
            ),
            child: Row(
              children: [
                Expanded(
                  child: Stack(
                    alignment: Alignment.centerLeft,
                    children: [
                      if (widget.hint != null && widget.controller.text.isEmpty)
                        Text(
                          widget.hint!,
                          style: TextStyle(
                            color: p.subtle,
                            fontSize: widget.fontSize,
                            fontFamily: widget.monospace ? 'monospace' : null,
                            decoration: TextDecoration.none,
                          ),
                        ),
                      EditableText(
                        controller: widget.controller,
                        focusNode: _focusNode,
                        autofocus: widget.autofocus,
                        obscureText: widget.obscureText,
                        maxLines: 1,
                        style: TextStyle(
                          color: p.textStrong,
                          fontSize: widget.fontSize,
                          fontFamily: widget.monospace ? 'monospace' : null,
                          decoration: TextDecoration.none,
                        ),
                        cursorColor: p.accent,
                        backgroundCursorColor: p.accentSoft,
                        selectionColor: p.selection,
                        onChanged: (v) {
                          setState(() {});
                          widget.onChanged?.call(v);
                        },
                      ),
                    ],
                  ),
                ),
                if (widget.trailing != null) ...[
                  const SizedBox(width: 6),
                  widget.trailing!,
                ],
              ],
            ),
          ),
        ),
      ],
    );
  }
}

/// Custom chip selector row (replaces Material DropdownButtonFormField).
class CustomChipSelector<T> extends StatelessWidget {
  final String label;
  final List<T> items;
  final T selected;
  final String Function(T) format;
  final ValueChanged<T> onSelect;
  final IdePalette palette;

  const CustomChipSelector({
    super.key,
    required this.label,
    required this.items,
    required this.selected,
    required this.format,
    required this.onSelect,
    required this.palette,
  });

  @override
  Widget build(BuildContext context) {
    final p = palette;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: TextStyle(color: p.muted, fontSize: 10.5, fontWeight: FontWeight.w600, decoration: TextDecoration.none),
        ),
        const SizedBox(height: 5),
        Wrap(
          spacing: 6,
          runSpacing: 6,
          children: items.map((item) {
            final active = item == selected;
            return GestureDetector(
              onTap: () => onSelect(item),
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                decoration: BoxDecoration(
                  color: active ? p.accent : p.bg,
                  borderRadius: BorderRadius.circular(8),
                  border: Border.all(color: active ? p.accent : p.border),
                ),
                child: Text(
                  format(item),
                  style: TextStyle(
                    fontSize: 11.5,
                    fontWeight: FontWeight.w600,
                    color: active ? const Color(0xFFFFFFFF) : p.text,
                    decoration: TextDecoration.none,
                  ),
                ),
              ),
            );
          }).toList(),
        ),
      ],
    );
  }
}
