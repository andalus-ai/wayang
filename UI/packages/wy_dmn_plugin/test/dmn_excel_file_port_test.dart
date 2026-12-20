import 'dart:typed_data';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn_excel_file.dart';
import 'package:wy_dmn_plugin/provider/dmn_excel_file_provider.dart';

class _FakeExcelFilePort implements DmnExcelFilePort {
  Uint8List? selected;
  Uint8List? saved;
  String? savedName;

  @override
  Future<Uint8List?> pickWorkbook() async => selected;

  @override
  Future<void> saveWorkbook(
    Uint8List bytes, {
    required String suggestedFileName,
  }) async {
    saved = bytes;
    savedName = suggestedFileName;
  }
}

void main() {
  test('host file port exposes selection and download without platform APIs', () async {
    final fake = _FakeExcelFilePort()
      ..selected = Uint8List.fromList([1, 2, 3]);
    final container = ProviderContainer(
      overrides: [dmnExcelFilePortProvider.overrideWithValue(fake)],
    );
    addTearDown(container.dispose);

    final port = container.read(dmnExcelFilePortProvider);
    expect(await port.pickWorkbook(), [1, 2, 3]);

    final bytes = Uint8List.fromList([4, 5, 6]);
    await port.saveWorkbook(bytes, suggestedFileName: 'risk-rules.xlsx');
    expect(fake.saved, bytes);
    expect(fake.savedName, 'risk-rules.xlsx');
  });

  test('missing host integration fails explicitly', () {
    final container = ProviderContainer();
    addTearDown(container.dispose);
    expect(
      () => container.read(dmnExcelFilePortProvider),
      throwsA(isA<ProviderException>()),
    );
  });
}
