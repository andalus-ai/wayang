import 'dart:typed_data';

/// Host-owned file transfer for DMN workbook interchange.
///
/// The DMN plugin owns workbook parsing and serialization. The host owns
/// platform-specific file selection and download/save behavior.
abstract interface class DmnExcelFilePort {
  /// Opens a single XLSX workbook. Returns null when the user cancels.
  Future<Uint8List?> pickWorkbook();

  /// Saves [bytes] as a downloadable workbook using [suggestedFileName].
  Future<void> saveWorkbook(
    Uint8List bytes, {
    required String suggestedFileName,
  });
}

/// Stable failure type for host file-picker and download errors.
class DmnExcelFileException implements Exception {
  const DmnExcelFileException(this.message);

  final String message;

  @override
  String toString() => message;
}
