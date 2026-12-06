import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/release/models/config_item.dart';
import 'package:wayang_studio/features/release/models/import_export.dart';
import 'package:wayang_studio/features/release/models/key_status.dart';
import 'package:wayang_studio/features/release/models/release_form.dart';
import 'package:wayang_studio/features/release/models/release_plan.dart';
import 'package:wayang_studio/features/release/models/template_info.dart';
import 'package:wayang_studio/features/release/services/release_service.dart';
import 'package:wayang_studio/features/release/services/release_helper.dart';
import 'package:wayang_studio/features/secrets/models/secret_name_policy.dart';

// Not run in the environment that produced it (no Dart SDK there).

void main() {
  test('applyWarnings names the risky options', () {
    expect(applyWarnings(const ImportOptions()), isEmpty);
    expect(
        applyWarnings(const ImportOptions().copyWith(onConflict: 'overwrite')),
        hasLength(1));
    expect(
        applyWarnings(const ImportOptions().copyWith(
            onConflict: 'overwrite', tenantConfig: true, allowUnsigned: true)),
        hasLength(3));
    expect(applyWarnings(const ImportOptions().copyWith(onConflict: 'skip')),
        isEmpty);
  });

  test(
      'import options default to a dry run that fails on conflicts and serialise what the server reads',
      () {
    const o = ImportOptions();
    expect(o.toJson(), {
      'dryRun': true,
      'onConflict': 'fail',
      'publish': false,
      'triggers': true,
      'projectConfig': true,
      'tenantConfig': false,
      'allowUnsigned': false,
    });
    final t =
        o.copyWith(targetProject: 'p1', dryRun: false, onConflict: 'skip');
    expect(t.toJson()['targetProject'], 'p1');
    expect(t.toJson()['dryRun'], false);
    expect(
        t.copyWith(targetProject: null).toJson().containsKey('targetProject'),
        isFalse,
        reason: 'null means a new project');
    expect(t.copyWith(publish: true).targetProject, 'p1',
        reason: 'other changes keep the target');
  });

  test('sameAs ignores dry-run only', () {
    const a = ImportOptions();
    expect(a.sameAs(a.copyWith(dryRun: false)), isTrue);
    expect(a.sameAs(a.copyWith(onConflict: 'overwrite')), isFalse);
    expect(a.sameAs(a.copyWith(targetProject: 'x')), isFalse);
    expect(a.sameAs(a.copyWith(tenantConfig: true)), isFalse);
    expect(a.sameAs(a.copyWith(allowUnsigned: true)), isFalse);
    expect(a.sameAs(a.copyWith(publish: true)), isFalse);
    expect(a.sameAs(a.copyWith(triggers: false)), isFalse);
    expect(a.sameAs(a.copyWith(projectConfig: false)), isFalse);
  });

  test(
      'a report reads the server answer and only a clean dry run can be applied',
      () {
    final r = ImportReport.fromJson({
      'dryRun': true,
      'ok': true,
      'project': null,
      'items': [
        {
          'type': 'project',
          'id': 'Shop',
          'action': 'create',
          'status': 'ok',
          'message': 'A new project is created'
        },
        {
          'type': 'process',
          'id': 'orders',
          'action': 'conflict',
          'status': 'error',
          'message': 'Already exists'
        },
      ],
      'problems': [],
      'warnings': ['w'],
      'missingSecrets': ['SLACK'],
      'secretsChecked': true,
      'missingConfig': [],
      'oauthConnections': ['oauth.work'],
      'webhookSecrets': {},
    });
    expect(r.canApply, isTrue);
    expect(r.needsSetup, isTrue);
    expect(r.items[1].isError, isTrue);
    expect(r.missingSecrets, ['SLACK']);
    expect(
        ImportReport.fromJson({'dryRun': true, 'ok': false}).canApply, isFalse);
    expect(
        ImportReport.fromJson({'dryRun': false, 'ok': true}).canApply, isFalse,
        reason: 'already applied');
    expect(ImportReport.fromJson({}).needsSetup, isFalse);
    expect(
        ImportReport.fromJson({
          'webhookSecrets': {'hook1': 'abc'}
        }).webhookSecrets,
        {'hook1': 'abc'});
  });

  test('settings the server would refuse are caught before sending', () {
    expect(configProblem('BASE_URL', 'https://x'), isNull);
    expect(configProblem('', 'v'), isNotNull);
    expect(configProblem('a b', 'v'), isNotNull);
    expect(configProblem('API_TOKEN', 'v'), contains('credential'));
    expect(configProblem('db.Password', 'v'), contains('credential'));
    expect(configProblem('K', r'x ${secret:Y}'), isNotNull);
    expect(configProblem('K', 'x' * 4097), isNotNull);
    expect(configProblem('K', 'x' * 4096), isNull);
  });

  test(
      'bundle summary counts without reading definitions, and tolerates odd shapes',
      () {
    expect(
        bundleSummary({
          'project': {'name': 'Shop'},
          'definitions': [1, 2],
          'triggers': [1],
          'config': {
            'project': {'A': 'x'},
            'tenant': {'B': 'y', 'C': 'z'}
          }
        }),
        'Shop: 2 definition(s), 1 trigger(s), 3 setting(s)');
    expect(bundleSummary({}),
        'workspace: 0 definition(s), 0 trigger(s), 0 setting(s)');
    expect(bundleSummary({'definitions': 'x', 'config': 5}),
        'workspace: 0 definition(s), 0 trigger(s), 0 setting(s)');
    expect(looksLikeBundle({'format': 'wayang.workspace', 'formatVersion': 1}),
        isTrue);
    expect(looksLikeBundle({'format': 'other', 'formatVersion': 1}), isFalse);
    expect(looksLikeBundle({'format': 'wayang.workspace'}), isFalse);
  });

  test('config items read the server view', () {
    final c = ConfigItem.fromJson({
      'key': 'CHANNEL',
      'value': '#orders',
      'version': 2,
      'project': 'p1',
      'updatedBy': 'ann'
    });
    expect(c.project, 'p1');
    expect(c.version, 2);
    expect(ConfigItem.fromJson({'key': 'K', 'project': null}).project, isNull);
  });

  test('key status reads the server view and summarises rotation progress', () {
    final k = KeyStatus.fromJson({
      'activeKeyId': 'k2',
      'secretsByKey': {'k1': 2, 'k2': 3},
      'needRotation': 2
    });
    expect(k.total, 5);
    expect(k.summary, contains('2 still under an older key'));
    final done = KeyStatus.fromJson({
      'activeKeyId': 'k2',
      'secretsByKey': {'k2': 1},
      'needRotation': 0
    });
    expect(done.summary, contains('all sealed'));
    expect(KeyStatus.fromJson({'activeKeyId': 'k1'}).summary,
        contains('no secrets'));
    expect(KeyStatus.fromJson({'secretsByKey': 'x', 'needRotation': 'y'}).total,
        0);
  });

  test('secret names are checked like the server does', () {
    expect(secretNameProblem('CRM_TOKEN'), isNull);
    expect(secretNameProblem('a.b-c'), isNull);
    expect(secretNameProblem(''), isNotNull);
    expect(secretNameProblem('has space'), isNotNull);
    expect(secretNameProblem('x' * 101), isNotNull);
    expect(secretNameProblem('vault.X'), contains('Vault'));
    expect(secretNameProblem('file.X'), contains('files'));
    expect(secretNameProblem('oauth-x'), contains('reserved'));
    expect(secretNameProblem('aws.X'), contains('cloud'));
    expect(secretNameProblem('azure.X'), contains('cloud'));
    expect(secretNameProblem('gcp.X'), contains('cloud'));
    expect(secretNameProblem('awsome'), isNull);
    expect(secretNameProblem('vaults.X'), isNull);
  });

  test('release form validates like the server and serialises only what is set',
      () {
    const f = ReleaseForm();
    expect(f.problem, isNull);
    expect(f.toJson(), {
      'target': 'SERVICE',
      'groupId': 'com.example',
      'version': '1.0.0',
      'port': 8080,
      'profile': 'full'
    });
    final g = f.copyWith(
        artifactId: 'shop',
        packageName: 'com.shop.release',
        target: 'STANDALONE');
    expect(g.toJson()['artifactId'], 'shop');
    expect(g.toJson()['package'], 'com.shop.release');
    expect(g.toJson()['target'], 'STANDALONE');
    expect(f.copyWith(profile: 'agentic').toJson()['profile'], 'agentic');
    expect(f.copyWith(groupId: 'Com.Acme').problem, contains('groupId'));
    expect(f.copyWith(artifactId: 'A B').problem, contains('artifactId'));
    expect(f.copyWith(version: '1<').problem, contains('version'));
    expect(f.copyWith(packageName: 'com.class').problem, contains('keyword'));
    expect(f.copyWith(packageName: 'com.x;evil').problem, contains('package'));
    expect(f.copyWith(port: 0).problem, contains('port'));
    expect(f.copyWith(port: 70000).problem, contains('port'));
  });

  test(
      'release plan reads the server view and builds a token-free download command',
      () {
    final p = ReleasePlan.fromJson({
      'target': 'SERVICE',
      'artifactId': 'shop',
      'version': '1.0.0',
      'processes': ['orders'],
      'components': ['wayang.bpmn.control-flow', 'wayang.service.connector'],
      'connectors': ['slack'],
      'usesAgents': false,
      'requiredSecrets': ['SLACK'],
      'requiredConfig': ['CHANNEL'],
      'files': ['pom.xml'],
      'notes': ['n1'],
      'bundleSha256': 'abc',
      'dependencyGraph': {
        'definitions': [
          {
            'kind': 'PROCESS',
            'id': 'orders',
            'componentRoots': ['wayang.bpmn.control-flow']
          }
        ],
        'references': [
          {
            'from': 'orders',
            'fromKind': 'PROCESS',
            'to': 'risk',
            'toKind': 'DECISION',
            'type': 'PROCESS_DECISION'
          }
        ],
        'externalReferences': [
          {
            'from': 'orders',
            'to': 'slack',
            'toKind': 'CONNECTOR_TYPE',
            'type': 'PROCESS_CONNECTOR'
          }
        ],
        'edges': [
          {
            'from': 'wayang.bpmn.control-flow',
            'to': 'wayang.dmn.decision',
            'version': '1'
          }
        ],
      },
    });
    expect(
        p.components, ['wayang.bpmn.control-flow', 'wayang.service.connector']);
    expect(p.definitionReferences, hasLength(1));
    expect(p.externalReferences, hasLength(1));
    expect(p.componentEdges, hasLength(1));
    expect(p.graphDefinitions, hasLength(1));
    expect(p.summary,
        '1 process(es), 2 component(s), connectors: slack, 1 secret(s), 1 setting(s), 1 definition link(s)');
    expect(p.zipName, 'shop-1.0.0.zip');
    expect(ReleasePlan.fromJson({}).summary,
        '0 process(es), 0 component(s), no connectors, 0 secret(s), 0 setting(s), 0 definition link(s)');
    final cmd = releaseDownloadCommand('https://w.example.com/', 'p1',
        const ReleaseForm(artifactId: "it's"), p.zipName);
    expect(cmd, contains("https://w.example.com/api/v1/projects/p1/release'"));
    expect(cmd, contains(r'Bearer $WAYANG_TOKEN'));
    expect(cmd, contains("it'\\''s"));
    expect(cmd, endsWith("-o 'shop-1.0.0.zip'"));
  });

  test('assistant template fields are checked before sending', () {
    expect(assistantFieldProblem('chatId', '-100123'), isNull);
    expect(assistantFieldProblem('chatId', 'abc'), isNotNull);
    expect(assistantFieldProblem('channelId', 'D0123ABCD'), isNull);
    expect(assistantFieldProblem('channelId', 'd0123'), isNotNull);
    expect(assistantFieldProblem('channelId', '123456'), isNotNull);
    expect(assistantFieldProblem('model', 'openai/gpt-4o-mini'), isNull);
    expect(assistantFieldProblem('model', 'gpt4'), isNotNull);
    expect(assistantFieldProblem('persona', 'x' * 1001), isNotNull);
    expect(assistantFieldProblem('imageModel', 'gpt-image-1'), isNull);
    expect(assistantFieldProblem('imageModel', 'bad model'), isNotNull);
    expect(assistantFieldProblem('emailRecipients', ''), isNull);
    expect(
        assistantFieldProblem('emailRecipients', 'a@x.com, b@y.org'), isNull);
    expect(
        assistantFieldProblem('emailRecipients', 'a@x.com b@y.org'), isNotNull);
    expect(assistantFieldProblem('emailRecipients', 'nobody'), isNotNull);
    expect(
        assistantFieldProblem(
            'emailRecipients', List.generate(11, (i) => 'a$i@x.com').join(',')),
        isNotNull);
    expect(assistantFieldProblem('memoryTurns', '0'), isNull);
    expect(assistantFieldProblem('memoryTurns', '30'), isNull);
    expect(assistantFieldProblem('memoryTurns', '31'), isNotNull);
    expect(assistantFieldProblem('memoryTurns', 'ten'), isNotNull);
    expect(assistantFieldProblem('name', ' '), isNotNull);
    expect(assistantFieldProblem('lookupUrl', ''), isNull);
    expect(
        assistantFieldProblem('lookupUrl', 'https://api.example.com/v1/search'),
        isNull);
    expect(assistantFieldProblem('lookupUrl', 'http://api.example.com'),
        isNotNull);
    expect(assistantFieldProblem('lookupUrl', 'https://u:p@api.example.com'),
        isNotNull);
    expect(assistantFieldProblem('lookupUrl', 'https://api.example.com/?a=1'),
        isNotNull);
    expect(assistantFieldProblem('lookupDescription', 'x' * 201), isNotNull);
    expect(assistantFieldProblem('calendarConnection', 'work_1'), isNull);
    expect(assistantFieldProblem('calendarConnection', 'a b'), isNotNull);
    expect(assistantFieldProblem('topic', 'the day ahead'), isNull);
    expect(assistantFieldProblem('topic', ' '), isNotNull);
    expect(assistantFieldProblem('topic', 'x' * 301), isNotNull);
    expect(assistantFieldProblem('cron', '0 8 * * 1-5'), isNull);
    expect(assistantFieldProblem('cron', '@daily'), isNull);
    expect(assistantFieldProblem('cron', '0 8 * *'), isNotNull);
    expect(assistantFieldProblem('timezone', 'Asia/Jakarta'), isNull);
    expect(assistantFieldProblem('timezone', 'Mars X'), isNotNull);
    expect(assistantFieldProblem('lookupSecret', 'NOTES_TOKEN'), isNull);
    expect(assistantFieldProblem('lookupSecret', ''), isNull);
    expect(assistantFieldProblem('lookupSecret', 'a-b'), isNotNull);
  });

  group('template catalogue', () {
    final info = TemplateInfo.fromJson({
      'id': 'assistant-telegram',
      'name': 'Personal assistant',
      'description': 'd',
      'secrets': ['TELEGRAM_TOKEN'],
      'params': [
        {'name': 'chatId', 'description': 'chat', 'required': true},
        {
          'name': 'model',
          'description': 'm',
          'required': false,
          'defaultValue': 'openai/gpt-4o-mini'
        },
        {
          'name': 'notes',
          'description': 'n',
          'required': false,
          'defaultValue': 'false'
        },
        {
          'name': 'persona',
          'description': 'p',
          'required': false,
          'defaultValue': ''
        },
      ],
    });

    test('reads the server description and tells switches from text', () {
      expect(info.secrets, ['TELEGRAM_TOKEN']);
      expect(info.params.map((p) => p.isFlag), [false, false, true, false]);
      expect(TemplateInfo.fromJson({'id': 'x'}).params, isEmpty,
          reason: 'missing lists are tolerated');
    });

    test(
        'problems: required is flagged, known fields reuse the Studio rules, switches are never text-checked',
        () {
      expect(info.problems({'chatId': ''}).keys, contains('chatId'));
      expect(info.problems({'chatId': '123'}), isEmpty);
      expect(info.problems({'chatId': 'abc'}).keys, contains('chatId'));
      expect(info.problems({'chatId': '1', 'model': 'nonsense'}).keys,
          contains('model'));
      expect(info.problems({'chatId': '1', 'notes': 'banana'}), isEmpty);
    });

    test('request sends required values and changes from the default only', () {
      expect(
          info.request({
            'chatId': ' 42 ',
            'model': 'openai/gpt-4o-mini',
            'notes': 'false',
            'persona': ''
          }),
          {'chatId': '42'});
      expect(
          info.request({
            'chatId': '42',
            'model': 'ollama/llama3.1',
            'notes': 'true',
            'persona': 'terse'
          }),
          {
            'chatId': '42',
            'model': 'ollama/llama3.1',
            'notes': 'true',
            'persona': 'terse'
          });
    });
  });

  test('bundle digest names the project, counts, needs and signature', () {
    final s = bundleDigest({
      'format': 'wayang.workspace',
      'formatVersion': 1,
      'project': {'name': ' Shop '},
      'definitions': [
        {'kind': 'PROCESS', 'id': 'a'},
        {'kind': 'PROCESS', 'id': 'b'},
        {'kind': 'DECISION', 'id': 'c'},
        'junk',
      ],
      'triggers': [{}],
      'requires': {
        'secrets': ['SLACK', 'MAIL'],
        'config': ['CHANNEL']
      },
      'integrity': {'sha256': 'x', 'hmac': 'y'},
    });
    expect(s,
        'Shop · 4 definitions (2 process, 1 decision) · 1 trigger · needs secrets: SLACK, MAIL · needs settings: CHANNEL · signed');
    expect(bundleDigest({'format': 'wayang.workspace', 'formatVersion': 1}),
        '0 definitions · unsigned');
    expect(bundleDigest({'definitions': 'x', 'requires': 5, 'triggers': 7}),
        '0 definitions · unsigned');
  });

  test(
      'selectors are parsed loosely and a narrowed bundle is told apart from an ignored selection',
      () {
    expect(parseSelectors(' Process:Orders,decision:risk  process:orders\n'),
        ['process:orders', 'decision:risk']);
    expect(parseSelectors('  ,, '), isEmpty);
    final all = {
      'definitions': [
        {'kind': 'PROCESS', 'id': 'Orders'},
        {'kind': 'DECISION', 'id': 'risk'}
      ]
    };
    expect(selectionHonoured(all, []), isTrue);
    expect(selectionHonoured(all, ['process:orders', 'decision:risk']), isTrue);
    expect(selectionHonoured(all, ['process:orders']), isFalse,
        reason: 'the server sent more than asked for');
    expect(selectionHonoured({}, ['process:orders']), isTrue);
  });

  test(
      'the report tally tells new, replaced, unchanged, skipped and problems apart',
      () {
    ImportItem item(String action, String status) =>
        ImportItem(type: 'process', id: action, action: action, status: status);
    ImportReport report(List<ImportItem> items) => ImportReport(
        dryRun: true,
        ok: true,
        items: items,
        problems: const [],
        warnings: const [],
        missingSecrets: const [],
        secretsChecked: true,
        missingConfig: const [],
        oauthConnections: const [],
        webhookSecrets: const {});
    final r = report([
      item('create', 'ok'),
      item('create', 'ok'),
      item('overwrite', 'ok'),
      item('unchanged', 'skipped'),
      item('unchanged', 'skipped'),
      item('skip', 'skipped'),
      item('conflict', 'error'),
    ]);
    expect(r.tally, '2 new · 1 replaced · 2 unchanged · 1 skipped · 1 problem');
    expect(report([]).tally, isNull);
    expect(report([item('create', 'done')]).tally, '1 new');
    expect(report([item('overwrite', 'error')]).tally, '1 problem');
  });
}
