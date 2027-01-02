import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/shell/studio_page_host.dart';

void main() {
  testWidgets('builds only the active destination initially', (tester) async {
    final builds = <String, int>{};

    Widget page(String id) => Builder(
          builder: (context) {
            builds.update(id, (count) => count + 1, ifAbsent: () => 1);
            return Text(id);
          },
        );

    await tester.pumpWidget(
      MaterialApp(
        home: StudioPageHost(
          activeKey: 'overview',
          pages: [
            StudioShellPage(key: 'overview', builder: (_) => page('overview')),
            StudioShellPage(key: 'designer', builder: (_) => page('designer')),
            StudioShellPage(key: 'runs', builder: (_) => page('runs')),
          ],
        ),
      ),
    );

    expect(find.text('overview'), findsOneWidget);
    expect(builds, {'overview': 1});
  });

  testWidgets('keeps a visited destination mounted when switching pages',
      (tester) async {
    var activeKey = 'overview';
    final initializations = <String, int>{};

    Widget page(String id) => _PageProbe(
          id: id,
          onInitialize: () {
            initializations.update(
              id,
              (count) => count + 1,
              ifAbsent: () => 1,
            );
          },
        );
    final overviewBuilder = (BuildContext _) => page('overview');
    final designerBuilder = (BuildContext _) => page('designer');

    await tester.pumpWidget(
      MaterialApp(
        home: StatefulBuilder(
          builder: (context, setState) => Column(
            children: [
              Expanded(
                child: StudioPageHost(
                  activeKey: activeKey,
                  pages: [
                    StudioShellPage(
                      key: 'overview',
                      builder: overviewBuilder,
                    ),
                    StudioShellPage(
                      key: 'designer',
                      builder: designerBuilder,
                    ),
                  ],
                ),
              ),
              TextButton(
                onPressed: () => setState(() => activeKey = 'designer'),
                child: const Text('Open designer'),
              ),
              TextButton(
                onPressed: () => setState(() => activeKey = 'overview'),
                child: const Text('Open overview'),
              ),
            ],
          ),
        ),
      ),
    );

    expect(initializations, {'overview': 1});

    await tester.tap(find.text('Open designer'));
    await tester.pumpAndSettle();
    expect(initializations, {'overview': 1, 'designer': 1});

    await tester.tap(find.text('Open overview'));
    await tester.pumpAndSettle();
    expect(initializations, {'overview': 1, 'designer': 1});
  });

  testWidgets('falls back to the first available page for an unknown key',
      (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: StudioPageHost(
          activeKey: 'removed-plugin',
          pages: [
            StudioShellPage(
              key: 'overview',
              builder: _overviewBuilder,
            ),
          ],
        ),
      ),
    );

    expect(find.text('Overview'), findsOneWidget);
  });

  testWidgets('evicts a page when its navigation entry is removed',
      (tester) async {
    var includeDesigner = true;
    var activeKey = 'designer';
    var designerDisposals = 0;

    await tester.pumpWidget(
      MaterialApp(
        home: StatefulBuilder(
          builder: (context, setState) => Column(
            children: [
              Expanded(
                child: StudioPageHost(
                  activeKey: activeKey,
                  pages: [
                    const StudioShellPage(
                      key: 'overview',
                      builder: _overviewBuilder,
                    ),
                    if (includeDesigner)
                      StudioShellPage(
                        key: 'designer',
                        builder: (_) => _DisposablePage(
                          onDispose: () => designerDisposals++,
                        ),
                      ),
                  ],
                ),
              ),
              TextButton(
                onPressed: () => setState(() {
                  includeDesigner = false;
                  activeKey = 'overview';
                }),
                child: const Text('Remove designer'),
              ),
            ],
          ),
        ),
      ),
    );

    await tester.tap(find.text('Remove designer'));
    await tester.pumpAndSettle();

    expect(find.text('Overview'), findsOneWidget);
    expect(designerDisposals, 1);
  });
}

Widget _overviewBuilder(BuildContext context) => const Text('Overview');

class _PageProbe extends StatefulWidget {
  const _PageProbe({required this.id, required this.onInitialize});

  final String id;
  final VoidCallback onInitialize;

  @override
  State<_PageProbe> createState() => _PageProbeState();
}

class _PageProbeState extends State<_PageProbe> {
  @override
  void initState() {
    super.initState();
    widget.onInitialize();
  }

  @override
  Widget build(BuildContext context) => Text(widget.id);
}

class _DisposablePage extends StatefulWidget {
  const _DisposablePage({required this.onDispose});

  final VoidCallback onDispose;

  @override
  State<_DisposablePage> createState() => _DisposablePageState();
}

class _DisposablePageState extends State<_DisposablePage> {
  @override
  void dispose() {
    widget.onDispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => const Text('Designer');
}
