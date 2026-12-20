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
    this.strokeWidth = 2.0,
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
      case 'plus':
        canvas.drawLine(o(12, 5), o(12, 19), p);
        canvas.drawLine(o(5, 12), o(19, 12), p);
        break;
      case 'close':
        canvas.drawLine(o(18, 6), o(6, 18), p);
        canvas.drawLine(o(6, 6), o(18, 18), p);
        break;
      case 'arrow_left':
        canvas.drawLine(o(19, 12), o(5, 12), p);
        canvas.drawPath(Path()..moveTo(12 * s, 19 * s)..lineTo(5 * s, 12 * s)..lineTo(12 * s, 5 * s), p);
        break;
      case 'arrow_right':
        canvas.drawLine(o(5, 12), o(19, 12), p);
        canvas.drawPath(Path()..moveTo(12 * s, 5 * s)..lineTo(19 * s, 12 * s)..lineTo(12 * s, 19 * s), p);
        break;
      case 'arrow_up':
        canvas.drawLine(o(12, 19), o(12, 5), p);
        canvas.drawPath(Path()..moveTo(5 * s, 12 * s)..lineTo(12 * s, 5 * s)..lineTo(19 * s, 12 * s), p);
        break;
      case 'arrow_down':
        canvas.drawLine(o(12, 5), o(12, 19), p);
        canvas.drawPath(Path()..moveTo(19 * s, 12 * s)..lineTo(12 * s, 19 * s)..lineTo(5 * s, 12 * s), p);
        break;
      case 'chevron_right':
        canvas.drawPath(Path()..moveTo(9 * s, 18 * s)..lineTo(15 * s, 12 * s)..lineTo(9 * s, 6 * s), p);
        break;
      case 'chevron_down':
        canvas.drawPath(Path()..moveTo(6 * s, 9 * s)..lineTo(12 * s, 15 * s)..lineTo(18 * s, 9 * s), p);
        break;
      case 'paste':
        canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(6 * s, 4 * s, 12 * s, 16 * s), Radius.circular(2 * s)), p..strokeWidth = 1.9 * s);
        canvas.drawRRect(RRect.fromRectAndRadius(Rect.fromLTWH(9 * s, 3 * s, 6 * s, 3 * s), Radius.circular(1.5 * s)), p);
        canvas.drawLine(o(9, 10), o(15, 10), p);
        canvas.drawLine(o(9, 13), o(15, 13), p);
        canvas.drawLine(o(9, 16), o(13, 16), p);
        break;
      case 'undo':
        canvas.drawPath(Path()..moveTo(9 * s, 14 * s)..lineTo(4 * s, 9 * s)..lineTo(9 * s, 4 * s), p);
        canvas.drawPath(Path()..moveTo(20 * s, 20 * s)..lineTo(20 * s, 13 * s)..quadraticBezierTo(20 * s, 9 * s, 16 * s, 9 * s)..lineTo(4 * s, 9 * s), p);
        break;
      case 'redo':
        canvas.drawPath(Path()..moveTo(15 * s, 14 * s)..lineTo(20 * s, 9 * s)..lineTo(15 * s, 4 * s), p);
        canvas.drawPath(Path()..moveTo(4 * s, 20 * s)..lineTo(4 * s, 13 * s)..quadraticBezierTo(4 * s, 9 * s, 8 * s, 9 * s)..lineTo(20 * s, 9 * s), p);
        break;
      case 'search':
        canvas.drawCircle(o(11, 11), 7 * s, p);
        canvas.drawLine(o(20, 20), o(16.2, 16.2), p);
        break;
      case 'save':
        canvas.drawPath(
          Path()
            ..moveTo(19 * s, 21 * s)
            ..lineTo(5 * s, 21 * s)
            ..quadraticBezierTo(3 * s, 21 * s, 3 * s, 19 * s)
            ..lineTo(3 * s, 5 * s)
            ..quadraticBezierTo(3 * s, 3 * s, 5 * s, 3 * s)
            ..lineTo(16 * s, 3 * s)
            ..lineTo(21 * s, 8 * s)
            ..lineTo(21 * s, 19 * s)
            ..quadraticBezierTo(21 * s, 21 * s, 19 * s, 21 * s)
            ..close(),
          p..strokeWidth = 1.9 * s,
        );
        canvas.drawPath(Path()..moveTo(17 * s, 21 * s)..lineTo(17 * s, 13 * s)..lineTo(7 * s, 13 * s)..lineTo(7 * s, 21 * s), p);
        canvas.drawPath(Path()..moveTo(7 * s, 3 * s)..lineTo(7 * s, 8 * s)..lineTo(15 * s, 8 * s), p);
        break;
      case 'play':
        canvas.drawPath(Path()..moveTo(6 * s, 4 * s)..lineTo(20 * s, 12 * s)..lineTo(6 * s, 20 * s)..close(), fill);
        break;
      case 'folder':
        canvas.drawPath(
          Path()
            ..moveTo(22 * s, 19 * s)
            ..quadraticBezierTo(22 * s, 21 * s, 20 * s, 21 * s)
            ..lineTo(4 * s, 21 * s)
            ..quadraticBezierTo(2 * s, 21 * s, 2 * s, 19 * s)
            ..lineTo(2 * s, 5 * s)
            ..quadraticBezierTo(2 * s, 3 * s, 4 * s, 3 * s)
            ..lineTo(9 * s, 3 * s)
            ..lineTo(11 * s, 6 * s)
            ..lineTo(20 * s, 6 * s)
            ..quadraticBezierTo(22 * s, 6 * s, 22 * s, 8 * s)
            ..close(),
          p,
        );
        break;
      case 'folder_plus':
        canvas.drawPath(
          Path()
            ..moveTo(22 * s, 19 * s)
            ..quadraticBezierTo(22 * s, 21 * s, 20 * s, 21 * s)
            ..lineTo(4 * s, 21 * s)
            ..quadraticBezierTo(2 * s, 21 * s, 2 * s, 19 * s)
            ..lineTo(2 * s, 5 * s)
            ..quadraticBezierTo(2 * s, 3 * s, 4 * s, 3 * s)
            ..lineTo(9 * s, 3 * s)
            ..lineTo(11 * s, 6 * s)
            ..lineTo(20 * s, 6 * s)
            ..quadraticBezierTo(22 * s, 6 * s, 22 * s, 8 * s)
            ..close(),
          p,
        );
        canvas.drawLine(o(12, 11), o(12, 17), p);
        canvas.drawLine(o(9, 14), o(15, 14), p);
        break;
      case 'file':
        canvas.drawPath(
          Path()
            ..moveTo(14 * s, 2 * s)
            ..lineTo(6 * s, 2 * s)
            ..quadraticBezierTo(4 * s, 2 * s, 4 * s, 4 * s)
            ..lineTo(4 * s, 20 * s)
            ..quadraticBezierTo(4 * s, 22 * s, 6 * s, 22 * s)
            ..lineTo(18 * s, 22 * s)
            ..quadraticBezierTo(20 * s, 22 * s, 20 * s, 20 * s)
            ..lineTo(20 * s, 8 * s)
            ..close(),
          p,
        );
        canvas.drawPath(Path()..moveTo(14 * s, 2 * s)..lineTo(14 * s, 8 * s)..lineTo(20 * s, 8 * s), p);
        break;
      case 'file_plus':
        canvas.drawPath(
          Path()
            ..moveTo(14 * s, 2 * s)
            ..lineTo(6 * s, 2 * s)
            ..quadraticBezierTo(4 * s, 2 * s, 4 * s, 4 * s)
            ..lineTo(4 * s, 20 * s)
            ..quadraticBezierTo(4 * s, 22 * s, 6 * s, 22 * s)
            ..lineTo(18 * s, 22 * s)
            ..quadraticBezierTo(20 * s, 22 * s, 20 * s, 20 * s)
            ..lineTo(20 * s, 8 * s)
            ..close(),
          p,
        );
        canvas.drawPath(Path()..moveTo(14 * s, 2 * s)..lineTo(14 * s, 8 * s)..lineTo(20 * s, 8 * s), p);
        canvas.drawLine(o(12, 18), o(12, 12), p);
        canvas.drawLine(o(9, 15), o(15, 15), p);
        break;
      case 'trash':
        canvas.drawLine(o(3, 6), o(21, 6), p);
        canvas.drawPath(Path()..moveTo(8 * s, 6 * s)..lineTo(8 * s, 4 * s)..lineTo(16 * s, 4 * s)..lineTo(16 * s, 6 * s), p);
        canvas.drawPath(Path()..moveTo(19 * s, 6 * s)..lineTo(18 * s, 20 * s)..quadraticBezierTo(17.9 * s, 21.5 * s, 16 * s, 21.5 * s)..lineTo(8 * s, 21.5 * s)..quadraticBezierTo(6.1 * s, 21.5 * s, 6 * s, 20 * s)..lineTo(5 * s, 6 * s), p);
        break;
      case 'moon':
        canvas.drawPath(
          Path()
            ..moveTo(21 * s, 12.79 * s)
            ..quadraticBezierTo(13.5 * s, 14.5 * s, 10.5 * s, 10.5 * s)
            ..quadraticBezierTo(8.5 * s, 7.5 * s, 11.21 * s, 3 * s)
            ..quadraticBezierTo(3.5 * s, 4.5 * s, 3.5 * s, 12 * s)
            ..quadraticBezierTo(3.5 * s, 20 * s, 12 * s, 20.5 * s)
            ..quadraticBezierTo(19.5 * s, 20.5 * s, 21 * s, 12.79 * s),
          p,
        );
        break;
      case 'sun':
        canvas.drawCircle(o(12, 12), 5 * s, p);
        canvas.drawLine(o(12, 1), o(12, 3), p);
        canvas.drawLine(o(12, 21), o(12, 23), p);
        canvas.drawLine(o(4.22, 4.22), o(5.64, 5.64), p);
        canvas.drawLine(o(18.36, 18.36), o(19.78, 19.78), p);
        canvas.drawLine(o(1, 12), o(3, 12), p);
        canvas.drawLine(o(21, 12), o(23, 12), p);
        canvas.drawLine(o(4.22, 19.78), o(5.64, 18.36), p);
        canvas.drawLine(o(18.36, 5.64), o(19.78, 4.22), p);
        break;
      case 'settings':
        canvas.drawCircle(o(12, 12), 3 * s, p);
        canvas.drawCircle(o(12, 12), 8 * s, p..strokeWidth = 1.8 * s);
        for (final pt in [
          [12, 2, 12, 4.2],
          [12, 19.8, 12, 22],
          [2, 12, 4.2, 12],
          [19.8, 12, 22, 12],
          [4.9, 4.9, 6.5, 6.5],
          [17.5, 17.5, 19.1, 19.1],
          [19.1, 4.9, 17.5, 6.5],
          [6.5, 17.5, 4.9, 19.1],
        ]) {
          canvas.drawLine(o(pt[0].toDouble(), pt[1].toDouble()), o(pt[2].toDouble(), pt[3].toDouble()), p..strokeWidth = 2.0 * s);
        }
        break;
      default:
        canvas.drawCircle(o(12, 12), 6 * s, p);
    }
  }

  @override
  bool shouldRepaint(covariant _IdeIconPainter oldDelegate) =>
      oldDelegate.name != name || oldDelegate.color != color || oldDelegate.strokeWidth != strokeWidth;
}
