import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn_file_exchange.dart';

void main() {
  test('selected workbook bytes are isolated from caller mutation', () {
    final source = Uint8List.fromList([1, 2, 3]);
    final file = DmnXlsxFile(name: ' rules.xlsx ', bytes: source);

    source[0] = 9;
    final firstRead = file.bytes;
    expect(firstRead, [1, 2, 3]);

    firstRead[1] = 8;
    expect(file.bytes, [1, 2, 3]);
    expect(file.name, 'rules.xlsx');
  });

  test('download names are safe and retain the XLSX extension', () {
    expect(dmnXlsxFileName('Risk / Tier: 2026'), 'Risk - Tier- 2026.xlsx');
    expect(dmnXlsxFileName('  '), 'decision-table.xlsx');
    expect(dmnXlsxFileName('Policy.  '), 'Policy.xlsx');
  });
}
