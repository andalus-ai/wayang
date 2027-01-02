import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';
import 'package:wayang_studio/features/shell/mode_picker.dart';
import 'package:wy_release/release/models/template_info.dart';
import 'package:wy_release/release/widgets/template_gallery.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';

class _Repo extends WayangRepository {
  _Repo() : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));

  @override
  Future<List<TemplateInfo>> listTemplates() async => const [
        TemplateInfo(
            id: 'assistant-telegram',
            name: 'Personal assistant on Telegram',
            description: 'Chat with your own agent.',
            params: [],
            secrets: ['TELEGRAM_TOKEN']),
        TemplateInfo(
            id: 'webhook-alert-slack',
            name: 'Webhook alert to Slack',
            description: 'Forward incoming webhooks.',
            params: [],
            secrets: []),
        TemplateInfo(
            id: 'custom-thing',
            name: 'Custom thing',
            description: 'Works anywhere.',
            params: [],
            secrets: []),
      ];
}

Future<ProviderContainer> _pump(
  WidgetTester tester,
  Widget child, {
  StudioMode? modeOverride,
  String? selectedNavKeyOverride,
}) async {
  tester.view.physicalSize = const Size(1400, 3000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  await tester.pumpWidget(ProviderScope(
    overrides: [
      repositoryProvider.overrideWithValue(_Repo()),
      if (modeOverride != null)
        studioModeProvider.overrideWith((ref) => modeOverride),
      if (selectedNavKeyOverride != null)
        selectedNavKeyProvider.overrideWith((ref) => selectedNavKeyOverride),
    ],
    child:
        MaterialApp(home: Scaffold(body: SingleChildScrollView(child: child))),
  ));
  await tester.pumpAndSettle();
  return ProviderScope.containerOf(tester.element(find.byType(Scaffold)));
}

void main() {
  testWidgets('the top-bar menu lists every mode and switches the workspace',
      (tester) async {
    final container = await _pump(tester, const ModeMenuButton());

    expect(find.text('Everything'), findsOneWidget);
    await tester.tap(find.byType(PopupMenuButton<StudioMode>));
    await tester.pumpAndSettle();

    for (final mode in StudioMode.values) {
      expect(
        find.descendant(
          of: find.byType(PopupMenuItem<StudioMode>),
          matching: find.text(mode.label),
        ),
        findsOneWidget,
        reason: mode.name,
      );
    }

    await tester.tap(find.text('Agent builder').last);
    await tester.pumpAndSettle();
    expect(container.read(studioModeProvider), StudioMode.agent);
    expect(container.read(selectedNavKeyProvider), 'agents');
  });

  testWidgets('choosing a mode opens its configured starting section',
      (tester) async {
    final container = await _pump(tester, const ModeMenuButton());

    await tester.tap(find.byType(PopupMenuButton<StudioMode>));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Process & decisions').last);
    await tester.pumpAndSettle();

    expect(container.read(studioModeProvider), StudioMode.process);
    expect(container.read(selectedNavKeyProvider), 'bpmn');
    expect(find.text('Process & decisions'), findsOneWidget);
  });

  testWidgets('Everything is selectable and leaves the current section intact',
      (tester) async {
    final container = await _pump(tester, const ModeMenuButton(),
        modeOverride: StudioMode.agent, selectedNavKeyOverride: 'skills');

    await tester.tap(find.byType(PopupMenuButton<StudioMode>));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Everything').last);
    await tester.pumpAndSettle();

    expect(container.read(studioModeProvider), StudioMode.all);
    expect(container.read(selectedNavKeyProvider), 'skills');
  });

  testWidgets('the gallery lists cards, searches, and narrows by category',
      (tester) async {
    await _pump(tester, TemplateGallery(onCreated: () {}));
    expect(find.byKey(const ValueKey('template-assistant-telegram')),
        findsOneWidget);
    expect(find.byKey(const ValueKey('template-webhook-alert-slack')),
        findsOneWidget);
    expect(find.byKey(const ValueKey('template-custom-thing')), findsOneWidget);
    expect(find.text('1 secret'), findsOneWidget);

    await tester.enterText(
        find.byKey(const ValueKey('template-search')), 'slack');
    await tester.pump();
    expect(find.byKey(const ValueKey('template-webhook-alert-slack')),
        findsOneWidget);
    expect(find.byKey(const ValueKey('template-assistant-telegram')),
        findsNothing);

    await tester.enterText(find.byKey(const ValueKey('template-search')), '');
    await tester.tap(find.byKey(const ValueKey('template-cat-Assistants')));
    await tester.pump();
    expect(find.byKey(const ValueKey('template-assistant-telegram')),
        findsOneWidget);
    expect(find.byKey(const ValueKey('template-custom-thing')), findsNothing);

    await tester.enterText(
        find.byKey(const ValueKey('template-search')), 'zzz');
    await tester.pump();
    expect(find.text('No template matches'), findsOneWidget);
  });

  testWidgets('the gallery filters by mode and can reveal every template',
      (tester) async {
    await _pump(
      tester,
      TemplateGallery(onCreated: () {}),
      modeOverride: StudioMode.agent,
    );
    expect(find.byKey(const ValueKey('template-assistant-telegram')),
        findsOneWidget);
    expect(find.byKey(const ValueKey('template-custom-thing')), findsOneWidget);
    expect(find.byKey(const ValueKey('template-webhook-alert-slack')),
        findsNothing);
    expect(find.text('Showing templates for Agent builder. Show 1 more'),
        findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('template-show-all')));
    await tester.pump();
    expect(find.byKey(const ValueKey('template-webhook-alert-slack')),
        findsOneWidget);
    expect(find.text('Only templates for Agent builder'), findsOneWidget);
  });

  testWidgets('choosing a gallery card opens its parameter form',
      (tester) async {
    await _pump(tester, TemplateGallery(onCreated: () {}));
    await tester.tap(find.byKey(const ValueKey('template-assistant-telegram')));
    await tester.pumpAndSettle();
    expect(find.text('Create project'), findsOneWidget);
    expect(find.textContaining('TELEGRAM_TOKEN'), findsWidgets);
  });
}
