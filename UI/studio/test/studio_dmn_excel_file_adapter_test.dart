import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn_excel_file.dart';
import 'package:wy_dmn_plugin/studio_dmn_excel_file_adapter.dart';

void main() {
  group('StudioDmnExcelFileAdapter', () {
    test('returns null when the user cancels workbook selection', () async {
      final adapter = StudioDmnExcelFileAdapter(
        pickFile: () async => null,
      );

      expect(await adapter.pickWorkbook(), isNull);
    });

    test('reads XLSX bytes and returns an isolated buffer', () async {
      final source = Uint8List.fromList([1, 2, 3]);
      final adapter = StudioDmnExcelFileAdapter(
        pickFile: () async => StudioPickedWorkbook(
          name: 'rules.xlsx',
          length: () async => source.length,
          readAsBytes: () async => source,
        ),
      );

      final result = await adapter.pickWorkbook();
      expect(result, [1, 2, 3]);
      source[0] = 9;
      expect(result, [1, 2, 3]);
    });

    test('rejects non-XLSX files and oversized workbooks', () async {
      final wrongType = StudioDmnExcelFileAdapter(
        pickFile: () async => StudioPickedWorkbook(
          name: 'rules.csv',
          length: () async => 1,
          readAsBytes: () async => Uint8List.fromList([1]),
        ),
      );
      await expectLater(
          wrongType.pickWorkbook(), throwsA(isA<DmnExcelFileException>()));

      final oversized = StudioDmnExcelFileAdapter(
        pickFile: () async => StudioPickedWorkbook(
          name: 'rules.xlsx',
          length: () async => 5 * 1024 * 1024 + 1,
          readAsBytes: () async => Uint8List.fromList([1]),
        ),
      );
      await expectLater(
          oversized.pickWorkbook(), throwsA(isA<DmnExcelFileException>()));
    });

    test('saves a sanitized XLSX filename and copied bytes', () async {
      String? savedName;
      Uint8List? savedBytes;
      final source = Uint8List.fromList([4, 5, 6]);
      final adapter = StudioDmnExcelFileAdapter(
        saveFile: ({required fileName, required bytes}) async {
          savedName = fileName;
          savedBytes = bytes;
          return Uri(path: fileName);
        },
      );

      await adapter.saveWorkbook(
        source,
        suggestedFileName: '../Risk: Tier',
      );

      expect(savedName, '-Risk- Tier.xlsx');
      expect(savedBytes, [4, 5, 6]);
      expect(identical(savedBytes, source), isFalse);
    });
  });
}
