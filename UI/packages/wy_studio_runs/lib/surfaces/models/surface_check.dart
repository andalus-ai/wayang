import 'ui_surface.dart';

/// What the server said about a surface: [ok] with the rebuilt [surface], or the [problems] with where they are.
class SurfaceCheck {
  final bool ok;
  final List<String> problems;
  final UiSurface? surface;
  const SurfaceCheck({required this.ok, required this.problems, this.surface});

  factory SurfaceCheck.fromJson(Map<String, dynamic> j) => SurfaceCheck(
        ok: j['ok'] == true,
        problems: [
          if (j['problems'] is List)
            for (final p in j['problems'] as List) '$p'
        ],
        surface: UiSurface.parse(j['surface']),
      );
}
