package app.geoshift.data

/** Only merge records with identical contents, ignoring the ID and creation timestamp. */
internal fun duplicates(records: List<Record>): Set<String> {
    val fingerprints = HashSet<Record>()
    return records.sortedByDescending(Record::createdAt).mapNotNullTo(LinkedHashSet()) {
        val key = when (it) {
            is SavedPlace -> it.copy(id = "", createdAt = 0)
            is SavedRoute -> it.copy(id = "", createdAt = 0)
            is EnvironmentRecord -> it.copy(id = "", createdAt = 0)
            else -> return@mapNotNullTo null
        }
        it.id.takeUnless { fingerprints.add(key) }
    }
}

internal fun Geoshift.editCollection(kind: RecordKind, ids: List<String>, input: String, tag: Boolean) {
    val label = Validate.name(input).removePrefix("#").trim()
    if (label.isBlank() || (tag && label.length > 24)) fail("标签应为 1–24 字。")
    val order = ids.withIndex().associate { it.value to it.index + 1 }
    fun name(row: Record) = if (tag) row.name else Validate.name("$label ${order.getValue(row.id)}")
    fun tags(before: List<String>): List<String> {
        if (!tag) return before
        val next = (before + label).distinct()
        if (next.size > 20) fail("每条记录最多 20 个标签。")
        return next
    }
    store.transaction {
        when (kind) {
            RecordKind.PLACES -> store.places.updateAll { if (it.id in order) it.copy(name = name(it), tags = tags(it.tags)) else it }
            RecordKind.ROUTES -> store.routes.updateAll { if (it.id in order) it.copy(name = name(it), tags = tags(it.tags)) else it }
            RecordKind.ENVIRONMENTS -> store.environments.updateAll { if (it.id in order) it.copy(name = name(it), tags = tags(it.tags)) else it }
            else -> fail("该类型不支持批量编辑。")
        }
    }
    if (!tag && kind == RecordKind.ROUTES) store.updateRuntime { r ->
        if (r.routeId in order) r.copy(routeName = store.routes.find(r.routeId).name) else r
    }
}
