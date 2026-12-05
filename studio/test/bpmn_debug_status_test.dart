import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/design_system/wds.dart';
import 'package:wayang_studio/features/bpmn/debug_panel.dart';
import 'package:wayang_studio/models/wayang.dart';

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
