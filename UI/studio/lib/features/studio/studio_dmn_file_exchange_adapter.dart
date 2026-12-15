import 'dart:typed_data';

import 'package:cross_file/cross_file.dart';
import 'package:file_selector/file_selector.dart';
import 'package:wy_dmn_plugin/dmn_file_exchange.dart';

const _xlsxTypeGroup = XTypeGroup(
  label: 'Excel workbook',
  extensions: ['xlsx'],
);

const _xlsxMimeType =
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';

/// Studio implementation of the DMN plugin's platform file-exchange port.
///
/// File-system and browser dialogs stay in the Studio host; the plugin only
/// receives immutable-by-copy workbook bytes.
class StudioDmnFileExchangeAdapter implements DmnFileExchangePort {
  StudioDmnFileExchangeAdapter({
    Future<DmnXlsxFile?> Function()? pickXlsx,
    Future<void> Function({
      required String fileName,
      required Uint8List bytes,
    })? saveXlsx,
  }) : _pickXlsx = pickXlsx ?? _pickPlatformXlsx,
       _saveXlsx = saveXlsx ?? _savePlatformXlsx;

  final Future<DmnXlsxFile?> Function() _pickXlsx;
  final Future<void> Function({
    required String fileName,
    required Uint8List bytes,
  }) _saveXlsx;

  @override
  Future<DmnXlsxFile?> pickXlsx() => _pickXlsx();

  @override
  Future<void> saveXlsx({
    required String fileName,
    required Uint8List bytes,
  }) =>
      _saveXlsx(fileName: fileName, bytes: Uint8List.fromList(bytes));

  static Future<DmnXlsxFile?> _pickPlatformXlsx() async {
    final selected = await openFile(acceptedTypeGroups: [_xlsxTypeGroup]);
    if (selected == null) return null;
    return DmnXlsxFile(
      name: selected.name,
      bytes: await selected.readAsBytes(),
    );
  }

  static Future<void> _savePlatformXlsx({
    required String fileName,
    required Uint8List bytes,
  }) async {
    final destination = await getSaveLocation(
      suggestedName: fileName,
      acceptedTypeGroups: [_xlsxTypeGroup],
    );
    if (destination == null) return;

    await XFile.fromData(
      bytes,
      name: fileName,
      mimeType: _xlsxMimeType,
    ).saveTo(destination.path);
  }
}
