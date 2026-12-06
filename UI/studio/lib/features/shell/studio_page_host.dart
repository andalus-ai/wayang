import 'package:flutter/widgets.dart';

/// A page that can be selected by the Studio shell.
///
/// The host owns page identity and lifecycle. Builders are invoked only when
/// their page is first selected; visited pages remain mounted while their
/// navigation entry stays in the host's page list.
class StudioShellPage {
  const StudioShellPage({
    required this.key,
    required this.builder,
  });

  final String key;
  final WidgetBuilder builder;
}

/// Lazily builds Studio destinations and retains visited page state.
///
/// Only the active destination is inserted initially. Once visited, a
/// destination remains mounted so local editor state, scroll positions and
/// provider subscriptions are not discarded during navigation.
///
/// A page is evicted when its key disappears or its builder is replaced.
/// This prevents mode changes and plugin reconfiguration from retaining
/// stale screens.
class StudioPageHost extends StatefulWidget {
  const StudioPageHost({
    super.key,
    required this.pages,
    required this.activeKey,
  });

  final List<StudioShellPage> pages;
  final String activeKey;

  @override
  State<StudioPageHost> createState() => _StudioPageHostState();
}

class _StudioPageHostState extends State<StudioPageHost> {
  final Map<String, Widget> _visitedPages = <String, Widget>{};
  final Map<String, WidgetBuilder> _pageBuilders =
      <String, WidgetBuilder>{};

  @override
  void didUpdateWidget(covariant StudioPageHost oldWidget) {
    super.didUpdateWidget(oldWidget);
    _synchronizePages();
  }

  void _synchronizePages() {
    final nextBuilders = <String, WidgetBuilder>{
      for (final page in widget.pages) page.key: page.builder,
    };

    _visitedPages.removeWhere(
      (key, _) =>
          !nextBuilders.containsKey(key) ||
          _pageBuilders[key] != nextBuilders[key],
    );

    _pageBuilders
      ..clear()
      ..addAll(nextBuilders);
  }

  @override
  Widget build(BuildContext context) {
    assert(
      widget.pages.map((page) => page.key).toSet().length ==
          widget.pages.length,
      'Studio page keys must be unique.',
    );

    _synchronizePages();

    if (widget.pages.isEmpty) {
      return const SizedBox.shrink();
    }

    final activeIndex = widget.pages.indexWhere(
      (page) => page.key == widget.activeKey,
    );
    final effectiveIndex = activeIndex < 0 ? 0 : activeIndex;
    final activePage = widget.pages[effectiveIndex];

    _visitedPages.putIfAbsent(
      activePage.key,
      () => Builder(builder: activePage.builder),
    );

    return IndexedStack(
      index: effectiveIndex,
      children: [
        for (final page in widget.pages)
          _visitedPages[page.key] ?? const SizedBox.shrink(),
      ],
    );
  }
}
