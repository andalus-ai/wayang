import 'package:flutter_test/flutter_test.dart';
import 'package:wds/wds.dart';
import 'package:wy_bpmn_plugin/bpmn_debug.dart';
import 'package:wy_bpmn_plugin/widgets/debug_panel.dart';

void main() {
  group('BPMN debug run status tones', () {
    test('maps every plugin-owned run state explicitly', () {
      expect(bpmnRunStatusTone(BpmnRunStatus.running), WdsBadgeTone.info);
      expect(bpmnRunStatusTone(BpmnRunStatus.waiting), WdsBadgeTone.warning);
      expect(bpmnRunStatusTone(BpmnRunStatus.completed), WdsBadgeTone.success);
      expect(bpmnRunStatusTone(BpmnRunStatus.failed), WdsBadgeTone.danger);
      expect(bpmnRunStatusTone(BpmnRunStatus.cancelled), WdsBadgeTone.neutral);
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
