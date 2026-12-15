import 'dart:typed_data';

import 'package:file_picker/file_picker.dart';
import 'package:wy_dmn_plugin/dmn_excel_file.dart';

typedef DmnWorkbookPicker = Future<StudioPickedWorkbook?> Function();
typedef DmnWorkbookSaver = Future<Uri?> Function({
  required String fileName,
  required Uint8List bytes,
});

/// A small file handle exposed to the adapter's picker seam and tests.
class StudioPickedWorkbook {
  const StudioPickedWorkbook({
    required this.name,
    required this.length,
    required this.readAsBytes,
  });

  final String name;
  final Future<int?> Function() length;
  final Future<Uint8List> Function() readAsBytes;
}

/// Studio's platform implementation of the DMN workbook file boundary.
///
/// File selection and saving are deliberately kept outside the DMN package.
/// The callbacks make the adapter deterministic to test without opening
/// native dialogs.
class StudioDmnExcelFileAdapter implements DmnExcelFilePort {
  StudioDmnExcelFileAdapter({
    DmnWorkbookPicker? pickFile,
    DmnWorkbookSaver? saveFile,
  })  : _pickFile = pickFile ?? _pickWorkbook,
        _saveFile = saveFile ?? _saveWorkbook;

  final DmnWorkbookPicker _pickFile;
  final DmnWorkbookSaver _saveFile;

  @override
  Future<Uint8List?> pickWorkbook() async {
    try {
      final file = await _pickFile();
      if (file == null) return null;

      final name = file.name.trim();
      if (!name.toLowerCase().endsWith('.xlsx')) {
        throw const DmnExcelFileException(
          'Choose an Excel workbook with the .xlsx extension.',
        );
      }

      final knownLength = await file.length();
      if (knownLength != null && knownLength > dmnExcelMaxBytes) {
        throw const DmnExcelFileException(
          'The workbook exceeds the 5 MB import limit.',
        );
      }

      final bytes = await file.readAsBytes();
      if (bytes.length > dmnExcelMaxBytes) {
        throw const DmnExcelFileException(
          'The workbook exceeds the 5 MB import limit.',
        );
      }
      if (bytes.isEmpty) {
        throw const DmnExcelFileException('The selected workbook is empty.');
      }
      return Uint8List.fromList(bytes);
    } on DmnExcelFileException {
      rethrow;
    } catch (error) {
      throw DmnExcelFileException('Unable to open the Excel workbook: $error');
    }
  }

  @override
  Future<void> saveWorkbook(
    Uint8List bytes, {
    required String suggestedFileName,
  }) async {
    if (bytes.isEmpty) {
      throw const DmnExcelFileException('There is no workbook data to save.');
    }
    try {
      final fileName = _safeWorkbookName(suggestedFileName);
      await _saveFile(fileName: fileName, bytes: Uint8List.fromList(bytes));
    } on DmnExcelFileException {
      rethrow;
    } catch (error) {
      throw DmnExcelFileException('Unable to save the Excel workbook: $error');
    }
  }
}

Future<StudioPickedWorkbook?> _pickWorkbook() async {
  final file = await FilePicker.pickFile(
    type: FileType.custom,
    allowedExtensions: const ['xlsx'],
  );
  if (file == null) return null;
  return StudioPickedWorkbook(
    name: file.name,
    length: file.length,
    readAsBytes: file.readAsBytes,
  );
}

Future<Uri?> _saveWorkbook({
  required String fileName,
  required Uint8List bytes,
}) =>
    FilePicker.saveFile(
      fileName: fileName,
      bytes: bytes,
      mimeType:
          'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    );

String _safeWorkbookName(String suggested) {
  final cleaned = suggested
      .trim()
      .replaceAll(RegExp(r'[\\/:*?"<>|\u0000-\u001F]'), '-')
      .replaceAll(RegExp(r'\s+'), ' ')
      .replaceAll(RegExp(r'[. ]+
  final stem = cleaned.isEmpty ? 'decision-table' : cleaned;
  return stem.toLowerCase().endsWith('.xlsx') ? stem : '$stem.xlsx';
}
), '')
      .replaceAll(RegExp(r'^\.+'), '');
  final stem = cleaned.isEmpty ? 'decision-table' : cleaned;
  return stem.toLowerCase().endsWith('.xlsx') ? stem : '$stem.xlsx';
}
