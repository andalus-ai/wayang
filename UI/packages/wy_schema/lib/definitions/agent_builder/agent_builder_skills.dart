part of '../agent_builder.dart';

mixin _AgentBuilderSkills on _AgentBuilderStateBase {

  Widget _skillView(Map<String, dynamic> doc) {
    final tools = readTools(doc);
    final ins =
        doc['instructions'] is String ? doc['instructions'] as String : '';
    final hints = skillHints(doc);
    return ListView(
      children: [
        this._section('Basics'),
        this._field(
            'name',
            doc['name'],
            'Name (shown in the prompt as "Skill: name")',
            (v) => _put(withText(_doc ?? doc, 'name', v))),
        this._section('Instructions'),
        Padding(
          padding: const EdgeInsets.only(bottom: 8),
          child: TextFormField(
            key: ValueKey('instructions-$_epoch'),
            initialValue: ins,
            minLines: 12,
            maxLines: 30,
            style: const TextStyle(fontFamily: 'monospace', fontSize: 13),
            decoration: InputDecoration(
              labelText:
                  'Instructions (plain text or Markdown, appended to the agent\'s system prompt)',
              helperText: '${ins.length} / $maxSkillInstructions characters',
              alignLabelWithHint: true,
              isDense: true,
              border: const OutlineInputBorder(),
            ),
            onChanged: (v) => _put(withText(_doc ?? doc, 'instructions', v)),
          ),
        ),
        for (final h in hints)
          Padding(
              padding: const EdgeInsets.only(bottom: 4),
              child: Text(h,
                  style:
                      const TextStyle(fontSize: 11, color: AppColors.warning))),
        this._preview(skillPreview(doc, widget.id)),
        this._section('Needs (connector types, one per line)'),
        const Padding(
          padding: EdgeInsets.only(bottom: 8),
          child: Text(
              'Tools this skill expects the agent to have, e.g. slack. It does not add or authorise them: an agent that lists this skill without such a tool fails validation.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        ),
        this._skillRequirements(doc),
        this._section('Tools this skill gives the agent'),
        const Padding(
          padding: EdgeInsets.only(bottom: 8),
          child: Text(
              'Tool names must not clash with the agent\'s own or another skill\'s. Tools that need approval are run only after a person approves.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        ),
        for (var i = 0; i < tools.length; i++) this._tool(doc, tools, i),
        this._addTools(doc),
        const SizedBox(height: 24),
      ],
    );
  }

  /// Connector-type requirements are discoverable from the same server catalog used by tool authoring.
  /// They describe prerequisites only; they never grant a tool or connection.
  Widget _skillRequirements(Map<String, dynamic> doc) {
    final required = readRequires(_doc ?? doc);
    final catalog = _types.map((t) => t.type).toSet().toList()..sort();
    final available =
        catalog.where((type) => !required.contains(type)).toList();
    void write(List<String> next) =>
        _put(withRequires(_doc ?? doc, next), rebuild: true);
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Wrap(spacing: 8, runSpacing: 4, children: [
        for (final type in required)
          InputChip(
            key: ValueKey('skill-requirement-$type'),
            avatar: Icon(
                catalog.contains(type)
                    ? Icons.extension_outlined
                    : Icons.warning_amber_rounded,
                size: 14,
                color: catalog.contains(type)
                    ? AppColors.primaryBright
                    : AppColors.warning),
            label: Text(type),
            tooltip: catalog.contains(type)
                ? 'Required connector type'
                : 'Not present in the current connector catalog',
            onDeleted: () => write(required.where((x) => x != type).toList()),
          ),
      ]),
      if (available.isNotEmpty) ...[
        const SizedBox(height: 8),
        const Text('Add a requirement from the connector catalog',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
        const SizedBox(height: 4),
        Wrap(spacing: 6, runSpacing: 4, children: [
          for (final type in available)
            ActionChip(
                key: ValueKey('add-skill-requirement-$type'),
                label: Text(type),
                onPressed: () => write([...required, type])),
        ]),
      ] else if (catalog.isEmpty)
        const Text(
            'Connector catalog is unavailable. You can still edit requirements in JSON; existing requirements are retained.',
            style: TextStyle(fontSize: 11, color: AppColors.warning)),
      const Padding(
          padding: EdgeInsets.only(top: 8),
          child: Text(
              'Requirements are connector-type prerequisites only. They do not add tools, select a connection, or grant authorization. The agent must explicitly bind matching tools; server validation remains authoritative.',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark))),
    ]);
  }

  Widget _skillSuggestions(Map<String, dynamic> doc) {
    final selected = readSkills(_doc ?? doc);
    final loader = widget.loadSkillIds;
    if (loader == null) {
      if (selected.isEmpty) {
        return const Text(
            'Add published skill ids to attach reusable instructions and tools.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark));
      }
      return this._selectedSkillChips(doc, selected, unavailable: const {});
    }
    return FutureBuilder<List<String>>(
      key: ValueKey('skill-suggestions-$_epoch'),
      future: loader(),
      builder: (context, snap) {
        final chosen = readSkills(_doc ?? doc);
        final published = snap.data?.toSet() ?? <String>{};
        final unavailable = snap.hasData
            ? chosen.where((id) => !published.contains(id)).toSet()
            : <String>{};
        final available = snap.hasData
            ? [
                for (final id in published)
                  if (!chosen.contains(id)) id
              ]
            : <String>[];
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (chosen.isNotEmpty) ...[
              this._selectedSkillChips(doc, chosen, unavailable: unavailable),
              const SizedBox(height: 8),
            ],
            if (snap.connectionState == ConnectionState.waiting)
              const Padding(
                padding: EdgeInsets.symmetric(vertical: 6),
                child: LinearProgressIndicator(minHeight: 2),
              )
            else if (snap.hasError)
              const Text(
                  'Could not load the published skill catalog. Existing references are unchanged.',
                  style: TextStyle(fontSize: 11, color: AppColors.warning))
            else if (snap.hasData && available.isNotEmpty) ...[
              const Text('Available published skills',
                  style: TextStyle(fontSize: 11, fontWeight: FontWeight.w600)),
              const SizedBox(height: 6),
              Wrap(
                spacing: 8,
                runSpacing: 4,
                children: [
                  for (final id in available)
                    ActionChip(
                      key: ValueKey('skill-$id'),
                      avatar: const Icon(Icons.menu_book_outlined, size: 14),
                      label: Text(id),
                      onPressed: () => _put(
                          withSkills(
                              _doc ?? doc, [...readSkills(_doc ?? doc), id]),
                          rebuild: true),
                    ),
                ],
              ),
            ] else if (snap.hasData && chosen.isEmpty)
              const Text('No published skills available yet.',
                  style:
                      TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
          ],
        );
      },
    );
  }

  Future<Map<String, List<String>>> _requirementsFor(List<String> ids) {
    final key = ids.join('\\u0000');
    if (_requirementsCache == null || _requirementsCacheKey != key) {
      _requirementsCacheKey = key;
      try {
        final future = widget.loadSkillRequirements!(
          List<String>.unmodifiable(ids),
        );
        future.ignore();
        _requirementsCache = future;
      } catch (error, stackTrace) {
        final future = Future<Map<String, List<String>>>.error(
          error,
          stackTrace,
        );
        future.ignore();
        _requirementsCache = future;
      }
    }
    return _requirementsCache!;
  }

  /// Advisory comparison of published Skill prerequisites with the Agent's own configured tool types.
  /// This does not prove a connection is reachable or authorized; server validation remains authoritative.
  Widget _skillCompatibility(Map<String, dynamic> doc) {
    final selected = readSkills(_doc ?? doc);
    final loader = widget.loadSkillRequirements;
    if (loader == null || selected.isEmpty) return const SizedBox.shrink();

    return FutureBuilder<Map<String, List<String>>>(
      key: ValueKey('skill-compatibility-${selected.join('|')}'),
      future: _requirementsFor(selected),
      builder: (context, snapshot) {
        if (snapshot.connectionState == ConnectionState.waiting) {
          return const Padding(
            padding: EdgeInsets.symmetric(vertical: 8),
            child: LinearProgressIndicator(minHeight: 2),
          );
        }
        if (snapshot.hasError) {
          return const Padding(
            padding: EdgeInsets.only(top: 8),
            child: Text(
              'Skill prerequisites could not be inspected. Existing selections are unchanged; validate with the server before publishing.',
              style: TextStyle(fontSize: 11, color: AppColors.warning),
            ),
          );
        }
        final metadata = snapshot.data ?? const <String, List<String>>{};
        final configuredTypes = readTools(_doc ?? doc)
            .map((tool) => tool.type.trim())
            .where((type) => type.isNotEmpty)
            .toSet();
        return Padding(
          padding: const EdgeInsets.only(top: 8),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              this._section('Skill compatibility'),
              const Text(
                'Compares each published Skill prerequisite with connector types configured on this Agent.',
                style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
              const SizedBox(height: 8),
              for (final id in selected) ...[
                if (!metadata.containsKey(id))
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Row(
                      children: [
                        const Icon(Icons.help_outline_rounded, size: 16, color: AppColors.warning),
                        const SizedBox(width: 6),
                        Expanded(child: Text('$id · prerequisites unavailable', style: const TextStyle(fontSize: 12))),
                      ],
                    ),
                  )
                else if (metadata[id]!.isEmpty)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Row(
                      children: [
                        const Icon(Icons.check_circle_outline_rounded, size: 16, color: Colors.green),
                        const SizedBox(width: 6),
                        Expanded(child: Text('$id · no connector prerequisites', style: const TextStyle(fontSize: 12))),
                      ],
                    ),
                  )
                else
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(id, style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600)),
                        const SizedBox(height: 4),
                        Wrap(
                          spacing: 6,
                          runSpacing: 4,
                          children: [
                            for (final type in metadata[id]!)
                              Chip(
                                avatar: Icon(
                                  configuredTypes.contains(type) ? Icons.check_circle_outline_rounded : Icons.warning_amber_rounded,
                                  size: 14,
                                  color: configuredTypes.contains(type) ? Colors.green : AppColors.warning,
                                ),
                                label: Text(configuredTypes.contains(type) ? '$type · configured' : '$type · missing'),
                                visualDensity: VisualDensity.compact,
                              ),
                          ],
                        ),
                      ],
                    ),
                  ),
              ],
              const Padding(
                padding: EdgeInsets.only(top: 2),
                child: Text(
                  'Configured means a matching tool type exists in this Agent definition; it does not confirm connectivity, credentials or authorization. Server validation is authoritative.',
                  style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _selectedSkillChips(Map<String, dynamic> doc, List<String> selected,
      {required Set<String> unavailable}) {
    return Wrap(
      spacing: 8,
      runSpacing: 4,
      children: [
        for (final id in selected)
          InputChip(
            key: ValueKey('selected-skill-$id'),
            avatar: Icon(
                unavailable.contains(id)
                    ? Icons.warning_amber_rounded
                    : Icons.menu_book_outlined,
                size: 14,
                color: unavailable.contains(id)
                    ? AppColors.warning
                    : AppColors.primaryBright),
            label: Text(id),
            tooltip: unavailable.contains(id)
                ? 'This skill is not in the published skill catalog'
                : 'Selected skill',
            deleteIcon: const Icon(Icons.close, size: 16),
            deleteButtonTooltipMessage: 'Remove $id',
            onDeleted: () => _put(
                withSkills(_doc ?? doc,
                    readSkills(_doc ?? doc).where((x) => x != id).toList()),
                rebuild: true),
          ),
      ],
    );
  }

  /// Add a blank tool, a ready-made suggestion, or a tool another agent or skill already defines.

}
