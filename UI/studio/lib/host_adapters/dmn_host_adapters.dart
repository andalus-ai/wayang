import 'package:wy_dmn_plugin/provider/dmn_repository_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_catalog_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_evaluation_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_excel_file_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_file_exchange_provider.dart';
import 'package:wy_dmn_plugin/studio_dmn_repository_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_catalog_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_evaluation_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_excel_file_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_file_exchange_adapter.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';

import '../features/projects/provider/project_provider.dart';

/// Studio adapters for the DMN capability's host ports.
dmnHostOverrides() => [
      dmnCatalogPortProvider.overrideWith(
        (providerRef) => StudioDmnCatalogAdapter(
          providerRef.watch(repositoryProvider),
          projectId: providerRef.watch(activeProjectIdProvider),
        ),
      ),
      dmnExcelFilePortProvider.overrideWith(
        (providerRef) => StudioDmnExcelFileAdapter(),
      ),
      dmnEvaluationPortProvider.overrideWith(
        (providerRef) => StudioDmnEvaluationAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
      dmnFileExchangePortProvider.overrideWith(
        (providerRef) => StudioDmnFileExchangeAdapter(),
      ),
      dmnRepositoryPortProvider.overrideWith(
        (providerRef) => StudioDmnRepositoryAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
    ];
