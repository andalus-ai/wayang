import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/features/release/services/release_service.dart';
import 'package:wayang_studio/features/shell/mode_picker.dart';
import 'package:wayang_studio/features/release/widgets/template_gallery.dart';
import 'package:wayang_studio/providers/app_providers.dart';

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

Future<ProviderContainer> _pump(WidgetTester tester, Widget child,
    {List<Override> overrides = const []}) async {
  tester.view.physicalSize = const Size(1400, 3000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  await tester.pumpWidget(ProviderScope(
    overrides: [repositoryProvider.overrideWithValue(_Repo()), ...overrides],
    child:
        MaterialApp(home: Scaffold(body: SingleChildScrollView(child: child))),
  ));
  await tester.pumpAndSettle();
  return ProviderScope.containerOf(tester.element(find.byType(Scaffold)));
}

void main() {
  testWidgets(
      'the welcome offers every mode and choosing one filters and opens its first section',
      (tester) async {
    final c = await _pump(tester, const ModeWelcome());
    for (final m in StudioMode.values) {
      expect(find.byKey(ValueKey('mode-card-${m.name}')), findsOneWidget,
          reason: m.name);
    }
    expect(c.read(studioModeProvider), isNull);

    await tester.tap(find.byKey(const ValueKey('mode-card-agent')));
    await tester.pump();
    expect(c.read(studioModeProvider), StudioMode.agent);
    expect(c.read(selectedNavKeyProvider), 'agents');
  });

  testWidgets('"Everything" is a choice too and stays on the overview',
      (tester) async {
    final c = await _pump(tester, const ModeWelcome());
    await tester.tap(find.byKey(const ValueKey('mode-card-all')));
    await tester.pump();
    expect(c.read(studioModeProvider), StudioMode.all);
    expect(c.read(selectedNavKeyProvider), 'dashboard');
  });

  testWidgets(
      'the top-bar menu switches the mode without leaving the current section',
      (tester) async {
    final c = await _pump(tester, const ModeMenuButton());
    expect(find.text('Everything'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('mode-menu')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('mode-process')));
    await tester.pumpAndSettle();
    expect(c.read(studioModeProvider), StudioMode.process);
    expect(c.read(selectedNavKeyProvider), 'dashboard');
    expect(find.text('Process & decisions'), findsOneWidget);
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

  testWidgets(
      'in a mode the gallery hides the other modes\' templates and offers to show them',
      (tester) async {
    await _pump(tester, TemplateGallery(onCreated: () {}), overrides: [
      studioModeProvider.overrideWith((ref) => StudioMode.agent)
    ]);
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

  testWidgets('choosing a card opens its form', (tester) async {
    await _pump(tester, TemplateGallery(onCreated: () {}));
    await tester.tap(find.byKey(const ValueKey('template-assistant-telegram')));
    await tester.pumpAndSettle();
    expect(find.text('Create project'), findsOneWidget);
    expect(find.textContaining('TELEGRAM_TOKEN'), findsWidgets);
  });
}
