import 'package:flutter/widgets.dart';

class IdeIcon extends StatelessWidget {
  final String name;
  final double size;
  final Color color;
  final double strokeWidth;

  const IdeIcon(
    this.name, {
    super.key,
    this.size = 18,
    this.color = const Color(0xFF1E293B),
    this.strokeWidth = 1.9,
  });

  @override
  Widget build(BuildContext context) {
    return CustomPaint(
      size: Size.square(size),
      painter: _IdeIconPainter(name, color, strokeWidth),
    );
  }
}

class _IdeIconPainter extends CustomPainter {
  final String name;
  final Color color;
  final double strokeWidth;

  _IdeIconPainter(this.name, this.color, this.strokeWidth);

  @override
  void paint(Canvas canvas, Size size) {
    final s = size.width / 24.0;
    final p = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = strokeWidth * s
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;

    final fill = Paint()
      ..color = color
      ..style = PaintingStyle.fill;

    Offset o(double x, double y) => Offset(x * s, y * s);

    switch (name) {
      case 'menu':
        canvas.drawLine(o(4, 6), o(20, 6), p);
        canvas.drawLine(o(4, 12), o(20, 12), p);
        canvas.drawLine(o(4, 18), o(20, 18), p);
        break;
      case 'close':
        canvas.drawLine(o(18, 6), o(6, 18), p);
        canvas.drawLine(o(6, 6), o(18, 18), p);
        break;
      case 'back':
        canvas.drawLine(o(19, 12), o(5, 12), p);
        final path = Path()
          ..moveTo(12 * s, 19 * s)
          ..lineTo(5 * s, 12 * s)
          ..lineTo(12 * s, 5 * s);
        canvas.drawPath(path, p);
        break;
      case 'chevron_left':
        final path = Path()
          ..moveTo(15 * s, 18 * s)
          ..lineTo(9 * s, 12 * s)
          ..lineTo(15 * s, 6 * s);
        canvas.drawPath(path, p);
        break;
      case 'chevron_right':
        final path = Path()
          ..moveTo(9 * s, 18 * s)
          ..lineTo(15 * s, 12 * s)
          ..lineTo(9 * s, 6 * s);
        canvas.drawPath(path, p);
        break;
      case 'chevron_up':
        final path = Path()
          ..moveTo(18 * s, 15 * s)
          ..lineTo(12 * s, 9 * s)
          ..lineTo(6 * s, 15 * s);
        canvas.drawPath(path, p);
        break;
      case 'chevron_down':
        final path = Path()
          ..moveTo(6 * s, 9 * s)
          ..lineTo(12 * s, 15 * s)
          ..lineTo(18 * s, 9 * s);
        canvas.drawPath(path, p);
        break;
      case 'plus':
        canvas.drawLine(o(12, 5), o(12, 19), p);
        canvas.drawLine(o(5, 12), o(19, 12), p);
        break;
      case 'code':
        final left = Path()
          ..moveTo(8 * s, 7 * s)
          ..lineTo(3 * s, 12 * s)
          ..lineTo(8 * s, 17 * s);
        final right = Path()
          ..moveTo(16 * s, 7 * s)
          ..lineTo(21 * s, 12 * s)
          ..lineTo(16 * s, 17 * s);
        canvas.drawPath(left, p);
        canvas.drawPath(right, p);
        canvas.drawLine(o(13.5, 5), o(10.5, 19), p);
        break;
      case 'folder':
        final path = Path()
          ..moveTo(3 * s, 7 * s)
          ..lineTo(3 * s, 18 * s)
          ..quadraticBezierTo(3 * s, 20 * s, 5 * s, 20 * s)
          ..lineTo(19 * s, 20 * s)
          ..quadraticBezierTo(21 * s, 20 * s, 21 * s, 18 * s)
          ..lineTo(21 * s, 9 * s)
          ..quadraticBezierTo(21 * s, 7 * s, 19 * s, 7 * s)
          ..lineTo(11.5 * s, 7 * s)
          ..lineTo(9.5 * s, 4.5 * s)
          ..lineTo(5 * s, 4.5 * s)
          ..quadraticBezierTo(3 * s, 4.5 * s, 3 * s, 7 * s);
        canvas.drawPath(path, p);
        break;
      case 'file':
        final path = Path()
          ..moveTo(14 * s, 3 * s)
          ..lineTo(6 * s, 3 * s)
          ..quadraticBezierTo(4.5 * s, 3 * s, 4.5 * s, 4.5 * s)
          ..lineTo(4.5 * s, 19.5 * s)
          ..quadraticBezierTo(4.5 * s, 21 * s, 6 * s, 21 * s)
          ..lineTo(18 * s, 21 * s)
          ..quadraticBezierTo(19.5 * s, 21 * s, 19.5 * s, 19.5 * s)
          ..lineTo(19.5 * s, 8.5 * s)
          ..close();
        canvas.drawPath(path, p);
        canvas.drawLine(o(14, 3), o(14, 8.5), p);
        canvas.drawLine(o(14, 8.5), o(19.5, 8.5), p);
        break;
      case 'file_plus':
        final path = Path()
          ..moveTo(14 * s, 3 * s)
          ..lineTo(6 * s, 3 * s)
          ..lineTo(6 * s, 21 * s)
          ..lineTo(18 * s, 21 * s)
          ..lineTo(18 * s, 8 * s)
          ..close();
        canvas.drawPath(path, p);
        canvas.drawLine(o(12, 11.5), o(12, 17.5), p);
        canvas.drawLine(o(9, 14.5), o(15, 14.5), p);
        break;
      case 'search':
        canvas.drawCircle(o(11, 11), 6.5 * s, p);
        canvas.drawLine(o(16, 16), o(20.5, 20.5), p);
        break;
      case 'play':
        final path = Path()
          ..moveTo(7 * s, 5 * s)
          ..lineTo(19 * s, 12 * s)
          ..lineTo(7 * s, 19 * s)
          ..close();
        canvas.drawPath(path, fill);
        break;
      case 'save':
        final r = Rect.fromLTWH(4 * s, 4 * s, 16 * s, 16 * s);
        canvas.drawRRect(RRect.fromRectAndRadius(r, Radius.circular(2.5 * s)), p);
        canvas.drawRect(Rect.fromLTWH(8 * s, 4 * s, 8 * s, 5 * s), p);
        canvas.drawRect(Rect.fromLTWH(7.5 * s, 13 * s, 9 * s, 7 * s), p);
        break;
      case 'undo':
        final path = Path()
          ..moveTo(9 * s, 14 * s)
          ..lineTo(4 * s, 9 * s)
          ..lineTo(9 * s, 4 * s);
        canvas.drawPath(path, p);
        final arc = Path()
          ..moveTo(4 * s, 9 * s)
          ..lineTo(14 * s, 9 * s)
          ..quadraticBezierTo(20 * s, 9 * s, 20 * s, 15 * s)
          ..quadraticBezierTo(20 * s, 20 * s, 15 * s, 20 * s);
        canvas.drawPath(arc, p);
        break;
      case 'redo':
        final path = Path()
          ..moveTo(15 * s, 14 * s)
          ..lineTo(20 * s, 9 * s)
          ..lineTo(15 * s, 4 * s);
        canvas.drawPath(path, p);
        final arc = Path()
          ..moveTo(20 * s, 9 * s)
          ..lineTo(10 * s, 9 * s)
          ..quadraticBezierTo(4 * s, 9 * s, 4 * s, 15 * s)
          ..quadraticBezierTo(4 * s, 20 * s, 9 * s, 20 * s);
        canvas.drawPath(arc, p);
        break;
      case 'paste':
        canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(5 * s, 5 * s, 14 * s, 16 * s), Radius.circular(2 * s)), p);
        canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(8.5 * s, 3 * s, 7 * s, 4 * s), Radius.circular(1.2 * s)), p);
        break;
      case 'copy':
        canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(9 * s, 9 * s, 11 * s, 11 * s), Radius.circular(2 * s)), p);
        final back = Path()
          ..moveTo(6 * s, 15 * s)
          ..lineTo(5 * s, 15 * s)
          ..quadraticBezierTo(4 * s, 15 * s, 4 * s, 14 * s)
          ..lineTo(4 * s, 5 * s)
          ..quadraticBezierTo(4 * s, 4 * s, 5 * s, 4 * s)
          ..lineTo(14 * s, 4 * s)
          ..quadraticBezierTo(15 * s, 4 * s, 15 * s, 5 * s)
          ..lineTo(15 * s, 6 * s);
        canvas.drawPath(back, p);
        break;
      case 'trash':
        canvas.drawLine(o(4, 7), o(20, 7), p);
        canvas.drawLine(o(9, 4), o(15, 4), p);
        final body = Path()
          ..moveTo(6 * s, 7 * s)
          ..lineTo(7 * s, 19.5 * s)
          ..quadraticBezierTo(7.2 * s, 21 * s, 9 * s, 21 * s)
          ..lineTo(15 * s, 21 * s)
          ..quadraticBezierTo(16.8 * s, 21 * s, 17 * s, 19.5 * s)
          ..lineTo(18 * s, 7 * s);
        canvas.drawPath(body, p);
        break;
      case 'download':
        canvas.drawLine(o(12, 4), o(12, 15), p);
        final arrow = Path()
          ..moveTo(7.5 * s, 11 * s)
          ..lineTo(12 * s, 15.5 * s)
          ..lineTo(16.5 * s, 11 * s);
        canvas.drawPath(arrow, p);
        canvas.drawLine(o(5, 19.5), o(19, 19.5), p);
        break;
      case 'settings':
        canvas.drawCircle(o(12, 12), 3.2 * s, p);
        canvas.drawCircle(o(12, 12), 7.5 * s, p..strokeWidth = (strokeWidth * 0.9) * s);
        break;
      case 'moon':
        final path = Path()
          ..moveTo(19 * s, 14.5 * s)
          ..quadraticBezierTo(13.5 * s, 15.5 * s, 10.5 * s, 11.5 * s)
          ..quadraticBezierTo(8.5 * s, 8.2 * s, 10.5 * s, 4 * s)
          ..quadraticBezierTo(5.2 * s, 5.2 * s, 4.5 * s, 11.2 * s)
          ..quadraticBezierTo(4.2 * s, 18.2 * s, 11 * s, 19.5 * s)
          ..quadraticBezierTo(16.2 * s, 20 * s, 19 * s, 14.5 * s);
        canvas.drawPath(path, p);
        break;
      case 'sun':
        canvas.drawCircle(o(12, 12), 4 * s, p);
        canvas.drawLine(o(12, 3), o(12, 5.5), p);
        canvas.drawLine(o(12, 18.5), o(12, 21), p);
        canvas.drawLine(o(3, 12), o(5.5, 12), p);
        canvas.drawLine(o(18.5, 12), o(21, 12), p);
        canvas.drawLine(o(5.6, 5.6), o(7.4, 7.4), p);
        canvas.drawLine(o(16.6, 16.6), o(18.4, 18.4), p);
        canvas.drawLine(o(18.4, 5.6), o(16.6, 7.4), p);
        canvas.drawLine(o(7.4, 16.6), o(5.6, 18.4), p);
        break;
      case 'eye':
        final eye = Path()
          ..moveTo(2.5 * s, 12 * s)
          ..quadraticBezierTo(12 * s, 4.5 * s, 21.5 * s, 12 * s)
          ..quadraticBezierTo(12 * s, 19.5 * s, 2.5 * s, 12 * s);
        canvas.drawPath(eye, p);
        canvas.drawCircle(o(12, 12), 2.5 * s, p);
        break;
      case 'swap':
        canvas.drawLine(o(5, 8.5), o(19, 8.5), p);
        canvas.drawLine(o(15.5, 5), o(19, 8.5), p);
        canvas.drawLine(o(19, 15.5), o(5, 15.5), p);
        canvas.drawLine(o(8.5, 19), o(5, 15.5), p);
        break;
      case 'history':
        canvas.drawCircle(o(12, 12), 7.5 * s, p);
        canvas.drawLine(o(12, 8), o(12, 12.5), p);
        canvas.drawLine(o(12, 12.5), o(15.5, 14.5), p);
        break;
      case 'kotlin':
        final path = Path()
          ..moveTo(4 * s, 4 * s)
          ..lineTo(20 * s, 4 * s)
          ..lineTo(12 * s, 12 * s)
          ..lineTo(20 * s, 20 * s)
          ..lineTo(4 * s, 20 * s)
          ..close();
        canvas.drawPath(path, p);
        break;
      case 'flutter':
        final top = Path()
          ..moveTo(14 * s, 3 * s)
          ..lineTo(5 * s, 12 * s)
          ..lineTo(8 * s, 15 * s)
          ..lineTo(20 * s, 3 * s)
          ..close();
        final bot = Path()
          ..moveTo(14 * s, 11 * s)
          ..lineTo(9.5 * s, 15.5 * s)
          ..lineTo(14 * s, 20 * s)
          ..lineTo(20 * s, 20 * s)
          ..lineTo(15.5 * s, 15.5 * s)
          ..lineTo(20 * s, 11 * s)
          ..close();
        canvas.drawPath(top, fill);
        canvas.drawPath(bot, p);
        break;
      case 'rust':
        canvas.drawCircle(o(12, 12), 7.5 * s, p);
        canvas.drawLine(o(9, 16), o(9, 8), p);
        canvas.drawLine(o(9, 8), o(13.5, 8), p);
        canvas.drawLine(o(13.5, 8), o(13.5, 12), p);
        canvas.drawLine(o(9, 12), o(14, 12), p);
        canvas.drawLine(o(12.5, 12), o(15.5, 16), p);
        break;
      case 'web':
        canvas.drawCircle(o(12, 12), 8 * s, p);
        canvas.drawLine(o(4, 12), o(20, 12), p);
        canvas.drawOval(Rect.fromLTWH(8.5 * s, 4 * s, 7 * s, 16 * s), p);
        break;
      default:
        canvas.drawCircle(o(12, 12), 6 * s, p);
        break;
    }
  }

  @override
  bool shouldRepaint(covariant _IdeIconPainter oldDelegate) =>
      oldDelegate.name != name || oldDelegate.color != color || oldDelegate.strokeWidth != strokeWidth;
}
