package de.unistuttgart.iste.meitrex.ai

import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

/** For `any(:ids::uuid[])`. */
internal fun Collection<UUID>.toSqlArray() = joinToString(",", "{", "}")

/** For `:values::text[]`. */
internal fun Collection<String>.toSqlTextArray() =
    joinToString(",", "{", "}") { "\"" + it.replace("\u0000", "").replace("\\", "\\\\").replace("\"", "\\\"") + "\"" }

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)
internal fun ResultSet.uuidOrNull(column: String): UUID? = getObject(column, UUID::class.java)
internal fun ResultSet.time(column: String): OffsetDateTime = getObject(column, OffsetDateTime::class.java)
internal fun ResultSet.doubleOrNull(column: String): Double? = getDouble(column).takeUnless { wasNull() }
internal fun ResultSet.intOrNull(column: String): Int? = getInt(column).takeUnless { wasNull() }
@Suppress("UNCHECKED_CAST")
internal fun ResultSet.texts(column: String): List<String> = (getArray(column).array as Array<String>).toList()
@Suppress("UNCHECKED_CAST")
internal fun ResultSet.uuids(column: String): List<UUID> = (getArray(column).array as Array<UUID>).toList()
