import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_evaluation.dart';
import 'package:wy_dmn_plugin/provider/dmn_evaluation_provider.dart';

class _FakeDmnEvaluationPort implements DmnEvaluationPort {
  DmnDecisionTable? receivedTable;
  Map<String, dynamic>? receivedInputs;

  @override
  Future<Map<String, dynamic>> evaluate(
    DmnDecisionTable table,
    Map<String, dynamic> inputs,
  ) async {
    receivedTable = table;
    receivedInputs = inputs;
    return {'approved': true};
  }
}

void main() {
  test('evaluation provider delegates table and inputs to the host port', () async {
    final fake = _FakeDmnEvaluationPort();
    final container = ProviderContainer(
      overrides: [dmnEvaluationPortProvider.overrideWithValue(fake)],
    );
    addTearDown(container.dispose);

    const table = DmnDecisionTable(id: 'decision-1', name: 'Eligibility');
    final inputs = <String, dynamic>{'applicant': {'age': 21}};

    final result = await container
        .read(dmnEvaluationPortProvider)
        .evaluate(table, inputs);

    expect(result, {'approved': true});
    expect(fake.receivedTable, same(table));
    expect(fake.receivedInputs, same(inputs));
  });
}
