import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_studio_core/providers/repository_provider.dart';
import '../models/template_info.dart';

final templatesProvider = FutureProvider.autoDispose<List<TemplateInfo>>(
  (ref) => ref.watch(repositoryProvider).listTemplates(),
);
