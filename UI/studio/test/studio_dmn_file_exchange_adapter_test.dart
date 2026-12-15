import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn_file_exchange.dart';
import 'package:wayang_studio/features/studio/studio_dmn_file_exchange_adapter.dart';

void main() {
  group('StudioDmnFileExchangeAdapter', () {
    test('delegates selection and preserves cancellation', () async {
      final selected = DmnXlsxFile(
        name: 'rules.xlsx',
        bytes: Uint8List.fromList([1, 2, 3]),
      );
      final adapter = StudioDmnFileExchangeAdapter(
        pickXlsx: () async => selected,
      );

      expect(await adapter.pickXlsx(), same(selected));

      final cancelled = StudioDmnFileExchangeAdapter(
        pickXlsx: () async => null,
      );
      expect(await cancelled.pickXlsx(), isNull);
    });

    test('copies bytes before delegating save', () async {
      Uint8List? saved;
      String? savedName;
      final adapter = StudioDmnFileExchangeAdapter(
        saveXlsx: ({required fileName, required bytes}) async {
          savedName = fileName;
          saved = bytes;
        },
      );
      final source = Uint8List.fromList([4, 5, 6]);

      await adapter.saveXlsx(fileName: 'rules.xlsx', bytes: source);
      source[0] = 99;

      expect(savedName, 'rules.xlsx');
      expect(saved, [4, 5, 6]);
    });
  });
}
