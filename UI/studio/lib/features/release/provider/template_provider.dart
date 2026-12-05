import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../../packages/wy_core/lib/repository/repository_provider.dart';
import '../models/template_info.dart';

final templatesProvider = FutureProvider.autoDispose<List<TemplateInfo>>(
    (ref) => ref.watch(repositoryProvider).listTemplates());
