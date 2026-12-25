import 'dart:typed_data';

/// A selected XLSX workbook, detached from platform-specific file handles.
///
/// The byte buffer is copied on input and output so callers cannot mutate the
/// stored selection while a preview is being parsed.
class DmnXlsxFile {
  DmnXlsxFile({required String name, required Uint8List bytes})
      : name = name.trim(),
        _bytes = Uint8List.fromList(bytes);

  final String name;
  final Uint8List _bytes;

  Uint8List get bytes => Uint8List.fromList(_bytes);
}

/// Platform file operations required by DMN XLSX interchange.
///
/// This contract is DMN-specific rather than a general-purpose file service:
/// the host presents an XLSX picker and a platform-appropriate download/save
/// flow, while the plugin owns workbook parsing and serialization.
abstract interface class DmnFileExchangePort {
  /// Returns null when the user cancels the picker.
  Future<DmnXlsxFile?> pickXlsx();

  /// Prompts the host to save the supplied workbook bytes under [fileName].
  Future<void> saveXlsx({
    required String fileName,
    required Uint8List bytes,
  });
}

/// Produces a safe, predictable XLSX download name from a decision name.
String dmnXlsxFileName(String tableName) {
  final normalized = tableName
      .trim()
      .replaceAll(RegExp(r'[\\/:*?"<>|\u0000-\u001F]'), '-')
      .replaceAll(RegExp(r'\s+'), ' ')
      .replaceAll(RegExp(r'[. ]+$'), '');
  final stem = normalized.isEmpty ? 'decision-table' : normalized;
  return '$stem.xlsx';
}
