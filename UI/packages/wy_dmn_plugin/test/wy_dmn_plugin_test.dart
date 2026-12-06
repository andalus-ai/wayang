import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/wy_dmn_plugin.dart';

void main() {
  group('DmnHitPolicy', () {
    test('round-trips every supported server wire name', () {
      for (final policy in DmnHitPolicy.values) {
        expect(DmnHitPolicy.tryFromWire(policy.wireName), policy);
      }
    });

    test('preserves DMN XML spelling for rule order', () {
      expect(DmnHitPolicy.ruleOrder.xmlName, 'RULE ORDER');
      expect(DmnHitPolicy.unique.xmlName, 'UNIQUE');
    });
  });

  test('adding and removing columns keeps rule cells aligned', () {
    const initial = DmnDecisionTable(
      id: 'eligibility',
      inputs: [DmnColumn(id: 'age', label: 'Age')],
      outputs: [DmnColumn(id: 'tier', label: 'Tier')],
      rules: [
        DmnRule(
          id: 'adult',
          inputEntries: ['>=18'],
          outputEntries: ['"standard"'],
        ),
      ],
    );

    final expanded = initial
        .addInputColumn(const DmnColumn(id: 'country', label: 'Country'))
        .addOutputColumn(const DmnColumn(id: 'limit', label: 'Limit'));
    expect(expanded.rules.single.inputEntries, ['>=18', '-']);
    expect(expanded.rules.single.outputEntries, ['"standard"', '']);

    final reduced = expanded.removeInputColumn('age').removeOutputColumn('tier');
    expect(reduced.rules.single.inputEntries, ['-']);
    expect(reduced.rules.single.outputEntries, ['']);
  });

  test('DMN XML escapes user-controlled text', () {
    const table = DmnDecisionTable(
      id: 'risk',
      name: 'Risk & "Eligibility"',
      inputs: [DmnColumn(id: 'amount', label: 'Amount < USD')],
      outputs: [DmnColumn(id: 'result', label: 'Decision')],
      rules: [
        DmnRule(
          id: 'large',
          inputEntries: ['>100'],
          outputEntries: ['"review"'],
          annotation: 'Needs review & approval',
        ),
      ],
    );

    final xml = table.toDmnXml();
    expect(xml, contains('Risk &amp; &quot;Eligibility&quot;'));
    expect(xml, contains('Amount &lt; USD'));
    expect(xml, contains('Needs review &amp; approval'));
  });

  test('rule filtering requires all query words', () {
    const table = DmnDecisionTable(
      id: 'risk',
      rules: [
        DmnRule(
          id: 'high-risk',
          inputEntries: ['>100'],
          outputEntries: ['"review"'],
          annotation: 'manual approval',
        ),
        DmnRule(
          id: 'low-risk',
          inputEntries: ['<=100'],
          outputEntries: ['"auto"'],
        ),
      ],
    );

    expect(filterRuleIndexes(table, 'HIGH manual'), [0]);
    expect(filterRuleIndexes(table, 'risk auto'), [1]);
    expect(filterRuleIndexes(table, ''), [0, 1]);
  });
}
