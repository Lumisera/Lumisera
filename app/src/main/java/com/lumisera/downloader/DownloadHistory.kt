package com.lumisera.downloader

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class DownloadRecord(
    val id: String,
    val title: String,
    val url: String,
    val state: String,
    val mediaUri: String?,
    val updatedAt: Long,
    val error: String?,
    val outputLocation: String? = null
)

object DownloadHistory {
    private const val PREFS = "download_history"
    private const val KEY_RECORDS = "records"
    private const val TAG = "DownloadHistory"

    @Synchronized
    fun all(context: Context): List<DownloadRecord> {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECORDS, "[]") ?: "[]"
        return try {
            val array = JSONArray(encoded)
            (0 until array.length()).mapNotNull { index ->
                val value = array.optJSONObject(index) ?: return@mapNotNull null
                DownloadRecord(
                    id = value.getString("id"),
                    title = value.getString("title"),
                    url = value.getString("url"),
                    state = value.getString("state"),
                    mediaUri = value.optString("mediaUri").takeIf(String::isNotEmpty),
                    updatedAt = value.getLong("updatedAt"),
                    error = value.optString("error").takeIf(String::isNotEmpty),
                    outputLocation = value.optString("outputLocation").takeIf(String::isNotEmpty)
                )
            }
        } catch (error: JSONException) {
            Log.e(TAG, "Unable to read download history", error)
            emptyList()
        }
    }

    @Synchronized
    fun put(context: Context, record: DownloadRecord) {
        val records = all(context).filterNot { it.id == record.id }.toMutableList()
        records.add(record)
        persist(context, records)
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        persist(context, all(context).filterNot { it.id == id })
    }

    @Synchronized
    fun removeMissingCompleted(context: Context): Int {
        val records = all(context)
        val staleIds = records.filter { record ->
            record.state == "Completed" &&
                (record.mediaUri == null ||
                    context.contentResolver.query(
                        android.net.Uri.parse(record.mediaUri),
                        arrayOf(
                            android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                            android.provider.MediaStore.MediaColumns.DISPLAY_NAME
                        ),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        cursor.moveToFirst() &&
                            (record.outputLocation == null ||
                                "${cursor.getString(0)}${cursor.getString(1)}" == record.outputLocation)
                    } != true)
        }.map(DownloadRecord::id)
        if (staleIds.isEmpty()) return 0
        persist(context, records.filterNot { it.id in staleIds })
        return staleIds.size
    }

    fun outputLocation(context: Context, mediaUri: String): String? =
        context.contentResolver.query(
            android.net.Uri.parse(mediaUri),
            arrayOf(
                android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                android.provider.MediaStore.MediaColumns.DISPLAY_NAME
            ),
            null,
            null,
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) null else "${cursor.getString(0)}${cursor.getString(1)}"
        }

    private fun persist(context: Context, records: List<DownloadRecord>) {
        val json = JSONArray()
        records.sortedByDescending(DownloadRecord::updatedAt).take(200).forEach { item ->
            json.put(
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("url", item.url)
                    .put("state", item.state)
                    .put("mediaUri", item.mediaUri)
                    .put("updatedAt", item.updatedAt)
                    .put("error", item.error)
                    .put("outputLocation", item.outputLocation)
            )
        }
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_RECORDS, json.toString()).commit()
        ) { "Failed to persist download history" }
    }
}
