import 'package:wy_internal_plugin/channels/channels_host.dart';

import '../features/channels/studio_channels_host.dart';

/// Studio's implementation of the channels capability host contract.
channelsHostOverrides() => [
      channelsHostProvider.overrideWith(
        (providerRef) => StudioChannelsHost(providerRef),
      ),
    ];
