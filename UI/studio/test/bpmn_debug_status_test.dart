import 'package:flutter_test/flutter_test.dart';
import 'package:wds/wds.dart';
import 'package:wy_bpmn_plugin/widgets/debug_panel.dart';
import 'package:wayang_studio/features/runs/core/run_view.dart' show RunStatus;

void main() {
  group('BPMN debug run status tones', () {
    test('maps every persisted run state explicitly', () {
      expect(bpmnRunStatusTone(RunStatus.running), WdsBadgeTone.info);
      expect(bpmnRunStatusTone(RunStatus.waiting), WdsBadgeTone.warning);
      expect(bpmnRunStatusTone(RunStatus.completed), WdsBadgeTone.success);
      expect(bpmnRunStatusTone(RunStatus.failed), WdsBadgeTone.danger);
      expect(bpmnRunStatusTone(RunStatus.cancelled), WdsBadgeTone.neutral);
    });
  });

  group('BPMN debug test status tones', () {
    test('maps known test outcomes without treating unknown states as success', () {
      expect(bpmnTestStatusTone('FAILED'), WdsBadgeTone.danger);
      expect(bpmnTestStatusTone('WAITING'), WdsBadgeTone.warning);
      expect(bpmnTestStatusTone('COMPLETED'), WdsBadgeTone.success);
      expect(bpmnTestStatusTone('SUCCEEDED'), WdsBadgeTone.success);
      expect(bpmnTestStatusTone('SKIPPED'), WdsBadgeTone.neutral);
      expect(bpmnTestStatusTone('unexpected'), WdsBadgeTone.neutral);
    });

    test('status mapping is case-insensitive', () {
      expect(bpmnTestStatusTone('failed'), WdsBadgeTone.danger);
      expect(bpmnTestStatusTone('Waiting'), WdsBadgeTone.warning);
    });
  });
}
